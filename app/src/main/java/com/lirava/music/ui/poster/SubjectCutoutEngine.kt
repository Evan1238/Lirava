package com.lirava.music.ui.poster

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.SegmentationMask
import com.google.mlkit.vision.segmentation.Segmenter
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Crash-proof Image/Video loader (stream-based bounded downsampling + EXIF auto-rotation)
 * and fast offline ML Kit Selfie Segmentation engine for 3D Depth Story Posters.
 */
object SubjectCutoutEngine {

    private val segmenterMutex = Mutex()
    private val segmenterLock = Any()

    @Volatile
    private var cachedSegmenter: Segmenter? = null

    private fun getOrCreateSegmenter(): Segmenter? {
        cachedSegmenter?.let { return it }
        synchronized(segmenterLock) {
            cachedSegmenter?.let { return it }
            return runCatching {
                val options = SelfieSegmenterOptions.Builder()
                    .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                    .enableRawSizeMask()
                    .build()
                Segmentation.getClient(options).also { cachedSegmenter = it }
            }.getOrNull()
        }
    }

    /**
     * Computes power-of-two `inSampleSize` while preserving enough pixels so the decoded image
     * is never upscaled when drawn onto a canvas of longest dimension [targetMaxDim].
     */
    internal fun computeSampleSize(rawWidth: Int, rawHeight: Int, targetMaxDim: Int): Int {
        val rawMax = max(rawWidth, rawHeight).coerceAtLeast(1)
        val safeTarget = targetMaxDim.coerceAtLeast(64)
        var sample = 1
        while (rawMax / (sample * 2) >= safeTarget) {
            sample *= 2
        }
        return sample
    }

    /**
     * Computes center-crop-aware decoded dimensions for an oriented image of size ([orientedW] x [orientedH])
     * targeting a canvas of ([targetW] x [targetH]). Unlike a single-axis `maxDim` cap, this preserves
     * vertical detail on landscape photos cropped into 9:16 portrait posters (and vice versa) while staying
     * within [maxLongSide] pixels to prevent OOM on 48MP/108MP photos.
     */
    internal fun computeCenterCropTargetBounds(
        orientedW: Int,
        orientedH: Int,
        targetW: Int,
        targetH: Int,
        maxLongSide: Int = 3840,
    ): Pair<Int, Int> {
        if (orientedW <= 0 || orientedH <= 0) return targetW.coerceAtLeast(64) to targetH.coerceAtLeast(64)
        val safeTargetW = targetW.coerceAtLeast(64)
        val safeTargetH = targetH.coerceAtLeast(64)
        val safeMax = maxLongSide.coerceAtLeast(max(safeTargetW, safeTargetH))
        // Minimum scale so center-crop covers (targetW, targetH) without upscaling
        val minCoverScale = max(safeTargetW.toFloat() / orientedW.toFloat(), safeTargetH.toFloat() / orientedH.toFloat())
            .coerceAtMost(1f)
        val longSideCapScale = (safeMax.toFloat() / max(orientedW, orientedH).toFloat()).coerceAtMost(1f)
        val finalScale = minOf(minCoverScale, longSideCapScale).coerceAtMost(1f)
        val outW = (orientedW * finalScale).roundToInt().coerceAtLeast(1)
        val outH = (orientedH * finalScale).roundToInt().coerceAtLeast(1)
        return outW to outH
    }

    /**
     * Computes power-of-two `inSampleSize` so the center-cropped decode stays >= ([targetW] x [targetH])
     * after EXIF rotation, preventing blurry 1.5x-2x upscaling on landscape-to-portrait crops.
     */
    internal fun computeSampleSizeForCanvas(
        rawWidth: Int,
        rawHeight: Int,
        targetWidth: Int,
        targetHeight: Int,
        swapsAxes: Boolean = false,
        maxLongSide: Int = 3840,
    ): Int {
        if (rawWidth <= 0 || rawHeight <= 0) return 1
        val orientedW = if (swapsAxes) rawHeight else rawWidth
        val orientedH = if (swapsAxes) rawWidth else rawHeight
        val (desiredW, desiredH) = computeCenterCropTargetBounds(
            orientedW = orientedW,
            orientedH = orientedH,
            targetW = targetWidth,
            targetH = targetHeight,
            maxLongSide = maxLongSide,
        )
        var sample = 1
        while ((orientedW / (sample * 2)) >= desiredW && (orientedH / (sample * 2)) >= desiredH) {
            sample *= 2
        }
        return sample
    }

