package com.lirava.music.ui.poster

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.SurfaceTexture
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix as GlMatrix
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.view.Surface
import androidx.core.content.FileProvider
import com.lirava.music.designsystem.components.ArtworkMeshPalette
import com.lirava.music.model.Track
import com.lirava.music.playback.StreamQualityRouter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

data class VideoOutputSpec(
    val widthPx: Int,
    val heightPx: Int,
    val bitrateBps: Int,
    val fps: Int,
)

data class AacEncoderConfig(
    val sampleRateHz: Int,
    val channelCount: Int,
    val downsampleFactor: Int,
)

data class PosterVideoExportResult(
    val file: File,
    val widthPx: Int,
    val heightPx: Int,
    val audioIncluded: Boolean,
    val audioRequested: Boolean,
)

internal data class VideoBgFramePlan(
    val uniqueBuckets: Int,
    val maxCachedFrames: Int,
    val useCache: Boolean,
)

/**
 * Hardware-accelerated 1080p H.264 `.mp4` exporter for **Live Photo** and **Video** posters:
 * - Pre-baked color-graded layers for fast encoding without quality loss
 * - Parallel song audio download/transcode (AAC direct copy or deadlock-free MediaCodec -> AAC-LC)
 * - Properly PTS-interleaved MP4 muxing for universal Instagram / WhatsApp / TikTok compatibility
 */
object PosterVideoExporter {

    private const val MAX_AUDIO_DOWNLOAD_BYTES = 64L * 1024L * 1024L
    const val MAX_CLIP_DURATION_SEC = 120

    fun computeAudioClipWindow(
        trackDurationMs: Long,
        requestedStartMs: Long,
        requestedClipSec: Int,
    ): Pair<Long, Long> {
        val rawClipMs = requestedClipSec.coerceIn(5, MAX_CLIP_DURATION_SEC) * 1000L
        if (trackDurationMs <= 0L) {
            return requestedStartMs.coerceAtLeast(0L) to rawClipMs
        }
        val clipMs = minOf(rawClipMs, trackDurationMs.coerceAtLeast(1_000L))
        val maxStart = (trackDurationMs - clipMs).coerceAtLeast(0L)
        val startMs = requestedStartMs.coerceIn(0L, maxStart)
        return startMs to clipMs
    }

    /**
     * Resolves AVC-aligned (multiple of 8) export dimensions, targeting full 1080p crispness
     * with a 720p fallback for constrained hardware encoders.
     */
    fun resolveExportDimensions(
        aspectRatio: PosterAspectRatio,
        preferFullHd: Boolean = true,
    ): Pair<Int, Int> {
        val targetW = if (preferFullHd) 1080 else 720
        val scale = targetW.toFloat() / aspectRatio.widthPx.toFloat()
        val w = alignUp8((aspectRatio.widthPx * scale).toInt())
        val h = alignUp8((aspectRatio.heightPx * scale).toInt())
        return w to h
    }

    fun computeVideoOutputSpec(
        aspectRatio: PosterAspectRatio,
        maxWidthPx: Int = 1080,
        fps: Int = 30,
    ): VideoOutputSpec {
        val targetW = maxWidthPx.coerceIn(320, 1440)
        val scale = targetW.toFloat() / aspectRatio.widthPx.toFloat()
        val w = align16((aspectRatio.widthPx * scale).roundToInt()).coerceAtLeast(320)
        val h = align16((aspectRatio.heightPx * scale).roundToInt()).coerceAtLeast(320)
        val bitrate = if (w >= 1000) 10_000_000 else 6_000_000
        return VideoOutputSpec(
            widthPx = w,
            heightPx = h,
            bitrateBps = bitrate,
            fps = fps.coerceIn(24, 30),
        )
    }

    fun clampAacEncoderConfig(
        rawSampleRateHz: Int,
        rawChannelCount: Int,
    ): AacEncoderConfig {
        val ch = rawChannelCount.coerceIn(1, 2)
        return when {
            rawSampleRateHz <= 0 -> AacEncoderConfig(sampleRateHz = 44_100, channelCount = ch, downsampleFactor = 1)
            rawSampleRateHz <= 48_000 -> AacEncoderConfig(
                sampleRateHz = rawSampleRateHz.coerceAtLeast(8_000),
                channelCount = ch,
                downsampleFactor = 1,
            )
            rawSampleRateHz <= 96_000 -> AacEncoderConfig(
                sampleRateHz = (rawSampleRateHz / 2).coerceIn(8_000, 48_000),
                channelCount = ch,
                downsampleFactor = 2,
            )
            else -> AacEncoderConfig(
                sampleRateHz = (rawSampleRateHz / 4).coerceIn(8_000, 48_000),
                channelCount = ch,
                downsampleFactor = 4,
            )
        }
    }

    private fun alignUp8(value: Int): Int = ((value + 7) / 8) * 8

    private fun align16(value: Int): Int = ((value + 8) / 16) * 16

    /**
     * Pure ordering helper verifying monotonic PTS interleaving between video and audio packets.
     */
    internal fun chooseNextInterleavedStream(
        hasVideo: Boolean,
        videoPtsUs: Long,
        hasAudio: Boolean,
        audioPtsUs: Long,
    ): Int = when {
        !hasVideo && !hasAudio -> 0
        hasVideo && !hasAudio -> 1
        !hasVideo && hasAudio -> 2
        videoPtsUs <= audioPtsUs -> 1
        else -> 2
    }

