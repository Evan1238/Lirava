package com.lirava.music.data.sync

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

enum class SpotifyTargetKind {
    PLAYLIST,
    ALBUM,
    TRACK,
}

data class SpotifyTarget(
    val kind: SpotifyTargetKind,
    val id: String,
)

@Immutable
data class RemotePlaylistItem(
    val id: String,
    val name: String,
    val trackCount: Int?,
    val artworkUrl: String? = null,
    val sourceLabel: String,
)

/**
 * Pure-Kotlin Spotify Web API & zero-auth Embed HTML importer:
 * - Supports public Spotify playlist / album / track URLs without requiring a developer API key
 *   via `open.spotify.com/embed/...` `__NEXT_DATA__` extraction
 * - Supports user OAuth Access Tokens (`api.spotify.com/v1/me/playlists`) for connected accounts
 */
class SpotifyBridgeClient(
    private val okHttpClient: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun verifyToken(accessToken: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = cleanBearer(accessToken) ?: error("Access token cannot be empty")
            val req = Request.Builder()
                .url("https://api.spotify.com/v1/me")
                .header("Authorization", "Bearer $clean")
                .get()
                .build()
            okHttpClient.newCall(req).execute().use { res ->
                val raw = res.body.string()
                if (!res.isSuccessful) error("Spotify HTTP ${res.code}")
                val obj = json.parseToJsonElement(raw).jsonObject
                obj["display_name"]?.jsonPrimitive?.contentOrNull
                    ?: obj["id"]?.jsonPrimitive?.contentOrNull
                    ?: "Spotify User"
            }
        }
    }

    suspend fun fetchUserPlaylists(accessToken: String): Result<List<RemotePlaylistItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = cleanBearer(accessToken) ?: error("Not connected")
            val req = Request.Builder()
                .url("https://api.spotify.com/v1/me/playlists?limit=50")
                .header("Authorization", "Bearer $clean")
                .get()
                .build()
            okHttpClient.newCall(req).execute().use { res ->
                val raw = res.body.string()
                if (!res.isSuccessful) error("Spotify HTTP ${res.code}")
                val obj = json.parseToJsonElement(raw).jsonObject
                val items = obj["items"]?.jsonArray ?: JsonArray(emptyList())
                items.mapNotNull { el ->
                    val pl = el.jsonObject
                    val id = pl["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val name = pl["name"]?.jsonPrimitive?.contentOrNull ?: "Spotify Playlist"
                    val count = pl["tracks"]?.jsonObject?.get("total")?.jsonPrimitive?.intOrNull
                    val art = pl["images"]?.jsonArray?.firstOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                    RemotePlaylistItem(
                        id = id,
                        name = name,
                        trackCount = count,
                        artworkUrl = art,
                        sourceLabel = "Spotify",
                    )
                }
            }
        }
    }

    suspend fun fetchAuthenticatedPlaylistTracks(
        accessToken: String,
        playlistId: String,
        playlistNameHint: String = "Spotify Playlist",
    ): Result<ImportedPlaylistData> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = cleanBearer(accessToken) ?: error("Not connected")
            val entries = mutableListOf<ImportedTrackEntry>()
            var nextUrl: String? = "https://api.spotify.com/v1/playlists/$playlistId/tracks?limit=100"
            var pages = 0
            while (nextUrl != null && pages < 5) {
                pages++
                val req = Request.Builder()
                    .url(nextUrl)
                    .header("Authorization", "Bearer $clean")
                    .get()
                    .build()
                okHttpClient.newCall(req).execute().use { res ->
                    val raw = res.body.string()
                    if (!res.isSuccessful) error("Spotify HTTP ${res.code}")
                    val obj = json.parseToJsonElement(raw).jsonObject
                    val items = obj["items"]?.jsonArray ?: JsonArray(emptyList())
                    items.forEach { el ->
                        val tr = el.jsonObject["track"] as? JsonObject ?: return@forEach
                        val title = tr["name"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                        val artist = tr["artists"]?.jsonArray?.mapNotNull {
                            it.jsonObject["name"]?.jsonPrimitive?.contentOrNull
                        }?.joinToString(", ").orEmpty().ifEmpty { "Unknown Artist" }
                        val album = tr["album"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull ?: "Singles"
                        val durMs = tr["duration_ms"]?.jsonPrimitive?.longOrNull ?: 0L
                        entries += ImportedTrackEntry(title = title, artist = artist, album = album, durationMs = durMs)
                    }
                    nextUrl = obj["next"]?.jsonPrimitive?.contentOrNull
                }
            }
            ImportedPlaylistData(name = playlistNameHint, entries = entries, sourceLabel = "Spotify Account")
        }
    }

    suspend fun fetchPublicUrl(url: String): Result<ImportedPlaylistData> = withContext(Dispatchers.IO) {
        runCatching {
            val target = parseSpotifyUrl(url) ?: error("Unrecognized Spotify link")
            val kindSegment = when (target.kind) {
                SpotifyTargetKind.PLAYLIST -> "playlist"
                SpotifyTargetKind.ALBUM -> "album"
                SpotifyTargetKind.TRACK -> "track"
            }
            val embedUrl = "https://open.spotify.com/embed/$kindSegment/${target.id}"
            val req = Request.Builder()
                .url(embedUrl)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/141.0.0.0 Mobile Safari/537.36",
                )
                .get()
                .build()
            val html = okHttpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) error("Spotify embed HTTP ${res.code}")
                res.body.string()
            }
            parseEmbedHtml(html) ?: error("Could not read Spotify tracks from public link")
        }
    }

    companion object {
        private val NEXT_DATA_REGEX = Regex(
            """<script[^>]*id=["']__NEXT_DATA__["'][^>]*>(.*?)</script>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        private val SPOTIFY_URL_REGEX = Regex(
            """(?:open\.spotify\.com(?:/intl-[a-z-]+)?/|spotify:)(playlist|album|track)[/:]([A-Za-z0-9]+)""",
            RegexOption.IGNORE_CASE,
        )

        fun cleanBearer(raw: String): String? =
            raw.trim().removePrefix("Bearer ").removePrefix("bearer ").trim().takeIf { it.isNotBlank() }

        fun parseSpotifyUrl(url: String): SpotifyTarget? {
            val m = SPOTIFY_URL_REGEX.find(url.trim()) ?: return null
            val kind = when (m.groupValues[1].lowercase()) {
                "playlist" -> SpotifyTargetKind.PLAYLIST
                "album" -> SpotifyTargetKind.ALBUM
                "track" -> SpotifyTargetKind.TRACK
                else -> return null
            }
            return SpotifyTarget(kind = kind, id = m.groupValues[2])
        }

        fun parseEmbedHtml(html: String): ImportedPlaylistData? {
            val jsonMatch = NEXT_DATA_REGEX.find(html)?.groupValues?.getOrNull(1) ?: return null
            val parser = Json { ignoreUnknownKeys = true }
            return runCatching {
                val root = parser.parseToJsonElement(jsonMatch).jsonObject
                val entity = root["props"]?.jsonObject
                    ?.get("pageProps")?.jsonObject
                    ?.get("state")?.jsonObject
                    ?.get("data")?.jsonObject
                    ?.get("entity")?.jsonObject
                    ?: return@runCatching null

                val entityName = entity["name"]?.jsonPrimitive?.contentOrNull
                    ?: entity["title"]?.jsonPrimitive?.contentOrNull
                    ?: "Spotify Import"

                val trackList = entity["trackList"]?.jsonArray
                val entries = if (!trackList.isNullOrEmpty()) {
                    trackList.mapNotNull { item ->
                        val obj = item.jsonObject
                        val t = obj["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                        val a = obj["subtitle"]?.jsonPrimitive?.contentOrNull ?: "Unknown Artist"
                        val dur = obj["duration"]?.jsonPrimitive?.longOrNull ?: 0L
                        ImportedTrackEntry(title = t, artist = a.replace('\u00A0', ' '), durationMs = dur)
                    }
                } else {
                    val singleTitle = entity["name"]?.jsonPrimitive?.contentOrNull ?: entity["title"]?.jsonPrimitive?.contentOrNull
                    val singleArtist = entity["subtitle"]?.jsonPrimitive?.contentOrNull
                        ?: entity["artists"]?.jsonArray?.mapNotNull {
                            it.jsonObject["name"]?.jsonPrimitive?.contentOrNull
                        }?.joinToString(", ")
                    val singleDur = entity["duration"]?.jsonPrimitive?.longOrNull ?: 0L
                    if (!singleTitle.isNullOrBlank()) {
                        listOf(ImportedTrackEntry(title = singleTitle, artist = singleArtist.orEmpty().ifEmpty { "Unknown Artist" }, durationMs = singleDur))
                    } else {
                        emptyList()
                    }
                }

                if (entries.isEmpty()) null else ImportedPlaylistData(name = entityName, entries = entries, sourceLabel = "Spotify Link")
            }.getOrNull()
        }
    }
}
