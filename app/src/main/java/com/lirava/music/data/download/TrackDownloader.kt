package com.lirava.music.data.download

import android.content.Context
import com.lirava.music.data.ytmusic.YtStreamResolver
import com.lirava.music.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

data class PlaylistDownloadState(
    val totalDownloadable: Int,
    val downloadedCount: Int,
    val activeCount: Int,
    val aggregateProgress: Float,
) {
    val isAllDownloaded: Boolean
        get() = totalDownloadable > 0 && downloadedCount >= totalDownloadable

    val isDownloading: Boolean
        get() = activeCount > 0

    val hasDownloadableTracks: Boolean
        get() = totalDownloadable > 0
}

fun computePlaylistDownloadState(
    tracks: List<Track>,
    downloadedIds: Set<String>,
    downloadProgress: Map<String, Float>,
): PlaylistDownloadState {
    val downloadable = tracks.filter { it.contentUri.startsWith("ytmusic://") }.distinctBy { it.id }
    if (downloadable.isEmpty()) {
        return PlaylistDownloadState(
            totalDownloadable = 0,
            downloadedCount = 0,
            activeCount = 0,
            aggregateProgress = 0f,
        )
    }
    var downloaded = 0
    var active = 0
    var sumProgress = 0f
    downloadable.forEach { t ->
        when {
            t.id in downloadedIds -> {
                downloaded++
                sumProgress += 1f
            }
            t.id in downloadProgress -> {
                active++
                sumProgress += (downloadProgress[t.id] ?: 0f).coerceIn(0f, 1f)
            }
        }
    }
    val agg = (sumProgress / downloadable.size.toFloat()).coerceIn(0f, 1f)
    return PlaylistDownloadState(
        totalDownloadable = downloadable.size,
        downloadedCount = downloaded,
        activeCount = active,
        aggregateProgress = agg,
    )
}

/**
 * Downloads `ytmusic://<videoId>` tracks cleanly to private offline storage
 * and emits per-track progress for UI rows and batch playlist downloads.
 */
class TrackDownloader(
    context: Context,
    private val ytStreamResolver: YtStreamResolver,
    private val okHttpClient: OkHttpClient,
    private val downloadStore: DownloadStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadSemaphore = Semaphore(2)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _downloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, Float>> = _downloadProgress.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun downloadTrack(track: Track) {
        if (!track.contentUri.startsWith("ytmusic://")) return
        if (track.id in downloadStore.downloadedIds.value) return
        if (activeJobs.containsKey(track.id)) return

        _downloadProgress.update { it + (track.id to 0.01f) }
        val job = scope.launch {
            var tmpFile: File? = null
            try {
                downloadSemaphore.withPermit {
                    _lastError.value = null
                    _downloadProgress.update { it + (track.id to 0.03f) }
                    val videoId = track.contentUri.removePrefix("ytmusic://").trim()
                    val resolved = ytStreamResolver.resolve(videoId)
                        ?: error("Stream unavailable for offline download")

                    val safeId = videoId.replace(Regex("[^A-Za-z0-9_-]"), "_")
                    val ext = when {
                        resolved.mimeType.contains("mp4", ignoreCase = true) ||
                            resolved.mimeType.contains("aac", ignoreCase = true) -> "m4a"
                        else -> "webm"
                    }
                    val activeTmp = File(downloadStore.downloadsDir, "$safeId.tmp")
                    tmpFile = activeTmp
                    val finalFile = File(downloadStore.downloadsDir, "$safeId.$ext")

                    val reqBuilder = Request.Builder().url(resolved.url)
                    resolved.headers.forEach { (k, v) -> reqBuilder.header(k, v) }

                    okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                        if (!response.isSuccessful) {
                            error("HTTP ${response.code} while downloading")
                        }
                        val body = response.body
                        val total = body.contentLength()
                        var downloaded = 0L
                        val buf = ByteArray(32 * 1024)

                        body.byteStream().use { input ->
                            FileOutputStream(activeTmp).use { output ->
                                while (true) {
                                    val read = input.read(buf)
                                    if (read < 0) break
                                    output.write(buf, 0, read)
                                    downloaded += read
                                    if (total > 0L) {
                                        val fraction = (downloaded.toFloat() / total.toFloat()).coerceIn(0.04f, 0.99f)
                                        _downloadProgress.update { it + (track.id to fraction) }
                                    }
                                }
                                output.flush()
                            }
                        }
                    }

                    if (finalFile.exists()) finalFile.delete()
                    if (!activeTmp.renameTo(finalFile)) {
                        activeTmp.copyTo(finalFile, overwrite = true)
                        activeTmp.delete()
                    }
                    tmpFile = null

                    val enriched = track.copy(
                        mimeType = resolved.mimeType,
                        bitrateKbps = resolved.bitrateKbps,
                        sampleRateHz = if (resolved.mimeType.contains("opus", ignoreCase = true)) 48_000 else 44_100,
                    )
                    downloadStore.saveDownload(
                        track = enriched,
                        videoId = videoId,
                        file = finalFile,
                        mimeType = resolved.mimeType,
                    )
                }
            } catch (_: CancellationException) {
                runCatching { tmpFile?.delete() }
            } catch (t: Throwable) {
                runCatching { tmpFile?.delete() }
                _lastError.value = t.message ?: "Download failed"
            } finally {
                runCatching { tmpFile?.delete() }
                activeJobs.remove(track.id)
                _downloadProgress.update { it - track.id }
            }
        }
        activeJobs[track.id] = job
    }

    /**
     * Queues all offline-eligible tracks in [tracks] cleanly with shared concurrency throttling.
     * Returns the number of newly queued downloads.
     */
    fun downloadPlaylist(tracks: List<Track>): Int {
        val pending = tracks.distinctBy { it.id }.filter { track ->
            track.contentUri.startsWith("ytmusic://") &&
                track.id !in downloadStore.downloadedIds.value &&
                !activeJobs.containsKey(track.id)
        }
        if (pending.isEmpty()) return 0
        _downloadProgress.update { map ->
            map + pending.associate { it.id to 0.01f }
        }
        pending.forEach { downloadTrack(it) }
        return pending.size
    }

    fun cancelTrackDownload(trackId: String) {
        activeJobs.remove(trackId)?.cancel()
        _downloadProgress.update { it - trackId }
    }

    fun cancelPlaylistDownload(tracks: List<Track>) {
        val ids = tracks.mapTo(HashSet()) { it.id }
        ids.forEach { id -> activeJobs.remove(id)?.cancel() }
        _downloadProgress.update { it - ids }
    }

    fun removeDownload(trackId: String) {
        downloadStore.deleteDownload(trackId)
    }

    fun clearAll() {
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        _downloadProgress.value = emptyMap()
        downloadStore.clearAllDownloads()
    }
}
