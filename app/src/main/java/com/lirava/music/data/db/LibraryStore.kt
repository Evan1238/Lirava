package com.lirava.music.data.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.runtime.Immutable
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.model.UserPlaylist
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

private class LibraryDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION,
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS favorites (
                track_id TEXT PRIMARY KEY,
                track_json TEXT NOT NULL,
                added_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS play_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                track_id TEXT NOT NULL,
                track_json TEXT NOT NULL,
                played_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS playlists (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS playlist_tracks (
                playlist_id TEXT NOT NULL,
                position INTEGER NOT NULL,
                track_id TEXT NOT NULL,
                track_json TEXT NOT NULL,
                PRIMARY KEY (playlist_id, position)
            )
            """.trimIndent(),
        )
        createListenStatsTable(db)
        createPinsAndBookmarksTables(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createListenStatsTable(db)
        }
        if (oldVersion < 3) {
            createPinsAndBookmarksTables(db)
        }
    }

    private fun createListenStatsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS listen_stats (
                track_id TEXT PRIMARY KEY,
                artist TEXT NOT NULL,
                play_count INTEGER NOT NULL,
                total_ms INTEGER NOT NULL,
                track_json TEXT NOT NULL,
                last_played_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    private fun createPinsAndBookmarksTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS pinned_items (
                item_key TEXT PRIMARY KEY,
                kind TEXT NOT NULL,
                label TEXT NOT NULL,
                subtitle TEXT NOT NULL,
                artwork_uri TEXT,
                track_json TEXT,
                pinned_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS track_bookmarks (
                id TEXT PRIMARY KEY,
                track_id TEXT NOT NULL,
                position_ms INTEGER NOT NULL,
                note TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    companion object {
        private const val DB_NAME = "lirava_library.db"
        private const val DB_VERSION = 3
    }
}

enum class PinnedKind {
    TRACK,
    PLAYLIST,
}

@Immutable
data class PinnedItem(
    val itemKey: String,
    val kind: PinnedKind,
    val label: String,
    val subtitle: String,
    val artworkUri: String?,
    val track: Track? = null,
    val playlistId: String? = null,
)

@Immutable
data class TrackBookmark(
    val id: String,
    val trackId: String,
    val positionMs: Long,
    val note: String,
    val createdAtMs: Long,
)

@Immutable
data class TrackPlayStat(
    val track: Track,
    val playCount: Int,
    val totalMs: Long,
)

@Immutable
data class ArtistPlayStat(
    val artist: String,
    val playCount: Int,
    val totalMs: Long,
    val artworkUri: String?,
)

@Immutable
data class ListeningStatsSummary(
    val totalPlays: Int = 0,
    val totalListenMs: Long = 0L,
    val uniqueTracks: Int = 0,
    val uniqueArtists: Int = 0,
    val topTracks: List<TrackPlayStat> = emptyList(),
    val topArtists: List<ArtistPlayStat> = emptyList(),
)

/**
 * Persistent SQLite store backing Favorites, Custom Playlists, and Listening History.
 */
class LibraryStore(context: Context) {
    private val dbHelper = LibraryDatabase(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _favorites = MutableStateFlow<List<Track>>(emptyList())
    val favorites: StateFlow<List<Track>> = _favorites.asStateFlow()

    private val _favoriteIds = MutableStateFlow<Set<String>>(emptySet())
    val favoriteIds: StateFlow<Set<String>> = _favoriteIds.asStateFlow()

    private val _history = MutableStateFlow<List<Track>>(emptyList())
    val history: StateFlow<List<Track>> = _history.asStateFlow()

    private val _playlists = MutableStateFlow<List<UserPlaylist>>(emptyList())
    val playlists: StateFlow<List<UserPlaylist>> = _playlists.asStateFlow()

    private val _listeningStats = MutableStateFlow(ListeningStatsSummary())
    val listeningStats: StateFlow<ListeningStatsSummary> = _listeningStats.asStateFlow()

    private val _pinnedItems = MutableStateFlow<List<PinnedItem>>(emptyList())
    val pinnedItems: StateFlow<List<PinnedItem>> = _pinnedItems.asStateFlow()

    private val _pinnedKeys = MutableStateFlow<Set<String>>(emptySet())
    val pinnedKeys: StateFlow<Set<String>> = _pinnedKeys.asStateFlow()

    private val _bookmarks = MutableStateFlow<Map<String, List<TrackBookmark>>>(emptyMap())
    val bookmarks: StateFlow<Map<String, List<TrackBookmark>>> = _bookmarks.asStateFlow()

    init {
        scope.launch {
            reloadAll()
        }
    }

    fun toggleFavorite(track: Track) {
        scope.launch {
            val db = dbHelper.writableDatabase
            val exists = track.id in _favoriteIds.value
            if (exists) {
                db.delete("favorites", "track_id = ?", arrayOf(track.id))
            } else {
                val values = ContentValues().apply {
                    put("track_id", track.id)
                    put("track_json", encodeTrack(track))
                    put("added_at", System.currentTimeMillis())
                }
                db.insertWithOnConflict("favorites", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            reloadFavorites(db)
        }
    }

    fun recordPlay(track: Track) {
        if (track.contentUri.startsWith("preview://")) return
        scope.launch {
            val db = dbHelper.writableDatabase
            val now = System.currentTimeMillis()
            val encoded = encodeTrack(track)
            // Keep latest entry per track_id so history stays clean and deduplicated
            db.delete("play_history", "track_id = ?", arrayOf(track.id))
            val values = ContentValues().apply {
                put("track_id", track.id)
                put("track_json", encoded)
                put("played_at", now)
            }
            db.insert("play_history", null, values)
            db.execSQL(
                """
                DELETE FROM play_history
                WHERE id NOT IN (
                    SELECT id FROM play_history ORDER BY played_at DESC LIMIT 80
                )
                """.trimIndent(),
            )

            // Portable SQLite upsert compatible with Android 8-10 (SQLite < 3.24)
            val estimatedMs = track.durationMs.takeIf { it > 10_000L } ?: 180_000L
            db.beginTransaction()
            try {
                val existing = db.rawQuery(
                    "SELECT play_count, total_ms FROM listen_stats WHERE track_id = ? LIMIT 1",
                    arrayOf(track.id),
                ).use { c ->
                    if (c.moveToFirst()) c.getInt(0) to c.getLong(1) else null
                }
                val statValues = ContentValues().apply {
                    put("track_id", track.id)
                    put("artist", track.artist)
                    put("play_count", (existing?.first ?: 0) + 1)
                    put("total_ms", (existing?.second ?: 0L) + estimatedMs)
                    put("track_json", encoded)
                    put("last_played_at", now)
                }
                if (existing == null) {
                    db.insert("listen_stats", null, statValues)
                } else {
                    db.update("listen_stats", statValues, "track_id = ?", arrayOf(track.id))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }

            reloadHistory(db)
            reloadStats(db)
        }
    }

    fun clearListeningStats() {
        scope.launch {
            val db = dbHelper.writableDatabase
            db.delete("listen_stats", null, null)
            reloadStats(db)
        }
    }

    fun createPlaylist(name: String, initialTrack: Track? = null): String =
        createPlaylistWithTracks(name, initialTrack?.let(::listOf).orEmpty())

    fun createPlaylistWithTracks(name: String, tracks: List<Track>): String {
        val cleanName = name.trim().ifEmpty { "New Playlist" }
        val id = UUID.randomUUID().toString()
        scope.launch {
            val db = dbHelper.writableDatabase
            db.beginTransaction()
            try {
                val values = ContentValues().apply {
                    put("id", id)
                    put("name", cleanName)
                    put("created_at", System.currentTimeMillis())
                }
                db.insert("playlists", null, values)
                tracks.forEach { track ->
                    insertTrackIntoPlaylist(db, id, track)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            reloadPlaylists(db)
        }
        return id
    }

    fun deletePlaylist(playlistId: String) {
        scope.launch {
            val db = dbHelper.writableDatabase
            db.delete("playlist_tracks", "playlist_id = ?", arrayOf(playlistId))
            db.delete("playlists", "id = ?", arrayOf(playlistId))
            db.delete("pinned_items", "item_key = ?", arrayOf("playlist:$playlistId"))
            reloadPlaylists(db)
            reloadPinnedItems(db)
        }
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        val clean = newName.trim().ifEmpty { return }
        scope.launch {
            val db = dbHelper.writableDatabase
            val values = ContentValues().apply { put("name", clean) }
            db.update("playlists", values, "id = ?", arrayOf(playlistId))
            reloadPlaylists(db)
        }
    }

    fun exportBackupJson(): String =
        LibraryBackupCodec.encode(_favorites.value, _playlists.value)

    fun importBackupJson(rawJson: String): BackupImportResult? {
        val payload = LibraryBackupCodec.decode(rawJson) ?: return null
        val db = dbHelper.writableDatabase
        var favCount = 0
        var plCount = 0
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            payload.favorites.forEach { track ->
                val values = ContentValues().apply {
                    put("track_id", track.id)
                    put("track_json", encodeTrack(track))
                    put("added_at", now)
                }
                db.insertWithOnConflict("favorites", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                favCount++
            }
            payload.playlists.forEach { pl ->
                val plValues = ContentValues().apply {
                    put("id", pl.id)
                    put("name", pl.name)
                    put("created_at", pl.createdAtMs)
                }
                db.insertWithOnConflict("playlists", null, plValues, SQLiteDatabase.CONFLICT_IGNORE)
                pl.tracks.forEach { track ->
                    insertTrackIntoPlaylist(db, pl.id, track)
                }
                plCount++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        reloadFavorites(db)
        reloadPlaylists(db)
        return BackupImportResult(favoritesImported = favCount, playlistsImported = plCount)
    }

    fun addTrackToPlaylist(playlistId: String, track: Track) {
        scope.launch {
            val db = dbHelper.writableDatabase
            insertTrackIntoPlaylist(db, playlistId, track)
            reloadPlaylists(db)
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        scope.launch {
            val db = dbHelper.writableDatabase
            db.delete(
                "playlist_tracks",
                "playlist_id = ? AND track_id = ?",
                arrayOf(playlistId, trackId),
            )
            reloadPlaylists(db)
        }
    }

    fun togglePinTrack(track: Track) {
        val key = "track:${track.id}"
        scope.launch {
            val db = dbHelper.writableDatabase
            if (key in _pinnedKeys.value) {
                db.delete("pinned_items", "item_key = ?", arrayOf(key))
            } else {
                val values = ContentValues().apply {
                    put("item_key", key)
                    put("kind", PinnedKind.TRACK.name)
                    put("label", track.title)
                    put("subtitle", track.artist)
                    put("artwork_uri", track.artworkUri)
                    put("track_json", encodeTrack(track))
                    put("pinned_at", System.currentTimeMillis())
                }
                db.insertWithOnConflict("pinned_items", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            reloadPinnedItems(db)
        }
    }

    fun togglePinPlaylist(playlist: UserPlaylist) {
        val key = "playlist:${playlist.id}"
        scope.launch {
            val db = dbHelper.writableDatabase
            if (key in _pinnedKeys.value) {
                db.delete("pinned_items", "item_key = ?", arrayOf(key))
            } else {
                val values = ContentValues().apply {
                    put("item_key", key)
                    put("kind", PinnedKind.PLAYLIST.name)
                    put("label", playlist.name)
                    put("subtitle", "${playlist.tracks.size} songs")
                    put("artwork_uri", playlist.tracks.firstOrNull()?.artworkUri)
                    put("track_json", null as String?)
                    put("pinned_at", System.currentTimeMillis())
                }
                db.insertWithOnConflict("pinned_items", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            reloadPinnedItems(db)
        }
    }

    fun addBookmark(trackId: String, positionMs: Long, note: String) {
        scope.launch {
            val db = dbHelper.writableDatabase
            val values = ContentValues().apply {
                put("id", UUID.randomUUID().toString())
                put("track_id", trackId)
                put("position_ms", positionMs.coerceAtLeast(0L))
                put("note", note.trim().ifEmpty { "Bookmark" })
                put("created_at", System.currentTimeMillis())
            }
            db.insert("track_bookmarks", null, values)
            reloadBookmarks(db)
        }
    }

    fun deleteBookmark(bookmarkId: String) {
        scope.launch {
            val db = dbHelper.writableDatabase
            db.delete("track_bookmarks", "id = ?", arrayOf(bookmarkId))
            reloadBookmarks(db)
        }
    }

    private fun insertTrackIntoPlaylist(db: SQLiteDatabase, playlistId: String, track: Track) {
        val exists = db.rawQuery(
            "SELECT 1 FROM playlist_tracks WHERE playlist_id = ? AND track_id = ? LIMIT 1",
            arrayOf(playlistId, track.id),
        ).use { it.moveToFirst() }
        if (exists) return

        val nextPos = db.rawQuery(
            "SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlist_id = ?",
            arrayOf(playlistId),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

        val values = ContentValues().apply {
            put("playlist_id", playlistId)
            put("position", nextPos)
            put("track_id", track.id)
            put("track_json", encodeTrack(track))
        }
        db.insert("playlist_tracks", null, values)
    }

    private fun reloadAll() {
        val db = dbHelper.readableDatabase
        reloadFavorites(db)
        reloadHistory(db)
        reloadPlaylists(db)
        reloadStats(db)
        reloadPinnedItems(db)
        reloadBookmarks(db)
    }

    private fun reloadPinnedItems(db: SQLiteDatabase) {
        val list = mutableListOf<PinnedItem>()
        db.rawQuery(
            "SELECT item_key, kind, label, subtitle, artwork_uri, track_json FROM pinned_items ORDER BY pinned_at DESC LIMIT 8",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val key = c.getString(0)
                val kind = runCatching { PinnedKind.valueOf(c.getString(1)) }.getOrDefault(PinnedKind.TRACK)
                val label = c.getString(2)
                val subtitle = c.getString(3)
                val art = c.getString(4)
                val track = c.getString(5)?.let(::decodeTrack)
                val playlistId = if (kind == PinnedKind.PLAYLIST) key.removePrefix("playlist:") else null
                list += PinnedItem(
                    itemKey = key,
                    kind = kind,
                    label = label,
                    subtitle = subtitle,
                    artworkUri = art,
                    track = track,
                    playlistId = playlistId,
                )
            }
        }
        _pinnedItems.value = list
        _pinnedKeys.value = list.map { it.itemKey }.toSet()
    }

    private fun reloadBookmarks(db: SQLiteDatabase) {
        val grouped = LinkedHashMap<String, MutableList<TrackBookmark>>()
        db.rawQuery(
            "SELECT id, track_id, position_ms, note, created_at FROM track_bookmarks ORDER BY position_ms ASC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val bm = TrackBookmark(
                    id = c.getString(0),
                    trackId = c.getString(1),
                    positionMs = c.getLong(2),
                    note = c.getString(3),
                    createdAtMs = c.getLong(4),
                )
                grouped.getOrPut(bm.trackId) { mutableListOf() }.add(bm)
            }
        }
        _bookmarks.value = grouped
    }

    private fun reloadFavorites(db: SQLiteDatabase) {
        val list = mutableListOf<Track>()
        db.rawQuery("SELECT track_json FROM favorites ORDER BY added_at DESC", null).use { c ->
            while (c.moveToNext()) {
                decodeTrack(c.getString(0))?.let(list::add)
            }
        }
        _favorites.value = list
        _favoriteIds.value = list.map { it.id }.toSet()
    }

    private fun reloadHistory(db: SQLiteDatabase) {
        val list = mutableListOf<Track>()
        db.rawQuery("SELECT track_json FROM play_history ORDER BY played_at DESC LIMIT 60", null).use { c ->
            while (c.moveToNext()) {
                decodeTrack(c.getString(0))?.let(list::add)
            }
        }
        _history.value = list
    }

    private fun reloadPlaylists(db: SQLiteDatabase) {
        val headers = mutableListOf<Triple<String, String, Long>>()
        db.rawQuery("SELECT id, name, created_at FROM playlists ORDER BY created_at DESC", null).use { c ->
            while (c.moveToNext()) {
                headers += Triple(c.getString(0), c.getString(1), c.getLong(2))
            }
        }
        val result = headers.map { (id, name, createdAt) ->
            val tracks = mutableListOf<Track>()
            db.rawQuery(
                "SELECT track_json FROM playlist_tracks WHERE playlist_id = ? ORDER BY position ASC",
                arrayOf(id),
            ).use { tc ->
                while (tc.moveToNext()) {
                    decodeTrack(tc.getString(0))?.let(tracks::add)
                }
            }
            UserPlaylist(id = id, name = name, tracks = tracks, createdAtMs = createdAt)
        }
        _playlists.value = result
    }

    private fun reloadStats(db: SQLiteDatabase) {
        val trackStats = mutableListOf<TrackPlayStat>()
        var totalPlays = 0
        var totalMs = 0L
        val artistAgg = LinkedHashMap<String, Triple<Int, Long, String?>>()

        db.rawQuery(
            "SELECT play_count, total_ms, track_json FROM listen_stats ORDER BY play_count DESC, last_played_at DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val count = c.getInt(0)
                val ms = c.getLong(1)
                val track = decodeTrack(c.getString(2)) ?: continue
                totalPlays += count
                totalMs += ms
                trackStats += TrackPlayStat(track = track, playCount = count, totalMs = ms)

                val prev = artistAgg[track.artist]
                if (prev == null) {
                    artistAgg[track.artist] = Triple(count, ms, track.artworkUri)
                } else {
                    artistAgg[track.artist] = Triple(
                        prev.first + count,
                        prev.second + ms,
                        prev.third ?: track.artworkUri,
                    )
                }
            }
        }

        val topArtists = artistAgg.entries
            .map { (artist, tuple) ->
                ArtistPlayStat(
                    artist = artist,
                    playCount = tuple.first,
                    totalMs = tuple.second,
                    artworkUri = tuple.third,
                )
            }
            .sortedByDescending { it.playCount }
            .take(8)

        _listeningStats.value = ListeningStatsSummary(
            totalPlays = totalPlays,
            totalListenMs = totalMs,
            uniqueTracks = trackStats.size,
            uniqueArtists = artistAgg.size,
            topTracks = trackStats.take(15),
            topArtists = topArtists,
        )
    }

    private fun encodeTrack(t: Track): String = TrackJsonCodec.encode(t)

    private fun decodeTrack(raw: String): Track? = TrackJsonCodec.decode(raw)
}
