package com.lirava.music.data.download

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.lirava.music.data.db.TrackJsonCodec
import com.lirava.music.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private class DownloadsDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION,
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS downloads (
                track_id TEXT PRIMARY KEY,
                video_id TEXT,
                file_path TEXT NOT NULL,
                mime_type TEXT,
                size_bytes INTEGER NOT NULL,
                track_json TEXT NOT NULL,
                downloaded_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    companion object {
        private const val DB_NAME = "lirava_downloads.db"
        private const val DB_VERSION = 1
    }
}

/**
 * SQLite metadata index & O(1) lookup table for offline downloaded tracks.
 */
class DownloadStore(context: Context) {
    private val appContext = context.applicationContext
    private val dbHelper = DownloadsDatabase(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val downloadsDir: File = File(appContext.filesDir, "downloads").apply { mkdirs() }

    private val videoIdToPath = ConcurrentHashMap<String, String>()
    private val trackIdToPath = ConcurrentHashMap<String, String>()

    private val _downloadedTracks = MutableStateFlow<List<Track>>(emptyList())
    val downloadedTracks: StateFlow<List<Track>> = _downloadedTracks.asStateFlow()

    private val _downloadedIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadedIds: StateFlow<Set<String>> = _downloadedIds.asStateFlow()

    private val _totalBytes = MutableStateFlow(0L)
    val totalBytes: StateFlow<Long> = _totalBytes.asStateFlow()

    init {
        scope.launch {
            cleanupOrphanedTempFiles()
            reload()
        }
    }

    private fun cleanupOrphanedTempFiles() {
        val cutoffMs = System.currentTimeMillis() - 60 * 60 * 1000L
        downloadsDir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.endsWith(".tmp") && f.lastModified() < cutoffMs) {
                runCatching { f.delete() }
            }
        }
    }

    fun localFileForVideoId(videoId: String): File? {
        val path = videoIdToPath[videoId] ?: return null
        val file = File(path)
        return if (file.isFile && file.length() > 0L) file else null
    }

    fun localFileForTrackId(trackId: String): File? {
        val path = trackIdToPath[trackId] ?: return null
        val file = File(path)
        return if (file.isFile && file.length() > 0L) file else null
    }

    fun saveDownload(
        track: Track,
        videoId: String?,
        file: File,
        mimeType: String?,
    ) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("track_id", track.id)
            put("video_id", videoId)
            put("file_path", file.absolutePath)
            put("mime_type", mimeType)
            put("size_bytes", file.length())
            put("track_json", TrackJsonCodec.encode(track))
            put("downloaded_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict("downloads", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        reloadSync(db)
    }

    fun deleteDownload(trackId: String) {
        scope.launch {
            val db = dbHelper.writableDatabase
            val path = trackIdToPath[trackId]
            db.delete("downloads", "track_id = ?", arrayOf(trackId))
            if (!path.isNullOrBlank()) {
                runCatching { File(path).delete() }
            }
            reloadSync(db)
        }
    }

    fun clearAllDownloads() {
        scope.launch {
            val db = dbHelper.writableDatabase
            db.delete("downloads", null, null)
            downloadsDir.listFiles()?.forEach { runCatching { it.delete() } }
            reloadSync(db)
        }
    }

    private fun reload() {
        reloadSync(dbHelper.readableDatabase)
    }

    @Synchronized
    private fun reloadSync(db: SQLiteDatabase) {
        val list = mutableListOf<Track>()
        val ids = mutableSetOf<String>()
        val newVideoMap = HashMap<String, String>()
        val newTrackMap = HashMap<String, String>()
        var bytesSum = 0L

        db.rawQuery(
            "SELECT track_id, video_id, file_path, size_bytes, track_json FROM downloads ORDER BY downloaded_at DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val trackId = c.getString(0)
                val videoId = c.getString(1)
                val filePath = c.getString(2)
                val sizeBytes = c.getLong(3)
                val file = File(filePath)
                if (!file.isFile || file.length() <= 0L) continue
                val track = TrackJsonCodec.decode(c.getString(4)) ?: continue
                list += track
                ids += trackId
                newTrackMap[trackId] = filePath
                if (!videoId.isNullOrBlank()) {
                    newVideoMap[videoId] = filePath
                }
                bytesSum += file.length().coerceAtLeast(sizeBytes)
            }
        }

        videoIdToPath.clear()
        videoIdToPath.putAll(newVideoMap)
        trackIdToPath.clear()
        trackIdToPath.putAll(newTrackMap)
        _downloadedTracks.value = list
        _downloadedIds.value = ids
        _totalBytes.value = bytesSum
    }
}

fun formatStorageSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
