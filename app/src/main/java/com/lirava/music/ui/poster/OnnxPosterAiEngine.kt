package com.lirava.music.ui.poster

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Tile descriptor for memory-safe overlapping Real-ESRGAN super-resolution on mobile GPUs/CPUs.
 */
data class SuperResTile(
    val srcX: Int,
    val srcY: Int,
    val srcW: Int,
    val srcH: Int,
    val padLeft: Int,
    val padTop: Int,
    val padRight: Int,
    val padBottom: Int,
) {
    val validSrcW: Int get() = (srcW - padLeft - padRight).coerceAtLeast(1)
    val validSrcH: Int get() = (srcH - padTop - padBottom).coerceAtLeast(1)
    val dstX: Int get() = srcX + padLeft
    val dstY: Int get() = srcY + padTop
}

/**
 * On-device ONNX Runtime neural backend for Lirava Poster Studio:
 * - MODNet Portrait Matting (`assets/poster/modnet_quantized.onnx`, Apache-2.0) for continuous
 *   hair-strand foreground alpha matting on both still photos and video frames.
 * - Real-ESRGAN (`assets/poster/realesr_general_x4v3.onnx`, BSD-3-Clause) tiled 4x neural
 *   super-resolution for photo HD Enhance (`ENHANCE` and `HD` modes).
 */
object OnnxPosterAiEngine {

    private const val MODNET_ASSET_PATH = "poster/modnet_quantized.onnx"
    private const val MODNET_CACHE_NAME = "modnet_quantized_v1.onnx"

    private const val ESRGAN_ASSET_PATH = "poster/realesr_general_x4v3.onnx"
    private const val ESRGAN_CACHE_NAME = "realesr_general_x4v3_v1.onnx"

    private const val ESRGAN_SCALE = 4

    private val modnetMutex = Mutex()
    private val esrganMutex = Mutex()
    private val sessionLock = Any()

    @Volatile
    private var ortEnv: OrtEnvironment? = null

    @Volatile
    private var modnetSession: OrtSession? = null

    @Volatile
    private var esrganSession: OrtSession? = null

    @Volatile
    private var cachedEnhanceKey: String? = null

    @Volatile
    private var cachedEnhanceBitmap: Bitmap? = null

    private fun getOrCreateEnv(): OrtEnvironment? {
        ortEnv?.let { return it }
        synchronized(sessionLock) {
            ortEnv?.let { return it }
            return runCatching { OrtEnvironment.getEnvironment() }.getOrNull()?.also { ortEnv = it }
        }
    }