    /**
     * Maps [MediaExtractor.getSampleFlags] bitmask safely into [MediaCodec.BufferInfo.flags].
     * Critical: `SAMPLE_FLAG_PARTIAL_FRAME` (4) has the SAME integer bit value as
     * `BUFFER_FLAG_END_OF_STREAM` (4), and `SAMPLE_FLAG_ENCRYPTED` (2) collides with
     * `BUFFER_FLAG_CODEC_CONFIG` (2). Passing raw extractor flags directly into `MediaMuxer`
     * can silently truncate tracks mid-file!
     */
    internal fun mapExtractorFlagsToMuxerFlags(extractorFlags: Int): Int =
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            MediaCodec.BUFFER_FLAG_KEY_FRAME
        } else {
            0
        }

    /**
     * Enforces strictly non-decreasing microsecond timestamps for MediaMuxer writes so hardware
     * encoders/extractors with jittery PTS never throw during stop() or corrupt MP4 container atoms.
     */
    internal fun nextMonotonicPtsUs(rawPtsUs: Long, lastPtsUs: Long): Long {
        val safeRaw = rawPtsUs.coerceAtLeast(0L)
        return if (lastPtsUs < 0L) safeRaw else maxOf(lastPtsUs + 1L, safeRaw)
    }

    /**
     * Validates that downloaded audio bytes actually start with a known audio container magic header
     * (MP4/M4A ftyp, WebM/MKV EBML, FLAC, Ogg, RIFF/WAV, ID3, ADTS/MP3 sync) and are not an HTML,
     * HLS playlist (#EXTM3U), XML, or JSON error payload that would trigger "Failed to instantiate extractor".
     */
    internal fun isRecognizedAudioContainer(header: ByteArray, length: Int = header.size): Boolean {
        val len = minOf(length, header.size)
        if (len < 12) return false
        val asciiPrefix = String(header, 0, minOf(len, 64), Charsets.US_ASCII).trimStart().lowercase()
        if (asciiPrefix.startsWith("<html") ||
            asciiPrefix.startsWith("<!doc") ||
            asciiPrefix.startsWith("<?xml") ||
            asciiPrefix.startsWith("#extm3u") ||
            asciiPrefix.startsWith("{")
        ) {
            return false
        }
        val isFtyp = len >= 8 &&
            header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        if (isFtyp) return true
        val isWebm = header[0] == 0x1A.toByte() && header[1] == 0x45.toByte() &&
            header[2] == 0xDF.toByte() && header[3] == 0xA3.toByte()
        if (isWebm) return true
        val isFlac = header[0] == 'f'.code.toByte() && header[1] == 'L'.code.toByte() &&
            header[2] == 'a'.code.toByte() && header[3] == 'C'.code.toByte()
        if (isFlac) return true
        val isOgg = header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() &&
            header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte()
        if (isOgg) return true
        val isRiff = header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte()
        if (isRiff) return true
        val isId3 = header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() &&
            header[2] == '3'.code.toByte()
        if (isId3) return true
        val isSyncFrame = (header[0].toInt() and 0xFF) == 0xFF && (header[1].toInt() and 0xE0) == 0xE0
        return isSyncFrame
    }

    private fun canInstantiateMediaExtractor(file: File, expectedMimePrefix: String): Boolean {
        if (!file.isFile || file.length() < 128L) return false
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            (0 until extractor.trackCount).any { idx ->
                extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)
                    .orEmpty()
                    .startsWith(expectedMimePrefix)
            }
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    /**
     * Plans bounded fallback video-background frame sampling when GPU OES decoding isn't used:
     * - Non-looping clips (`bgVideoDurMs >= clipDurMs`) decode sequentially at up to 24fps with 1-frame RAM.
     * - Looping clips (`bgVideoDurMs < clipDurMs`) keep `uniqueBuckets <= maxCachedFrames` (24 frames)
     *   so LRU cache hit rate on subsequent loops is 100% without thrashing.
     */
    internal fun computeVideoBgFramePlan(
        clipDurMs: Long,
        bgVideoDurMs: Long,
        fps: Int,
    ): VideoBgFramePlan {
        val safeBgMs = bgVideoDurMs.coerceAtLeast(1_000L)
        val safeClipMs = clipDurMs.coerceAtLeast(1_000L)
        val targetFps = fps.coerceIn(12, 30)
        return if (safeBgMs >= safeClipMs) {
            val sampleRate = minOf(targetFps, 24)
            val buckets = ((safeBgMs / 1000.0) * sampleRate).toInt().coerceIn(12, 1440)
            VideoBgFramePlan(uniqueBuckets = buckets, maxCachedFrames = 1, useCache = false)
        } else {
            val maxCache = 24
            val buckets = ((safeBgMs / 1000.0) * 12.0).toInt().coerceIn(8, maxCache)
            VideoBgFramePlan(uniqueBuckets = buckets, maxCachedFrames = maxCache, useCache = true)
        }
    }

    /**
     * Converts IEEE 32-bit little-endian float PCM (produced by 24-bit FLAC / Hi-Res MediaCodec
     * decoders on Android 12+) into clamped 16-bit signed little-endian PCM expected by AAC-LC.
     */
    internal fun convertFloatPcmTo16BitLe(src: ByteBuffer, offset: Int, size: Int): ByteBuffer {
        val sampleCount = (size / 4).coerceAtLeast(0)
        val out = ByteBuffer.allocate(sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
        val view = src.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        view.position(offset)
        view.limit((offset + sampleCount * 4).coerceAtMost(src.capacity()))
        for (i in 0 until sampleCount) {
            val f = view.float.coerceIn(-1f, 1f)
            val s = (f * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
            out.putShort(s)
        }
        out.flip()
        return out
    }

    suspend fun exportMp4(
        context: Context,
        config: PosterConfig,
        customArtworks: Map<String, String>,
        palette: ArtworkMeshPalette,
        okHttpClient: OkHttpClient,
        precomputedCutout: Bitmap? = null,
        streamQualityRouter: StreamQualityRouter? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): Result<File> = exportMp4Detailed(
        context = context,
        config = config,
        customArtworks = customArtworks,
        palette = palette,
        okHttpClient = okHttpClient,
        precomputedCutout = precomputedCutout,
        streamQualityRouter = streamQualityRouter,
        onProgress = onProgress,
    ).map { it.file }

    suspend fun exportMp4Detailed(
        context: Context,
        config: PosterConfig,
        customArtworks: Map<String, String>,
        palette: ArtworkMeshPalette,
        okHttpClient: OkHttpClient,
        precomputedCutout: Bitmap? = null,
        streamQualityRouter: StreamQualityRouter? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): Result<PosterVideoExportResult> = withContext(Dispatchers.IO) {
        runCatching {
            coroutineScope {
                onProgress(0.03f, "Preparing 1080p assets...")

                val bgUri = config.backgroundUri
                val isVideoBg = config.mediaMode == PosterMediaMode.VIDEO &&
                    config.backgroundIsVideo &&
                    bgUri != null &&
                    config.backgroundStyle == PosterBackgroundStyle.ORIGINAL
                val primaryTrack = config.resolveAudioTrack()
                val wantSongAudio = config.includeSongAudio && primaryTrack != null && !primaryTrack.contentUri.startsWith("preview://")

                val bgVideoDurMs = if (isVideoBg && bgUri != null) {
                    SubjectCutoutEngine.getVideoDurationMs(context, Uri.parse(bgUri)).coerceAtLeast(1_000L)
                } else {
                    4_400L
                }

                val (audioStartMs, clipDurMs) = if (wantSongAudio && primaryTrack != null) {
                    computeAudioClipWindow(primaryTrack.durationMs, config.audioStartMs, config.clipDurationSec)
                } else {
                    val requestedMs = config.clipDurationSec.coerceIn(5, MAX_CLIP_DURATION_SEC) * 1000L
                    val bgDur = if (isVideoBg) {
                        bgVideoDurMs.coerceIn(3_000L, requestedMs)
                    } else {
                        requestedMs.coerceIn(5_000L, 15_000L)
                    }
                    0L to bgDur
                }

                // Locked 30 fps CFR for silky Live Photo & hardware OES Video Poster motion (up to 120s)
                val fps = 30
                val totalFrames = ((clipDurMs / 1000.0) * fps).roundToInt().coerceIn(72, MAX_CLIP_DURATION_SEC * 30)

                val dir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
                val stamp = System.currentTimeMillis()
                val videoOnlyFile = File(dir, "tmp_vid_$stamp.mp4")
                val srcAudioFile = File(dir, "tmp_src_$stamp.dat")
                val aacTempFile = File(dir, "tmp_aac_$stamp.m4a")
                val outFile = File(dir, "lirava_motion_poster_$stamp.mp4")

                try {
                    // Launch audio fetch + AAC prep in parallel while video encodes
                    val audioDeferred = if (wantSongAudio && primaryTrack != null) {
                        async(Dispatchers.IO) {
                            val resolvedAudioFile = prepareAudioSourceFile(
                                context = context,
                                track = primaryTrack,
                                streamQualityRouter = streamQualityRouter,
                                okHttpClient = okHttpClient,
                                targetFile = srcAudioFile,
                            )
                            if (resolvedAudioFile != null) {
                                extractOrTranscodeToAacTempFile(
                                    srcFile = resolvedAudioFile,
                                    startUs = audioStartMs * 1000L,
                                    durationUs = clipDurMs * 1000L,
                                    outAacFile = aacTempFile,
                                )
                            } else {
                                false
                            }
                        }
                    } else {
                        null
                    }

                    val frameStepUs = 1_000_000L / fps.coerceAtLeast(1)

                    suspend fun encodeVideoPass(preferFullHd: Boolean, allowEgl: Boolean): Triple<Int, Int, Boolean>? {
                        videoOnlyFile.delete()
                        val configured = configureAvcEncoderWithFallback(
                            aspectRatio = config.aspectRatio,
                            fps = fps,
                            preferFullHd = preferFullHd,
                        )
                        val encoder = configured.encoder
                        val outW = configured.width
                        val outH = configured.height
                        val inputSurface = encoder.createInputSurface()

                        val rawAssets = PosterRenderer.loadAssets(
                            context = context,
                            config = config,
                            customArtworks = customArtworks,
                            okHttpClient = okHttpClient,
                            precomputedCutout = precomputedCutout,
                            targetMaxDim = max(outW, outH),
                            targetWidth = outW,
                            targetHeight = outH,
                            bgMaxDimOverride = if (isVideoBg && allowEgl) 360 else null,
                        )
                        val bakedAssets = PosterRenderer.bakeForVideoExport(
                            w = outW,
                            h = outH,
                            config = config,
                            assets = rawAssets,
                            fallbackPalette = palette,
                            isVideoBg = isVideoBg,
                        )

                        val eglFeeder = if (allowEgl) {
                            runCatching { EglSurfaceFrameFeeder(inputSurface, outW, outH) }.getOrNull()
                        } else null

                        val needsSoftwareVideoBgPass = isVideoBg && (
                            config.enableSubjectCutout ||
                                config.photoTransform.mirror ||
                                config.photoTransform.fitToScreen ||
                                kotlin.math.abs(config.photoTransform.zoom - 1f) > 0.02f ||
                                kotlin.math.abs(config.photoTransform.panX) > 0.01f ||
                                kotlin.math.abs(config.photoTransform.panY) > 0.01f ||
                                kotlin.math.abs(config.photoTransform.rotationDeg) > 0.5f ||
                                config.adjustments.blur > 0.05f
                            )

                        val oesDecoder = if (isVideoBg && !needsSoftwareVideoBgPass && bgUri != null && eglFeeder != null) {
                            runCatching {
                                OesSequentialVideoDecoder(
                                    context = context,
                                    uri = Uri.parse(bgUri),
                                    oesTextureId = eglFeeder.createOesTexture(),
                                )
                            }.getOrNull()
                        } else null

                        val useLayeredGpu = eglFeeder != null && (oesDecoder != null || (!isVideoBg && bakedAssets.gradedStaticBg != null))

                        // Only open MediaMetadataRetriever when GPU OES isn't driving the video background
                        val videoRetriever = if (isVideoBg && bgUri != null && oesDecoder == null) {
                            runCatching {
                                MediaMetadataRetriever().apply { setDataSource(context, Uri.parse(bgUri)) }
                            }.getOrNull()
                        } else null

                        val bgPlan = if (isVideoBg && oesDecoder == null) {
                            val basePlan = computeVideoBgFramePlan(clipDurMs, bgVideoDurMs, fps)
                            if (config.enableSubjectCutout) {
                                // Bound MODNet video cutout passes to smooth ~12fps unique buckets for fast export
                                val cappedBuckets = basePlan.uniqueBuckets.coerceAtMost(
                                    ((bgVideoDurMs / 1000.0) * 10.0).toInt().coerceIn(8, 120),
                                )
                                basePlan.copy(uniqueBuckets = cappedBuckets)
                            } else {
                                basePlan
                            }
                        } else null

                        val videoFrameCache = object : LinkedHashMap<Int, Triple<Bitmap?, Bitmap?, Bitmap?>>(28, 0.75f, true) {
                            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Triple<Bitmap?, Bitmap?, Bitmap?>>?): Boolean {
                                val cap = bgPlan?.maxCachedFrames ?: 1
                                val evict = size > cap
                                if (evict) {
                                    eldest?.value?.first?.takeIf { !it.isRecycled }?.recycle()
                                    eldest?.value?.second?.takeIf { !it.isRecycled }?.recycle()
                                    eldest?.value?.third?.takeIf { !it.isRecycled }?.recycle()
                                }
                                return evict
                            }
                        }
                        var lastDecodedBucket = -1
                        var lastRenderedVideoFrame: Bitmap? = null
                        var lastBlurredVideoFrame: Bitmap? = null
                        var lastCutoutVideoFrame: Bitmap? = null

                        // Layered GPU compositing allocates tiny tight sub-bitmaps only around floating cards
                        val behindBounds = if (useLayeredGpu) {
                            PosterRenderer.computeCardLayerBounds(outW, outH, config.slots, config.cardStyle, behindSubjectFilter = true)
                        } else null
                        val frontBounds = if (useLayeredGpu) {
                            PosterRenderer.computeCardLayerBounds(outW, outH, config.slots, config.cardStyle, behindSubjectFilter = false)
                        } else null
                        val behindSubBitmap = behindBounds?.let { b ->
                            Bitmap.createBitmap((b[2] - b[0]).coerceAtLeast(4), (b[3] - b[1]).coerceAtLeast(4), Bitmap.Config.ARGB_8888)
                        }
                        val behindSubCanvas = behindSubBitmap?.let { Canvas(it) }
                        val frontSubBitmap = frontBounds?.let { b ->
                            Bitmap.createBitmap((b[2] - b[0]).coerceAtLeast(4), (b[3] - b[1]).coerceAtLeast(4), Bitmap.Config.ARGB_8888)
                        }
                        val frontSubCanvas = frontSubBitmap?.let { Canvas(it) }

                        if (useLayeredGpu && eglFeeder != null) {
                            eglFeeder.uploadStaticLayers(
                                staticBg = if (oesDecoder == null) bakedAssets.gradedStaticBg else null,
                                staticCutout = if (oesDecoder == null && config.enableSubjectCutout) bakedAssets.gradedCutout else null,
                                staticOverlay = bakedAssets.staticOverlay,
                            )
                        }

                        val frameBitmap = if (!useLayeredGpu && eglFeeder != null) {
                            Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                        } else null
                        val frameCanvas = frameBitmap?.let { Canvas(it) }
                        val cardScratch = PosterRenderer.run { com.lirava.music.ui.poster.CardDrawScratch() }

                        val colorMatArray = config.combinedColorMatrix().array
                        val glColorMat = floatArrayOf(
                            colorMatArray[0], colorMatArray[5], colorMatArray[10], colorMatArray[15],
                            colorMatArray[1], colorMatArray[6], colorMatArray[11], colorMatArray[16],
                            colorMatArray[2], colorMatArray[7], colorMatArray[12], colorMatArray[17],
                            colorMatArray[3], colorMatArray[8], colorMatArray[13], colorMatArray[18],
                        )
                        val glColorOffset = floatArrayOf(
                            colorMatArray[4] / 255f,
                            colorMatArray[9] / 255f,
                            colorMatArray[14] / 255f,
                            colorMatArray[19] / 255f,
                        )
                        val glDim = config.adjustments.dim.coerceIn(0f, 0.85f)
                        val glVignetteAlpha = if (config.adjustments.vignette > 0.02f) {
                            (config.adjustments.vignette.coerceIn(0f, 0.8f) * 180f) / 255f
                        } else 0f
                        val cropMatrix = FloatArray(16)
                        val kenBurnsUvMatrix = FloatArray(16)

                        val videoMuxer = MediaMuxer(videoOnlyFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                        var trackIndex = -1
                        var muxerStarted = false
                        var muxStoppedCleanly = false
                        var writtenVideoFrames = 0
                        var lastVideoPtsUs = -1L
                        val bufferInfo = MediaCodec.BufferInfo()
                        val loopMs = (4400f / config.motionSpeed.coerceIn(0.5f, 1.5f)).coerceAtLeast(1500f)

                        try {
                            encoder.start()
                            var lastReportedPct = -1
                            for (frameIdx in 0 until totalFrames) {
                                currentCoroutineContext().ensureActive()

                                val elapsedMs = (frameIdx * 1000f) / fps.toFloat()
                                val phase = (elapsedMs % loopMs) / loopMs
                                val clipProgress = frameIdx.toFloat() / (totalFrames - 1).coerceAtLeast(1)

                                val oesReady = if (oesDecoder != null) {
                                    val loopedUs = (elapsedMs.toLong() % bgVideoDurMs) * 1000L
                                    oesDecoder.advanceTo(loopedUs)
                                } else false

                                if (useLayeredGpu && eglFeeder != null) {
                                    val kenBurns = if (!isVideoBg && !config.backgroundIsVideo) {
                                        1f + 0.045f * ((sin(phase * 2f * PI.toFloat()) + 1f) * 0.5f)
                                    } else 1f
                                    if (behindBounds != null && behindSubBitmap != null && behindSubCanvas != null) {
                                        PosterRenderer.renderBakedCardsSubRect(
                                            canvas = behindSubCanvas,
                                            bounds = behindBounds,
                                            fullW = outW,
                                            fullH = outH,
                                            config = config,
                                            baked = bakedAssets,
                                            motionPhase = phase,
                                            behindSubjectFilter = true,
                                            scratch = cardScratch,
                                            kenBurnsScale = kenBurns,
                                            animateMotion = true,
                                            clipProgress = clipProgress,
                                        )
                                    }
                                    if (frontBounds != null && frontSubBitmap != null && frontSubCanvas != null) {
                                        PosterRenderer.renderBakedCardsSubRect(
                                            canvas = frontSubCanvas,
                                            bounds = frontBounds,
                                            fullW = outW,
                                            fullH = outH,
                                            config = config,
                                            baked = bakedAssets,
                                            motionPhase = phase,
                                            behindSubjectFilter = false,
                                            scratch = cardScratch,
                                            kenBurnsScale = kenBurns,
                                            animateMotion = true,
                                            clipProgress = clipProgress,
                                        )
                                    }

                                    if (oesReady && oesDecoder != null) {
                                        buildOesCropMatrix(
                                            srcW = oesDecoder.videoWidth,
                                            srcH = oesDecoder.videoHeight,
                                            rotationDeg = oesDecoder.rotationDeg,
                                            outW = outW,
                                            outH = outH,
                                            stMatrix = oesDecoder.stMatrix,
                                            outCropMatrix = cropMatrix,
                                        )
                                    }
                                    GlMatrix.setIdentityM(kenBurnsUvMatrix, 0)
                                    if (kenBurns > 1.0001f) {
                                        GlMatrix.translateM(kenBurnsUvMatrix, 0, 0.5f, 0.5f, 0f)
                                        GlMatrix.scaleM(kenBurnsUvMatrix, 0, 1f / kenBurns, 1f / kenBurns, 1f)
                                        GlMatrix.translateM(kenBurnsUvMatrix, 0, -0.5f, -0.5f, 0f)
                                    }

                                    eglFeeder.drawLayeredGpuFrame(
                                        oesTextureId = if (oesReady && oesDecoder != null) oesDecoder.oesTextureId else 0,
                                        stMatrix = if (oesReady && oesDecoder != null) oesDecoder.stMatrix else null,
                                        cropMatrix = cropMatrix,
                                        colorMatColMajor = glColorMat,
                                        colorOffset = glColorOffset,
                                        dim = glDim,
                                        vignetteAlpha = glVignetteAlpha,
                                        kenBurnsUvMatrix = kenBurnsUvMatrix,
                                        behindBounds = behindBounds,
                                        behindBitmap = behindSubBitmap,
                                        frontBounds = frontBounds,
                                        frontBitmap = frontSubBitmap,
                                        presentationTimeNs = frameIdx.toLong() * frameStepUs * 1_000L,
                                    )
                                } else {
                                    var videoFrameBmp: Bitmap? = null
                                    var videoBlurBmp: Bitmap? = null
                                    var videoCutoutBmp: Bitmap? = null
                                    if (videoRetriever != null && bgPlan != null && bgPlan.uniqueBuckets > 0) {
                                        val loopedMs = elapsedMs.toLong() % bgVideoDurMs
                                        val bucket = ((loopedMs * bgPlan.uniqueBuckets) / bgVideoDurMs)
                                            .toInt()
                                            .coerceIn(0, bgPlan.uniqueBuckets - 1)
                                        if (bucket == lastDecodedBucket && lastRenderedVideoFrame?.isRecycled == false) {
                                            videoFrameBmp = lastRenderedVideoFrame
                                            videoBlurBmp = lastBlurredVideoFrame?.takeIf { !it.isRecycled }
                                            videoCutoutBmp = lastCutoutVideoFrame?.takeIf { !it.isRecycled }
                                        } else {
                                            val cachedTriple = if (bgPlan.useCache) videoFrameCache[bucket] else null
                                            if (cachedTriple != null && cachedTriple.first?.isRecycled == false) {
                                                lastDecodedBucket = bucket
                                                lastRenderedVideoFrame = cachedTriple.first
                                                lastBlurredVideoFrame = cachedTriple.second
                                                lastCutoutVideoFrame = cachedTriple.third
                                                videoFrameBmp = cachedTriple.first
                                                videoBlurBmp = cachedTriple.second?.takeIf { !it.isRecycled }
                                                videoCutoutBmp = cachedTriple.third?.takeIf { !it.isRecycled }
                                            } else {
                                                val sampleUs = (bucket.toLong() * bgVideoDurMs * 1000L) / bgPlan.uniqueBuckets
                                                val decoded = SubjectCutoutEngine.extractScaledFrame(
                                                    retriever = videoRetriever,
                                                    timeUs = sampleUs,
                                                    maxDim = max(outW, outH),
                                                    exact = true,
                                                ) ?: SubjectCutoutEngine.extractScaledFrame(
                                                    retriever = videoRetriever,
                                                    timeUs = sampleUs,
                                                    maxDim = max(outW, outH),
                                                    exact = false,
                                                )
                                                if (decoded != null) {
                                                    val blurred = if (config.cardTheme != PosterCardTheme.SOLID_GRAPHITE) {
                                                        runCatching { PosterRenderer.fastBoxBlur(decoded, radius = 10, maxDim = 180) }.getOrNull()
                                                    } else null
                                                    val cutout = if (config.enableSubjectCutout) {
                                                        runCatching {
                                                            SubjectCutoutEngine.extractForegroundSubject(
                                                                context = context,
                                                                sourceBitmap = decoded,
                                                                quality = PosterCutQuality.FAST,
                                                            )
                                                        }.getOrNull()
                                                    } else null
                                                    val effectiveBgBlur = maxOf(
                                                        config.adjustments.blur,
                                                        if (cutout != null) config.glass.depthOfField * 0.72f else 0f,
                                                    )
                                                    val finalFrame = if (effectiveBgBlur > 0.05f) {
                                                        val rad = (effectiveBgBlur * 14f).toInt().coerceIn(2, 14)
                                                        PosterRenderer.fastBoxBlur(decoded, radius = rad, maxDim = 720).also {
                                                            if (it !== decoded) decoded.recycle()
                                                        }
                                                    } else {
                                                        decoded
                                                    }
                                                    if (bgPlan.useCache) {
                                                        videoFrameCache[bucket] = Triple(finalFrame, blurred, cutout)
                                                    } else {
                                                        lastRenderedVideoFrame?.takeIf { !it.isRecycled }?.recycle()
                                                        lastBlurredVideoFrame?.takeIf { !it.isRecycled }?.recycle()
                                                        lastCutoutVideoFrame?.takeIf { !it.isRecycled }?.recycle()
                                                    }
                                                    lastDecodedBucket = bucket
                                                    lastRenderedVideoFrame = finalFrame
                                                    lastBlurredVideoFrame = blurred
                                                    lastCutoutVideoFrame = cutout
                                                    videoFrameBmp = finalFrame
                                                    videoBlurBmp = blurred
                                                    videoCutoutBmp = cutout
                                                } else {
                                                    videoFrameBmp = lastRenderedVideoFrame?.takeIf { !it.isRecycled }
                                                    videoBlurBmp = lastBlurredVideoFrame?.takeIf { !it.isRecycled }
                                                    videoCutoutBmp = lastCutoutVideoFrame?.takeIf { !it.isRecycled }
                                                }
                                            }
                                        }
                                    }

                                    if (eglFeeder != null && frameBitmap != null && frameCanvas != null) {
                                        PosterRenderer.renderBakedVideoFrame(
                                            canvas = frameCanvas,
                                            w = outW,
                                            h = outH,
                                            config = config,
                                            baked = bakedAssets,
                                            fallbackPalette = palette,
                                            motionPhase = phase,
                                            overrideBgFrame = videoFrameBmp,
                                            overrideBlurredBgFrame = videoBlurBmp,
                                            overrideCutoutFrame = videoCutoutBmp,
                                            animateMotion = true,
                                            clipProgress = clipProgress,
                                            skipBackgroundDraw = false,
                                            scratch = cardScratch,
                                        )
                                        eglFeeder.drawBitmapFrame(
                                            bitmap = frameBitmap,
                                            presentationTimeNs = frameIdx.toLong() * frameStepUs * 1_000L,
                                        )
                                    } else {
                                        val surfaceCanvas = inputSurface.lockCanvas(null)
                                        try {
                                            PosterRenderer.renderBakedVideoFrame(
                                                canvas = surfaceCanvas,
                                                w = outW,
                                                h = outH,
                                                config = config,
                                                baked = bakedAssets,
                                                fallbackPalette = palette,
                                                motionPhase = phase,
                                                overrideBgFrame = videoFrameBmp,
                                                overrideBlurredBgFrame = videoBlurBmp,
                                                overrideCutoutFrame = videoCutoutBmp,
                                                animateMotion = true,
                                                clipProgress = clipProgress,
                                                scratch = cardScratch,
                                            )
                                        } finally {
                                            inputSurface.unlockCanvasAndPost(surfaceCanvas)
                                        }
                                    }
                                }

                                drainEncoder(
                                    encoder = encoder,
                                    muxer = videoMuxer,
                                    bufferInfo = bufferInfo,
                                    endOfStream = false,
                                    initialTrackIndex = trackIndex,
                                    initialMuxerStarted = muxerStarted,
                                    initialLastPtsUs = lastVideoPtsUs,
                                    onTrackState = { ti, started ->
                                        trackIndex = ti
                                        muxerStarted = started
                                    },
                                    onPacketWritten = { pts ->
                                        lastVideoPtsUs = pts
                                        writtenVideoFrames++
                                    },
                                )

                                val pct = ((frameIdx + 1) * 100) / totalFrames
                                if (pct != lastReportedPct && (pct % 4 == 0 || frameIdx == totalFrames - 1)) {
                                    lastReportedPct = pct
                                    onProgress(0.08f + 0.77f * (pct / 100f), "Encoding ${outW}p video ($pct%)...")
                                }
                            }

                            encoder.signalEndOfInputStream()
                            drainEncoder(
                                encoder = encoder,
                                muxer = videoMuxer,
                                bufferInfo = bufferInfo,
                                endOfStream = true,
                                initialTrackIndex = trackIndex,
                                initialMuxerStarted = muxerStarted,
                                initialLastPtsUs = lastVideoPtsUs,
                                onTrackState = { ti, started ->
                                    trackIndex = ti
                                    muxerStarted = started
                                },
                                onPacketWritten = { pts ->
                                    lastVideoPtsUs = pts
                                    writtenVideoFrames++
                                },
                            )
                        } finally {
                            if (bgPlan?.useCache == true) {
                                videoFrameCache.values.forEach { (f, b, c) ->
                                    if (f != null && !f.isRecycled) f.recycle()
                                    if (b != null && !b.isRecycled) b.recycle()
                                    if (c != null && !c.isRecycled) c.recycle()
                                }
                                videoFrameCache.clear()
                            } else {
                                lastRenderedVideoFrame?.takeIf { !it.isRecycled }?.recycle()
                                lastBlurredVideoFrame?.takeIf { !it.isRecycled }?.recycle()
                                lastCutoutVideoFrame?.takeIf { !it.isRecycled }?.recycle()
                            }
                            frameBitmap?.takeIf { !it.isRecycled }?.recycle()
                            behindSubBitmap?.takeIf { !it.isRecycled }?.recycle()
                            frontSubBitmap?.takeIf { !it.isRecycled }?.recycle()
                            runCatching { oesDecoder?.release() }
                            runCatching { eglFeeder?.release() }
                            bakedAssets.recycleAll()
                            runCatching { videoRetriever?.release() }
                            runCatching { encoder.stop() }
                            runCatching { encoder.release() }
                            runCatching { inputSurface.release() }
                            if (muxerStarted && writtenVideoFrames > 0) {
                                muxStoppedCleanly = runCatching { videoMuxer.stop() }.isSuccess
                            }
                            runCatching { videoMuxer.release() }
                        }

                        return if (muxStoppedCleanly && writtenVideoFrames > 0 && canInstantiateMediaExtractor(videoOnlyFile, "video/")) {
                            Triple(outW, outH, eglFeeder != null)
                        } else {
                            videoOnlyFile.delete()
                            null
                        }
                    }

                    val encodedMeta = try {
                        encodeVideoPass(preferFullHd = true, allowEgl = true)
                            ?: run {
                                onProgress(0.15f, "Retrying with compatibility encoder...")
                                encodeVideoPass(preferFullHd = false, allowEgl = false)
                            }
                            ?: error("Video encoder failed to produce a valid MP4 stream")
                    } catch (t: Throwable) {
                        audioDeferred?.cancel()
                        throw t
                    }
                    val outW = encodedMeta.first
                    val outH = encodedMeta.second
                    val usedEgl = encodedMeta.third

                    currentCoroutineContext().ensureActive()
                    onProgress(0.88f, if (audioDeferred != null) "Syncing song audio..." else "Finalizing MP4...")
                    val readyAac = audioDeferred?.await() == true
                    val validAacFile = if (readyAac && canInstantiateMediaExtractor(aacTempFile, "audio/")) {
                        aacTempFile
                    } else null

                    var audioActuallyMuxed = false
                    if (validAacFile == null) {
                        onProgress(0.95f, "Finalizing MP4...")
                        val cfrCopyOk = if (!usedEgl) {
                            runCatching {
                                muxVideoAndAudioToMp4(
                                    videoFile = videoOnlyFile,
                                    aacFile = null,
                                    frameStepUs = frameStepUs,
                                    maxDurationUs = clipDurMs * 1000L,
                                    useExactVideoPts = false,
                                    outFile = outFile,
                                )
                            }.isSuccess
                        } else false
                        if (!cfrCopyOk) {
                            outFile.delete()
                            FileInputStream(videoOnlyFile).use { input ->
                                FileOutputStream(outFile).use { output ->
                                    input.copyTo(output)
                                    output.flush()
                                }
                            }
                        }
                    } else {
                        onProgress(0.94f, "Interleaving MP4 streams...")
                        val muxRes = runCatching {
                            muxVideoAndAudioToMp4(
                                videoFile = videoOnlyFile,
                                aacFile = validAacFile,
                                frameStepUs = frameStepUs,
                                maxDurationUs = clipDurMs * 1000L,
                                useExactVideoPts = false,
                                outFile = outFile,
                            )
                        }
                        if (muxRes.isSuccess) {
                            audioActuallyMuxed = muxRes.getOrDefault(false)
                        } else {
                            outFile.delete()
                            FileInputStream(videoOnlyFile).use { input ->
                                FileOutputStream(outFile).use { output ->
                                    input.copyTo(output)
                                    output.flush()
                                }
                            }
                        }
                    }
                    onProgress(1.0f, "Export ready")
                    PosterVideoExportResult(
                        file = outFile,
                        widthPx = outW,
                        heightPx = outH,
                        audioIncluded = audioActuallyMuxed,
                        audioRequested = wantSongAudio,
                    )
                } catch (ce: CancellationException) {
                    outFile.delete()
                    throw ce
                } finally {
                    videoOnlyFile.delete()
                    srcAudioFile.delete()
                    aacTempFile.delete()
                }
            }
        }.onFailure { if (it is CancellationException) throw it }
    }

    private data class ConfiguredVideoEncoder(
        val encoder: MediaCodec,
        val width: Int,
        val height: Int,
    )

    private fun configureAvcEncoderWithFallback(
        aspectRatio: PosterAspectRatio,
        fps: Int,
        preferFullHd: Boolean = true,
    ): ConfiguredVideoEncoder {
        // On API < 29 KEY_MAX_B_FRAMES is unavailable; skip AVCProfileHigh so OEM encoders don't emit B-frames
        val allowHighProfile = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val candidates = if (preferFullHd) {
            listOf(
                Triple(resolveExportDimensions(aspectRatio, preferFullHd = true), 18_000_000, allowHighProfile),
                Triple(resolveExportDimensions(aspectRatio, preferFullHd = true), 14_000_000, allowHighProfile),
                Triple(resolveExportDimensions(aspectRatio, preferFullHd = true), 10_000_000, false),
                Triple(resolveExportDimensions(aspectRatio, preferFullHd = false), 8_000_000, false),
            )
        } else {
            listOf(
                Triple(resolveExportDimensions(aspectRatio, preferFullHd = false), 8_000_000, false),
            )
        }
        var lastError: Throwable? = null
        for ((dims, bitrate, tryHighProfile) in candidates) {
            val (w, h) = dims
            var codec: MediaCodec? = null
            try {
                val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                    }
                    if (tryHighProfile) {
                        setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh)
                        setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel42)
                    }
                }
                codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                return ConfiguredVideoEncoder(codec, w, h)
            } catch (e: Throwable) {
                lastError = e
                runCatching { codec?.release() }
            }
        }
        throw lastError ?: IllegalStateException("Cannot configure H.264 video encoder")
    }

    private suspend fun prepareAudioSourceFile(
        context: Context,
        track: Track,
        streamQualityRouter: StreamQualityRouter?,
        okHttpClient: OkHttpClient,
        targetFile: File,
    ): File? {
        val rawUri = Uri.parse(track.contentUri)
        val isYt = rawUri.scheme.equals("ytmusic", ignoreCase = true)
        val ytVideoId = if (isYt) {
            rawUri.host?.takeIf { it.isNotBlank() } ?: rawUri.schemeSpecificPart.trimStart('/')
        } else null

        for (attempt in 0..1) {
            currentCoroutineContext().ensureActive()
            var got403 = false
            val outFile: File? = runCatching {
                val resolved = if (streamQualityRouter != null) {
                    streamQualityRouter.resolveForExportBlocking(rawUri, track)
                } else null
                val effectiveUri = resolved?.uri ?: rawUri
                val headers = resolved?.headers.orEmpty()
                val scheme = effectiveUri.scheme?.lowercase().orEmpty()

                when (scheme) {
                    "http", "https" -> {
                        val boundedClient = okHttpClient.newBuilder()
                            .connectTimeout(12, TimeUnit.SECONDS)
                            .readTimeout(15, TimeUnit.SECONDS)
                            .build()
                        val req = Request.Builder().url(effectiveUri.toString()).get().apply {
                            headers.forEach { (k, v) -> header(k, v) }
                        }.build()
                        val call = boundedClient.newCall(req)
                        try {
                            call.execute().use { res ->
                                if (res.code == 403) {
                                    got403 = true
                                    return@runCatching null
                                }
                                if (!res.isSuccessful) return@runCatching null
                                val cType = res.header("Content-Type")?.lowercase().orEmpty()
                                if (cType.contains("text/html") ||
                                    cType.contains("mpegurl") ||
                                    cType.contains("application/json") ||
                                    cType.contains("text/plain")
                                ) {
                                    if (isYt && attempt == 0) got403 = true
                                    return@runCatching null
                                }
                                res.body.byteStream().use { input ->
                                    FileOutputStream(targetFile).use { output ->
                                        val buf = ByteArray(16_384)
                                        var copied = 0L
                                        while (copied < MAX_AUDIO_DOWNLOAD_BYTES) {
                                            currentCoroutineContext().ensureActive()
                                            val r = input.read(buf)
                                            if (r <= 0) break
                                            output.write(buf, 0, r)
                                            copied += r
                                        }
                                        output.flush()
                                    }
                                }
                            }
                        } catch (ce: CancellationException) {
                            call.cancel()
                            throw ce
                        }
                        if (!targetFile.isFile || targetFile.length() <= 4_096L) {
                            return@runCatching null
                        }
                        val header = ByteArray(64)
                        val readHead = FileInputStream(targetFile).use { it.read(header) }
                        if (!isRecognizedAudioContainer(header, readHead)) {
                            targetFile.delete()
                            if (isYt && attempt == 0) got403 = true
                            return@runCatching null
                        }
                        targetFile
                    }
                    "file", "" -> {
                        val srcPath = effectiveUri.path ?: return@runCatching null
                        val srcFile = File(srcPath)
                        if (srcFile.isFile && srcFile.length() > 4_096L) srcFile else null
                    }
                    else -> {
                        context.contentResolver.openInputStream(effectiveUri)?.use { input ->
                            FileOutputStream(targetFile).use { output ->
                                input.copyTo(output)
                                output.flush()
                            }
                        } ?: return@runCatching null
                        if (targetFile.isFile && targetFile.length() > 4_096L) targetFile else null
                    }
                }
            }.onFailure {
                if (it is CancellationException) throw it
            }.getOrNull()

            if (outFile != null) return outFile
            if (attempt == 0 && got403 && ytVideoId != null && streamQualityRouter != null) {
                streamQualityRouter.invalidateForExport(ytVideoId)
                continue
            }
            return null
        }
        return null
    }

    private fun extractOrTranscodeToAacTempFile(
        srcFile: File,
        startUs: Long,
        durationUs: Long,
        outAacFile: File,
    ): Boolean = runCatching {
        val extractor = MediaExtractor()
        extractor.setDataSource(srcFile.absolutePath)
        var audioTrackIdx = -1
        var inFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) {
                audioTrackIdx = i
                inFormat = fmt
                break
            }
        }
        if (audioTrackIdx < 0 || inFormat == null) {
            extractor.release()
            return@runCatching false
        }
        extractor.selectTrack(audioTrackIdx)
        val inMime = inFormat.getString(MediaFormat.KEY_MIME).orEmpty()
        val fileDurUs = runCatching { inFormat.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
        val safeStartUs = if (fileDurUs > 0L && startUs >= fileDurUs - 1_000_000L) 0L else startUs.coerceAtLeast(0L)

        if (inMime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true)) {
            return@runCatching copyDirectAacClip(extractor, inFormat, safeStartUs, durationUs, outAacFile)
        }
        extractor.release()

        // Try requested hook start first; if seek landed past EOF / inaccurate WebM duration, retry cleanly from 0:00
        val primaryOk = transcodeNonAacClip(srcFile, audioTrackIdx, inFormat, inMime, safeStartUs, durationUs, outAacFile)
        if (primaryOk) return@runCatching true
        if (safeStartUs > 0L) {
            outAacFile.delete()
            return@runCatching transcodeNonAacClip(srcFile, audioTrackIdx, inFormat, inMime, 0L, durationUs, outAacFile)
        }
        false
    }.getOrDefault(false)

    private fun transcodeNonAacClip(
        srcFile: File,
        audioTrackIdx: Int,
        inFormat: MediaFormat,
        inMime: String,
        safeStartUs: Long,
        durationUs: Long,
        outAacFile: File,
    ): Boolean {
        val extractor = MediaExtractor().apply {
            setDataSource(srcFile.absolutePath)
            selectTrack(audioTrackIdx)
        }
        // Decode non-AAC (Opus / FLAC / MP3 / Vorbis / WAV) -> encode AAC-LC safely without deadlocks
        val initSampleRate = runCatching { inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(44_100)
        val initChannels = runCatching { inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(2).coerceIn(1, 2)
        if (safeStartUs > 0L) extractor.seekTo(safeStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

        val decoder = MediaCodec.createDecoderByType(inMime)
        var encoder: MediaCodec? = null
        val muxer = MediaMuxer(outAacFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        var encSampleRate = clampAacEncoderConfig(initSampleRate, initChannels).sampleRateHz
        var encChannels = clampAacEncoderConfig(initSampleRate, initChannels).channelCount
        var downsampleFactor = clampAacEncoderConfig(initSampleRate, initChannels).downsampleFactor
        var rawDecChannels = initChannels
        var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
        var muxTrack = -1
        var muxStarted = false
        var writtenAudioSamples = 0
        var lastWrittenAudioPtsUs = -1L
        var muxStoppedCleanly = false

        var extractorDone = false
        var decoderEosSent = false
        var decoderDone = false
        var encoderEosPending = false
        var encoderEosSent = false
        var encoderDone = false

        var firstKeptPtsUs = -1L
        var totalPcmFramesFed = 0L
        var idleTicks = 0
        val maxIdleTicks = 800

        val decInfo = MediaCodec.BufferInfo()
        val encInfo = MediaCodec.BufferInfo()

        fun ensureEncoderStarted(sampleRate: Int, channels: Int): MediaCodec {
            encoder?.let { return it }
            rawDecChannels = channels.coerceAtLeast(1)
            val clamped = clampAacEncoderConfig(sampleRate, channels)
            encSampleRate = clamped.sampleRateHz
            encChannels = clamped.channelCount
            downsampleFactor = clamped.downsampleFactor
            for (bitrate in intArrayOf(320_000, 256_000, 192_000)) {
                var candidate: MediaCodec? = null
                try {
                    val aacFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, encSampleRate, encChannels).apply {
                        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                        setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
                    }
                    candidate = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                    candidate.configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    candidate.start()
                    encoder = candidate
                    return candidate
                } catch (_: Throwable) {
                    runCatching { candidate?.release() }
                }
            }
            error("Cannot configure AAC-LC encoder")
        }

        fun drainAacEncoderOutput(enc: MediaCodec, timeoutUs: Long): Boolean {
            var progressed = false
            while (true) {
                val encOutIdx = enc.dequeueOutputBuffer(encInfo, timeoutUs)
                if (encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    break
                } else if (encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    progressed = true
                    if (!muxStarted) {
                        muxTrack = muxer.addTrack(enc.outputFormat)
                        muxer.start()
                        muxStarted = true
                    }
                } else if (encOutIdx >= 0) {
                    progressed = true
                    val outBuf = enc.getOutputBuffer(encOutIdx)
                    if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        encInfo.size = 0
                    }
                    if (outBuf != null && encInfo.size > 0 && muxStarted) {
                        val safePts = nextMonotonicPtsUs(encInfo.presentationTimeUs, lastWrittenAudioPtsUs)
                        encInfo.presentationTimeUs = safePts
                        lastWrittenAudioPtsUs = safePts
                        outBuf.position(encInfo.offset)
                        outBuf.limit(encInfo.offset + encInfo.size)
                        muxer.writeSampleData(muxTrack, outBuf, encInfo)
                        writtenAudioSamples++
                    }
                    enc.releaseOutputBuffer(encOutIdx, false)
                    if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        encoderDone = true
                        break
                    }
                } else {
                    break
                }
            }
            return progressed
        }

        try {
            decoder.configure(inFormat, null, null, 0)
            decoder.start()

            while (!encoderDone && idleTicks < maxIdleTicks) {
                var progressedThisLoop = false

                // 1) Feed compressed audio packets into decoder (and reliably queue EOS)
                if (!decoderEosSent) {
                    val inIdx = decoder.dequeueInputBuffer(4_000L)
                    if (inIdx >= 0) {
                        progressedThisLoop = true
                        if (extractorDone) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            decoderEosSent = true
                        } else {
                            val inBuf = decoder.getInputBuffer(inIdx)
                            if (inBuf == null) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, 0)
                                continue
                            }
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                extractorDone = true
                                decoderEosSent = true
                            } else {
                                val pts = extractor.sampleTime.coerceAtLeast(0L)
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                if (!extractor.advance() || pts > safeStartUs + durationUs + 2_000_000L) {
                                    extractorDone = true
                                }
                            }
                        }
                    }
                }

                // 2) Drain decoded PCM and feed into AAC encoder without dropping samples
                if (!decoderDone) {
                    val decOutIdx = decoder.dequeueOutputBuffer(decInfo, 4_000L)
                    if (decOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        progressedThisLoop = true
                        val outFmt = decoder.outputFormat
                        val sr = runCatching { outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(initSampleRate)
                        val ch = runCatching { outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(initChannels)
                        pcmEncoding = runCatching {
                            outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }.getOrDefault(AudioFormat.ENCODING_PCM_16BIT)
                        ensureEncoderStarted(sr, ch)
                    } else if (decOutIdx >= 0) {
                        progressedThisLoop = true
                        val pcmBuf = decoder.getOutputBuffer(decOutIdx)
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        if (pcmBuf != null && decInfo.size > 0 && decInfo.presentationTimeUs >= safeStartUs) {
                            if (firstKeptPtsUs < 0L) firstKeptPtsUs = decInfo.presentationTimeUs
                            val relPts = (decInfo.presentationTimeUs - firstKeptPtsUs).coerceAtLeast(0L)
                            if (relPts <= durationUs) {
                                val enc = ensureEncoderStarted(initSampleRate, initChannels)
                                // Convert 32-bit float PCM (24-bit FLAC decoders) to 16-bit signed LE before AAC encoding
                                val pcm16Buf: ByteBuffer
                                val pcm16Offset: Int
                                val pcm16Size: Int
                                if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                    val converted = convertFloatPcmTo16BitLe(pcmBuf, decInfo.offset, decInfo.size)
                                    pcm16Buf = converted
                                    pcm16Offset = 0
                                    pcm16Size = converted.remaining()
                                } else {
                                    pcm16Buf = pcmBuf
                                    pcm16Offset = decInfo.offset
                                    pcm16Size = decInfo.size
                                }

                                val srcBuf = if (downsampleFactor > 1 || rawDecChannels > encChannels) {
                                    val srcFrameBytes = (2 * rawDecChannels).coerceAtLeast(2)
                                    val dstFrameBytes = (2 * encChannels).coerceAtLeast(2)
                                    val frameCount = pcm16Size / srcFrameBytes
                                    val factor = downsampleFactor.coerceAtLeast(1)
                                    val outFrames = frameCount / factor
                                    val tmp = ByteBuffer.allocate(outFrames * dstFrameBytes).order(ByteOrder.LITTLE_ENDIAN)
                                    val view = pcm16Buf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                                    var frameIdx = 0
                                    while (frameIdx + factor <= frameCount) {
                                        for (chIdx in 0 until encChannels) {
                                            var sum = 0
                                            for (k in 0 until factor) {
                                                val bytePos = pcm16Offset + (frameIdx + k) * srcFrameBytes + chIdx * 2
                                                sum += view.getShort(bytePos).toInt()
                                            }
                                            tmp.putShort((sum / factor).coerceIn(-32768, 32767).toShort())
                                        }
                                        frameIdx += factor
                                    }
                                    tmp.flip()
                                    tmp
                                } else {
                                    pcm16Buf.position(pcm16Offset)
                                    pcm16Buf.limit(pcm16Offset + pcm16Size)
                                    pcm16Buf
                                }
                                val bytesPerFrame = (2 * encChannels).coerceAtLeast(2)
                                var feedGuard = 0
                                while (srcBuf.hasRemaining() && feedGuard < 120) {
                                    val encInIdx = enc.dequeueInputBuffer(5_000L)
                                    if (encInIdx < 0) {
                                        // Drain encoder output so input buffers free up instead of dropping PCM!
                                        drainAacEncoderOutput(enc, 2_000L)
                                        feedGuard++
                                        continue
                                    }
                                    val encInBuf = enc.getInputBuffer(encInIdx)
                                    if (encInBuf == null) {
                                        feedGuard++
                                        continue
                                    }
                                    encInBuf.clear()
                                    val rawChunk = minOf(srcBuf.remaining(), encInBuf.remaining())
                                    val chunk = (rawChunk / bytesPerFrame) * bytesPerFrame
                                    if (chunk <= 0) break
                                    val slice = srcBuf.slice().apply { limit(chunk) }
                                    encInBuf.put(slice)
                                    srcBuf.position(srcBuf.position() + chunk)
                                    val samplePtsUs = (totalPcmFramesFed * 1_000_000L) / encSampleRate.toLong()
                                    enc.queueInputBuffer(encInIdx, 0, chunk, samplePtsUs, 0)
                                    totalPcmFramesFed += (chunk / bytesPerFrame).toLong()
                                }
                            } else {
                                decoderDone = true
                                encoderEosPending = true
                            }
                        }
                        decoder.releaseOutputBuffer(decOutIdx, false)
                        if (isEos && !decoderDone) {
                            decoderDone = true
                            encoderEosPending = true
                        }
                    }
                }

                // 3) Reliably queue EOS onto AAC encoder (never abandon if buffer temporarily busy)
                if (encoderEosPending && !encoderEosSent) {
                    val enc = encoder
                    if (enc == null) {
                        // No PCM was ever decoded; exit cleanly without hanging
                        encoderDone = true
                    } else {
                        val eosIdx = enc.dequeueInputBuffer(4_000L)
                        if (eosIdx >= 0) {
                            val finalPtsUs = (totalPcmFramesFed * 1_000_000L) / encSampleRate.toLong()
                            enc.queueInputBuffer(eosIdx, 0, 0, finalPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            encoderEosSent = true
                            progressedThisLoop = true
                        }
                    }
                }

                // 4) Drain encoded AAC frames to muxer
                encoder?.let { enc ->
                    if (drainAacEncoderOutput(enc, 3_000L)) {
                        progressedThisLoop = true
                    }
                }

                idleTicks = if (progressedThisLoop) 0 else idleTicks + 1
            }
        } finally {
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { extractor.release() }
            if (muxStarted && writtenAudioSamples > 0) {
                muxStoppedCleanly = runCatching { muxer.stop() }.isSuccess
            }
            runCatching { muxer.release() }
        }
        if (!muxStoppedCleanly) {
            outAacFile.delete()
            return false
        }
        return writtenAudioSamples > 0 && canInstantiateMediaExtractor(outAacFile, "audio/")
    }

    private fun copyDirectAacClip(
        extractor: MediaExtractor,
        inFormat: MediaFormat,
        startUs: Long,
        durationUs: Long,
        outAacFile: File,
    ): Boolean {
        if (startUs > 0L) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val muxer = MediaMuxer(outAacFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxStarted = false
        var muxStoppedCleanly = false
        var written = 0
        try {
            val outTrack = muxer.addTrack(inFormat)
            muxer.start()
            muxStarted = true
            val buf = ByteBuffer.allocateDirect(128 * 1024)
            val info = MediaCodec.BufferInfo()
            var basePtsUs = -1L
            var lastWrittenPtsUs = -1L
            var effectiveStart = startUs

            fun pump() {
                while (true) {
                    val sampleSize = extractor.readSampleData(buf, 0)
                    if (sampleSize < 0) break
                    val sampleTime = extractor.sampleTime
                    if (sampleTime >= effectiveStart) {
                        if (basePtsUs < 0L) basePtsUs = sampleTime
                        val relPts = (sampleTime - basePtsUs).coerceAtLeast(0L)
                        if (relPts > durationUs) break
                        val safePts = nextMonotonicPtsUs(relPts, lastWrittenPtsUs)
                        lastWrittenPtsUs = safePts
                        info.offset = 0
                        info.size = sampleSize
                        info.presentationTimeUs = safePts
                        info.flags = mapExtractorFlagsToMuxerFlags(extractor.sampleFlags)
                        buf.position(0)
                        buf.limit(sampleSize)
                        muxer.writeSampleData(outTrack, buf, info)
                        written++
                    }
                    if (!extractor.advance()) break
                }
            }

            pump()
            if (written == 0 && effectiveStart > 0L) {
                effectiveStart = 0L
                basePtsUs = -1L
                lastWrittenPtsUs = -1L
                extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                pump()
            }
        } finally {
            if (muxStarted && written > 0) {
                muxStoppedCleanly = runCatching { muxer.stop() }.isSuccess
            }
            runCatching { muxer.release() }
            runCatching { extractor.release() }
        }
        if (!muxStoppedCleanly) {
            outAacFile.delete()
            return false
        }
        return written > 0 && canInstantiateMediaExtractor(outAacFile, "audio/")
    }

    /**
     * Interleaves H.264 video and AAC audio packets in ascending PTS order so social apps
     * (Instagram Stories, WhatsApp, TikTok) and all Android/iOS players play smoothly in sync.
     * Returns true when audio samples were actually interleaved into [outFile].
     */
    private fun muxVideoAndAudioToMp4(
        videoFile: File,
        aacFile: File?,
        frameStepUs: Long,
        maxDurationUs: Long,
        useExactVideoPts: Boolean,
        outFile: File,
    ): Boolean {
        val vExt = MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
        var vTrackIn = -1
        var vFormat: MediaFormat? = null
        for (i in 0 until vExt.trackCount) {
            val fmt = vExt.getTrackFormat(i)
            if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")) {
                vTrackIn = i
                vFormat = fmt
                break
            }
        }
        require(vTrackIn >= 0 && vFormat != null) { "Missing video track" }
        vExt.selectTrack(vTrackIn)

        var aExt: MediaExtractor? = null
        var aTrackIn = -1
        var aFormat: MediaFormat? = null
        if (aacFile != null && aacFile.isFile) {
            val ext = runCatching { MediaExtractor().apply { setDataSource(aacFile.absolutePath) } }.getOrNull()
            if (ext != null) {
                for (i in 0 until ext.trackCount) {
                    val fmt = ext.getTrackFormat(i)
                    if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                        aTrackIn = i
                        aFormat = fmt
                        break
                    }
                }
                if (aTrackIn >= 0 && aFormat != null) {
                    ext.selectTrack(aTrackIn)
                    aExt = ext
                } else {
                    runCatching { ext.release() }
                }
            }
        }

        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val vTrackOut = muxer.addTrack(vFormat)
        val aTrackOut = if (aFormat != null) muxer.addTrack(aFormat) else -1
        val maxVSize = runCatching { vFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0)
        val vBuf = ByteBuffer.allocateDirect(maxOf(1024 * 1024, maxVSize + 64 * 1024))
        val aBuf = ByteBuffer.allocateDirect(128 * 1024)
        val info = MediaCodec.BufferInfo()
        var muxStarted = false
        var totalWritten = 0

        try {
            muxer.start()
            muxStarted = true

            var frameIndex = 0L
            var vSize = vExt.readSampleData(vBuf, 0)
            val vBasePts = if (vSize >= 0) vExt.sampleTime.coerceAtLeast(0L) else 0L
            var vPts = 0L
            var vFlags = if (vSize >= 0) mapExtractorFlagsToMuxerFlags(vExt.sampleFlags) else 0
            var hasVideo = vSize >= 0 && vPts <= maxDurationUs

            var aSize = aExt?.readSampleData(aBuf, 0) ?: -1
            var aPts = if (aSize >= 0) (aExt?.sampleTime ?: 0L).coerceAtLeast(0L) else Long.MAX_VALUE
            var aFlags = if (aSize >= 0) mapExtractorFlagsToMuxerFlags(aExt?.sampleFlags ?: 0) else 0
            var hasAudio = aExt != null && aTrackOut >= 0 && aSize >= 0 && aPts <= maxDurationUs
            var writtenAudio = 0

            while (hasVideo || hasAudio) {
                when (chooseNextInterleavedStream(hasVideo, vPts, hasAudio, aPts)) {
                    1 -> {
                        info.offset = 0
                        info.size = vSize
                        info.presentationTimeUs = vPts
                        info.flags = vFlags
                        vBuf.position(0)
                        vBuf.limit(vSize)
                        muxer.writeSampleData(vTrackOut, vBuf, info)
                        totalWritten++
                        frameIndex++

                        if (vExt.advance()) {
                            vSize = vExt.readSampleData(vBuf, 0)
                            vPts = if (useExactVideoPts && vSize >= 0) {
                                val rawRel = (vExt.sampleTime - vBasePts).coerceAtLeast(0L)
                                maxOf(rawRel, vPts + 1L)
                            } else {
                                frameIndex * frameStepUs
                            }
                            vFlags = if (vSize >= 0) mapExtractorFlagsToMuxerFlags(vExt.sampleFlags) else 0
                            hasVideo = vSize >= 0 && vPts <= maxDurationUs
                        } else {
                            hasVideo = false
                        }
                    }
                    2 -> {
                        info.offset = 0
                        info.size = aSize
                        info.presentationTimeUs = aPts
                        info.flags = aFlags
                        aBuf.position(0)
                        aBuf.limit(aSize)
                        muxer.writeSampleData(aTrackOut, aBuf, info)
                        totalWritten++
                        writtenAudio++

                        val ext = aExt
                        if (ext != null && ext.advance()) {
                            aSize = ext.readSampleData(aBuf, 0)
                            aPts = if (aSize >= 0) maxOf(ext.sampleTime, aPts + 1L) else Long.MAX_VALUE
                            aFlags = if (aSize >= 0) mapExtractorFlagsToMuxerFlags(ext.sampleFlags) else 0
                            hasAudio = aSize >= 0 && aPts <= maxDurationUs
                        } else {
                            hasAudio = false
                        }
                    }
                    else -> break
                }
            }
            if (muxStarted && totalWritten > 0) {
                muxer.stop()
                muxStarted = false
            }
            return writtenAudio > 0
        } finally {
            if (muxStarted && totalWritten > 0) runCatching { muxer.stop() }
            runCatching { muxer.release() }
            runCatching { vExt.release() }
            runCatching { aExt?.release() }
        }
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        initialTrackIndex: Int,
        initialMuxerStarted: Boolean,
        initialLastPtsUs: Long,
        onTrackState: (Int, Boolean) -> Unit,
        onPacketWritten: (Long) -> Unit,
    ) {
        var trackIdx = initialTrackIndex
        var started = initialMuxerStarted
        var lastPtsUs = initialLastPtsUs
        var eosWaitRetries = 0
        while (true) {
            val outIdx = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break
                eosWaitRetries++
                if (eosWaitRetries >= 400) break
            } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                eosWaitRetries = 0
                if (!started) {
                    trackIdx = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    started = true
                    onTrackState(trackIdx, true)
                }
            } else if (outIdx >= 0) {
                eosWaitRetries = 0
                val encodedData = encoder.getOutputBuffer(outIdx) ?: break
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                    bufferInfo.size = 0
                }
                if (bufferInfo.size > 0 && started) {
                    val safePts = nextMonotonicPtsUs(bufferInfo.presentationTimeUs, lastPtsUs)
                    bufferInfo.presentationTimeUs = safePts
                    lastPtsUs = safePts
                    encodedData.position(bufferInfo.offset)
                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                    muxer.writeSampleData(trackIdx, encodedData, bufferInfo)
                    onPacketWritten(safePts)
                }
                encoder.releaseOutputBuffer(outIdx, false)
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
            }
        }
    }

    suspend fun saveVideoToGallery(
        context: Context,
        mp4File: File,
        resolutionLabel: String = "1080p",
        durationMs: Long = 0L,
        widthPx: Int = 0,
        heightPx: Int = 0,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val nowMs = System.currentTimeMillis()
            val nowSec = nowMs / 1000L
            val fileName = "Lirava_Motion_$nowMs.mp4"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Video.Media.TITLE, "Lirava Motion Poster")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Lirava Posters")
                    put(MediaStore.Video.Media.SIZE, mp4File.length())
                    put(MediaStore.Video.Media.DATE_TAKEN, nowMs)
                    put(MediaStore.Video.Media.DATE_ADDED, nowSec)
                    put(MediaStore.Video.Media.DATE_MODIFIED, nowSec)
                    if (durationMs > 0L) put(MediaStore.Video.Media.DURATION, durationMs)
                    if (widthPx > 0) put(MediaStore.Video.Media.WIDTH, widthPx)
                    if (heightPx > 0) put(MediaStore.Video.Media.HEIGHT, heightPx)
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val uri = resolver.insert(collection, values)
                    ?: error("Unable to create video file in Gallery")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(mp4File).use { input -> input.copyTo(out) }
                        out.flush()
                    } ?: error("Unable to open Gallery video output stream")
                    values.clear()
                    values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    values.put(MediaStore.Video.Media.DATE_MODIFIED, System.currentTimeMillis() / 1000L)
                    resolver.update(uri, values, null, null)
                } catch (e: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
                "Saved to Gallery · Movies/Lirava Posters ($resolutionLabel)"
            } else {
                @Suppress("DEPRECATION")
                val publicDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    "Lirava Posters",
                )
                if (!publicDir.exists() && !publicDir.mkdirs()) {
                    error("Storage permission is required to save video to Gallery")
                }
                val dest = File(publicDir, fileName)
                FileInputStream(mp4File).use { input ->
                    FileOutputStream(dest).use { output ->
                        input.copyTo(output)
                        output.flush()
                    }
                }
                runCatching {
                    MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("video/mp4"), null)
                }
                "Saved to Gallery · Movies/Lirava Posters ($resolutionLabel)"
            }
        }
    }

    suspend fun shareVideoMp4(context: Context, mp4File: File, tracks: List<Track>): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", mp4File)
                val summary = tracks.take(PosterConfig.MAX_SONGS).joinToString(" · ") { "${it.title} - ${it.artist}" }
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "video/mp4"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    if (summary.isNotBlank()) putExtra(Intent.EXTRA_TEXT, summary)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                withContext(Dispatchers.Main) {
                    context.startActivity(Intent.createChooser(shareIntent, "Share Poster Video"))
                }
            }
        }
}

