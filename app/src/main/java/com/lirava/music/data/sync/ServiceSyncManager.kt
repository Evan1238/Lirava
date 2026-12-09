package com.lirava.music.data.sync

import android.content.Context
import androidx.compose.runtime.Immutable
import com.lirava.music.data.db.LibraryStore
import com.lirava.music.data.security.SecretVault
import com.lirava.music.data.ytmusic.YtMusicClient
import com.lirava.music.data.ytmusic.YtSearchFilter
import com.lirava.music.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class ServiceSyncState(
    val spotifyConnected: Boolean = false,
    val spotifyUser: String? = null,
    val spotifyPlaylists: List<RemotePlaylistItem> = emptyList(),
    val ytConnected: Boolean = false,
    val ytPlaylists: List<RemotePlaylistItem> = emptyList(),
    val isLoadingLists: Boolean = false,
)

data class ImportedPlaylistSummary(
    val playlistName: String,
    val matchedCount: Int,
    val totalCount: Int,
)

/**
 * Coordinates Spotify & YouTube Music account connections, public/private playlist URL imports,
 * and M3U8/JSON/CSV playlist file imports into Lirava's SQLite [LibraryStore].
 */
class ServiceSyncManager(
    context: Context,
    private val ytMusicClient: YtMusicClient,
    private val libraryStore: LibraryStore,
) {
    private val prefs = context.applicationContext.getSharedPreferences("lirava_service_sync", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val spotifyClient = SpotifyBridgeClient(ytMusicClient.okHttpClient)

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<ServiceSyncState> = _state.asStateFlow()

    private val _importProgress = MutableStateFlow<String?>(null)
    val importProgress: StateFlow<String?> = _importProgress.asStateFlow()

    init {
        readSecret(KEY_YT_COOKIE)?.takeIf { it.isNotBlank() }?.let { cookie ->
            ytMusicClient.setAuthCookie(cookie)
        }
        if (_state.value.spotifyConnected || _state.value.ytConnected) {
            scope.launch { refreshConnectedPlaylists() }
        }
    }

    private fun readSecret(key: String): String? =
        SecretVault.decrypt(prefs.getString(key, null))

    private fun writeSecret(key: String, plain: String) {
        prefs.edit().putString(key, SecretVault.encrypt(plain)).apply()
    }

    private fun loadInitialState(): ServiceSyncState {
        val spTok = readSecret(KEY_SPOTIFY_TOKEN)?.takeIf { it.isNotBlank() }
        val spUser = prefs.getString(KEY_SPOTIFY_USER, null)
        val ytCk = readSecret(KEY_YT_COOKIE)?.takeIf { it.isNotBlank() }
        return ServiceSyncState(
            spotifyConnected = spTok != null,
            spotifyUser = spUser,
            ytConnected = ytCk != null,
        )
    }

    suspend fun connectSpotify(accessToken: String): Result<String> {
        val clean = SpotifyBridgeClient.cleanBearer(accessToken)
            ?: return Result.failure(IllegalArgumentException("Enter a valid Spotify token"))
        return spotifyClient.verifyToken(clean).onSuccess { displayName ->
            prefs.edit()
                .putString(KEY_SPOTIFY_TOKEN, SecretVault.encrypt(clean))
                .putString(KEY_SPOTIFY_USER, displayName)
                .apply()
            _state.update { it.copy(spotifyConnected = true, spotifyUser = displayName) }
            refreshConnectedPlaylists()
        }
    }

    fun disconnectSpotify() {
        prefs.edit().remove(KEY_SPOTIFY_TOKEN).remove(KEY_SPOTIFY_USER).apply()
        _state.update { it.copy(spotifyConnected = false, spotifyUser = null, spotifyPlaylists = emptyList()) }
    }

    suspend fun connectYtMusic(rawCookie: String): Result<List<RemotePlaylistItem>> {
        val clean = rawCookie.trim()
        if (clean.isEmpty()) {
            return Result.failure(IllegalArgumentException("Paste YouTube Music Cookie header"))
        }
        if (YtMusicClient.computeSapisidHash(clean) == null) {
            return Result.failure(IllegalArgumentException("Cookie missing SAPISID / __Secure-3PAPISID"))
        }
        ytMusicClient.setAuthCookie(clean)
        return ytMusicClient.fetchLibraryPlaylists().map { items ->
            val mapped = items.mapNotNull { item ->
                val bid = item.browseId ?: return@mapNotNull null
                RemotePlaylistItem(
                    id = bid,
                    name = item.title,
                    trackCount = null,
                    artworkUrl = item.artworkUri,
                    sourceLabel = "YouTube Music",
                )
            }
            writeSecret(KEY_YT_COOKIE, clean)
            _state.update { it.copy(ytConnected = true, ytPlaylists = mapped) }
            mapped
        }.onFailure {
            val prev = readSecret(KEY_YT_COOKIE)
            ytMusicClient.setAuthCookie(prev)
        }
    }

    fun disconnectYtMusic() {
        prefs.edit().remove(KEY_YT_COOKIE).apply()
        ytMusicClient.setAuthCookie(null)
        _state.update { it.copy(ytConnected = false, ytPlaylists = emptyList()) }
    }

    suspend fun refreshConnectedPlaylists() {
        _state.update { it.copy(isLoadingLists = true) }
        val spToken = readSecret(KEY_SPOTIFY_TOKEN)
        val spList = if (!spToken.isNullOrBlank()) {
            spotifyClient.fetchUserPlaylists(spToken).getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val ytList = if (ytMusicClient.isAuthenticated()) {
            ytMusicClient.fetchLibraryPlaylists().getOrDefault(emptyList()).mapNotNull { item ->
                val bid = item.browseId ?: return@mapNotNull null
                RemotePlaylistItem(
                    id = bid,
                    name = item.title,
                    trackCount = null,
                    artworkUrl = item.artworkUri,
                    sourceLabel = "YouTube Music",
                )
            }
        } else {
            emptyList()
        }
        _state.update {
            it.copy(
                spotifyPlaylists = spList,
                ytPlaylists = ytList,
                isLoadingLists = false,
            )
        }
    }

    suspend fun importFromUrl(
        url: String,
        localTracks: List<Track>,
        hiResTracks: List<Track>,
    ): Result<ImportedPlaylistSummary> = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        val spTarget = SpotifyBridgeClient.parseSpotifyUrl(trimmed)
        if (spTarget != null) {
            _importProgress.value = "Reading Spotify playlist..."
            val spToken = readSecret(KEY_SPOTIFY_TOKEN)
            val dataRes = if (!spToken.isNullOrBlank() && spTarget.kind == SpotifyTargetKind.PLAYLIST) {
                spotifyClient.fetchAuthenticatedPlaylistTracks(spToken, spTarget.id)
                    .recoverCatching { spotifyClient.fetchPublicUrl(trimmed).getOrThrow() }
            } else {
                spotifyClient.fetchPublicUrl(trimmed)
            }
            val data = dataRes.getOrElse {
                _importProgress.value = null
                return@withContext Result.failure(it)
            }
            return@withContext importFromParsedData(data, localTracks, hiResTracks)
        }

        val ytId = YtMusicClient.extractPlaylistIdFromUrl(trimmed)
        if (ytId != null) {
            return@withContext importYtPlaylistById(ytId)
        }

        Result.failure(IllegalArgumentException("Paste a Spotify or YouTube Music playlist URL"))
    }

    suspend fun importSpotifyPlaylistById(
        playlistId: String,
        playlistName: String,
        localTracks: List<Track>,
        hiResTracks: List<Track>,
    ): Result<ImportedPlaylistSummary> = withContext(Dispatchers.IO) {
        val spToken = readSecret(KEY_SPOTIFY_TOKEN)
            ?: return@withContext Result.failure(IllegalStateException("Spotify not connected"))
        _importProgress.value = "Loading \"$playlistName\"..."
        val data = spotifyClient.fetchAuthenticatedPlaylistTracks(spToken, playlistId, playlistName)
            .getOrElse {
                _importProgress.value = null
                return@withContext Result.failure(it)
            }
        importFromParsedData(data, localTracks, hiResTracks)
    }

    suspend fun importYtPlaylistById(
        browseOrPlaylistId: String,
        fallbackName: String? = null,
    ): Result<ImportedPlaylistSummary> = withContext(Dispatchers.IO) {
        _importProgress.value = "Loading YouTube Music playlist..."
        val res = ytMusicClient.browseDetail(browseOrPlaylistId)
        res.fold(
            onSuccess = { detail ->
                val name = detail.title.takeIf { it.isNotBlank() && it != "Artist" }
                    ?: fallbackName
                    ?: "YouTube Music Import"
                val tracks = detail.tracks
                if (tracks.isEmpty()) {
                    _importProgress.value = null
                    Result.failure(IllegalStateException("No playable songs found in playlist"))
                } else {
                    libraryStore.createPlaylistWithTracks(name, tracks)
                    _importProgress.value = null
                    Result.success(
                        ImportedPlaylistSummary(
                            playlistName = name,
                            matchedCount = tracks.size,
                            totalCount = tracks.size,
                        ),
                    )
                }
            },
            onFailure = {
                _importProgress.value = null
                Result.failure(it)
            },
        )
    }

    suspend fun importFromParsedData(
        data: ImportedPlaylistData,
        localTracks: List<Track>,
        hiResTracks: List<Track>,
    ): Result<ImportedPlaylistSummary> = withContext(Dispatchers.IO) {
        val resolved = mutableListOf<Track>()
        val entries = data.entries.take(60)
        val localAndHiRes = localTracks + hiResTracks

        entries.forEachIndexed { idx, entry ->
            _importProgress.value = "Matching ${idx + 1}/${entries.size}: ${entry.title}"
            val direct = entry.exactTrack
            if (direct != null) {
                resolved += direct
                return@forEachIndexed
            }

            val titleL = entry.title.trim().lowercase()
            val artistL = entry.artist.trim().lowercase()
            val localMatch = localAndHiRes.firstOrNull { cand ->
                cand.title.lowercase().contains(titleL) &&
                    (artistL.isBlank() || artistL == "unknown artist" || cand.artist.lowercase().contains(artistL.take(8)))
            }
            if (localMatch != null) {
                resolved += localMatch
                return@forEachIndexed
            }

            val query = "${entry.title} ${if (entry.artist != "Unknown Artist") entry.artist else ""}".trim()
            val ytMatch = ytMusicClient.search(query, YtSearchFilter.SONGS)
                .getOrNull()
                ?.flatMap { it.items }
                ?.mapNotNull { it.toTrack() }
                ?.firstOrNull()
            if (ytMatch != null) {
                resolved += ytMatch
            }
        }

        _importProgress.value = null
        if (resolved.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Could not match any tracks from \"${data.name}\""))
        }
        val cleanTracks = resolved.distinctBy { it.id }
        libraryStore.createPlaylistWithTracks(data.name, cleanTracks)
        Result.success(
            ImportedPlaylistSummary(
                playlistName = data.name,
                matchedCount = cleanTracks.size,
                totalCount = data.entries.size,
            ),
        )
    }

    companion object {
        private const val KEY_SPOTIFY_TOKEN = "spotify_access_token"
        private const val KEY_SPOTIFY_USER = "spotify_user"
        private const val KEY_YT_COOKIE = "yt_music_cookie"
    }
}
