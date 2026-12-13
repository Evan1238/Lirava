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
     * Primary neural foreground cutout entry point:
     * 1. Runs on-device ONNX Runtime **MODNet Portrait Matting** (Apache-2.0) for continuous
     *    hair-strand alpha matting at [quality] resolution (`FAST` 384px / `PRECISE` 512px).
     * 2. Refines edges with Joint Guided Filtering + Anti-Halo Edge Color Decontamination.
     * 3. Gracefully falls back to Google ML Kit Selfie Segmentation if ONNX is unavailable.
     */
    suspend fun extractForegroundSubject(
        context: Context,
        sourceBitmap: Bitmap,
        quality: PosterCutQuality = PosterCutQuality.PRECISE,
    ): Bitmap? {
        if (sourceBitmap.isRecycled || sourceBitmap.width <= 4 || sourceBitmap.height <= 4) {
            return null
        }
        val modnetResult = OnnxPosterAiEngine.extractModnetCutout(
            context = context,
            source = sourceBitmap,
            quality = quality,
        )
        if (modnetResult != null) return modnetResult
        return extractForegroundSubject(sourceBitmap)
    }

    /**
     * Fallback 4-stage ML Kit studio matting pipeline:
     * 1. High-detail 768px ML Kit Selfie Segmentation raw probability mask
     * 2. Morphological speckle removal & interior hole closing
     * 3. O(N) Edge-Aware Guided Image Filter (He et al.) at up to 1024px against source RGB edges
     * 4. Smootherstep anti-aliased alpha curve + anti-halo edge color decontamination
     */
    suspend fun extractForegroundSubject(sourceBitmap: Bitmap): Bitmap? = withContext(Dispatchers.Default) {
        if (sourceBitmap.isRecycled || sourceBitmap.width <= 4 || sourceBitmap.height <= 4) {
            return@withContext null
        }

        val segmenter = getOrCreateSegmenter() ?: return@withContext null
        var proxy: Bitmap? = null
        var ownedProxy = false

        try {
            val maxSide = max(sourceBitmap.width, sourceBitmap.height)
            if (maxSide > 768) {
                val scale = 768f / maxSide.toFloat()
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

            val rawTotal = mw * mh
            val rawProbs = FloatArray(rawTotal)
            val buffer = mask.buffer
            buffer.rewind()
            var foregroundCount = 0
            for (i in 0 until rawTotal) {
                val p = if (buffer.remaining() >= 4) buffer.float.coerceIn(0f, 1f) else 0f
                rawProbs[i] = p
                if (p > 0.52f) foregroundCount++
            }

            // Skip cutout on pure landscapes where < 2% person pixels were detected
            if (foregroundCount < rawTotal / 50) return@withContext null

            buildRefinedCutoutFromFloatMask(
                sourceBitmap = sourceBitmap,
                rawMask = rawProbs,
                maskW = mw,
                maskH = mh,
                isContinuousMatte = false,
            )
        } catch (_: Throwable) {
            null
        } finally {
            if (ownedProxy && proxy != null && proxy !== sourceBitmap) {
                runCatching { proxy.recycle() }
            }
        }
    }

    /**
     * Shared edge-aware guided matting & anti-halo color decontamination stage used by both
     * ONNX MODNet (`isContinuousMatte = true`, preserving delicate wispy hair transparency)
     * and ML Kit Selfie Segmentation (`isContinuousMatte = false`).
     */
    internal fun buildRefinedCutoutFromFloatMask(
        sourceBitmap: Bitmap,
        rawMask: FloatArray,
        maskW: Int,
        maskH: Int,
        isContinuousMatte: Boolean,
    ): Bitmap? {
        if (sourceBitmap.isRecycled || maskW <= 0 || maskH <= 0 || rawMask.size < maskW * maskH) return null
        var guideBmp: Bitmap? = null
        var ownedGuide = false
        var alphaMask: Bitmap? = null
        return try {
            val cleanedProbs = if (isContinuousMatte) {
                rawMask
            } else {
                cleanProbabilityMask(rawMask, maskW, maskH)
            }

            val maxSide = max(sourceBitmap.width, sourceBitmap.height)
            val matteMaxSide = 1024
            val gw: Int
            val gh: Int
            if (maxSide > matteMaxSide) {
                val scale = matteMaxSide.toFloat() / maxSide.toFloat()
                gw = (sourceBitmap.width * scale).roundToInt().coerceAtLeast(maskW)
                gh = (sourceBitmap.height * scale).roundToInt().coerceAtLeast(maskH)
                guideBmp = Bitmap.createScaledBitmap(sourceBitmap, gw, gh, true)
                ownedGuide = guideBmp !== sourceBitmap
            } else {
                gw = sourceBitmap.width
                gh = sourceBitmap.height
                guideBmp = if (sourceBitmap.config == Bitmap.Config.ARGB_8888) {
                    sourceBitmap
                } else {
                    sourceBitmap.copy(Bitmap.Config.ARGB_8888, false).also { ownedGuide = true }
                }
            }

            val guidePixels = IntArray(gw * gh)
            guideBmp!!.getPixels(guidePixels, 0, gw, 0, 0, gw, gh)

            val guideLuma = FloatArray(gw * gh) { idx ->
                val px = guidePixels[idx]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            }
            val upsampledRough = bilinearUpsampleMask(cleanedProbs, maskW, maskH, gw, gh)
            val guidedRadius = if (isContinuousMatte) {
                (max(gw, gh) / 220).coerceIn(3, 5)
            } else {
                (max(gw, gh) / 140).coerceIn(4, 8)
            }
            val guidedEps = if (isContinuousMatte) 0.0016f else 0.0022f
            val guidedProbs = applyGuidedFilterMatte(
                guideLuma = guideLuma,
                roughAlpha = upsampledRough,
                width = gw,
                height = gh,
                radius = guidedRadius,
                eps = guidedEps,
            )
            // For continuous MODNet mattes, blend 65% guided snap + 35% direct MODNet matte
            // to preserve translucent hair strands while sharpening hard clothing/shoulder contours.
            val finalProbs = if (isContinuousMatte) {
                FloatArray(gw * gh) { i ->
                    (guidedProbs[i] * 0.65f + upsampledRough[i] * 0.35f).coerceIn(0f, 1f)
                }
            } else {
                guidedProbs
            }

            if (gw == sourceBitmap.width && gh == sourceBitmap.height) {
                for (i in guidePixels.indices) {
                    val alpha = if (isContinuousMatte) {
                        refineContinuousMatteCurve(finalProbs[i])
                    } else {
                        refineAlphaCurve(finalProbs[i])
                    }
                    guidePixels[i] = (alpha shl 24) or (guidePixels[i] and 0x00FFFFFF)
                }
                decontaminateEdgeColors(guidePixels, gw, gh)
                return Bitmap.createBitmap(guidePixels, gw, gh, Bitmap.Config.ARGB_8888)
            }

            val maskColors = IntArray(gw * gh) { i ->
                val alpha = if (isContinuousMatte) {
                    refineContinuousMatteCurve(finalProbs[i])
                } else {
                    refineAlphaCurve(finalProbs[i])
                }
                (alpha shl 24) or 0x00FFFFFF
            }
            alphaMask = Bitmap.createBitmap(maskColors, gw, gh, Bitmap.Config.ARGB_8888)
            val cutout = Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(cutout)
            canvas.drawBitmap(sourceBitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG))
            val dstInPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            }
            val srcRect = android.graphics.Rect(0, 0, gw, gh)
            val dstRect = android.graphics.Rect(0, 0, sourceBitmap.width, sourceBitmap.height)
            canvas.drawBitmap(alphaMask, srcRect, dstRect, dstInPaint)
            decontaminateBitmapEdgesInPlace(cutout)
            cutout
        } catch (_: Throwable) {
            null
        } finally {
            if (ownedGuide && guideBmp != null && guideBmp !== sourceBitmap) {
                runCatching { guideBmp.recycle() }
            }
            if (alphaMask != null) {
                runCatching { alphaMask.recycle() }
            }
        }
    }

    /**
     * Hair-preserving alpha response for continuous MODNet alpha mattes:
     * crushes background haze (< 0.05) and solidifies dense interior (> 0.94) while keeping
     * linear-smooth translucent hair/fur edges intact.
     */
    internal fun refineContinuousMatteCurve(matte: Float): Int {
        val norm = ((matte - 0.05f) / 0.89f).coerceIn(0f, 1f)
        // Mild S-curve blend (70% linear + 30% smoothstep) preserves wispy strands
        val smooth = norm * norm * (3f - 2f * norm)
        val blended = norm * 0.70f + smooth * 0.30f
        return (blended * 255f + 0.5f).toInt().coerceIn(0, 255)
    }

    /**
     * Removes isolated stray background speckles and closes single-pixel interior holes
     * on the raw ML Kit probability map before guided upsampling.
     */
    internal fun cleanProbabilityMask(probs: FloatArray, width: Int, height: Int): FloatArray {
        if (width < 3 || height < 3 || probs.size < width * height) return probs.copyOf()
        val out = probs.copyOf()
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val c = probs[idx]
                var highNeighbors = 0
                var solidNeighbors = 0
                var sum = 0f
                for (dy in -1..1) {
                    val nRow = (y + dy) * width
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val v = probs[nRow + x + dx]
                        sum += v
                        if (v >= 0.48f) highNeighbors++
                        if (v >= 0.72f) solidNeighbors++
                    }
                }
                out[idx] = when {
                    c < 0.65f && highNeighbors <= 2 -> c * 0.2f
                    c > 0.22f && solidNeighbors >= 6 -> max(c, (sum / 8f))
                    else -> c
                }
            }
        }
        return out
    }

    /**
     * Fast O(N) Edge-Aware Guided Image Filter (He et al.) using separable sliding-window box sums.
     * Snaps a coarse segmentation matte onto crisp luminance edges of the source photo.
     */
    internal fun applyGuidedFilterMatte(
        guideLuma: FloatArray,
        roughAlpha: FloatArray,
        width: Int,
        height: Int,
        radius: Int = 6,
        eps: Float = 0.0022f,
    ): FloatArray {
        val n = width * height
        if (n <= 0 || guideLuma.size < n || roughAlpha.size < n) return roughAlpha.copyOf()
        val r = radius.coerceIn(1, 16)
        val scratch = FloatArray(n)

        val meanI = boxFilterSeparable(guideLuma, width, height, r, scratch)
        val meanP = boxFilterSeparable(roughAlpha, width, height, r, scratch)

        val ip = FloatArray(n) { guideLuma[it] * roughAlpha[it] }
        val meanIp = boxFilterSeparable(ip, width, height, r, scratch)

        val ii = FloatArray(n) { guideLuma[it] * guideLuma[it] }
        val meanIi = boxFilterSeparable(ii, width, height, r, scratch)

        val a = FloatArray(n)
        val b = FloatArray(n)
        val safeEps = eps.coerceAtLeast(1e-5f)
        for (i in 0 until n) {
            val varI = (meanIi[i] - meanI[i] * meanI[i]).coerceAtLeast(0f)
            val covIp = meanIp[i] - meanI[i] * meanP[i]
            val ai = covIp / (varI + safeEps)
            a[i] = ai
            b[i] = meanP[i] - ai * meanI[i]
        }

        val meanA = boxFilterSeparable(a, width, height, r, scratch)
        val meanB = boxFilterSeparable(b, width, height, r, scratch)
        return FloatArray(n) { i ->
            (meanA[i] * guideLuma[i] + meanB[i]).coerceIn(0f, 1f)
        }
    }

    private fun boxFilterSeparable(
        src: FloatArray,
        width: Int,
        height: Int,
        radius: Int,
        horizScratch: FloatArray,
    ): FloatArray {
        val dst = FloatArray(width * height)
        // Horizontal sliding sum
        for (y in 0 until height) {
            val row = y * width
            var sum = 0f
            var count = 0
            val initEnd = minOf(radius, width - 1)
            for (x in 0..initEnd) {
                sum += src[row + x]
                count++
            }
            for (x in 0 until width) {
                horizScratch[row + x] = sum / count.toFloat()
                val addIdx = x + radius + 1
                if (addIdx < width) {
                    sum += src[row + addIdx]
                    count++
                }
                val remIdx = x - radius
                if (remIdx >= 0) {
                    sum -= src[row + remIdx]
                    count--
                }
            }
        }
        // Vertical sliding sum
        for (x in 0 until width) {
            var sum = 0f
            var count = 0
            val initEnd = minOf(radius, height - 1)
            for (y in 0..initEnd) {
                sum += horizScratch[y * width + x]
                count++
            }
            for (y in 0 until height) {
                dst[y * width + x] = sum / count.toFloat()
                val addY = y + radius + 1
                if (addY < height) {
                    sum += horizScratch[addY * width + x]
                    count++
                }
                val remY = y - radius
                if (remY >= 0) {
                    sum -= horizScratch[remY * width + x]
                    count--
                }
            }
        }
        return dst
    }

    private fun bilinearUpsampleMask(
        src: FloatArray,
        sw: Int,
        sh: Int,
        dw: Int,
        dh: Int,
    ): FloatArray {
        if (sw == dw && sh == dh) return src.copyOf()
        val out = FloatArray(dw * dh)
        val scaleX = if (dw > 1) (sw - 1).toFloat() / (dw - 1).toFloat() else 0f
        val scaleY = if (dh > 1) (sh - 1).toFloat() / (dh - 1).toFloat() else 0f
        for (y in 0 until dh) {
            val fy = y * scaleY
            val y0 = fy.toInt().coerceIn(0, sh - 1)
            val y1 = (y0 + 1).coerceAtMost(sh - 1)
            val ty = fy - y0
            val row0 = y0 * sw
            val row1 = y1 * sw
            val dstRow = y * dw
            for (x in 0 until dw) {
                val fx = x * scaleX
                val x0 = fx.toInt().coerceIn(0, sw - 1)
                val x1 = (x0 + 1).coerceAtMost(sw - 1)
                val tx = fx - x0
                val top = src[row0 + x0] * (1f - tx) + src[row0 + x1] * tx
                val bot = src[row1 + x0] * (1f - tx) + src[row1 + x1] * tx
                out[dstRow + x] = top * (1f - ty) + bot * ty
            }
        }
        return out
    }

    internal fun refineAlphaCurve(prob: Float): Int {
        val low = 0.26f
        val high = 0.80f
        val norm = ((prob - low) / (high - low)).coerceIn(0f, 1f)
        // 5th-order smootherstep for crisp anti-aliased edge without jaggedness
        val smooth = norm * norm * norm * (norm * (norm * 6f - 15f) + 10f)
        return (smooth * 255f + 0.5f).toInt().coerceIn(0, 255)
    }

    /**
     * Eliminates bright/colored background halos on semi-transparent boundary pixels
     * by pulling pure foreground RGB from nearby opaque interior pixels (`alpha >= 235`).
     */
    internal fun decontaminateEdgeColors(argb: IntArray, width: Int, height: Int) {
        if (width < 5 || height < 5 || argb.size < width * height) return
        val snapshot = argb.copyOf()
        for (y in 2 until height - 2) {
            val row = y * width
            for (x in 2 until width - 2) {
                val idx = row + x
                val px = snapshot[idx]
                val a = (px ushr 24) and 0xFF
                if (a !in 2..244) continue

                var sumR = 0
                var sumG = 0
                var sumB = 0
                var count = 0
                for (dy in -2..2) {
                    val nRow = (y + dy) * width
                    for (dx in -2..2) {
                        val npx = snapshot[nRow + x + dx]
                        val na = (npx ushr 24) and 0xFF
                        if (na >= 235) {
                            sumR += (npx ushr 16) and 0xFF
                            sumG += (npx ushr 8) and 0xFF
                            sumB += npx and 0xFF
                            count++
                        }
                    }
                }
                if (count > 0) {
                    val fgR = sumR / count
                    val fgG = sumG / count
                    val fgB = sumB / count
                    val curR = (px ushr 16) and 0xFF
                    val curG = (px ushr 8) and 0xFF
                    val curB = px and 0xFF
                    // Stronger pull toward pure foreground RGB as alpha gets thinner
                    val pull = (1f - a / 255f).coerceIn(0.25f, 0.92f)
                    val outR = (curR + ((fgR - curR) * pull)).roundToInt().coerceIn(0, 255)
                    val outG = (curG + ((fgG - curG) * pull)).roundToInt().coerceIn(0, 255)
                    val outB = (curB + ((fgB - curB) * pull)).roundToInt().coerceIn(0, 255)
                    argb[idx] = (a shl 24) or (outR shl 16) or (outG shl 8) or outB
                }
            }
        }
    }

    private fun decontaminateBitmapEdgesInPlace(bitmap: Bitmap) {
        if (!bitmap.isMutable || bitmap.width < 5 || bitmap.height < 5) return
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        decontaminateEdgeColors(pixels, w, h)
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /**
     * Transfers the refined alpha mask from a preview-resolution [cachedCutout] onto a full-resolution
     * [highResSource] via `DST_IN` and cleans boundary color halos so QHD exports stay crisp.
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
            decontaminateBitmapEdgesInPlace(out)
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