private fun buildOesCropMatrix(
    srcW: Int,
    srcH: Int,
    rotationDeg: Int,
    outW: Int,
    outH: Int,
    stMatrix: FloatArray,
    outCropMatrix: FloatArray,
) {
    GlMatrix.setIdentityM(outCropMatrix, 0)
    if (srcW <= 0 || srcH <= 0 || outW <= 0 || outH <= 0) return

    val swaps = rotationDeg == 90 || rotationDeg == 270
    val dispW = if (swaps) srcH.toFloat() else srcW.toFloat()
    val dispH = if (swaps) srcW.toFloat() else srcH.toFloat()
    val srcAspect = dispW / dispH
    val dstAspect = outW.toFloat() / outH.toFloat()

    val cropX: Float
    val cropY: Float
    if (srcAspect > dstAspect) {
        cropX = (dstAspect / srcAspect).coerceIn(0.05f, 1f)
        cropY = 1f
    } else {
        cropX = 1f
        cropY = (srcAspect / dstAspect).coerceIn(0.05f, 1f)
    }

    val stHasSwap = kotlin.math.abs(stMatrix[1]) > 0.4f && kotlin.math.abs(stMatrix[4]) > 0.4f
    val extraRotDeg = when {
        rotationDeg == 90 && !stHasSwap -> 90f
        rotationDeg == 270 && !stHasSwap -> -90f
        rotationDeg == 180 && stMatrix[0] > 0.4f -> 180f
        else -> 0f
    }

    GlMatrix.translateM(outCropMatrix, 0, 0.5f, 0.5f, 0f)
    if (extraRotDeg != 0f) {
        GlMatrix.rotateM(outCropMatrix, 0, extraRotDeg, 0f, 0f, 1f)
    }
    GlMatrix.scaleM(outCropMatrix, 0, cropX, cropY, 1f)
    GlMatrix.translateM(outCropMatrix, 0, -0.5f, -0.5f, 0f)
}