    private fun orientationSwapsAxes(orientation: Int): Boolean = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90,
        ExifInterface.ORIENTATION_ROTATE_270,
        ExifInterface.ORIENTATION_TRANSPOSE,
        ExifInterface.ORIENTATION_TRANSVERSE -> true
        else -> false
    }

    /**
     * Upgrades known streaming thumbnail URLs (Google/YouTube Music, JioSaavn) to high-resolution
     * variants so exported poster album art stays razor-sharp.
     */
    fun upgradeArtworkUrlForHighRes(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return trimmed
        if (trimmed.contains("googleusercontent.com", ignoreCase = true) ||
            trimmed.contains("ggpht.com", ignoreCase = true)
        ) {
            val upgraded = trimmed.replace(Regex("""=w\d+-h\d+[^&\s]*"""), "=w1200-h1200-l90-rj")
            if (upgraded != trimmed) return upgraded
            val sUpgraded = trimmed.replace(Regex("""=s\d+[^&\s]*"""), "=s1200")
            if (sUpgraded != trimmed) return sUpgraded
        }
        if (trimmed.contains("saavncdn.com", ignoreCase = true)) {
            return trimmed
                .replace("-50x50.", "-500x500.")
                .replace("-150x150.", "-500x500.")
                .replace("150x150", "500x500")
        }
        return trimmed
    }

    /**
     * Safely decodes a `content://` or `file://` media URI into a bounded, EXIF-rotated
     * `ARGB_8888` Bitmap without slurping 48MP/108MP camera photos into raw byte arrays.
     */
    suspend fun decodeSafeOrientedBitmap(
        context: Context,
        uri: Uri,
        maxDim: Int = 1440,
    ): Bitmap? = decodeSafeOrientedBitmapInternal(
        context = context,
        uri = uri,
        targetW = null,
        targetH = null,
        maxDim = maxDim,
    )

    /**
     * Center-crop-aware variant that preserves full vertical detail on landscape photos placed
     * onto portrait canvases (and vice versa) up to [maxLongSide] px.
     */
    suspend fun decodeSafeOrientedBitmapForCanvas(
        context: Context,
        uri: Uri,
        targetWidth: Int,
        targetHeight: Int,
        maxLongSide: Int = 3840,
    ): Bitmap? = decodeSafeOrientedBitmapInternal(
        context = context,
        uri = uri,
        targetW = targetWidth,
        targetH = targetHeight,
        maxDim = maxLongSide,
    )

    private suspend fun decodeSafeOrientedBitmapInternal(
        context: Context,
        uri: Uri,
        targetW: Int?,
        targetH: Int?,
        maxDim: Int,
    ): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val isFile = uri.scheme.equals("file", ignoreCase = true)
            val filePath = if (isFile) uri.path?.takeIf { File(it).isFile } else null

            // Pass 1: Bounds & EXIF orientation via lightweight streams (zero full-file byte copy)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val boundsOk = if (filePath != null) {
                BitmapFactory.decodeFile(filePath, bounds)
                bounds.outWidth > 0 && bounds.outHeight > 0
            } else {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                    bounds.outWidth > 0 && bounds.outHeight > 0
                } == true
            }

            if (boundsOk) {
                val orientation = runCatching {
                    if (filePath != null) {
                        ExifInterface(filePath).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL,
                        )
                    } else {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            ExifInterface(stream).getAttributeInt(
                                ExifInterface.TAG_ORIENTATION,
                                ExifInterface.ORIENTATION_NORMAL,
                            )
                        } ?: ExifInterface.ORIENTATION_NORMAL
                    }
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

                val sample = if (targetW != null && targetH != null) {
                    computeSampleSizeForCanvas(
                        rawWidth = bounds.outWidth,
                        rawHeight = bounds.outHeight,
                        targetWidth = targetW,
                        targetHeight = targetH,
                        swapsAxes = orientationSwapsAxes(orientation),
                        maxLongSide = maxDim,
                    )
                } else {
                    computeSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val rawBitmap = if (filePath != null) {
                    BitmapFactory.decodeFile(filePath, decodeOpts)
                } else {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, decodeOpts)
                    }
                }
                if (rawBitmap != null) {
                    return@withContext finalizeOrientedBitmap(rawBitmap, orientation, targetW, targetH, maxDim)
                }
            }

            // Fallback for single-read ephemeral ContentProviders
            val bytes = when {
                filePath != null -> File(filePath).readBytes()
                else -> context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            } ?: return@withContext null
            if (bytes.isEmpty()) return@withContext null

            val fbBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, fbBounds)
            val orientation = runCatching {
                bytes.inputStream().use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                }
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val sample = if (targetW != null && targetH != null) {
                computeSampleSizeForCanvas(
                    rawWidth = fbBounds.outWidth,
                    rawHeight = fbBounds.outHeight,
                    targetWidth = targetW,
                    targetHeight = targetH,
                    swapsAxes = orientationSwapsAxes(orientation),
                    maxLongSide = maxDim,
                )
            } else {
                computeSampleSize(fbBounds.outWidth, fbBounds.outHeight, maxDim)
            }
            val fbOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val rawBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, fbOpts)
                ?: return@withContext null

            finalizeOrientedBitmap(rawBitmap, orientation, targetW, targetH, maxDim)
        } catch (_: Throwable) {
            null
        }
    }

    private fun finalizeOrientedBitmap(
        rawBitmap: Bitmap,
        orientation: Int,
        targetW: Int?,
        targetH: Int?,
        maxDim: Int,
    ): Bitmap {
        val matrix = exifToMatrix(orientation)
        val rotated = if (matrix.isIdentity) {
            rawBitmap
        } else {
            Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true).also {
                if (it !== rawBitmap) rawBitmap.recycle()
            }
        }
        val bounded = if (targetW != null && targetH != null) {
            val (wantW, wantH) = computeCenterCropTargetBounds(
                orientedW = rotated.width,
                orientedH = rotated.height,
                targetW = targetW,
                targetH = targetH,
                maxLongSide = maxDim,
            )
            if (rotated.width > (wantW * 1.15f).roundToInt() || rotated.height > (wantH * 1.15f).roundToInt()) {
                Bitmap.createScaledBitmap(rotated, wantW, wantH, true).also {
                    if (it !== rotated) rotated.recycle()
                }
            } else {
                downscaleIfNeeded(rotated, maxDim)
            }
        } else {
            downscaleIfNeeded(rotated, (maxDim * 1.15f).roundToInt().coerceAtLeast(maxDim))
        }
        return if (bounded.config != Bitmap.Config.ARGB_8888) {
            bounded.copy(Bitmap.Config.ARGB_8888, false).also {
                if (it !== bounded) bounded.recycle()
            }
        } else {
            bounded
        }
    }

    /**
     * Runs offline ML Kit Selfie Segmentation using a reused segmenter and raw 256x256 mask
     * for ~4x faster processing, then composites the feathered alpha mask back onto [sourceBitmap]
     * via `DST_IN` so full source sharpness is preserved.
     */
    suspend fun extractForegroundSubject(sourceBitmap: Bitmap): Bitmap? = withContext(Dispatchers.Default) {
        if (sourceBitmap.isRecycled || sourceBitmap.width <= 4 || sourceBitmap.height <= 4) {
            return@withContext null
        }

        val segmenter = getOrCreateSegmenter() ?: return@withContext null
        var proxy: Bitmap? = null
        var ownedProxy = false
        var alphaMask: Bitmap? = null

        try {
            val maxSide = max(sourceBitmap.width, sourceBitmap.height)
            if (maxSide > 512) {
                val scale = 512f / maxSide.toFloat()
                val pw = (sourceBitmap.width * scale).roundToInt().coerceAtLeast(32)
                val ph = (sourceBitmap.height * scale).roundToInt().coerceAtLeast(32)
                proxy = Bitmap.createScaledBitmap(sourceBitmap, pw, ph, true)
                ownedProxy = proxy !== sourceBitmap
            } else if (sourceBitmap.config != Bitmap.Config.ARGB_8888) {
                proxy = sourceBitmap.copy(Bitmap.Config.ARGB_8888, false)
                ownedProxy = proxy !== sourceBitmap
            } else {
                proxy = sourceBitmap
            }

            val segInput = proxy ?: return@withContext null
            val input = InputImage.fromBitmap(segInput, 0)

            val mask: SegmentationMask = segmenterMutex.withLock {
                suspendCancellableCoroutine<SegmentationMask?> { cont ->
                    segmenter.process(input)
                        .addOnSuccessListener { result ->
                            if (cont.isActive) cont.resume(result)
                        }
                        .addOnFailureListener {
                            if (cont.isActive) cont.resume(null)
                        }
                }
            } ?: return@withContext null

            val mw = mask.width
            val mh = mask.height
            if (mw <= 0 || mh <= 0) return@withContext null

            val total = mw * mh
            val maskColors = IntArray(total)
            val buffer = mask.buffer
            buffer.rewind()
            var foregroundCount = 0

            val lowThresh = 0.40f
            val invSpan = 1f / (0.78f - lowThresh)
            for (i in 0 until total) {
                val fgConfidence = if (buffer.remaining() >= 4) buffer.float else 0f
                val norm = ((fgConfidence - lowThresh) * invSpan).coerceIn(0f, 1f)
                val smooth = norm * norm * (3f - 2f * norm)
                val alpha = (smooth * 255f + 0.5f).toInt().coerceIn(0, 255)
                if (alpha > 110) foregroundCount++
                maskColors[i] = (alpha shl 24) or 0x00FFFFFF
            }

            // Skip cutout on pure landscapes where < 2% person pixels were detected
            if (foregroundCount < total / 50) return@withContext null

            // Draw the 256x256 feathered alpha mask directly with bilinear filtering (saves 14.7MB RAM vs createScaledBitmap)
            alphaMask = Bitmap.createBitmap(maskColors, mw, mh, Bitmap.Config.ARGB_8888)
            val cutout = Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(cutout)
            canvas.drawBitmap(sourceBitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG))
            val dstInPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            }
            val srcRect = android.graphics.Rect(0, 0, mw, mh)
            val dstRect = android.graphics.Rect(0, 0, sourceBitmap.width, sourceBitmap.height)
            canvas.drawBitmap(alphaMask, srcRect, dstRect, dstInPaint)
            cutout
        } catch (_: Throwable) {
            null
        } finally {
            if (ownedProxy && proxy != null && proxy !== sourceBitmap) {
                runCatching { proxy.recycle() }
            }
            if (alphaMask != null) {
                runCatching { alphaMask.recycle() }
            }
        }
    }

    /**
     * Transfers the alpha mask from a preview-resolution [cachedCutout] onto a full-resolution
     * [highResSource] via `DST_IN` in ~8ms, avoiding both ML Kit re-inference and blurry RGB upscaling.
     */
    fun reapplyAlphaMask(highResSource: Bitmap, cachedCutout: Bitmap): Bitmap? {
        if (highResSource.isRecycled || cachedCutout.isRecycled) return null
        if (highResSource.width <= 0 || highResSource.height <= 0) return null
        return runCatching {
            val out = Bitmap.createBitmap(highResSource.width, highResSource.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawBitmap(highResSource, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG))
            val dstInPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            }
            val srcRect = android.graphics.Rect(0, 0, cachedCutout.width, cachedCutout.height)
            val dstRect = android.graphics.Rect(0, 0, highResSource.width, highResSource.height)
            canvas.drawBitmap(cachedCutout, srcRect, dstRect, dstInPaint)
            out
        }.getOrNull()
    }

    suspend fun extractVideoFrame(
        context: Context,
        uri: Uri,
        timeUs: Long = 400_000L,
        maxDim: Int = 1440,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            extractScaledFrame(retriever, timeUs.coerceAtLeast(0L), maxDim, exact = false)
                ?: extractScaledFrame(retriever, 0L, maxDim, exact = false)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun extractVideoPreviewFrames(
        context: Context,
        uri: Uri,
        frameCount: Int = 8,
        maxDim: Int = 640,
        exact: Boolean = false,
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Bitmap>()
        try {
            retriever.setDataSource(context, uri)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceIn(1_000L, 12_000L) ?: 4_000L
            val count = frameCount.coerceIn(2, 12)
            for (i in 0 until count) {
                currentCoroutineContext().ensureActive()
                val timeUs = (i.toLong() * durMs * 1000L) / count.coerceAtLeast(1)
                val frame = extractScaledFrame(retriever, timeUs, maxDim, exact = exact)
                    ?: if (exact) extractScaledFrame(retriever, timeUs, maxDim, exact = false) else null
                if (frame != null) {
                    frames += frame
                }
            }
            frames
        } catch (t: Throwable) {
            frames.forEach { if (!it.isRecycled) it.recycle() }
            if (t is kotlinx.coroutines.CancellationException) throw t
            emptyList()
        } finally {
            runCatching { retriever.release() }
        }
    }

    internal fun extractScaledFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        maxDim: Int,
        exact: Boolean,
    ): Bitmap? {
        val option = if (exact) {
            MediaMetadataRetriever.OPTION_CLOSEST
        } else {
            MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        }
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                retriever.getScaledFrameAtTime(timeUs, option, maxDim, maxDim)
            }.getOrNull() ?: retriever.getFrameAtTime(timeUs, option)
        } else {
            retriever.getFrameAtTime(timeUs, option)
        } ?: return null
        return downscaleIfNeeded(raw, maxDim)
    }

    suspend fun getVideoDurationMs(context: Context, uri: Uri): Long = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 5_000L
        } catch (_: Throwable) {
            5_000L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun downscaleIfNeeded(bmp: Bitmap, maxDim: Int): Bitmap {
        val m = max(bmp.width, bmp.height)
        if (m <= maxDim) return bmp
        val s = maxDim.toFloat() / m.toFloat()
        val nw = (bmp.width * s).roundToInt().coerceAtLeast(1)
        val nh = (bmp.height * s).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bmp, nw, nh, true).also {
            if (it !== bmp) bmp.recycle()
        }
    }

    private fun exifToMatrix(orientation: Int): Matrix = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                postRotate(90f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                postRotate(270f)
                postScale(-1f, 1f)
            }
        }
    }
}
