package com.lirava.music.data.download

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import com.lirava.music.data.ytmusic.YtStreamResolver
import com.lirava.music.model.AudioQualityPreset
import com.lirava.music.model.Track
import com.lirava.music.playback.StreamQualityRouter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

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

fun isTrackDownloadable(track: Track): Boolean {
    val uri = track.contentUri.trim()
    if (uri.startsWith("ytmusic://")) return true
    if (uri.startsWith("https://") || uri.startsWith("http://")) {
        if (track.durationMs <= 0L) return false
        if (track.id.startsWith("radio:", ignoreCase = true)) return false
        return true
    }
    return false
}

fun computePlaylistDownloadState(
    tracks: List<Track>,
    downloadedIds: Set<String>,
    downloadProgress: Map<String, Float>,
): PlaylistDownloadState {
    val downloadable = tracks.filter { isTrackDownloadable(it) }.distinctBy { it.id }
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

internal fun parseContentRangeTotal(header: String?): Long {
    if (header.isNullOrBlank()) return -1L
    val slash = header.lastIndexOf('/')
    if (slash < 0 || slash >= header.lastIndex) return -1L
    val totalStr = header.substring(slash + 1).trim()
    if (totalStr == "*" || totalStr.isEmpty()) return -1L
    return totalStr.toLongOrNull()?.takeIf { it > 0L } ?: -1L
}

internal fun computeNextChunkRange(
    offset: Long,
    totalBytes: Long,
    chunkSizeBytes: Long = DEFAULT_CHUNK_BYTES,
): Pair<Long, Long> {
    val safeOffset = offset.coerceAtLeast(0L)
    val safeChunk = chunkSizeBytes.coerceAtLeast(32 * 1024L)
    val end = if (totalBytes > 0L) {
        (safeOffset + safeChunk - 1L).coerceAtMost((totalBytes - 1L).coerceAtLeast(safeOffset))
    } else {
        safeOffset + safeChunk - 1L
    }
    return safeOffset to end
}

internal fun shouldInvalidateStreamOnHttpCode(code: Int): Boolean =
    code == 403 || code == 404 || code == 410 || code == 416 || code == 429 || code in 500..599

internal const val DEFAULT_CHUNK_BYTES = 512L * 1024L
private const val MIN_VALID_AUDIO_BYTES = 8L * 1024L

private class HttpStatusException(val code: Int, message: String) : IOException(message)

/**
 * Resilient offline downloader for `ytmusic://<videoId>` and direct online tracks.
 *
 * Uses bounded 512 KB HTTP Range chunking (eliminating googlevideo single-GET throttling),
 * per-chunk resume retries, automatic InnerTube client rotation on 403/410/429/EOF,
 * add-on export fallback, and strict file integrity verification before saving.
 */
class TrackDownloader(
    context: Context,
    private val ytStreamResolver: YtStreamResolver,
    okHttpClient: OkHttpClient,
    private val downloadStore: DownloadStore,
    private val streamQualityRouter: StreamQualityRouter? = null,
    private val downloadQualityProvider: () -> AudioQualityPreset = { AudioQualityPreset.HIGH_QUALITY },
) {
    private val downloadHttpClient: OkHttpClient = okHttpClient.newBuilder()
        .callTimeout(0, TimeUnit.SECONDS)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadSemaphore = Semaphore(3)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _downloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, Float>> = _downloadProgress.asStateFlow()

    private val _failedDownloads = MutableStateFlow<Map<String, String>>(emptyMap())
    val failedDownloads: StateFlow<Map<String, String>> = _failedDownloads.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private data class DownloadSourceCandidate(
        val url: String,
        val headers: Map<String, String>,
        val mimeType: String,
        val bitrateKbps: Int,
        val profileId: String?,
        val videoId: String?,
    )

    fun downloadTrack(track: Track) {
        if (!isTrackDownloadable(track)) return
        if (track.id in downloadStore.downloadedIds.value) return
        if (activeJobs.containsKey(track.id)) return

        _failedDownloads.update { it - track.id }
        _downloadProgress.update { it + (track.id to 0.01f) }

        lateinit var createdJob: Job
        createdJob = scope.launch(start = CoroutineStart.LAZY) {
            var tmpFile: File? = null
            try {
                downloadSemaphore.withPermit {
                    currentCoroutineContext().ensureActive()
                    _downloadProgress.update { it + (track.id to 0.03f) }

                    val isYt = track.contentUri.startsWith("ytmusic://")
                    val videoId = if (isYt) track.contentUri.removePrefix("ytmusic://").trim() else null
                    val rawKey = videoId ?: track.id
                    val safeId = rawKey.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
                    val activeTmp = File(downloadStore.downloadsDir, "$safeId.${System.nanoTime()}.tmp")
                    tmpFile = activeTmp

                    var lastFailure: Throwable? = null
                    var succeededSource: DownloadSourceCandidate? = null

                    for (attempt in 0 until MAX_STREAM_ATTEMPTS) {
                        currentCoroutineContext().ensureActive()
                        if (attempt > 0) {
                            delay(700L * attempt)
                        }
                        val candidate = resolveCandidate(
                            track = track,
                            videoId = videoId,
                            attempt = attempt,
                        )
                        if (candidate == null) {
                            lastFailure = IOException("Stream unavailable for offline download")
                            if (videoId != null) ytStreamResolver.invalidate(videoId)
                            continue
                        }

                        try {
                            downloadUrlToFileWithResume(
                                url = candidate.url,
                                headers = candidate.headers,
                                tmpFile = activeTmp,
                                trackId = track.id,
                            )
                            succeededSource = candidate
                            break
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (httpErr: HttpStatusException) {
                            lastFailure = httpErr
                            if (videoId != null && shouldInvalidateStreamOnHttpCode(httpErr.code)) {
                                ytStreamResolver.invalidate(videoId, candidate.profileId)
                            }
                            runCatching { activeTmp.delete() }
                        } catch (ioErr: IOException) {
                            lastFailure = ioErr
                            if (videoId != null) {
                                ytStreamResolver.invalidate(videoId, candidate.profileId)
                            }
                            runCatching { activeTmp.delete() }
                        }
                    }

                    val finalSource = succeededSource
                        ?: throw (lastFailure ?: IOException("Download failed after retries"))

                    val ext = inferAudioExtension(finalSource.mimeType, finalSource.url)
                    val finalFile = File(downloadStore.downloadsDir, "$safeId.$ext")
                    if (finalFile.exists()) finalFile.delete()
                    if (!activeTmp.renameTo(finalFile)) {
                        activeTmp.copyTo(finalFile, overwrite = true)
                        activeTmp.delete()
                    }
                    tmpFile = null

                    val enriched = track.copy(
                        mimeType = finalSource.mimeType,
                        bitrateKbps = finalSource.bitrateKbps,
                        sampleRateHz = track.sampleRateHz ?: if (
                            finalSource.mimeType.contains("opus", ignoreCase = true)
                        ) 48_000 else 44_100,
                    )
                    downloadStore.saveDownload(
                        track = enriched,
                        videoId = videoId,
                        file = finalFile,
                        mimeType = finalSource.mimeType,
                    )
                    _failedDownloads.update { it - track.id }
                }
            } catch (_: CancellationException) {
                runCatching { tmpFile?.delete() }
            } catch (t: Throwable) {
                runCatching { tmpFile?.delete() }
                val message = "${track.title}: ${t.message ?: "Download failed"}"
                _failedDownloads.update { it + (track.id to (t.message ?: "Download failed")) }
                _lastError.value = message
            } finally {
                runCatching { tmpFile?.delete() }
                activeJobs.remove(track.id, createdJob)
                _downloadProgress.update { it - track.id }
            }
        }

        if (activeJobs.putIfAbsent(track.id, createdJob) != null) {
            createdJob.cancel()
            return
        }
        createdJob.start()
    }

    private suspend fun resolveCandidate(
        track: Track,
        videoId: String?,
        attempt: Int,
    ): DownloadSourceCandidate? {
        val preferredPreset = downloadQualityProvider()

        if (videoId != null) {
            // Attempt 0: standard preset (may hit warm cache)
            // Attempt 1: forceFresh after invalidating failing client profile
            // Attempt 2: fallback via StreamQualityRouter export route (JioSaavn 320k AAC) or Low-tier YT
            val router = streamQualityRouter
            if (attempt == 2 && router != null) {
                val routed = runCatching {
                    router.resolveForExportBlocking(Uri.parse(track.contentUri), track)
                }.getOrNull()
                val scheme = routed?.uri?.scheme?.lowercase().orEmpty()
                if (routed != null && (scheme == "http" || scheme == "https")) {
                    return DownloadSourceCandidate(
                        url = routed.uri.toString(),
                        headers = routed.headers,
                        mimeType = if (routed.route.isLossless) "audio/flac" else "audio/mp4",
                        bitrateKbps = routed.route.bitrateKbps.coerceAtLeast(64),
                        profileId = null,
                        videoId = videoId,
                    )
                }
            }

            val preset = if (attempt >= 2) AudioQualityPreset.HIGH_EFFICIENCY else preferredPreset
            val resolved = ytStreamResolver.resolve(
                videoId = videoId,
                qualityPreset = preset,
                forceFresh = attempt > 0,
            ) ?: return null

            return DownloadSourceCandidate(
                url = resolved.url,
                headers = resolved.headers,
                mimeType = resolved.mimeType,
                bitrateKbps = resolved.bitrateKbps,
                profileId = resolved.profileId,
                videoId = videoId,
            )
        }

        // Direct online URL (JioSaavn, Audius, Internet Archive FLAC, OpenSubsonic)
        val rawUrl = track.contentUri.trim()
        val directRouter = streamQualityRouter
        if (directRouter != null) {
            val routed = runCatching {
                directRouter.resolveForExportBlocking(Uri.parse(rawUrl), track)
            }.getOrNull()
            val scheme = routed?.uri?.scheme?.lowercase().orEmpty()
            if (routed != null && (scheme == "http" || scheme == "https")) {
                return DownloadSourceCandidate(
                    url = routed.uri.toString(),
                    headers = routed.headers,
                    mimeType = track.mimeType ?: if (routed.route.isLossless) "audio/flac" else "audio/mp4",
                    bitrateKbps = routed.route.bitrateKbps.coerceAtLeast(64),
                    profileId = null,
                    videoId = null,
                )
            }
        }
        return DownloadSourceCandidate(
            url = rawUrl,
            headers = emptyMap(),
            mimeType = track.mimeType ?: "audio/mp4",
            bitrateKbps = track.bitrateKbps ?: 256,
            profileId = null,
            videoId = null,
        )
    }

    private suspend fun downloadUrlToFileWithResume(
        url: String,
        headers: Map<String, String>,
        tmpFile: File,
        trackId: String,
    ) {
        if (tmpFile.exists()) tmpFile.delete()
        var offset = 0L
        var totalBytes = -1L
        var lastEmitAtMs = 0L
        var lastEmitFraction = 0.03f
        val buf = ByteArray(32 * 1024)

        fun emitProgress(downloaded: Long, total: Long) {
            if (total <= 0L) return
            val fraction = (downloaded.toFloat() / total.toFloat()).coerceIn(0.04f, 0.99f)
            val now = SystemClock.elapsedRealtime()
            if (now - lastEmitAtMs >= PROGRESS_THROTTLE_MS || abs(fraction - lastEmitFraction) >= 0.015f) {
                lastEmitAtMs = now
                lastEmitFraction = fraction
                _downloadProgress.update { it + (trackId to fraction) }
            }
        }

        while (totalBytes <= 0L || offset < totalBytes) {
            currentCoroutineContext().ensureActive()
            val (rangeStart, rangeEnd) = computeNextChunkRange(offset, totalBytes, DEFAULT_CHUNK_BYTES)
            var chunkDone = false
            var chunkRetry = 0
            var lastChunkError: Throwable? = null

            while (!chunkDone && chunkRetry < MAX_CHUNK_RETRIES) {
                currentCoroutineContext().ensureActive()
                if (chunkRetry > 0) {
                    delay(450L * (1 shl (chunkRetry - 1)))
                }

                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("Range", "bytes=$rangeStart-$rangeEnd")
                headers.forEach { (k, v) ->
                    if (!k.equals("Range", ignoreCase = true)) {
                        reqBuilder.header(k, v)
                    }
                }

                try {
                    downloadHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                        val code = response.code
                        when {
                            code == 206 -> {
                                val parsedTotal = parseContentRangeTotal(response.header("Content-Range"))
                                if (parsedTotal > 0L) {
                                    totalBytes = parsedTotal
                                }
                                val body = response.body
                                val expectedChunkLen = body.contentLength()
                                var readInChunk = 0L
                                body.byteStream().use { input ->
                                    FileOutputStream(tmpFile, offset > 0L).use { output ->
                                        while (true) {
                                            currentCoroutineContext().ensureActive()
                                            val read = input.read(buf)
                                            if (read < 0) break
                                            output.write(buf, 0, read)
                                            offset += read
                                            readInChunk += read
                                            emitProgress(offset, totalBytes)
                                        }
                                        output.flush()
                                    }
                                }
                                if (readInChunk <= 0L) {
                                    throw IOException("Empty 206 chunk at byte $rangeStart")
                                }
                                if (expectedChunkLen > 0L && readInChunk < expectedChunkLen && (totalBytes <= 0L || offset < totalBytes)) {
                                    throw IOException("Truncated chunk ($readInChunk/$expectedChunkLen bytes)")
                                }
                                if (totalBytes <= 0L && readInChunk < DEFAULT_CHUNK_BYTES) {
                                    totalBytes = offset
                                }
                                chunkDone = true
                            }
                            code == 200 -> {
                                // Server returned complete body instead of partial content
                                val body = response.body
                                val fullLen = body.contentLength()
                                var written = 0L
                                body.byteStream().use { input ->
                                    FileOutputStream(tmpFile, false).use { output ->
                                        while (true) {
                                            currentCoroutineContext().ensureActive()
                                            val read = input.read(buf)
                                            if (read < 0) break
                                            output.write(buf, 0, read)
                                            written += read
                                            emitProgress(written, fullLen)
                                        }
                                        output.flush()
                                    }
                                }
                                if (fullLen > 0L && written < fullLen) {
                                    throw IOException("Truncated full response ($written/$fullLen bytes)")
                                }
                                offset = written
                                totalBytes = written
                                chunkDone = true
                            }
                            code == 416 && offset > 0L && totalBytes > 0L && offset >= totalBytes -> {
                                chunkDone = true
                            }
                            code == 403 || code == 404 || code == 410 || code == 416 || code == 429 -> {
                                throw HttpStatusException(code, "HTTP $code while downloading")
                            }
                            else -> {
                                throw IOException("HTTP $code while downloading chunk")
                            }
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (httpErr: HttpStatusException) {
                    throw httpErr
                } catch (ioErr: IOException) {
                    lastChunkError = ioErr
                    chunkRetry++
                    // Re-sync offset to actual file length on disk so resume is exact
                    offset = if (tmpFile.isFile) tmpFile.length() else 0L
                }
            }

            if (!chunkDone) {
                throw (lastChunkError ?: IOException("Chunk transfer failed at byte $offset"))
            }
        }

        val finalLength = tmpFile.length()
        if (finalLength < MIN_VALID_AUDIO_BYTES) {
            throw IOException("Downloaded audio too small ($finalLength bytes)")
        }
        if (totalBytes > 0L && finalLength < totalBytes) {
            throw IOException("Incomplete audio file ($finalLength/$totalBytes bytes)")
        }
    }

    private fun inferAudioExtension(mimeType: String, url: String): String {
        val m = mimeType.lowercase()
        val u = url.lowercase()
        return when {
            m.contains("flac") || u.contains(".flac") -> "flac"
            m.contains("mpeg") || m.contains("mp3") || u.contains(".mp3") -> "mp3"
            m.contains("mp4") || m.contains("aac") || m.contains("m4a") || u.contains(".m4a") -> "m4a"
            m.contains("ogg") -> "ogg"
            else -> "webm"
        }
    }

    /**
     * Queues all offline-eligible tracks in [tracks] cleanly with shared concurrency throttling.
     * Returns the number of newly queued downloads.
     */
    fun downloadPlaylist(tracks: List<Track>): Int {
        val pending = tracks.distinctBy { it.id }.filter { track ->
            isTrackDownloadable(track) &&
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

    fun retryFailedDownloads(tracks: List<Track>): Int {
        val failedIds = _failedDownloads.value.keys
        if (failedIds.isEmpty()) return 0
        val targets = tracks.filter { it.id in failedIds }
        return downloadPlaylist(targets)
    }

    fun clearError() {
        _lastError.value = null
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
        _failedDownloads.update { it - trackId }
        downloadStore.deleteDownload(trackId)
    }

    fun clearAll() {
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        _downloadProgress.value = emptyMap()
        _failedDownloads.value = emptyMap()
        _lastError.value = null
        downloadStore.clearAllDownloads()
    }

    companion object {
        private const val MAX_STREAM_ATTEMPTS = 3
        private const val MAX_CHUNK_RETRIES = 3
        private const val PROGRESS_THROTTLE_MS = 120L
    }
}