/**
 * Hardware sequential MediaCodec -> SurfaceTexture OES video background decoder.
 * Eliminates expensive random-seek MediaMetadataRetriever bitmaps so background videos
 * export cleanly at 30fps without stuttering or CPU bottlenecks.
 */
private class OesSequentialVideoDecoder(
    context: Context,
    uri: Uri,
    val oesTextureId: Int,
) {
    val stMatrix = FloatArray(16).apply { GlMatrix.setIdentityM(this, 0) }
    val videoWidth: Int
    val videoHeight: Int
    val rotationDeg: Int

    private val extractor = MediaExtractor()
    private val handlerThread = HandlerThread("LiravaPosterOes").apply { start() }
    private val frameLock = Object()
    @Volatile
    private var frameAvailable = false
    private val surfaceTexture: SurfaceTexture
    private val surface: Surface
    private val decoder: MediaCodec

    private var hasFirstFrame = false
    private var inputEos = false
    private var outputEos = false
    private var lastRenderedPtsUs = -1L
    private val outInfo = MediaCodec.BufferInfo()

    init {
        try {
            extractor.setDataSource(context, uri, null)
            var vTrack = -1
            var vFmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")) {
                    vTrack = i
                    vFmt = fmt
                    break
                }
            }
            require(vTrack >= 0 && vFmt != null) { "No video track in background clip" }
            extractor.selectTrack(vTrack)

            videoWidth = runCatching { vFmt.getInteger(MediaFormat.KEY_WIDTH) }.getOrDefault(0)
            videoHeight = runCatching { vFmt.getInteger(MediaFormat.KEY_HEIGHT) }.getOrDefault(0)
            val fmtRot = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                runCatching { vFmt.getInteger(MediaFormat.KEY_ROTATION) }.getOrNull()
            } else null
            rotationDeg = fmtRot ?: runCatching {
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(context, uri)
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                } finally {
                    runCatching { mmr.release() }
                }
            }.getOrDefault(0)

            surfaceTexture = SurfaceTexture(oesTextureId)
            surfaceTexture.setOnFrameAvailableListener(
                {
                    synchronized(frameLock) {
                        frameAvailable = true
                        frameLock.notifyAll()
                    }
                },
                Handler(handlerThread.looper),
            )
            surface = Surface(surfaceTexture)

            val mime = vFmt.getString(MediaFormat.KEY_MIME).orEmpty()
            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(vFmt, surface, null, 0)
            decoder.start()
        } catch (t: Throwable) {
            release()
            throw t
        }
    }

    fun advanceTo(targetUs: Long): Boolean {
        if (hasFirstFrame && targetUs + 150_000L < lastRenderedPtsUs) {
            runCatching {
                extractor.seekTo(0L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                decoder.flush()
            }
            inputEos = false
            outputEos = false
            lastRenderedPtsUs = -1L
        }
        if (hasFirstFrame && lastRenderedPtsUs >= targetUs - 8_000L) {
            return true
        }

        var guard = 0
        while (!outputEos && guard < 450) {
            guard++
            if (!inputEos) {
                val inIdx = decoder.dequeueInputBuffer(4_000L)
                if (inIdx >= 0) {
                    val buf = decoder.getInputBuffer(inIdx)
                    if (buf == null) {
                        decoder.queueInputBuffer(inIdx, 0, 0, 0L, 0)
                        continue
                    }
                    val size = extractor.readSampleData(buf, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputEos = true
                    } else {
                        val pts = extractor.sampleTime.coerceAtLeast(0L)
                        decoder.queueInputBuffer(inIdx, 0, size, pts, 0)
                        if (!extractor.advance()) {
                            // Keep feeding until dequeue detects end cleanly
                        }
                    }
                }
            }

            val outIdx = decoder.dequeueOutputBuffer(outInfo, 4_000L)
            if (outIdx >= 0) {
                val pts = outInfo.presentationTimeUs
                val isEos = (outInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                if (isEos) outputEos = true
                val shouldRender = outInfo.size > 0 && (!hasFirstFrame || pts >= targetUs - 8_000L || isEos)
                if (shouldRender) {
                    synchronized(frameLock) { frameAvailable = false }
                    decoder.releaseOutputBuffer(outIdx, true)
                    synchronized(frameLock) {
                        val deadline = System.currentTimeMillis() + 250L
                        while (!frameAvailable) {
                            val rem = deadline - System.currentTimeMillis()
                            if (rem <= 0L) break
                            frameLock.wait(rem)
                        }
                    }
                    surfaceTexture.updateTexImage()
                    surfaceTexture.getTransformMatrix(stMatrix)
                    lastRenderedPtsUs = pts
                    hasFirstFrame = true
                    return true
                } else {
                    decoder.releaseOutputBuffer(outIdx, false)
                }
            }
        }
        return hasFirstFrame
    }

    fun release() {
        runCatching { decoder.stop() }
        runCatching { decoder.release() }
        runCatching { surface.release() }
        runCatching { surfaceTexture.release() }
        runCatching { extractor.release() }
        runCatching { handlerThread.quitSafely() }
    }
}

/**
 * Lightweight EGL14 + GLES2 frame uploader & GPU OES compositor for `MediaCodec.createInputSurface()`.
 * Supplies exact per-frame nanosecond presentation timestamps via `EGLExt.eglPresentationTimeANDROID`
 * so hardware H.264 encoders produce true constant-frame-rate 30fps video without dropping frames.
 * Must be constructed, invoked, and released on the same non-suspending worker thread.
 */
private class EglSurfaceFrameFeeder(
    inputSurface: Surface,
    private val width: Int,
    private val height: Int,
) {
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program: Int = 0
    private var textureId: Int = 0
    private var posLoc: Int = -1
    private var texLoc: Int = -1
    private var texSamplerLoc: Int = -1
    private var posRectLoc: Int = -1
    private var uvMatrixLoc: Int = -1
    private var textureAllocated = false

    private var staticBgTexId: Int = 0
    private var staticCutoutTexId: Int = 0
    private var staticOverlayTexId: Int = 0
    private var behindCardsTexId: Int = 0
    private var behindCardsAllocated = false
    private var frontCardsTexId: Int = 0
    private var frontCardsAllocated = false

    private var oesProgram: Int = 0
    private var oesTextureId: Int = 0
    private var oesPosLoc: Int = -1
    private var oesTexLoc: Int = -1
    private var oesSamplerLoc: Int = -1
    private var oesStMatrixLoc: Int = -1
    private var oesCropMatrixLoc: Int = -1
    private var oesColorMatLoc: Int = -1
    private var oesColorOffsetLoc: Int = -1
    private var oesDimLoc: Int = -1
    private var oesVignetteLoc: Int = -1
    private var oesResolutionLoc: Int = -1

    private val identityUvMatrix = FloatArray(16).apply { GlMatrix.setIdentityM(this, 0) }
    private val invW = 1f / width.coerceAtLeast(1).toFloat()
    private val invH = 1f / height.coerceAtLeast(1).toFloat()

    // Triangle strip mapping Android Bitmap top-left (row 0 -> t=0) to GL NDC top-left (-1, +1)
    private val vertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(QUAD_COORDS.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD_COORDS)
            position(0)
        }

    // Standard GL bottom-left (0,0) coords expected by SurfaceTexture.getTransformMatrix()
    private val oesVertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(OES_QUAD_COORDS.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(OES_QUAD_COORDS)
            position(0)
        }

    init {
        try {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            require(eglDisplay != EGL14.EGL_NO_DISPLAY) { "EGL_NO_DISPLAY" }

            val version = IntArray(2)
            require(EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) { "eglInitialize failed" }

            val attribList = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            require(
                EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, configs.size, numConfigs, 0) &&
                    numConfigs[0] > 0 && configs[0] != null,
            ) { "eglChooseConfig failed" }

            val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            require(eglContext != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed" }

            val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], inputSurface, surfaceAttribs, 0)
            require(eglSurface != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface failed" }

            require(EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) { "eglMakeCurrent failed" }

            val vs = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
            program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program, vs)
            GLES20.glAttachShader(program, fs)
            GLES20.glLinkProgram(program)
            val linkStatus = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            require(linkStatus[0] == GLES20.GL_TRUE) { "GLES2 program link failed" }

            posLoc = GLES20.glGetAttribLocation(program, "aPos")
            texLoc = GLES20.glGetAttribLocation(program, "aTex")
            texSamplerLoc = GLES20.glGetUniformLocation(program, "uTex")
            posRectLoc = GLES20.glGetUniformLocation(program, "uPosRect")
            uvMatrixLoc = GLES20.glGetUniformLocation(program, "uUvMatrix")

            val ovs = compileShader(GLES20.GL_VERTEX_SHADER, OES_VERTEX_SHADER)
            val ofs = compileShader(GLES20.GL_FRAGMENT_SHADER, OES_FRAGMENT_SHADER)
            oesProgram = GLES20.glCreateProgram()
            GLES20.glAttachShader(oesProgram, ovs)
            GLES20.glAttachShader(oesProgram, ofs)
            GLES20.glLinkProgram(oesProgram)
            val oesLinkStatus = IntArray(1)
            GLES20.glGetProgramiv(oesProgram, GLES20.GL_LINK_STATUS, oesLinkStatus, 0)
            GLES20.glDeleteShader(ovs)
            GLES20.glDeleteShader(ofs)
            require(oesLinkStatus[0] == GLES20.GL_TRUE) { "GLES2 OES program link failed" }

            oesPosLoc = GLES20.glGetAttribLocation(oesProgram, "aPos")
            oesTexLoc = GLES20.glGetAttribLocation(oesProgram, "aTex")
            oesSamplerLoc = GLES20.glGetUniformLocation(oesProgram, "uOesTex")
            oesStMatrixLoc = GLES20.glGetUniformLocation(oesProgram, "uStMatrix")
            oesCropMatrixLoc = GLES20.glGetUniformLocation(oesProgram, "uCropMatrix")
            oesColorMatLoc = GLES20.glGetUniformLocation(oesProgram, "uColorMat")
            oesColorOffsetLoc = GLES20.glGetUniformLocation(oesProgram, "uColorOffset")
            oesDimLoc = GLES20.glGetUniformLocation(oesProgram, "uDim")
            oesVignetteLoc = GLES20.glGetUniformLocation(oesProgram, "uVignette")
            oesResolutionLoc = GLES20.glGetUniformLocation(oesProgram, "uResolution")

            textureId = gen2dTexture()
            behindCardsTexId = gen2dTexture()
            frontCardsTexId = gen2dTexture()
        } catch (t: Throwable) {
            release()
            throw t
        }
    }

    private fun gen2dTexture(): Int {
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        val tid = textures[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tid)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return tid
    }

    fun uploadStaticLayers(
        staticBg: Bitmap?,
        staticCutout: Bitmap?,
        staticOverlay: Bitmap?,
    ) {
        if (staticBg != null && !staticBg.isRecycled) {
            if (staticBgTexId == 0) staticBgTexId = gen2dTexture()
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, staticBgTexId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, staticBg, 0)
        }
        if (staticCutout != null && !staticCutout.isRecycled) {
            if (staticCutoutTexId == 0) staticCutoutTexId = gen2dTexture()
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, staticCutoutTexId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, staticCutout, 0)
        }
        if (staticOverlay != null && !staticOverlay.isRecycled) {
            if (staticOverlayTexId == 0) staticOverlayTexId = gen2dTexture()
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, staticOverlayTexId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, staticOverlay, 0)
        }
    }

    fun createOesTexture(): Int {
        if (oesTextureId != 0) return oesTextureId
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        oesTextureId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return oesTextureId
    }

    fun drawLayeredGpuFrame(
        oesTextureId: Int,
        stMatrix: FloatArray?,
        cropMatrix: FloatArray,
        colorMatColMajor: FloatArray,
        colorOffset: FloatArray,
        dim: Float,
        vignetteAlpha: Float,
        kenBurnsUvMatrix: FloatArray,
        behindBounds: IntArray?,
        behindBitmap: Bitmap?,
        frontBounds: IntArray?,
        frontBitmap: Bitmap?,
        presentationTimeNs: Long,
    ) {
        GLES20.glViewport(0, 0, width, height)
        GLES20.glDisable(GLES20.GL_BLEND)

        // Layer 1: GPU OES video (graded + dimmed + radial vignette) OR pre-uploaded Ken Burns static photo
        if (oesTextureId != 0 && stMatrix != null) {
            GLES20.glUseProgram(oesProgram)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
            GLES20.glUniform1i(oesSamplerLoc, 0)
            GLES20.glUniformMatrix4fv(oesStMatrixLoc, 1, false, stMatrix, 0)
            GLES20.glUniformMatrix4fv(oesCropMatrixLoc, 1, false, cropMatrix, 0)
            GLES20.glUniformMatrix4fv(oesColorMatLoc, 1, false, colorMatColMajor, 0)
            GLES20.glUniform4fv(oesColorOffsetLoc, 1, colorOffset, 0)
            GLES20.glUniform1f(oesDimLoc, dim)
            GLES20.glUniform1f(oesVignetteLoc, vignetteAlpha)
            GLES20.glUniform2f(oesResolutionLoc, width.toFloat(), height.toFloat())

            oesVertexBuffer.position(0)
            GLES20.glEnableVertexAttribArray(oesPosLoc)
            GLES20.glVertexAttribPointer(oesPosLoc, 2, GLES20.GL_FLOAT, false, 16, oesVertexBuffer)

            oesVertexBuffer.position(2)
            GLES20.glEnableVertexAttribArray(oesTexLoc)
            GLES20.glVertexAttribPointer(oesTexLoc, 2, GLES20.GL_FLOAT, false, 16, oesVertexBuffer)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(oesPosLoc)
            GLES20.glDisableVertexAttribArray(oesTexLoc)
        } else if (staticBgTexId != 0) {
            draw2dTextureQuad(
                tid = staticBgTexId,
                ndcLeft = -1f,
                ndcBottom = -1f,
                ndcRight = 1f,
                ndcTop = 1f,
                uvMatrix = kenBurnsUvMatrix,
            )
        }

        // Layers 2..5: Premultiplied alpha composite
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        if (behindBounds != null && behindBitmap != null && !behindBitmap.isRecycled) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, behindCardsTexId)
            if (!behindCardsAllocated) {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, behindBitmap, 0)
                behindCardsAllocated = true
            } else {
                GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, behindBitmap)
            }
            drawSubRectTexture(behindCardsTexId, behindBounds)
        }

        if (staticCutoutTexId != 0) {
            draw2dTextureQuad(
                tid = staticCutoutTexId,
                ndcLeft = -1f,
                ndcBottom = -1f,
                ndcRight = 1f,
                ndcTop = 1f,
                uvMatrix = kenBurnsUvMatrix,
            )
        }

        if (frontBounds != null && frontBitmap != null && !frontBitmap.isRecycled) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, frontCardsTexId)
            if (!frontCardsAllocated) {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, frontBitmap, 0)
                frontCardsAllocated = true
            } else {
                GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, frontBitmap)
            }
            drawSubRectTexture(frontCardsTexId, frontBounds)
        }

        if (staticOverlayTexId != 0) {
            draw2dTextureQuad(
                tid = staticOverlayTexId,
                ndcLeft = -1f,
                ndcBottom = -1f,
                ndcRight = 1f,
                ndcTop = 1f,
                uvMatrix = identityUvMatrix,
            )
        }

        GLES20.glDisable(GLES20.GL_BLEND)
        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, presentationTimeNs)
        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    private fun drawSubRectTexture(tid: Int, bounds: IntArray) {
        val ndcLeft = (bounds[0].toFloat() * invW) * 2f - 1f
        val ndcRight = (bounds[2].toFloat() * invW) * 2f - 1f
        val ndcTop = 1f - (bounds[1].toFloat() * invH) * 2f
        val ndcBottom = 1f - (bounds[3].toFloat() * invH) * 2f
        draw2dTextureQuad(tid, ndcLeft, ndcBottom, ndcRight, ndcTop, identityUvMatrix)
    }

    private fun draw2dTextureQuad(
        tid: Int,
        ndcLeft: Float,
        ndcBottom: Float,
        ndcRight: Float,
        ndcTop: Float,
        uvMatrix: FloatArray,
    ) {
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tid)
        GLES20.glUniform1i(texSamplerLoc, 0)
        GLES20.glUniform4f(posRectLoc, ndcLeft, ndcBottom, ndcRight, ndcTop)
        GLES20.glUniformMatrix4fv(uvMatrixLoc, 1, false, uvMatrix, 0)

        vertexBuffer.position(0)
        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)

        vertexBuffer.position(2)
        GLES20.glEnableVertexAttribArray(texLoc)
        GLES20.glVertexAttribPointer(texLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(posLoc)
        GLES20.glDisableVertexAttribArray(texLoc)
    }

    fun drawBitmapFrame(bitmap: Bitmap, presentationTimeNs: Long) {
        GLES20.glViewport(0, 0, width, height)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        if (!textureAllocated) {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            textureAllocated = true
        } else {
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap)
        }
        draw2dTextureQuad(textureId, -1f, -1f, 1f, 1f, identityUvMatrix)
        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, presentationTimeNs)
        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    fun release() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            runCatching {
                val delIds = intArrayOf(textureId, oesTextureId, staticBgTexId, staticCutoutTexId, staticOverlayTexId, behindCardsTexId, frontCardsTexId)
                    .filter { it != 0 }.toIntArray()
                if (delIds.isNotEmpty()) {
                    GLES20.glDeleteTextures(delIds.size, delIds, 0)
                }
                textureId = 0
                oesTextureId = 0
                staticBgTexId = 0
                staticCutoutTexId = 0
                staticOverlayTexId = 0
                behindCardsTexId = 0
                frontCardsTexId = 0
                if (program != 0) {
                    GLES20.glDeleteProgram(program)
                    program = 0
                }
                if (oesProgram != 0) {
                    GLES20.glDeleteProgram(oesProgram)
                    oesProgram = 0
                }
            }
            runCatching {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            }
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                runCatching { EGL14.eglDestroySurface(eglDisplay, eglSurface) }
                eglSurface = EGL14.EGL_NO_SURFACE
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                runCatching { EGL14.eglDestroyContext(eglDisplay, eglContext) }
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            GLES20.glDeleteShader(shader)
            error("GLES2 shader compilation failed")
        }
        return shader
    }

    companion object {
        private const val EGL_RECORDABLE_ANDROID = 0x3142

        // Interleaved (x, y, u, v): top-left (-1, 1) -> (0, 0), bottom-right (1, -1) -> (1, 1)
        private val QUAD_COORDS = floatArrayOf(
            -1f, 1f, 0f, 0f,
            1f, 1f, 1f, 0f,
            -1f, -1f, 0f, 1f,
            1f, -1f, 1f, 1f,
        )

        // Standard GL bottom-left (0,0) coords for SurfaceTexture OES UV transforms
        private val OES_QUAD_COORDS = floatArrayOf(
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f,
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
        )

        private const val VERTEX_SHADER = """
            attribute vec2 aPos;
            attribute vec2 aTex;
            uniform vec4 uPosRect;
            uniform mat4 uUvMatrix;
            varying vec2 vTex;
            void main() {
                vec2 t = aPos * 0.5 + 0.5;
                vec2 outPos = vec2(mix(uPosRect.x, uPosRect.z, t.x), mix(uPosRect.y, uPosRect.w, t.y));
                gl_Position = vec4(outPos, 0.0, 1.0);
                vTex = (uUvMatrix * vec4(aTex, 0.0, 1.0)).xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            varying vec2 vTex;
            uniform sampler2D uTex;
            void main() {
                gl_FragColor = texture2D(uTex, vTex);
            }
        """

        private const val OES_VERTEX_SHADER = """
            attribute vec2 aPos;
            attribute vec2 aTex;
            uniform mat4 uStMatrix;
            uniform mat4 uCropMatrix;
            varying vec2 vTex;
            varying vec2 vScreenUv;
            void main() {
                gl_Position = vec4(aPos, 0.0, 1.0);
                vTex = (uStMatrix * uCropMatrix * vec4(aTex, 0.0, 1.0)).xy;
                vScreenUv = aPos * 0.5 + 0.5;
            }
        """

        private const val OES_FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTex;
            varying vec2 vScreenUv;
            uniform samplerExternalOES uOesTex;
            uniform mat4 uColorMat;
            uniform vec4 uColorOffset;
            uniform float uDim;
            uniform float uVignette;
            uniform vec2 uResolution;
            void main() {
                vec4 src = texture2D(uOesTex, vTex);
                vec4 graded = clamp(uColorMat * src + uColorOffset, 0.0, 1.0);
                vec3 dimmed = mix(graded.rgb, vec3(6.0/255.0, 8.0/255.0, 12.0/255.0), uDim);
                vec2 px = vec2(vScreenUv.x * uResolution.x, (1.0 - vScreenUv.y) * uResolution.y);
                vec2 center = vec2(uResolution.x * 0.5, uResolution.y * 0.46);
                float radius = max(uResolution.x, uResolution.y) * 0.72;
                float dist = length(px - center) / radius;
                float vig = smoothstep(0.45, 1.0, dist) * uVignette;
                vec3 finalRgb = mix(dimmed, vec3(4.0/255.0, 4.0/255.0, 8.0/255.0), vig);
                gl_FragColor = vec4(finalRgb, 1.0);
            }
        """
    }
}