    private fun ensureAssetExtracted(context: Context, assetPath: String, cacheFileName: String): File? {
        val dir = File(context.cacheDir, "poster_onnx_models").apply { mkdirs() }
        val target = File(dir, cacheFileName)
        if (target.isFile && target.length() > 65_536L) return target
        val tmp = File(dir, "$cacheFileName.tmp")
        return runCatching {
            context.assets.open(assetPath).use { input ->
                FileOutputStream(tmp).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            if (target.exists()) target.delete()
            if (tmp.renameTo(target)) target else tmp
        }.onFailure {
            tmp.delete()
        }.getOrNull()
    }

    private fun getOrCreateModnetSession(context: Context): OrtSession? {
        modnetSession?.let { return it }
        val env = getOrCreateEnv() ?: return null
        val modelFile = ensureAssetExtracted(context, MODNET_ASSET_PATH, MODNET_CACHE_NAME) ?: return null
        synchronized(sessionLock) {
            modnetSession?.let { return it }
            return runCatching {
                val opts = OrtSession.SessionOptions().apply {
                    val cores = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                    setIntraOpNumThreads(cores)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }
                env.createSession(modelFile.absolutePath, opts).also { modnetSession = it }
            }.getOrNull()
        }
    }

    private fun getOrCreateEsrganSession(context: Context): OrtSession? {
        esrganSession?.let { return it }
        val env = getOrCreateEnv() ?: return null
        val modelFile = ensureAssetExtracted(context, ESRGAN_ASSET_PATH, ESRGAN_CACHE_NAME) ?: return null
        synchronized(sessionLock) {
            esrganSession?.let { return it }
            return runCatching {
                val opts = OrtSession.SessionOptions().apply {
                    val cores = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                    setIntraOpNumThreads(cores)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }
                env.createSession(modelFile.absolutePath, opts).also { esrganSession = it }
            }.getOrNull()
        }
    }

    /**
     * Computes MODNet inference dimensions preserving aspect ratio with both width and height
     * divisible by 32 (required by MODNet's multi-branch pyramid encoder).
     */
    internal fun computeModnetInputSize(srcW: Int, srcH: Int, shortEdge: Int = 512): Pair<Int, Int> {
        val safeW = srcW.coerceAtLeast(32)
        val safeH = srcH.coerceAtLeast(32)
        val targetShort = shortEdge.coerceIn(256, 640)
        val scale = targetShort.toFloat() / min(safeW, safeH).toFloat()
        var rw = (safeW * scale).roundToInt()
        var rh = (safeH * scale).roundToInt()
        val maxSide = (targetShort * 1.75f).roundToInt().coerceAtMost(768)
        if (max(rw, rh) > maxSide) {
            val down = maxSide.toFloat() / max(rw, rh).toFloat()
            rw = (rw * down).roundToInt()
            rh = (rh * down).roundToInt()
        }
        val alignedW = (((rw + 16) / 32) * 32).coerceIn(256, 768)
        val alignedH = (((rh + 16) / 32) * 32).coerceIn(256, 768)
        return alignedW to alignedH
    }

    /**
     * Converts ARGB pixels into NCHW `[1, 3, H, W]` float tensor normalized to `[-1, 1]`
     * matching MODNet (`mean = 0.5, std = 0.5`).
     */
    internal fun rgbPixelsToModnetNchw(pixels: IntArray, width: Int, height: Int): FloatArray {
        val area = width * height
        val out = FloatArray(3 * area)
        val invHalf = 1f / 127.5f
        for (i in 0 until area) {
            val px = pixels[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            out[i] = r * invHalf - 1f
            out[area + i] = g * invHalf - 1f
            out[2 * area + i] = b * invHalf - 1f
        }
        return out
    }

    /**
     * Converts ARGB pixels into NCHW `[1, 3, H, W]` float tensor normalized to `[0, 1]`
     * matching Real-ESRGAN `realesr-general-x4v3`.
     */
    internal fun rgbPixelsToEsrganNchw(pixels: IntArray, width: Int, height: Int): FloatArray {
        val area = width * height
        val out = FloatArray(3 * area)
        val inv255 = 1f / 255f
        for (i in 0 until area) {
            val px = pixels[i]
            out[i] = ((px ushr 16) and 0xFF) * inv255
            out[area + i] = ((px ushr 8) and 0xFF) * inv255
            out[2 * area + i] = (px and 0xFF) * inv255
        }
        return out
    }

    /**
     * Converts Real-ESRGAN output tensor `[1, 3, outH, outW]` in `[0, 1]` back into ARGB pixels.
     */
    internal fun esrganNchwToArgbPixels(output: FloatArray, outW: Int, outH: Int): IntArray {
        val area = outW * outH
        val pixels = IntArray(area)
        if (output.size < 3 * area) return pixels
        for (i in 0 until area) {
            val r = (output[i].coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
            val g = (output[area + i].coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
            val b = (output[2 * area + i].coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return pixels
    }

    /**
     * Partitions an image of size ([width] x [height]) into overlapping tiles with padding [pad]
     * so Real-ESRGAN produces seamless edges with bounded peak RAM.
     */
    internal fun planSuperResTiles(
        width: Int,
        height: Int,
        tileSize: Int = 160,
        pad: Int = 12,
    ): List<SuperResTile> {
        if (width <= 0 || height <= 0) return emptyList()
        val safeTile = tileSize.coerceIn(64, 320)
        val safePad = pad.coerceIn(0, safeTile / 4)
        val tiles = ArrayList<SuperResTile>()
        var y = 0
        while (y < height) {
            val validH = min(safeTile, height - y)
            val srcY = (y - safePad).coerceAtLeast(0)
            val srcBottom = (y + validH + safePad).coerceAtMost(height)
            var x = 0
            while (x < width) {
                val validW = min(safeTile, width - x)
                val srcX = (x - safePad).coerceAtLeast(0)
                val srcRight = (x + validW + safePad).coerceAtMost(width)
                tiles += SuperResTile(
                    srcX = srcX,
                    srcY = srcY,
                    srcW = (srcRight - srcX).coerceAtLeast(1),
                    srcH = (srcBottom - srcY).coerceAtLeast(1),
                    padLeft = x - srcX,
                    padTop = y - srcY,
                    padRight = srcRight - (x + validW),
                    padBottom = srcBottom - (y + validH),
                )
                x += safeTile
            }
            y += safeTile
        }
        return tiles
    }

    /**
     * Runs MODNet ONNX portrait matting on [source] and returns a full-resolution ARGB cutout
     * bitmap refined with Joint Guided Filtering + Anti-Halo Color Decontamination.
     * Returns `null` if ONNX fails or no meaningful subject is detected.
     */
    suspend fun extractModnetCutout(
        context: Context,
        source: Bitmap,
        quality: PosterCutQuality = PosterCutQuality.PRECISE,
    ): Bitmap? = withContext(Dispatchers.Default) {
        if (source.isRecycled || source.width < 32 || source.height < 32) return@withContext null
        val env = getOrCreateEnv() ?: return@withContext null
        val session = getOrCreateModnetSession(context) ?: return@withContext null

        val (inW, inH) = computeModnetInputSize(source.width, source.height, quality.shortEdgePx)
        var resized: Bitmap? = null
        var ownedResized = false
        try {
            currentCoroutineContext().ensureActive()
            if (source.width == inW && source.height == inH) {
                resized = source
            } else {
                resized = Bitmap.createScaledBitmap(source, inW, inH, true)
                ownedResized = true
            }
            val pixels = IntArray(inW * inH)
            resized.getPixels(pixels, 0, inW, 0, 0, inW, inH)
            val nchw = rgbPixelsToModnetNchw(pixels, inW, inH)

            val alphaMatte = modnetMutex.withLock {
                currentCoroutineContext().ensureActive()
                val inputName = session.inputNames.firstOrNull() ?: "input"
                val shape = longArrayOf(1L, 3L, inH.toLong(), inW.toLong())
                OnnxTensor.createTensor(env, FloatBuffer.wrap(nchw), shape).use { inputTensor ->
                    session.run(mapOf(inputName to inputTensor)).use { results ->
                        val outTensor = results[0] as? OnnxTensor ?: return@withLock null
                        val buf = outTensor.floatBuffer ?: return@withLock null
                        val arr = FloatArray(inW * inH)
                        val count = min(arr.size, buf.remaining())
                        buf.get(arr, 0, count)
                        arr
                    }
                }
            } ?: return@withContext null

            var fgCount = 0
            for (v in alphaMatte) {
                if (v >= 0.45f) fgCount++
            }
            val ratio = fgCount.toFloat() / (inW * inH).toFloat().coerceAtLeast(1f)
            if (ratio < 0.012f || ratio > 0.988f) return@withContext null

            SubjectCutoutEngine.buildRefinedCutoutFromFloatMask(
                sourceBitmap = source,
                rawMask = alphaMatte,
                maskW = inW,
                maskH = inH,
                isContinuousMatte = true,
            )
        } catch (_: Throwable) {
            null
        } finally {
            if (ownedResized && resized != null && !resized.isRecycled) {
                runCatching { resized.recycle() }
            }
        }
    }

    /**
     * Runs tiled Real-ESRGAN `realesr-general-x4v3` neural super-resolution on [source].
     * - [PosterEnhanceLevel.ENHANCE]: Balanced neural enhancement (blends crisp SR detail cleanly
     *   up to 1920px long side).
     * - [PosterEnhanceLevel.HD]: Full QHD neural super-resolution up to 2560px long side.
     */
    suspend fun enhancePhotoWithRealEsrgan(
        context: Context,
        source: Bitmap,
        level: PosterEnhanceLevel,
        cacheKey: String? = null,
        onProgress: (Float) -> Unit = {},
    ): Bitmap? = withContext(Dispatchers.Default) {
        if (level == PosterEnhanceLevel.OFF || source.isRecycled || source.width < 32 || source.height < 32) {
            return@withContext null
        }

        val fullKey = cacheKey?.let { "$it|${level.name}|${source.width}x${source.height}" }
        if (fullKey != null && cachedEnhanceKey == fullKey) {
            val hit = cachedEnhanceBitmap
            if (hit != null && !hit.isRecycled) {
                onProgress(1f)
                return@withContext hit
            }
        }

        val env = getOrCreateEnv() ?: return@withContext null
        val session = getOrCreateEsrganSession(context) ?: return@withContext null

        val maxInputSide = when (level) {
            PosterEnhanceLevel.OFF -> return@withContext null
            PosterEnhanceLevel.ENHANCE -> 480
            PosterEnhanceLevel.HD -> 640
        }
        val targetMaxOut = when (level) {
            PosterEnhanceLevel.OFF -> return@withContext null
            PosterEnhanceLevel.ENHANCE -> 1920
            PosterEnhanceLevel.HD -> 2560
        }

        val longSide = max(source.width, source.height)
        val downScale = if (longSide > maxInputSide) maxInputSide.toFloat() / longSide.toFloat() else 1f
        val workW = (source.width * downScale).roundToInt().coerceAtLeast(32)
        val workH = (source.height * downScale).roundToInt().coerceAtLeast(32)

        var workBmp: Bitmap? = null
        var ownedWork = false
        var fullSrBmp: Bitmap? = null
        try {
            currentCoroutineContext().ensureActive()
            if (workW == source.width && workH == source.height) {
                workBmp = source
            } else {
                workBmp = Bitmap.createScaledBitmap(source, workW, workH, true)
                ownedWork = true
            }

            val outW = workW * ESRGAN_SCALE
            val outH = workH * ESRGAN_SCALE
            val tiles = planSuperResTiles(workW, workH, tileSize = 160, pad = 12)
            if (tiles.isEmpty()) return@withContext null

            val srOut = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            fullSrBmp = srOut
            val srCanvas = Canvas(srOut)
            val copyPaint = Paint(Paint.FILTER_BITMAP_FLAG)

            val inputName = session.inputNames.firstOrNull() ?: "input"
            esrganMutex.withLock {
                tiles.forEachIndexed { idx, tile ->
                    currentCoroutineContext().ensureActive()
                    val tilePixels = IntArray(tile.srcW * tile.srcH)
                    workBmp.getPixels(tilePixels, 0, tile.srcW, tile.srcX, tile.srcY, tile.srcW, tile.srcH)
                    val nchw = rgbPixelsToEsrganNchw(tilePixels, tile.srcW, tile.srcH)
                    val shape = longArrayOf(1L, 3L, tile.srcH.toLong(), tile.srcW.toLong())

                    val tileOutW = tile.srcW * ESRGAN_SCALE
                    val tileOutH = tile.srcH * ESRGAN_SCALE
                    val outFloats = OnnxTensor.createTensor(env, FloatBuffer.wrap(nchw), shape).use { inTensor ->
                        session.run(mapOf(inputName to inTensor)).use { res ->
                            val outTensor = res[0] as? OnnxTensor ?: return@use null
                            val fb = outTensor.floatBuffer ?: return@use null
                            val arr = FloatArray(3 * tileOutW * tileOutH)
                            val count = min(arr.size, fb.remaining())
                            fb.get(arr, 0, count)
                            arr
                        }
                    } ?: return@withLock

                    val argb = esrganNchwToArgbPixels(outFloats, tileOutW, tileOutH)
                    val tileBmp = Bitmap.createBitmap(argb, tileOutW, tileOutH, Bitmap.Config.ARGB_8888)
                    try {
                        val validL = tile.padLeft * ESRGAN_SCALE
                        val validT = tile.padTop * ESRGAN_SCALE
                        val validW = tile.validSrcW * ESRGAN_SCALE
                        val validH = tile.validSrcH * ESRGAN_SCALE
                        val srcRect = android.graphics.Rect(validL, validT, validL + validW, validT + validH)
                        val dstX = tile.dstX * ESRGAN_SCALE
                        val dstY = tile.dstY * ESRGAN_SCALE
                        val dstRect = android.graphics.Rect(dstX, dstY, dstX + validW, dstY + validH)
                        srCanvas.drawBitmap(tileBmp, srcRect, dstRect, copyPaint)
                    } finally {
                        tileBmp.recycle()
                    }
                    onProgress(((idx + 1).toFloat() / tiles.size.toFloat()).coerceIn(0f, 1f))
                }
            }

            // Cap final enhanced bitmap cleanly to targetMaxOut preserving aspect ratio
            val srLong = max(srOut.width, srOut.height)
            val finalBmp = if (srLong > targetMaxOut) {
                val s = targetMaxOut.toFloat() / srLong.toFloat()
                val fw = (srOut.width * s).roundToInt().coerceAtLeast(32)
                val fh = (srOut.height * s).roundToInt().coerceAtLeast(32)
                Bitmap.createScaledBitmap(srOut, fw, fh, true).also {
                    if (it !== srOut) {
                        srOut.recycle()
                        fullSrBmp = null
                    }
                }
            } else {
                fullSrBmp = null
                srOut
            }

            if (fullKey != null) {
                cachedEnhanceKey = fullKey
                cachedEnhanceBitmap = finalBmp
            }
            onProgress(1f)
            finalBmp
        } catch (_: Throwable) {
            fullSrBmp?.takeIf { !it.isRecycled }?.recycle()
            null
        } finally {
            if (ownedWork && workBmp != null && !workBmp.isRecycled) {
                runCatching { workBmp.recycle() }
            }
        }
    }
}
