package com.lirava.music.ui.poster

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.palette.graphics.Palette
import com.lirava.music.designsystem.components.ArtworkMeshPalette
import com.lirava.music.designsystem.theme.LiravaEmojiFonts
import com.lirava.music.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

data class PosterRenderAssets(
    val backgroundBitmap: Bitmap?,
    val blurredBackgroundBitmap: Bitmap?,
    val cutoutBitmap: Bitmap?,
    val covers: List<Bitmap?>,
    val dominantTints: List<Int?>,
    val canvasBoldTypeface: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD),
    val canvasRegularTypeface: Typeface = Typeface.SANS_SERIF,
    val stickerBitmaps: Map<String, Bitmap> = emptyMap(),
) {
    fun recycleAll() {
        backgroundBitmap?.takeIf { !it.isRecycled }?.recycle()
        blurredBackgroundBitmap?.takeIf { !it.isRecycled && it !== backgroundBitmap }?.recycle()
        cutoutBitmap?.takeIf { !it.isRecycled }?.recycle()
        covers.forEach { it?.takeIf { b -> !b.isRecycled }?.recycle() }
        stickerBitmaps.values.forEach { if (!it.isRecycled) it.recycle() }
    }
}

/**
 * Pre-baked static card foreground sprite (outer shadow, acrylic wash, bevel rim, artwork,
 * typography, transport icons, volume bar, and specular glint) rendered ONCE before MP4 export.
 * Eliminates per-frame CPU `setShadowLayer` Gaussian blurs and 1080px cover rescaling while
 * allowing live refracted glass backdrop and animated scrubber/timestamps on every frame.
 */
/**
 * Mutable per-thread scratch state avoiding per-frame allocations inside `drawBakedPlayerCard`.
 */
class CardDrawScratch {
    val srcDstRect = RectF()
    val scrubTrackRect = RectF()
    val scrubFillRect = RectF()
    private val cachedSlotSec = IntArray(PosterConfig.MAX_SONGS) { -1 }
    private val cachedElapsed = arrayOfNulls<String>(PosterConfig.MAX_SONGS)
    private val cachedRem = arrayOfNulls<String>(PosterConfig.MAX_SONGS)

    fun getTimestamps(idx: Int, durationMs: Long, progress: Float): Pair<String, String> {
        val durSec = (durationMs.coerceAtLeast(30_000L) / 1000L).toInt()
        val elSec = (durSec * progress.coerceIn(0f, 1f)).toInt().coerceIn(0, durSec)
        val slotKey = idx.coerceIn(0, PosterConfig.MAX_SONGS - 1)
        val cachedEl = cachedElapsed[slotKey]
        val cachedR = cachedRem[slotKey]
        if (cachedSlotSec[slotKey] == elSec && cachedEl != null && cachedR != null) {
            return cachedEl to cachedR
        }
        val remSec = (durSec - elSec).coerceAtLeast(0)
        val elapsedStr = String.format(Locale.US, "%d:%02d", elSec / 60, elSec % 60)
        val remStr = String.format(Locale.US, "-%d:%02d", remSec / 60, remSec % 60)
        cachedSlotSec[slotKey] = elSec
        cachedElapsed[slotKey] = elapsedStr
        cachedRem[slotKey] = remStr
        return elapsedStr to remStr
    }
}

data class BakedCardSprite(
    val bitmap: Bitmap,
    val padX: Float,
    val padY: Float,
    val baseCardW: Float,
    val baseCardH: Float,
    val radius: Float,
    val isMinimalPill: Boolean,
    val artLeft: Float,
    val artRight: Float,
    val scrubY: Float,
    val barH: Float,
    val timeBaselineY: Float,
    val timeTextSize: Float,
    val textPrim: Int,
    val textSec: Int,
    val cardClipPath: Path,
    val cameraMatrix: Matrix,
    val bitmapPaint: Paint,
    val scrubBgPaint: Paint,
    val scrubFgPaint: Paint,
    val timePaint: TextPaint,
)

/**
 * Pre-baked color-graded layers for fast multi-frame MP4 encoding.
 * Avoids running full-frame `ColorMatrixColorFilter`, per-frame `setShadowLayer` blurs,
 * and `StaticLayout` on every single video frame while preserving 100% crisp 1080p visual quality.
 */
data class BakedPosterVideoAssets(
    val gradedStaticBg: Bitmap?,
    val gradedBlurredBg: Bitmap?,
    val gradedCutout: Bitmap?,
    val staticOverlay: Bitmap?,
    val vignettePaint: Paint?,
    val cardSprites: List<BakedCardSprite?>,
    val rawAssets: PosterRenderAssets,
    val colorFilter: ColorMatrixColorFilter,
    val vignetteBakedIntoStaticBg: Boolean = false,
) {
    fun recycleAll() {
        gradedStaticBg?.takeIf { !it.isRecycled && it !== rawAssets.backgroundBitmap }?.recycle()
        gradedBlurredBg?.takeIf { !it.isRecycled && it !== rawAssets.blurredBackgroundBitmap }?.recycle()
        gradedCutout?.takeIf { !it.isRecycled && it !== rawAssets.cutoutBitmap }?.recycle()
        staticOverlay?.takeIf { !it.isRecycled }?.recycle()
        cardSprites.forEach { it?.bitmap?.takeIf { b -> !b.isRecycled }?.recycle() }
        rawAssets.recycleAll()
    }
}

/**
 * 4-Layer 3D Depth Poster Renderer:
 * 1) Graded Photo / Video frame with Ken Burns
 * 2) Refracted Frosted Liquid Glass 3D tilted player cards
 * 3) Feathered ML Kit AI Foreground Subject Cutout
 * 4) In-Front cards + Caption pill + Lirava watermark
 */
object PosterRenderer {

    private const val BITMAP_PAINT_FLAGS = Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG
    private const val TEXT_PAINT_FLAGS = Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.DITHER_FLAG

    /**
     * Super-crisp QHD output resolution for still Photo PNG exports.
     */
    fun photoExportDimensions(aspectRatio: PosterAspectRatio): Pair<Int, Int> = when (aspectRatio) {
        PosterAspectRatio.STORY_9_16 -> 1440 to 2560
        PosterAspectRatio.FEED_4_5 -> 1440 to 1800
        PosterAspectRatio.SQUARE_1_1 -> 1440 to 1440
        PosterAspectRatio.PORTRAIT_3_4 -> 1440 to 1920
        PosterAspectRatio.PHOTO_2_3 -> 1440 to 2160
        PosterAspectRatio.YOUTUBE_16_9 -> 2560 to 1440
    }

    suspend fun loadAssets(
        context: Context,
        config: PosterConfig,
        customArtworks: Map<String, String>,
        okHttpClient: OkHttpClient,
        precomputedCutout: Bitmap? = null,
        targetMaxDim: Int = 2560,
        targetWidth: Int? = null,
        targetHeight: Int? = null,
        bgMaxDimOverride: Int? = null,
    ): PosterRenderAssets = withContext(Dispatchers.IO) {
        coroutineScope {
            val safeMaxDim = targetMaxDim.coerceIn(720, 3840)
            val bgMaxDim = bgMaxDimOverride?.coerceIn(180, safeMaxDim) ?: safeMaxDim
            val slots = config.slots.take(PosterConfig.MAX_SONGS)

            // Download and decode all album artworks + palettes concurrently with background & stickers
            val coverDeferreds = slots.map { slot ->
                async(Dispatchers.IO) {
                    val uriStr = customArtworks[slot.track.id] ?: slot.track.artworkUri
                    val bmp = uriStr?.takeIf { !it.startsWith("preview://") }?.let {
                        loadHighResArtworkBitmap(context, it, okHttpClient, maxDim = 1440)
                    }
                    val tint = bmp?.let {
                        runCatching {
                            val pal = Palette.from(it).maximumColorCount(8).generate()
                            pal.getMutedColor(pal.getVibrantColor(Color.rgb(172, 166, 174)))
                        }.getOrNull()
                    }
                    bmp to tint
                }
            }

            val stickerDeferreds = config.stickers
                .filter { it.kind == PosterStickerKind.USER_PHOTO && !it.uri.isNullOrBlank() }
                .associate { st ->
                    st.uid to async(Dispatchers.IO) {
                        val uriStr = st.uri ?: return@async null
                        val rawBmp = loadUriBitmap(context, Uri.parse(uriStr), okHttpClient, maxDim = 1440) ?: return@async null
                        val cutout = runCatching {
                            SubjectCutoutEngine.extractForegroundSubject(context, rawBmp, config.cutQuality)
                        }.getOrNull()
                        if (cutout != null && cutout !== rawBmp && !rawBmp.isRecycled) {
                            rawBmp.recycle()
                        }
                        cutout ?: rawBmp
                    }
                }

            val rawPhotoOrVideoBg = if (config.backgroundStyle == PosterBackgroundStyle.ORIGINAL) {
                config.backgroundUri?.let { raw ->
                    val uri = Uri.parse(raw)
                    if (config.backgroundIsVideo) {
                        SubjectCutoutEngine.extractVideoFrame(context, uri, timeUs = 0L, maxDim = bgMaxDim)
                    } else {
                        loadUriBitmap(
                            context = context,
                            uri = uri,
                            client = okHttpClient,
                            maxDim = bgMaxDim,
                            targetWidth = targetWidth,
                            targetHeight = targetHeight,
                        )
                    }
                }
            } else {
                null
            }

            val coverPairs = coverDeferreds.awaitAll()
            val covers = coverPairs.map { it.first }
            val tints = coverPairs.map { it.second }
            val stickerBitmaps = buildMap<String, Bitmap> {
                stickerDeferreds.forEach { (uid, def) ->
                    def.await()?.let { put(uid, it) }
                }
            }

            val rawBgBase = when (config.backgroundStyle) {
                PosterBackgroundStyle.BLURRED_COVER -> {
                    covers.firstOrNull { it != null && !it.isRecycled }?.let { cover ->
                        fastBoxBlur(cover, radius = 16, maxDim = 1080)
                    }
                }
                PosterBackgroundStyle.ORIGINAL -> rawPhotoOrVideoBg
                PosterBackgroundStyle.GRADIENT, PosterBackgroundStyle.PLAIN -> null
            }

            // Optional on-device Real-ESRGAN neural photo super-resolution (Enhance / HD 4x)
            val rawBg = if (rawBgBase != null &&
                !rawBgBase.isRecycled &&
                config.backgroundStyle == PosterBackgroundStyle.ORIGINAL &&
                !config.backgroundIsVideo &&
                config.enhanceLevel != PosterEnhanceLevel.OFF
            ) {
                val enhanced = runCatching {
                    OnnxPosterAiEngine.enhancePhotoWithRealEsrgan(
                        context = context,
                        source = rawBgBase,
                        level = config.enhanceLevel,
                        cacheKey = config.backgroundUri,
                    )
                }.getOrNull()
                if (enhanced != null && !enhanced.isRecycled) {
                    val copied = runCatching { enhanced.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                    if (copied != null) {
                        if (rawBgBase !== copied && !rawBgBase.isRecycled) rawBgBase.recycle()
                        copied
                    } else {
                        rawBgBase
                    }
                } else {
                    rawBgBase
                }
            } else {
                rawBgBase
            }

            // Run proportional glass blur and high-res ONNX MODNet subject cutout concurrently
            val blurDef = async(Dispatchers.Default) {
                val blurSource = rawBg ?: covers.firstOrNull { it != null && !it.isRecycled }
                blurSource?.let { fastBoxBlur(it, radius = (12 + (config.glass.frost * 6f)).roundToInt(), maxDim = 720) }
            }
            val cutoutDef = async(Dispatchers.Default) {
                if (config.backgroundStyle != PosterBackgroundStyle.ORIGINAL) return@async null
                when {
                    !config.enableSubjectCutout -> null
                    !config.backgroundIsVideo && precomputedCutout != null && !precomputedCutout.isRecycled -> {
                        if (rawBg != null && !rawBg.isRecycled) {
                            SubjectCutoutEngine.reapplyAlphaMask(rawBg, precomputedCutout)
                                ?: runCatching { precomputedCutout.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                        } else {
                            runCatching { precomputedCutout.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                        }
                    }
                    rawBg != null -> SubjectCutoutEngine.extractForegroundSubject(context, rawBg, config.cutQuality)
                    else -> null
                }
            }

            val blurredGlassRefraction = blurDef.await()
            val cutout = cutoutDef.await()

            val effectiveBgBlur = if (config.backgroundStyle == PosterBackgroundStyle.ORIGINAL) {
                val dofBlur = if (config.enableSubjectCutout && cutout != null && !cutout.isRecycled) {
                    (config.glass.depthOfField * 0.72f).coerceIn(0f, 0.72f)
                } else {
                    0f
                }
                maxOf(config.adjustments.blur, dofBlur)
            } else {
                0f
            }

            val finalBg = if (rawBg != null && config.backgroundStyle == PosterBackgroundStyle.ORIGINAL && effectiveBgBlur > 0.05f) {
                val radius = (effectiveBgBlur * 16f).toInt().coerceIn(2, 16)
                withContext(Dispatchers.Default) {
                    fastBoxBlur(rawBg, radius = radius, maxDim = 1080).also {
                        if (it !== rawBg) rawBg.recycle()
                    }
                }
            } else {
                rawBg
            }

            PosterRenderAssets(
                backgroundBitmap = finalBg,
                blurredBackgroundBitmap = blurredGlassRefraction,
                cutoutBitmap = cutout,
                covers = covers,
                dominantTints = tints,
                canvasBoldTypeface = LiravaEmojiFonts.canvasTypeface(context, weight = 700),
                canvasRegularTypeface = LiravaEmojiFonts.canvasTypeface(context, weight = 400),
                stickerBitmaps = stickerBitmaps,
            )
        }
    }

    suspend fun renderBitmap(
        context: Context,
        config: PosterConfig,
        customArtworks: Map<String, String>,
        palette: ArtworkMeshPalette,
        okHttpClient: OkHttpClient,
        precomputedCutout: Bitmap? = null,
    ): Bitmap = withContext(Dispatchers.IO) {
        val (w, h) = photoExportDimensions(config.aspectRatio)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val assets = loadAssets(
            context = context,
            config = config,
            customArtworks = customArtworks,
            okHttpClient = okHttpClient,
            precomputedCutout = precomputedCutout,
            targetMaxDim = max(w, h),
            targetWidth = w,
            targetHeight = h,
        )
        try {
            renderFrameOnCanvas(
                canvas = canvas,
                w = w,
                h = h,
                config = config,
                assets = assets,
                fallbackPalette = palette,
                motionPhase = 0f,
                overrideBgFrame = null,
            )
        } finally {
            assets.recycleAll()
        }
        out
    }

    /**
     * Pre-bakes color-graded backgrounds, static card foreground sprites (shadow/artwork/text/bevel),
     * vignette paint, and static bottom scrim/caption/watermark ONCE before MP4 export.
     */
    fun bakeForVideoExport(
        w: Int,
        h: Int,
        config: PosterConfig,
        assets: PosterRenderAssets,
        fallbackPalette: ArtworkMeshPalette,
        isVideoBg: Boolean,
    ): BakedPosterVideoAssets {
        val colorFilter = ColorMatrixColorFilter(config.combinedColorMatrix())

        val gradedStaticBg = if (!isVideoBg) {
            val bgSrc = assets.backgroundBitmap
            val bakeW = (w * 1.06f).roundToInt().coerceAtLeast(w)
            val bakeH = (h * 1.06f).roundToInt().coerceAtLeast(h)
            Bitmap.createBitmap(bakeW, bakeH, Bitmap.Config.ARGB_8888).also { bmp ->
                val c = Canvas(bmp)
                val fullBakeDst = RectF(0f, 0f, bakeW.toFloat(), bakeH.toFloat())
                when (config.backgroundStyle) {
                    PosterBackgroundStyle.PLAIN -> drawPlainStudioBackground(c, bakeW, bakeH, assets.dominantTints.firstOrNull())
                    PosterBackgroundStyle.GRADIENT -> drawFallbackGradient(c, bakeW, bakeH, fallbackPalette, assets.dominantTints)
                    PosterBackgroundStyle.ORIGINAL, PosterBackgroundStyle.BLURRED_COVER -> {
                        if (bgSrc != null && !bgSrc.isRecycled) {
                            drawPhotoTransformedBitmap(c, bgSrc, fullBakeDst, config.photoTransform, 1f, colorFilter)
                            val dimAlpha = (config.adjustments.dim.coerceIn(0f, 0.85f) * 255).toInt()
                            if (dimAlpha > 0) c.drawColor(Color.argb(dimAlpha, 6, 8, 12))
                        } else {
                            drawFallbackGradient(c, bakeW, bakeH, fallbackPalette, assets.dominantTints)
                        }
                    }
                }
                if (config.look.glow > 0.02f) {
                    drawGlowHalos(c, bakeW, bakeH, config, assets.dominantTints)
                }
            }
        } else {
            null
        }

        val gradedBlurredBg = assets.blurredBackgroundBitmap?.takeIf { !it.isRecycled }?.let { src ->
            Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888).also { bmp ->
                val c = Canvas(bmp)
                val p = Paint(BITMAP_PAINT_FLAGS).apply { this.colorFilter = colorFilter }
                c.drawBitmap(src, 0f, 0f, p)
            }
        }

        val gradedCutout = if (config.enableSubjectCutout && !isVideoBg && config.backgroundStyle == PosterBackgroundStyle.ORIGINAL) {
            assets.cutoutBitmap?.takeIf { !it.isRecycled }?.let { cut ->
                val bakeW = (w * 1.06f).roundToInt().coerceAtLeast(w)
                val bakeH = (h * 1.06f).roundToInt().coerceAtLeast(h)
                Bitmap.createBitmap(bakeW, bakeH, Bitmap.Config.ARGB_8888).also { bmp ->
                    val c = Canvas(bmp)
                    drawPersonShadowAndCutout(
                        canvas = c,
                        cutout = cut,
                        dst = RectF(0f, 0f, bakeW.toFloat(), bakeH.toFloat()),
                        photoTransform = config.photoTransform,
                        kenBurnsScale = 1f,
                        photoColorFilter = colorFilter,
                        glass = config.glass,
                    )
                }
            }
        } else {
            null
        }

        val vignettePaint = if (config.adjustments.vignette > 0.02f) {
            val vigAlpha = (config.adjustments.vignette.coerceIn(0f, 0.8f) * 180).toInt()
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                shader = RadialGradient(
                    w * 0.5f,
                    h * 0.46f,
                    max(w, h) * 0.72f,
                    intArrayOf(Color.TRANSPARENT, Color.argb(vigAlpha, 4, 4, 8)),
                    floatArrayOf(0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
        } else {
            null
        }

        // Pre-bake radial vignette directly into static Live Photo background ONCE (zero per-frame gradient)
        var vignetteBakedIntoStatic = false
        if (gradedStaticBg != null && vignettePaint != null) {
            val vigAlpha = (config.adjustments.vignette.coerceIn(0f, 0.8f) * 180).toInt()
            val bw = gradedStaticBg.width.toFloat()
            val bh = gradedStaticBg.height.toFloat()
            val scaledVigPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                shader = RadialGradient(
                    bw * 0.5f,
                    bh * 0.46f,
                    max(bw, bh) * 0.72f,
                    intArrayOf(Color.TRANSPARENT, Color.argb(vigAlpha, 4, 4, 8)),
                    floatArrayOf(0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            Canvas(gradedStaticBg).drawRect(0f, 0f, bw, bh, scaledVigPaint)
            vignetteBakedIntoStatic = true
        }

        val needsStaticOverlay = config.caption.isNotBlank() ||
            config.showWatermark ||
            config.look.keyLight > 0.02f ||
            config.look.grain > 0.02f ||
            config.texts.isNotEmpty() ||
            config.stickers.isNotEmpty()

        val staticOverlay = if (needsStaticOverlay) {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
                val c = Canvas(bmp)
                drawKeyLight(c, w, h, config.look.keyLight)
                drawStickerItems(c, w, h, config.stickers, assets.stickerBitmaps)
                drawTextItems(c, w, h, config.texts, assets.canvasBoldTypeface, assets.canvasRegularTypeface)
                drawBottomScrimCaptionAndWatermark(c, w, h, config, assets.canvasBoldTypeface)
                drawGrainOverlay(c, w, h, config.look.grain)
            }
        } else {
            null
        }

        val slots = config.slots.take(PosterConfig.MAX_SONGS)
        val cardSprites = slots.mapIndexed { idx, slot ->
            bakeCardSprite(
                w = w,
                slot = slot,
                cover = assets.covers.getOrNull(idx),
                adaptiveTint = assets.dominantTints.getOrNull(idx),
                config = config,
                boldTf = assets.canvasBoldTypeface,
                regularTf = assets.canvasRegularTypeface,
            )
        }

        return BakedPosterVideoAssets(
            gradedStaticBg = gradedStaticBg,
            gradedBlurredBg = gradedBlurredBg,
            gradedCutout = gradedCutout,
            staticOverlay = staticOverlay,
            vignettePaint = vignettePaint,
            cardSprites = cardSprites,
            rawAssets = assets,
            colorFilter = colorFilter,
            vignetteBakedIntoStaticBg = vignetteBakedIntoStatic,
        )
    }

    /**
     * Pure C∞-continuous floating offset & Z-tilt helper for animated Live Photo & Video cards.
     * Avoids `motionPhase > 0f` jump discontinuities when the 4.4s animation cycle wraps to 0.
     */
    fun computeContinuousCardMotion(
        motionPhase: Float,
        idx: Int,
        animateMotion: Boolean,
    ): Pair<Float, Float> {
        if (!animateMotion) return 0f to 0f
        val floatYNorm = sin((motionPhase * 2f * PI + idx * 1.35)).toFloat()
        val floatTiltDeg = sin((motionPhase * 2f * PI + idx * 0.95)).toFloat() * 1.2f
        return floatYNorm to floatTiltDeg
    }

    /**
     * Computes a tight 4-aligned pixel bounding box `[left, top, right, bottom]` enclosing
     * either behind-subject cards (`behindSubjectFilter = true`), front cards (`false`), or all cards
     * (`null`), including shadow, 3D tilt, float motion, and corner glint margins.
     * Allows GPU video compositing to upload only a small sub-bitmap instead of a full 1080x1920 frame.
     */
    fun computeCardLayerBounds(
        w: Int,
        h: Int,
        slots: List<PosterCardSlot>,
        cardStyle: PosterCardStyle,
        behindSubjectFilter: Boolean?,
    ): IntArray? {
        if (w < 8 || h < 8) return null
        val filtered = slots.take(PosterConfig.MAX_SONGS).filter {
            behindSubjectFilter == null || it.behindSubject == behindSubjectFilter
        }
        if (filtered.isEmpty()) return null

        val isMinimalPill = cardStyle == PosterCardStyle.MINIMAL_TAG
        val baseCardW = if (isMinimalPill) w * 0.56f else w * 0.365f
        val baseCardH = if (isMinimalPill) w * 0.16f else baseCardW * 1.50f
        val floatMargin = h * 0.016f

        var minLeft = Float.MAX_VALUE
        var minTop = Float.MAX_VALUE
        var maxRight = -Float.MAX_VALUE
        var maxBottom = -Float.MAX_VALUE

        for (slot in filtered) {
            val halfDiag = hypot(baseCardW * 0.5f, baseCardH * 0.5f) * slot.scale.coerceAtLeast(0.25f) * 1.32f + w * 0.12f
            val cx = slot.xFrac * w
            val cy = slot.yFrac * h
            minLeft = minOf(minLeft, cx - halfDiag)
            minTop = minOf(minTop, cy - halfDiag - floatMargin)
            maxRight = maxOf(maxRight, cx + halfDiag)
            maxBottom = maxOf(maxBottom, cy + halfDiag + floatMargin)
        }

        val left = ((floor(minLeft).toInt() / 4) * 4).coerceIn(0, w - 4)
        val top = ((floor(minTop).toInt() / 4) * 4).coerceIn(0, h - 4)
        val right = (((ceil(maxRight).toInt() + 3) / 4) * 4).coerceIn(left + 4, w)
        val bottom = (((ceil(maxBottom).toInt() + 3) / 4) * 4).coerceIn(top + 4, h)
        return intArrayOf(left, top, right, bottom)
    }

    /**
     * Renders only the cards matching [behindSubjectFilter] into a tight sub-rectangle bitmap
     * anchored at `(bounds[0], bounds[1])` for fast GPU multi-layer texture compositing.
     */
    fun renderBakedCardsSubRect(
        canvas: Canvas,
        bounds: IntArray,
        fullW: Int,
        fullH: Int,
        config: PosterConfig,
        baked: BakedPosterVideoAssets,
        motionPhase: Float,
        behindSubjectFilter: Boolean,
        scratch: CardDrawScratch,
        kenBurnsScale: Float = 1f,
        animateMotion: Boolean = true,
        clipProgress: Float = -1f,
        overrideBlurredBgFrame: Bitmap? = null,
    ) {
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        canvas.save()
        canvas.translate(-bounds[0].toFloat(), -bounds[1].toFloat())

        val blurGlass = when {
            overrideBlurredBgFrame != null && !overrideBlurredBgFrame.isRecycled -> overrideBlurredBgFrame
            else -> baked.gradedBlurredBg
        }
        val blurGlassFilter = if (overrideBlurredBgFrame != null) baked.colorFilter else null

        val slots = config.slots.take(PosterConfig.MAX_SONGS)
        slots.forEachIndexed { idx, slot ->
            if (slot.behindSubject == behindSubjectFilter) {
                val sprite = baked.cardSprites.getOrNull(idx)
                if (sprite != null && !sprite.bitmap.isRecycled) {
                    drawBakedPlayerCard(
                        canvas = canvas,
                        w = fullW,
                        h = fullH,
                        idx = idx,
                        slot = slot,
                        sprite = sprite,
                        blurredGlassBg = blurGlass,
                        blurredGlassColorFilter = blurGlassFilter,
                        kenBurnsScale = kenBurnsScale,
                        config = config,
                        motionPhase = motionPhase,
                        regularTf = baked.rawAssets.canvasRegularTypeface,
                        animateMotion = animateMotion,
                        clipProgress = clipProgress,
                        scratch = scratch,
                    )
                } else {
                    drawFloatingPlayerCard(
                        canvas = canvas,
                        w = fullW,
                        h = fullH,
                        idx = idx,
                        slot = slot,
                        cover = baked.rawAssets.covers.getOrNull(idx),
                        adaptiveTint = baked.rawAssets.dominantTints.getOrNull(idx),
                        blurredGlassBg = blurGlass,
                        blurredGlassColorFilter = blurGlassFilter,
                        kenBurnsScale = kenBurnsScale,
                        config = config,
                        motionPhase = motionPhase,
                        boldTf = baked.rawAssets.canvasBoldTypeface,
                        regularTf = baked.rawAssets.canvasRegularTypeface,
                        animateMotion = animateMotion,
                        clipProgress = clipProgress,
                    )
                }
            }
        }
        canvas.restore()
    }

    /**
     * Ultra-fast per-frame video renderer leveraging [BakedPosterVideoAssets] and pre-baked [BakedCardSprite]s.
     */
    fun renderBakedVideoFrame(
        canvas: Canvas,
        w: Int,
        h: Int,
        config: PosterConfig,
        baked: BakedPosterVideoAssets,
        fallbackPalette: ArtworkMeshPalette,
        motionPhase: Float,
        overrideBgFrame: Bitmap? = null,
        overrideBlurredBgFrame: Bitmap? = null,
        overrideCutoutFrame: Bitmap? = null,
        animateMotion: Boolean = motionPhase > 0f,
        clipProgress: Float = -1f,
        skipBackgroundDraw: Boolean = false,
        scratch: CardDrawScratch? = null,
    ) {
        val kenBurns = if (animateMotion && !skipBackgroundDraw && overrideBgFrame == null && !config.backgroundIsVideo) {
            1f + 0.045f * ((sin(motionPhase * 2f * PI.toFloat()) + 1f) * 0.5f)
        } else {
            1f
        }

        val fullDst = RectF(0f, 0f, w.toFloat(), h.toFloat())
        if (skipBackgroundDraw) {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        } else if (overrideBgFrame != null && !overrideBgFrame.isRecycled) {
            drawPhotoTransformedBitmap(canvas, overrideBgFrame, fullDst, config.photoTransform, 1f, baked.colorFilter)
            val dimAlpha = (config.adjustments.dim.coerceIn(0f, 0.85f) * 255).toInt()
            if (dimAlpha > 0) canvas.drawColor(Color.argb(dimAlpha, 6, 8, 12))
        } else if (baked.gradedStaticBg != null && !baked.gradedStaticBg.isRecycled) {
            drawCenterCropBitmap(canvas, baked.gradedStaticBg, fullDst, kenBurns, colorFilter = null)
        } else {
            drawFallbackGradient(canvas, w, h, fallbackPalette)
        }

        // Layer 1.5: Vignette sits behind floating glass cards & subject cutout (skip if already baked in static bg)
        if (!baked.vignetteBakedIntoStaticBg) {
            baked.vignettePaint?.let { vp ->
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), vp)
            }
        }

        val blurGlass = when {
            overrideBlurredBgFrame != null && !overrideBlurredBgFrame.isRecycled -> overrideBlurredBgFrame
            overrideBgFrame != null && !overrideBgFrame.isRecycled -> overrideBgFrame
            else -> baked.gradedBlurredBg
        }
        val blurGlassFilter = if (overrideBgFrame != null || overrideBlurredBgFrame != null) baked.colorFilter else null

        val slots = config.slots.take(PosterConfig.MAX_SONGS)
        slots.forEachIndexed { idx, slot ->
            if (slot.behindSubject) {
                val sprite = baked.cardSprites.getOrNull(idx)
                if (sprite != null && !sprite.bitmap.isRecycled) {
                    drawBakedPlayerCard(
                        canvas = canvas,
                        w = w,
                        h = h,
                        idx = idx,
                        slot = slot,
                        sprite = sprite,
                        blurredGlassBg = blurGlass,
                        blurredGlassColorFilter = blurGlassFilter,
                        kenBurnsScale = kenBurns,
                        config = config,
                        motionPhase = motionPhase,
                        regularTf = baked.rawAssets.canvasRegularTypeface,
                        animateMotion = animateMotion,
                        clipProgress = clipProgress,
                        scratch = scratch,
                    )
                } else {
                    drawFloatingPlayerCard(
                        canvas = canvas,
                        w = w,
                        h = h,
                        idx = idx,
                        slot = slot,
                        cover = baked.rawAssets.covers.getOrNull(idx),
                        adaptiveTint = baked.rawAssets.dominantTints.getOrNull(idx),
                        blurredGlassBg = blurGlass,
                        blurredGlassColorFilter = blurGlassFilter,
                        kenBurnsScale = kenBurns,
                        config = config,
                        motionPhase = motionPhase,
                        boldTf = baked.rawAssets.canvasBoldTypeface,
                        regularTf = baked.rawAssets.canvasRegularTypeface,
                        animateMotion = animateMotion,
                        clipProgress = clipProgress,
                    )
                }
            }
        }

        if (config.enableSubjectCutout && overrideCutoutFrame != null && !overrideCutoutFrame.isRecycled) {
            drawPersonShadowAndCutout(
                canvas = canvas,
                cutout = overrideCutoutFrame,
                dst = fullDst,
                photoTransform = config.photoTransform,
                kenBurnsScale = 1f,
                photoColorFilter = baked.colorFilter,
                glass = config.glass,
            )
        } else {
            val cut = baked.gradedCutout
            if (config.enableSubjectCutout && cut != null && !cut.isRecycled) {
                drawCenterCropBitmap(canvas, cut, fullDst, kenBurns, colorFilter = null)
            }
        }

        slots.forEachIndexed { idx, slot ->
            if (!slot.behindSubject) {
                val sprite = baked.cardSprites.getOrNull(idx)
                if (sprite != null && !sprite.bitmap.isRecycled) {
                    drawBakedPlayerCard(
                        canvas = canvas,
                        w = w,
                        h = h,
                        idx = idx,
                        slot = slot,
                        sprite = sprite,
                        blurredGlassBg = blurGlass,
                        blurredGlassColorFilter = blurGlassFilter,
                        kenBurnsScale = kenBurns,
                        config = config,
                        motionPhase = motionPhase,
                        regularTf = baked.rawAssets.canvasRegularTypeface,
                        animateMotion = animateMotion,
                        clipProgress = clipProgress,
                        scratch = scratch,
                    )
                } else {
                    drawFloatingPlayerCard(
                        canvas = canvas,
                        w = w,
                        h = h,
                        idx = idx,
                        slot = slot,
                        cover = baked.rawAssets.covers.getOrNull(idx),
                        adaptiveTint = baked.rawAssets.dominantTints.getOrNull(idx),
                        blurredGlassBg = blurGlass,
                        blurredGlassColorFilter = blurGlassFilter,
                        kenBurnsScale = kenBurns,
                        config = config,
                        motionPhase = motionPhase,
                        boldTf = baked.rawAssets.canvasBoldTypeface,
                        regularTf = baked.rawAssets.canvasRegularTypeface,
                        animateMotion = animateMotion,
                        clipProgress = clipProgress,
                    )
                }
            }
        }

        baked.staticOverlay?.takeIf { !it.isRecycled }?.let { ov ->
            canvas.drawBitmap(ov, 0f, 0f, Paint(BITMAP_PAINT_FLAGS))
        }
    }

    fun renderFrameOnCanvas(
        canvas: Canvas,
        w: Int,
        h: Int,
        config: PosterConfig,
        assets: PosterRenderAssets,
        fallbackPalette: ArtworkMeshPalette,
        motionPhase: Float = 0f,
        overrideBgFrame: Bitmap? = null,
    ) {
        val frameBg = overrideBgFrame ?: assets.backgroundBitmap
        val colorFilter = ColorMatrixColorFilter(config.combinedColorMatrix())
        val kenBurns = if (motionPhase > 0f && !config.backgroundIsVideo) {
            1f + 0.045f * ((sin(motionPhase * 2f * PI.toFloat()) + 1f) * 0.5f)
        } else {
            1f
        }
        val fullDst = RectF(0f, 0f, w.toFloat(), h.toFloat())

        // Layer 1: Background Style (Asli / Sampul Buram / Gradasi / Polos)
        when (config.backgroundStyle) {
            PosterBackgroundStyle.PLAIN -> drawPlainStudioBackground(canvas, w, h, assets.dominantTints.firstOrNull())
            PosterBackgroundStyle.GRADIENT -> drawFallbackGradient(canvas, w, h, fallbackPalette, assets.dominantTints)
            PosterBackgroundStyle.ORIGINAL, PosterBackgroundStyle.BLURRED_COVER -> {
                if (frameBg != null && !frameBg.isRecycled) {
                    drawPhotoTransformedBitmap(canvas, frameBg, fullDst, config.photoTransform, kenBurns, colorFilter)
                    val dimAlpha = (config.adjustments.dim.coerceIn(0f, 0.85f) * 255).toInt()
                    if (dimAlpha > 0) canvas.drawColor(Color.argb(dimAlpha, 6, 8, 12))
                } else {
                    drawFallbackGradient(canvas, w, h, fallbackPalette, assets.dominantTints)
                }
            }
        }

        if (config.adjustments.vignette > 0.02f) {
            drawVignette(canvas, w, h, config.adjustments.vignette)
        }
        if (config.look.glow > 0.02f) {
            drawGlowHalos(canvas, w, h, config, assets.dominantTints)
        }

        // Layer 2: Behind-Subject Floating Auvalys Glass Player Cards
        val blurGlass = overrideBgFrame ?: assets.blurredBackgroundBitmap
        val slots = config.slots.take(PosterConfig.MAX_SONGS)
        slots.forEachIndexed { idx, slot ->
            if (slot.behindSubject) {
                drawFloatingPlayerCard(
                    canvas = canvas,
                    w = w,
                    h = h,
                    idx = idx,
                    slot = slot,
                    cover = assets.covers.getOrNull(idx),
                    adaptiveTint = assets.dominantTints.getOrNull(idx),
                    blurredGlassBg = blurGlass,
                    blurredGlassColorFilter = colorFilter,
                    kenBurnsScale = kenBurns,
                    config = config,
                    motionPhase = motionPhase,
                    boldTf = assets.canvasBoldTypeface,
                    regularTf = assets.canvasRegularTypeface,
                )
            }
        }

        // Layer 3: Person Ambient Shadow + AI Foreground Subject Cutout
        val cut = assets.cutoutBitmap
        if (config.backgroundStyle == PosterBackgroundStyle.ORIGINAL &&
            config.enableSubjectCutout &&
            cut != null &&
            !cut.isRecycled
        ) {
            drawPersonShadowAndCutout(
                canvas = canvas,
                cutout = cut,
                dst = fullDst,
                photoTransform = config.photoTransform,
                kenBurnsScale = kenBurns,
                photoColorFilter = colorFilter,
                glass = config.glass,
            )
        }

        // Layer 4: In-Front Cards + Key Light + Stickers + Texts + Caption + Grain + Lirava Emblem
        slots.forEachIndexed { idx, slot ->
            if (!slot.behindSubject) {
                drawFloatingPlayerCard(
                    canvas = canvas,
                    w = w,
                    h = h,
                    idx = idx,
                    slot = slot,
                    cover = assets.covers.getOrNull(idx),
                    adaptiveTint = assets.dominantTints.getOrNull(idx),
                    blurredGlassBg = blurGlass,
                    blurredGlassColorFilter = colorFilter,
                    kenBurnsScale = kenBurns,
                    config = config,
                    motionPhase = motionPhase,
                    boldTf = assets.canvasBoldTypeface,
                    regularTf = assets.canvasRegularTypeface,
                )
            }
        }

        drawKeyLight(canvas, w, h, config.look.keyLight)
        drawStickerItems(canvas, w, h, config.stickers, assets.stickerBitmaps)
        drawTextItems(canvas, w, h, config.texts, assets.canvasBoldTypeface, assets.canvasRegularTypeface)
        drawBottomScrimCaptionAndWatermark(canvas, w, h, config, assets.canvasBoldTypeface)
        drawGrainOverlay(canvas, w, h, config.look.grain)
    }

    private fun drawFallbackGradient(
        canvas: Canvas,
        w: Int,
        h: Int,
        fallbackPalette: ArtworkMeshPalette,
        tints: List<Int?> = emptyList(),
    ) {
        val tint1 = tints.firstOrNull() ?: androidColor(fallbackPalette.primary)
        val tint2 = tints.getOrNull(1) ?: androidColor(fallbackPalette.secondary)
        val grad = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w * 0.55f, h.toFloat(),
                intArrayOf(tint1, tint2, Color.rgb(12, 12, 18)),
                floatArrayOf(0f, 0.54f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), grad)
    }

    private fun drawPlainStudioBackground(canvas: Canvas, w: Int, h: Int, primaryTint: Int?) {
        val base = if (primaryTint != null) {
            Color.rgb(
                (Color.red(primaryTint) * 0.14f + 16).toInt().coerceIn(12, 42),
                (Color.green(primaryTint) * 0.14f + 17).toInt().coerceIn(12, 42),
                (Color.blue(primaryTint) * 0.16f + 22).toInt().coerceIn(16, 48),
            )
        } else {
            Color.rgb(19, 20, 26)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = RadialGradient(
                w * 0.5f, h * 0.42f, max(w, h) * 0.78f,
                intArrayOf(base, Color.rgb(11, 12, 16)),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    }

    private fun drawVignette(canvas: Canvas, w: Int, h: Int, vignette: Float) {
        val vigAlpha = (vignette.coerceIn(0f, 0.8f) * 180).toInt()
        val vig = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = RadialGradient(
                w * 0.5f, h * 0.46f, max(w, h) * 0.72f,
                intArrayOf(Color.TRANSPARENT, Color.argb(vigAlpha, 4, 4, 8)),
                floatArrayOf(0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), vig)
    }

    private fun drawBottomScrimCaptionAndWatermark(
        canvas: Canvas,
        w: Int,
        h: Int,
        config: PosterConfig,
        boldTf: Typeface,
    ) {
        if (config.caption.isBlank() && !config.showWatermark) return

        val scrimTop = h * 0.76f
        val bottomFade = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = LinearGradient(
                0f, scrimTop, 0f, h.toFloat(),
                intArrayOf(Color.TRANSPARENT, Color.argb(156, 6, 6, 10)),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, scrimTop, w.toFloat(), h.toFloat(), bottomFade)

        val watermarkBaselineY = h * 0.935f
        if (config.showWatermark) {
            drawLiravaBottomEmblem(canvas, w, watermarkBaselineY, boldTf)
        }

        val cleanCaption = config.caption.trim()
        if (cleanCaption.isNotEmpty()) {
            val capPaint = TextPaint(TEXT_PAINT_FLAGS).apply {
                color = Color.WHITE
                textSize = when {
                    cleanCaption.length > 110 -> w * 0.030f
                    else -> w * 0.035f
                }
                typeface = boldTf
                setShadowLayer(w * 0.009f, 0f, w * 0.003f, Color.argb(175, 0, 0, 0))
            }
            val maxCaptionW = (w * 0.80f).toInt().coerceAtLeast(100)
            val layout = StaticLayout.Builder.obtain(cleanCaption, 0, cleanCaption.length, capPaint, maxCaptionW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(w * 0.006f, 1.08f)
                .setMaxLines(4)
                .setEllipsize(android.text.TextUtils.TruncateAt.END)
                .build()

            val padH = w * 0.032f
            val padV = w * 0.018f
            val bottomAnchor = if (config.showWatermark) {
                watermarkBaselineY - w * 0.068f
            } else {
                h * 0.935f
            }
            val captionTop = (bottomAnchor - layout.height - padV).coerceAtLeast(h * 0.52f)
            val pillW = (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: maxCaptionW.toFloat()
            val clampedPillW = (pillW + padH * 2f).coerceAtMost(w * 0.88f)
            val pillLeft = (w - clampedPillW) * 0.5f
            val pillRect = RectF(
                pillLeft,
                captionTop - padV,
                pillLeft + clampedPillW,
                captionTop + layout.height + padV,
            )
            val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(82, 8, 10, 14)
            }
            canvas.drawRoundRect(pillRect, w * 0.026f, w * 0.026f, pillBg)

            canvas.save()
            canvas.translate((w - maxCaptionW) * 0.5f, captionTop)
            layout.draw(canvas)
            canvas.restore()
        }
    }

    private fun cardDimensionsFor(w: Int, config: PosterConfig): Triple<Boolean, Float, Float> {
        val isMinimalPill = config.cardStyle == PosterCardStyle.MINIMAL_TAG
        val baseCardW = if (isMinimalPill) w * 0.56f else w * 0.365f
        // Auvalys 440x660 (2:3) vertical card aspect ratio
        val baseCardH = if (isMinimalPill) w * 0.16f else baseCardW * 1.50f
        return Triple(isMinimalPill, baseCardW, baseCardH)
    }

    private fun cardRadiusFor(isMinimalPill: Boolean, baseCardW: Float, baseCardH: Float, glass: PosterGlassStyle): Float =
        if (isMinimalPill) {
            baseCardH * 0.28f
        } else {
            // Auvalys corner radius scales from 18..60 out of 440 card width
            baseCardW * ((18f + glass.corners.coerceIn(0f, 1f) * 42f) / 440f)
        }

    private fun buildAuvalysCameraMatrix(slot: PosterCardSlot, perspective: Float): Matrix = Matrix().apply {
        val cam = Camera()
        cam.save()
        val zLoc = -8f - (1f - perspective.coerceIn(0f, 1f)) * 22f
        cam.setLocation(0f, 0f, zLoc)
        cam.translate(0f, 0f, -slot.lift.coerceIn(0f, 1f) * 24f)
        cam.rotateY(slot.tiltSideDeg.coerceIn(-45f, 45f))
        cam.rotateX(slot.tiltForwardDeg.coerceIn(-45f, 45f))
        cam.getMatrix(this)
        cam.restore()
    }

    private fun drawAuvalysCardShell(
        canvas: Canvas,
        rect: RectF,
        radius: Float,
        baseCardW: Float,
        baseCardH: Float,
        adaptiveTint: Int?,
        blurredGlassBg: Bitmap?,
        blurredGlassColorFilter: ColorMatrixColorFilter?,
        cx: Float,
        cy: Float,
        w: Int,
        h: Int,
        kenBurnsScale: Float,
        slot: PosterCardSlot,
        floatTilt: Float,
        config: PosterConfig,
        clearInteriorBeforeWash: Boolean,
    ) {
        val glass = config.glass
        val dirRad = Math.toRadians(glass.shadowDirectionDeg.toDouble())
        val sDist = baseCardW * (0.015f + glass.shadowDistance.coerceIn(0f, 1f) * 0.135f)
        val sdx = cos(dirRad).toFloat() * sDist
        val sdy = sin(dirRad).toFloat() * sDist

        val shadowTintColor = when (glass.shadowTone) {
            PosterShadowTone.COVER -> {
                val base = adaptiveTint ?: Color.rgb(18, 22, 32)
                Color.rgb(
                    (Color.red(base) * 0.22f).toInt().coerceIn(4, 52),
                    (Color.green(base) * 0.22f).toInt().coerceIn(4, 52),
                    (Color.blue(base) * 0.26f).toInt().coerceIn(6, 62),
                )
            }
            PosterShadowTone.WARM -> Color.rgb(36, 18, 12)
            PosterShadowTone.NEUTRAL -> Color.rgb(4, 6, 10)
        }

        val strength = glass.shadowStrength.coerceIn(0f, 1f)
        if (strength > 0.02f) {
            val ambientAlpha = (strength * 145).toInt().coerceIn(0, 220)
            val ambientBlur = baseCardW * (0.03f + glass.shadowBlur.coerceIn(0f, 1f) * 0.14f)
            val ambientShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((strength * 44).toInt(), Color.red(shadowTintColor), Color.green(shadowTintColor), Color.blue(shadowTintColor))
                setShadowLayer(
                    ambientBlur.coerceAtLeast(2f),
                    sdx,
                    sdy,
                    Color.argb(ambientAlpha, Color.red(shadowTintColor), Color.green(shadowTintColor), Color.blue(shadowTintColor)),
                )
            }
            canvas.drawRoundRect(rect, radius, radius, ambientShadow)

            val coreAlpha = (strength * 110).toInt().coerceIn(0, 180)
            val coreShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.TRANSPARENT
                setShadowLayer(
                    (ambientBlur * 0.42f).coerceAtLeast(1.5f),
                    sdx * 0.45f,
                    sdy * 0.45f,
                    Color.argb(coreAlpha, Color.red(shadowTintColor), Color.green(shadowTintColor), Color.blue(shadowTintColor)),
                )
            }
            canvas.drawRoundRect(rect, radius, radius, coreShadow)
        }

        // 7-slice extruded crystal edge thickness when glass.thickness > 0
        val thick = glass.thickness.coerceIn(0f, 1f)
        if (thick > 0.03f) {
            val maxEdgeShift = baseCardW * 0.036f * thick
            val slices = 7
            val exDir = if (slot.xFrac < 0.5f) -1f else 1f
            val sliceStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1.6f, baseCardW * 0.008f)
            }
            for (s in slices downTo 1) {
                val frac = s / slices.toFloat()
                val ox = exDir * maxEdgeShift * frac
                val oy = maxEdgeShift * 0.55f * frac
                val alpha = ((1f - frac * 0.65f) * 76f * thick).toInt().coerceIn(8, 96)
                sliceStroke.color = Color.argb(alpha, 232, 238, 250)
                val sliceRect = RectF(rect.left + ox, rect.top + oy, rect.right + ox, rect.bottom + oy)
                canvas.drawRoundRect(sliceRect, radius, radius, sliceStroke)
            }
        }

        val cardClip = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(cardClip)
        if (clearInteriorBeforeWash) {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        } else if (blurredGlassBg != null && !blurredGlassBg.isRecycled && config.cardTheme != PosterCardTheme.SOLID_GRAPHITE) {
            canvas.save()
            val safeScale = slot.scale.coerceAtLeast(0.25f)
            canvas.scale(1f / safeScale, 1f / safeScale)
            canvas.rotate(-(slot.rotationDeg + floatTilt))
            val srcDst = RectF(-cx, -cy, w - cx, h - cy)
            drawCenterCropBitmap(canvas, blurredGlassBg, srcDst, kenBurnsScale, blurredGlassColorFilter)
            canvas.restore()
        }

        // Translucent Auvalys glass wash
        val opacity = ((glass.opacity * 0.55f + config.cardOpacity * 0.45f) * 0.85f + glass.frost * 0.15f).coerceIn(0.24f, 0.96f)
        val paletteColor = if (config.adaptiveCardTint && adaptiveTint != null) adaptiveTint else Color.rgb(174, 178, 190)
        val pr = Color.red(paletteColor)
        val pg = Color.green(paletteColor)
        val pb = Color.blue(paletteColor)

        val topOverlay: Int
        val botOverlay: Int
        when (config.cardTheme) {
            PosterCardTheme.LIQUID_FROST -> {
                val aTop = (opacity * 168).toInt()
                val aBot = (opacity * 204).toInt()
                topOverlay = Color.argb(
                    aTop,
                    ((pr * 0.34f) + 124).toInt().coerceAtMost(255),
                    ((pg * 0.34f) + 128).toInt().coerceAtMost(255),
                    ((pb * 0.38f) + 140).toInt().coerceAtMost(255),
                )
                botOverlay = Color.argb(
                    aBot,
                    ((pr * 0.42f) + 52).toInt().coerceAtMost(255),
                    ((pg * 0.42f) + 56).toInt().coerceAtMost(255),
                    ((pb * 0.46f) + 68).toInt().coerceAtMost(255),
                )
            }
            PosterCardTheme.FROST_LIGHT -> {
                val a = (opacity * 238).toInt().coerceIn(135, 244)
                topOverlay = Color.argb(a, 246, 247, 251)
                botOverlay = Color.argb(a, 224, 228, 236)
            }
            PosterCardTheme.DARK_GLASS -> {
                val a = (opacity * 228).toInt().coerceIn(115, 240)
                topOverlay = Color.argb(a, ((pr * 0.42f) + 32).toInt(), ((pg * 0.42f) + 35).toInt(), ((pb * 0.46f) + 46).toInt())
                botOverlay = Color.argb(a, ((pr * 0.30f) + 14).toInt(), ((pg * 0.30f) + 16).toInt(), ((pb * 0.34f) + 24).toInt())
            }
            PosterCardTheme.SOLID_GRAPHITE -> {
                val a = (opacity * 246).toInt().coerceIn(160, 250)
                topOverlay = Color.argb(a, 32, 34, 42)
                botOverlay = Color.argb(a, 18, 20, 26)
            }
        }
        val washPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, topOverlay, botOverlay, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(rect, washPaint)

        // Internal cover radial ambient light (cardLight slider)
        val cardLight = config.photoTransform.cardLight.coerceIn(0f, 1f)
        if (cardLight > 0.02f) {
            val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                shader = RadialGradient(
                    rect.centerX(),
                    rect.top + baseCardH * 0.34f,
                    baseCardW * 0.68f,
                    intArrayOf(
                        Color.argb((cardLight * 96).toInt().coerceIn(0, 120), pr, pg, pb),
                        Color.TRANSPARENT,
                    ),
                    null,
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(rect, lightPaint)
        }

        // Diagonal specular reflection ribbon (glass.reflection)
        val reflection = glass.reflection.coerceIn(0f, 1f)
        if (reflection > 0.02f) {
            val reflPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                shader = LinearGradient(
                    rect.left,
                    rect.top,
                    rect.right,
                    rect.top + baseCardH * 0.56f,
                    intArrayOf(
                        Color.argb((reflection * 68).toInt().coerceIn(0, 96), 255, 255, 255),
                        Color.argb((reflection * 14).toInt().coerceIn(0, 28), 255, 255, 255),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.42f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(rect, reflPaint)
        }

        // Inner soft glass bevel glow
        val innerBevel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(2.2f, baseCardW * 0.018f)
            color = Color.argb((65 + glass.reflection * 55).toInt().coerceIn(30, 130), 255, 255, 255)
            maskFilter = BlurMaskFilter(max(2f, baseCardW * 0.016f), BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawRoundRect(rect, radius, radius, innerBevel)
        canvas.restore()

        // Outer dark hairline + bright specular rim scaled by config.look.rim
        val darkOuterRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.4f, baseCardW * 0.005f)
            color = Color.argb(72, 14, 16, 24)
        }
        canvas.drawRoundRect(rect, radius, radius, darkOuterRim)

        val bevelRect = RectF(
            rect.left + max(1f, baseCardW * 0.004f),
            rect.top + max(1f, baseCardW * 0.004f),
            rect.right - max(1f, baseCardW * 0.004f),
            rect.bottom - max(1f, baseCardW * 0.004f),
        )
        val rimBoost = 0.55f + config.look.rim.coerceIn(0f, 1f) * 0.45f
        val outerRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(2.0f, baseCardW * (0.007f + config.look.rim.coerceIn(0f, 1f) * 0.004f))
            shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                intArrayOf(
                    Color.argb((240 * rimBoost).toInt().coerceIn(40, 255), 255, 255, 255),
                    Color.argb((74 * rimBoost).toInt().coerceIn(20, 140), 255, 255, 255),
                    Color.argb((175 * rimBoost).toInt().coerceIn(30, 220), 255, 255, 255),
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(bevelRect, radius, radius, outerRim)
    }

    private data class CardStaticLayoutMetrics(
        val artLeft: Float,
        val artRight: Float,
        val scrubY: Float,
        val barH: Float,
        val timeBaselineY: Float,
        val timeTextSize: Float,
        val textPrim: Int,
        val textSec: Int,
    )

    private fun drawAuvalysCardStaticContent(
        canvas: Canvas,
        rect: RectF,
        radius: Float,
        isMinimalPill: Boolean,
        baseCardW: Float,
        baseCardH: Float,
        slot: PosterCardSlot,
        cover: Bitmap?,
        config: PosterConfig,
        boldTf: Typeface,
        regularTf: Typeface,
    ): CardStaticLayoutMetrics {
        val isDarkText = config.cardTheme == PosterCardTheme.FROST_LIGHT
        // Auvalys exact typography contrast tokens: #FFC3C9D4 header, #FFF5F7FA title, #FFA3AAB7 artist
        val hdrColor = if (isDarkText) Color.rgb(83, 88, 102) else Color.rgb(195, 201, 212)
        val textPrim = if (isDarkText) Color.rgb(20, 22, 29) else Color.rgb(245, 247, 250)
        val textSec = if (isDarkText) Color.rgb(43, 46, 56) else Color.rgb(163, 170, 183)

        var artLeft = 0f
        var artRight = 0f
        var scrubY = 0f
        var barH = max(2.4f, baseCardW * 0.0115f)
        var timeBaselineY = 0f
        var timeTextSize = baseCardW * 0.034f

        if (isMinimalPill) {
            val pad = baseCardH * 0.14f
            val artSize = baseCardH - pad * 2f
            val artRect = RectF(rect.left + pad, rect.top + pad, rect.left + pad + artSize, rect.bottom - pad)
            drawRoundedArtwork(canvas, cover, artRect, artSize * 0.22f)

            val tx = artRect.right + pad * 0.9f
            val maxTW = rect.right - tx - pad * 1.4f
            val tPaint = TextPaint(TEXT_PAINT_FLAGS).apply {
                color = textPrim
                textSize = baseCardH * 0.225f
                typeface = boldTf
            }
            val aPaint = TextPaint(TEXT_PAINT_FLAGS).apply {
                color = textSec
                textSize = baseCardH * 0.175f
                typeface = regularTf
            }
            canvas.drawText(truncate(slot.track.title, tPaint, maxTW), tx, rect.centerY() - baseCardH * 0.06f, tPaint)
            canvas.drawText(truncate(slot.track.artist, aPaint, maxTW), tx, rect.centerY() + baseCardH * 0.19f, aPaint)
        } else {
            val pad = baseCardW * 0.082f
            val hdrY = rect.top + pad * 1.15f
            val hdrPaint = TextPaint(TEXT_PAINT_FLAGS).apply {
                color = hdrColor
                textSize = baseCardW * 0.042f
                typeface = boldTf
            }
            val glyphCx = rect.left + pad + baseCardW * 0.030f
            val glyphCy = hdrY - hdrPaint.textSize * 0.34f
            val glyphR = baseCardW * 0.025f
            canvas.drawCircle(
                glyphCx,
                glyphCy,
                glyphR,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = max(1.2f, baseCardW * 0.005f)
                    color = hdrColor
                },
            )
            val waveP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hdrColor
                strokeWidth = max(1.1f, baseCardW * 0.0045f)
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawLine(glyphCx, glyphCy - glyphR * 0.48f, glyphCx, glyphCy + glyphR * 0.48f, waveP)
            canvas.drawLine(glyphCx - glyphR * 0.36f, glyphCy - glyphR * 0.22f, glyphCx - glyphR * 0.36f, glyphCy + glyphR * 0.22f, waveP)
            canvas.drawLine(glyphCx + glyphR * 0.36f, glyphCy - glyphR * 0.22f, glyphCx + glyphR * 0.36f, glyphCy + glyphR * 0.22f, waveP)
            canvas.drawText("Lirava", glyphCx + glyphR + baseCardW * 0.022f, hdrY, hdrPaint)
            canvas.drawText("•••", rect.right - pad - hdrPaint.measureText("•••"), hdrY, hdrPaint)

            val artTop = rect.top + pad * 1.48f
            val artSize = baseCardW - pad * 2f
            val artRect = RectF(rect.left + pad, artTop, rect.left + pad + artSize, artTop + artSize)
            val artCorner = baseCardW * 0.064f

            val artShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(36, 0, 0, 0)
                setShadowLayer(baseCardW * 0.055f, 0f, baseCardW * 0.022f, Color.argb(85, 0, 0, 0))
            }
            canvas.drawRoundRect(artRect, artCorner, artCorner, artShadow)

            if (config.cardStyle == PosterCardStyle.VINYL_GLASS) {
                val vinylR = artSize * 0.42f
                val vcx = artRect.centerX()
                val vcy = artRect.top + vinylR * 0.72f
                canvas.drawCircle(vcx, vcy, vinylR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(18, 18, 24) })
                val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = max(1.4f, baseCardW * 0.004f)
                    color = Color.argb(52, 255, 255, 255)
                }
                canvas.drawCircle(vcx, vcy, vinylR * 0.78f, groovePaint)
                canvas.drawCircle(vcx, vcy, vinylR * 0.56f, groovePaint)
            }

            drawRoundedArtwork(canvas, cover, artRect, artCorner)
            canvas.drawRoundRect(
                artRect,
                artCorner,
                artCorner,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = max(1.1f, baseCardW * 0.0045f)
                    color = Color.argb(120, 255, 255, 255)
                },
            )

            val titleY = artRect.bottom + baseCardW * 0.115f
            val maxTextW = artSize - baseCardW * 0.115f
            val titlePaint = TextPaint(TEXT_PAINT_FLAGS).apply {
                color = textPrim
                textSize = baseCardW * 0.068f
                typeface = boldTf
            }
            val artistPaint = TextPaint(TEXT_PAINT_FLAGS).apply {
                color = textSec
                textSize = baseCardW * 0.049f
                typeface = regularTf
            }
            canvas.drawText(truncate(slot.track.title, titlePaint, maxTextW), artRect.left, titleY, titlePaint)
            canvas.drawText(truncate(slot.track.artist, artistPaint, maxTextW), artRect.left, titleY + baseCardW * 0.068f, artistPaint)
            drawHeartOutline(canvas, artRect.right - baseCardW * 0.032f, titleY + baseCardW * 0.004f, baseCardW * 0.034f, textSec)

            artLeft = artRect.left
            artRight = artRect.right
            scrubY = titleY + baseCardW * 0.125f
            barH = max(2.4f, baseCardW * 0.0115f)
            timeBaselineY = scrubY + baseCardW * 0.055f
            timeTextSize = baseCardW * 0.034f

            val ctrlY = scrubY + baseCardW * 0.122f
            val ctrlPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textPrim }
            val rBtn = baseCardW * 0.044f
            val barW = rBtn * 0.36f
            val gap = rBtn * 0.38f
            canvas.drawRoundRect(RectF(-gap * 0.5f - barW, ctrlY - rBtn * 0.68f, -gap * 0.5f, ctrlY + rBtn * 0.68f), barW * 0.45f, barW * 0.45f, ctrlPaint)
            canvas.drawRoundRect(RectF(gap * 0.5f, ctrlY - rBtn * 0.68f, gap * 0.5f + barW, ctrlY + rBtn * 0.68f), barW * 0.45f, barW * 0.45f, ctrlPaint)
            drawDoubleChevronIcon(canvas, -baseCardW * 0.165f, ctrlY, rBtn * 0.72f, isNext = false, ctrlPaint)
            drawDoubleChevronIcon(canvas, baseCardW * 0.165f, ctrlY, rBtn * 0.72f, isNext = true, ctrlPaint)

            val scrubBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(72, Color.red(textPrim), Color.green(textPrim), Color.blue(textPrim))
            }
            val scrubFg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textPrim }
            val volY = ctrlY + baseCardW * 0.108f
            val volBarLeft = artRect.left + baseCardW * 0.075f
            val volBarRight = artRect.right - baseCardW * 0.075f
            val volH = max(2.0f, baseCardW * 0.0085f)
            canvas.drawRoundRect(RectF(volBarLeft, volY, volBarRight, volY + volH), volH / 2f, volH / 2f, scrubBg)
            canvas.drawRoundRect(
                RectF(volBarLeft, volY, volBarLeft + (volBarRight - volBarLeft) * 0.66f, volY + volH),
                volH / 2f,
                volH / 2f,
                scrubFg,
            )
            val spkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textSec }
            drawMiniSpeakerGlyph(canvas, artRect.left + baseCardW * 0.025f, volY + volH * 0.5f, baseCardW * 0.017f, spkPaint, withWave = false)
            drawMiniSpeakerGlyph(canvas, artRect.right - baseCardW * 0.032f, volY + volH * 0.5f, baseCardW * 0.019f, spkPaint, withWave = true)
        }

        // Top-left bevel specular star flare & diagonal optical lens streak
        val sparkleIntensity = if (config.enableCornerGlint) config.look.sparkle.coerceIn(0f, 1f) else 0f
        if (sparkleIntensity > 0.02f) {
            drawCornerStarGlint(
                canvas,
                rect.left + radius * 0.36f,
                rect.top + radius * 0.36f,
                baseCardW * (0.14f + sparkleIntensity * 0.18f),
                sparkleIntensity,
            )
        }
        val streakIntensity = if (config.enableCornerGlint) config.look.streak.coerceIn(0f, 1f) else 0f
        if (streakIntensity > 0.02f) {
            drawLensStreak(
                canvas,
                rect.left + radius * 0.38f,
                rect.top + radius * 0.38f,
                baseCardW * (0.45f + streakIntensity * 0.45f),
                streakIntensity,
            )
        }

        return CardStaticLayoutMetrics(
            artLeft = artLeft,
            artRight = artRight,
            scrubY = scrubY,
            barH = barH,
            timeBaselineY = timeBaselineY,
            timeTextSize = timeTextSize,
            textPrim = textPrim,
            textSec = textSec,
        )
    }

    private fun drawFloatingPlayerCard(
        canvas: Canvas,
        w: Int,
        h: Int,
        idx: Int,
        slot: PosterCardSlot,
        cover: Bitmap?,
        adaptiveTint: Int?,
        blurredGlassBg: Bitmap?,
        blurredGlassColorFilter: ColorMatrixColorFilter?,
        kenBurnsScale: Float,
        config: PosterConfig,
        motionPhase: Float,
        boldTf: Typeface,
        regularTf: Typeface,
        animateMotion: Boolean = motionPhase > 0f,
        clipProgress: Float = -1f,
    ) {
        val (isMinimalPill, baseCardW, baseCardH) = cardDimensionsFor(w, config)
        val radius = cardRadiusFor(isMinimalPill, baseCardW, baseCardH, config.glass)
        val (floatYNorm, floatTilt) = computeContinuousCardMotion(motionPhase, idx, animateMotion)
        val floatY = floatYNorm * (h * 0.012f)

        val cx = slot.xFrac * w
        val cy = slot.yFrac * h + floatY

        canvas.save()
        canvas.translate(cx, cy)
        canvas.concat(buildAuvalysCameraMatrix(slot, config.glass.perspective))
        canvas.rotate(slot.rotationDeg + floatTilt)
        canvas.scale(slot.scale, slot.scale)

        val rect = RectF(-baseCardW * 0.5f, -baseCardH * 0.5f, baseCardW * 0.5f, baseCardH * 0.5f)
        drawAuvalysCardShell(
            canvas = canvas,
            rect = rect,
            radius = radius,
            baseCardW = baseCardW,
            baseCardH = baseCardH,
            adaptiveTint = adaptiveTint,
            blurredGlassBg = blurredGlassBg,
            blurredGlassColorFilter = blurredGlassColorFilter,
            cx = cx,
            cy = cy,
            w = w,
            h = h,
            kenBurnsScale = kenBurnsScale,
            slot = slot,
            floatTilt = floatTilt,
            config = config,
            clearInteriorBeforeWash = false,
        )

        val metrics = drawAuvalysCardStaticContent(
            canvas = canvas,
            rect = rect,
            radius = radius,
            isMinimalPill = isMinimalPill,
            baseCardW = baseCardW,
            baseCardH = baseCardH,
            slot = slot,
            cover = cover,
            config = config,
            boldTf = boldTf,
            regularTf = regularTf,
        )

        if (!isMinimalPill) {
            val progress = when {
                clipProgress >= 0f -> (0.20f + 0.62f * clipProgress.coerceIn(0f, 1f))
                animateMotion -> (0.28f + 0.45f * motionPhase)
                else -> (0.36f + (idx * 0.12f) % 0.34f)
            }
            val scrubBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(72, Color.red(metrics.textPrim), Color.green(metrics.textPrim), Color.blue(metrics.textPrim))
            }
            val scrubFg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = metrics.textPrim }
            canvas.drawRoundRect(
                RectF(metrics.artLeft, metrics.scrubY, metrics.artRight, metrics.scrubY + metrics.barH),
                metrics.barH / 2f,
                metrics.barH / 2f,
                scrubBg,
            )
            val fillX = metrics.artLeft + (metrics.artRight - metrics.artLeft) * progress
            canvas.drawRoundRect(
                RectF(metrics.artLeft, metrics.scrubY, fillX, metrics.scrubY + metrics.barH),
                metrics.barH / 2f,
                metrics.barH / 2f,
                scrubFg,
            )
            canvas.drawCircle(fillX, metrics.scrubY + metrics.barH / 2f, metrics.barH * 1.55f, scrubFg)

            val (elapsedText, remText) = computeCardTimestamps(slot.track.durationMs, progress)
            val timePaint = TextPaint(TEXT_PAINT_FLAGS).apply {
                color = metrics.textSec
                textSize = metrics.timeTextSize
                typeface = regularTf
            }
            canvas.drawText(elapsedText, metrics.artLeft, metrics.timeBaselineY, timePaint)
            canvas.drawText(remText, metrics.artRight - timePaint.measureText(remText), metrics.timeBaselineY, timePaint)
        }

        canvas.restore()
    }

    /**
     * Pre-renders all static layers of an Auvalys 3D glass card ONCE onto an offscreen sprite
     * so 30fps MP4 encoding only animates live glass refraction + scrubber per frame.
     */
    private fun bakeCardSprite(
        w: Int,
        slot: PosterCardSlot,
        cover: Bitmap?,
        adaptiveTint: Int?,
        config: PosterConfig,
        boldTf: Typeface,
        regularTf: Typeface,
    ): BakedCardSprite? = runCatching {
        val (isMinimalPill, baseCardW, baseCardH) = cardDimensionsFor(w, config)
        val radius = cardRadiusFor(isMinimalPill, baseCardW, baseCardH, config.glass)

        val padX = (baseCardW * 0.34f).coerceAtLeast(42f)
        val padY = (baseCardW * 0.34f).coerceAtLeast(42f)
        val bmpW = (baseCardW + padX * 2f).roundToInt().coerceAtLeast(16)
        val bmpH = (baseCardH + padY * 2f).roundToInt().coerceAtLeast(16)
        val spriteBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(spriteBmp)
        canvas.translate(bmpW * 0.5f, bmpH * 0.5f)

        val rect = RectF(-baseCardW * 0.5f, -baseCardH * 0.5f, baseCardW * 0.5f, baseCardH * 0.5f)
        drawAuvalysCardShell(
            canvas = canvas,
            rect = rect,
            radius = radius,
            baseCardW = baseCardW,
            baseCardH = baseCardH,
            adaptiveTint = adaptiveTint,
            blurredGlassBg = null,
            blurredGlassColorFilter = null,
            cx = 0f,
            cy = 0f,
            w = w,
            h = w,
            kenBurnsScale = 1f,
            slot = slot,
            floatTilt = 0f,
            config = config,
            clearInteriorBeforeWash = true,
        )

        val metrics = drawAuvalysCardStaticContent(
            canvas = canvas,
            rect = rect,
            radius = radius,
            isMinimalPill = isMinimalPill,
            baseCardW = baseCardW,
            baseCardH = baseCardH,
            slot = slot,
            cover = cover,
            config = config,
            boldTf = boldTf,
            regularTf = regularTf,
        )

        val cachedCameraMatrix = buildAuvalysCameraMatrix(slot, config.glass.perspective)
        val cachedClipPath = Path().apply {
            addRoundRect(RectF(-baseCardW * 0.5f, -baseCardH * 0.5f, baseCardW * 0.5f, baseCardH * 0.5f), radius, radius, Path.Direction.CW)
        }
        BakedCardSprite(
            bitmap = spriteBmp,
            padX = (bmpW - baseCardW) * 0.5f,
            padY = (bmpH - baseCardH) * 0.5f,
            baseCardW = baseCardW,
            baseCardH = baseCardH,
            radius = radius,
            isMinimalPill = isMinimalPill,
            artLeft = metrics.artLeft,
            artRight = metrics.artRight,
            scrubY = metrics.scrubY,
            barH = metrics.barH,
            timeBaselineY = metrics.timeBaselineY,
            timeTextSize = metrics.timeTextSize,
            textPrim = metrics.textPrim,
            textSec = metrics.textSec,
            cardClipPath = cachedClipPath,
            cameraMatrix = cachedCameraMatrix,
            bitmapPaint = Paint(BITMAP_PAINT_FLAGS),
            scrubBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(72, Color.red(metrics.textPrim), Color.green(metrics.textPrim), Color.blue(metrics.textPrim))
            },
            scrubFgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = metrics.textPrim },
            timePaint = TextPaint(TEXT_PAINT_FLAGS).apply {
                color = metrics.textSec
                textSize = metrics.timeTextSize
                typeface = regularTf
            },
        )
    }.getOrNull()

    private fun drawBakedPlayerCard(
        canvas: Canvas,
        w: Int,
        h: Int,
        idx: Int,
        slot: PosterCardSlot,
        sprite: BakedCardSprite,
        blurredGlassBg: Bitmap?,
        blurredGlassColorFilter: ColorMatrixColorFilter?,
        kenBurnsScale: Float,
        config: PosterConfig,
        motionPhase: Float,
        regularTf: Typeface,
        animateMotion: Boolean = motionPhase > 0f,
        clipProgress: Float = -1f,
        scratch: CardDrawScratch? = null,
    ) {
        val (floatYNorm, floatTilt) = computeContinuousCardMotion(motionPhase, idx, animateMotion)
        val floatY = floatYNorm * (h * 0.012f)

        val cx = slot.xFrac * w
        val cy = slot.yFrac * h + floatY

        canvas.save()
        canvas.translate(cx, cy)
        canvas.concat(sprite.cameraMatrix)
        canvas.rotate(slot.rotationDeg + floatTilt)
        canvas.scale(slot.scale, slot.scale)

        if (blurredGlassBg != null && !blurredGlassBg.isRecycled && config.cardTheme != PosterCardTheme.SOLID_GRAPHITE) {
            canvas.save()
            canvas.clipPath(sprite.cardClipPath)
            val safeScale = slot.scale.coerceAtLeast(0.25f)
            canvas.scale(1f / safeScale, 1f / safeScale)
            canvas.rotate(-(slot.rotationDeg + floatTilt))
            val srcDst = (scratch?.srcDstRect ?: RectF()).apply { set(-cx, -cy, w - cx, h - cy) }
            drawCenterCropBitmap(canvas, blurredGlassBg, srcDst, kenBurnsScale, blurredGlassColorFilter)
            canvas.restore()
        }

        val spriteLeft = -sprite.bitmap.width * 0.5f
        val spriteTop = -sprite.bitmap.height * 0.5f
        canvas.drawBitmap(sprite.bitmap, spriteLeft, spriteTop, sprite.bitmapPaint)

        if (!sprite.isMinimalPill) {
            val progress = when {
                clipProgress >= 0f -> (0.20f + 0.62f * clipProgress.coerceIn(0f, 1f))
                animateMotion -> (0.28f + 0.45f * motionPhase)
                else -> (0.36f + (idx * 0.12f) % 0.34f)
            }
            val barH = sprite.barH
            val scrubTrackRect = (scratch?.scrubTrackRect ?: RectF()).apply {
                set(sprite.artLeft, sprite.scrubY, sprite.artRight, sprite.scrubY + barH)
            }
            canvas.drawRoundRect(scrubTrackRect, barH / 2f, barH / 2f, sprite.scrubBgPaint)
            val fillX = sprite.artLeft + (sprite.artRight - sprite.artLeft) * progress
            val scrubFillRect = (scratch?.scrubFillRect ?: RectF()).apply {
                set(sprite.artLeft, sprite.scrubY, fillX, sprite.scrubY + barH)
            }
            canvas.drawRoundRect(scrubFillRect, barH / 2f, barH / 2f, sprite.scrubFgPaint)
            canvas.drawCircle(fillX, sprite.scrubY + barH / 2f, barH * 1.55f, sprite.scrubFgPaint)

            val (elapsedText, remText) = scratch?.getTimestamps(idx, slot.track.durationMs, progress)
                ?: computeCardTimestamps(slot.track.durationMs, progress)
            sprite.timePaint.typeface = regularTf
            canvas.drawText(elapsedText, sprite.artLeft, sprite.timeBaselineY, sprite.timePaint)
            canvas.drawText(remText, sprite.artRight - sprite.timePaint.measureText(remText), sprite.timeBaselineY, sprite.timePaint)
        }

        canvas.restore()
    }

    private fun drawDoubleChevronIcon(canvas: Canvas, cx: Float, cy: Float, s: Float, isNext: Boolean, paint: Paint) {
        val dir = if (isNext) 1f else -1f
        val roundedPaint = Paint(paint).apply {
            pathEffect = CornerPathEffect(max(1.2f, s * 0.18f))
        }
        for (shift in listOf(-s * 0.36f, s * 0.26f)) {
            val ox = cx + dir * shift
            val p = Path().apply {
                moveTo(ox - dir * s * 0.42f, cy - s * 0.48f)
                lineTo(ox + dir * s * 0.44f, cy)
                lineTo(ox - dir * s * 0.42f, cy + s * 0.48f)
                close()
            }
            canvas.drawPath(p, roundedPaint)
        }
    }

    private fun drawMiniSpeakerGlyph(canvas: Canvas, cx: Float, cy: Float, s: Float, paint: Paint, withWave: Boolean) {
        val p = Path().apply {
            moveTo(cx - s * 0.7f, cy - s * 0.35f)
            lineTo(cx - s * 0.2f, cy - s * 0.35f)
            lineTo(cx + s * 0.35f, cy - s * 0.8f)
            lineTo(cx + s * 0.35f, cy + s * 0.8f)
            lineTo(cx - s * 0.2f, cy + s * 0.35f)
            lineTo(cx - s * 0.7f, cy + s * 0.35f)
            close()
        }
        canvas.drawPath(p, paint)
        if (withWave) {
            val arcP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = paint.color
                style = Paint.Style.STROKE
                strokeWidth = max(1f, s * 0.20f)
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawArc(RectF(cx + s * 0.22f, cy - s * 0.56f, cx + s * 0.92f, cy + s * 0.56f), -42f, 84f, false, arcP)
            canvas.drawArc(RectF(cx + s * 0.25f, cy - s * 0.92f, cx + s * 1.48f, cy + s * 0.92f), -42f, 84f, false, arcP)
        }
    }

    private fun drawHeartOutline(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        val p = Path().apply {
            moveTo(cx, cy + r * 0.75f)
            cubicTo(cx - r * 1.4f, cy - r * 0.15f, cx - r * 0.85f, cy - r * 1.0f, cx, cy - r * 0.35f)
            cubicTo(cx + r * 0.85f, cy - r * 1.0f, cx + r * 1.4f, cy - r * 0.15f, cx, cy + r * 0.75f)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = max(1.6f, r * 0.18f)
        }
        canvas.drawPath(p, paint)
    }

    private fun drawCornerStarGlint(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        size: Float,
        intensity: Float = 0.75f,
    ) {
        val gain = intensity.coerceIn(0f, 1f)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = RadialGradient(
                cx, cy, size * 0.88f,
                intArrayOf(
                    Color.argb((245 * gain).toInt(), 255, 255, 255),
                    Color.argb((110 * gain).toInt(), 255, 255, 255),
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.22f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(cx, cy, size * 0.88f, glow)

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(28f)
        val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = max(1.2f, size * 0.024f)
            strokeCap = Paint.Cap.ROUND
            shader = LinearGradient(
                -size, 0f, size, 0f,
                intArrayOf(Color.TRANSPARENT, Color.argb((245 * gain).toInt(), 255, 255, 255), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawLine(-size, 0f, size, 0f, rayPaint)
        canvas.rotate(90f)
        canvas.drawLine(-size * 0.85f, 0f, size * 0.85f, 0f, rayPaint)
        canvas.restore()
    }

    private fun drawLensStreak(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        length: Float,
        intensity: Float,
    ) {
        val alpha = (intensity.coerceIn(0f, 1f) * 190).toInt().coerceIn(0, 220)
        if (alpha <= 2) return
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(-14f)
        val half = length * 0.5f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = max(2f, length * 0.018f)
            strokeCap = Paint.Cap.ROUND
            shader = LinearGradient(
                -half, 0f, half, 0f,
                intArrayOf(Color.TRANSPARENT, Color.argb(alpha, 232, 242, 255), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawLine(-half, 0f, half, 0f, p)
        canvas.restore()
    }

    private fun drawLiravaBottomEmblem(canvas: Canvas, w: Int, baseY: Float, boldTf: Typeface) {
        val textPaint = TextPaint(TEXT_PAINT_FLAGS).apply {
            color = Color.WHITE
            textSize = w * 0.040f
            typeface = boldTf
            setShadowLayer(w * 0.008f, 0f, w * 0.0025f, Color.argb(150, 0, 0, 0))
        }
        val label = "Lirava"
        val tw = textPaint.measureText(label)
        val iconR = w * 0.021f
        val gap = w * 0.016f
        val totalW = iconR * 2f + gap + tw
        val startX = (w - totalW) * 0.5f

        val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(225, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = max(2.2f, w * 0.003f)
        }
        val icx = startX + iconR
        val icy = baseY - textPaint.textSize * 0.32f
        canvas.drawCircle(icx, icy, iconR, iconPaint)
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = max(2.2f, w * 0.003f)
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(icx - iconR * 0.38f, icy - iconR * 0.25f, icx - iconR * 0.38f, icy + iconR * 0.25f, barPaint)
        canvas.drawLine(icx, icy - iconR * 0.52f, icx, icy + iconR * 0.52f, barPaint)
        canvas.drawLine(icx + iconR * 0.38f, icy - iconR * 0.25f, icx + iconR * 0.38f, icy + iconR * 0.25f, barPaint)

        canvas.drawText(label, startX + iconR * 2f + gap, baseY, textPaint)
    }

    private fun drawRoundedArtwork(canvas: Canvas, bmp: Bitmap?, rect: RectF, radius: Float) {
        val path = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(path)
        if (bmp != null && !bmp.isRecycled) {
            drawCenterCropBitmap(canvas, bmp, rect)
        } else {
            val ph = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                shader = LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    intArrayOf(Color.rgb(66, 70, 82), Color.rgb(30, 32, 40)),
                    null,
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(rect, ph)
        }
        canvas.restore()
    }

    private fun drawCenterCropBitmap(
        canvas: Canvas,
        bmp: Bitmap,
        dst: RectF,
        zoomScale: Float = 1f,
        colorFilter: ColorMatrixColorFilter? = null,
    ) {
        if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val scale = max(dst.width() / bw, dst.height() / bh) * zoomScale.coerceAtLeast(1f)
        val cropW = (dst.width() / scale).toInt().coerceIn(1, bmp.width)
        val cropH = (dst.height() / scale).toInt().coerceIn(1, bmp.height)
        val left = ((bmp.width - cropW) / 2).coerceAtLeast(0)
        val top = ((bmp.height - cropH) / 2).coerceAtLeast(0)
        val paint = Paint(BITMAP_PAINT_FLAGS).apply {
            if (colorFilter != null) this.colorFilter = colorFilter
        }
        canvas.drawBitmap(bmp, Rect(left, top, left + cropW, top + cropH), dst, paint)
    }

    private fun drawPhotoTransformedBitmap(
        canvas: Canvas,
        bmp: Bitmap,
        dst: RectF,
        transform: PosterPhotoTransform,
        kenBurnsScale: Float = 1f,
        colorFilter: ColorMatrixColorFilter? = null,
    ) {
        if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val baseScale = if (transform.fitToScreen) {
            kotlin.math.min(dst.width() / bw, dst.height() / bh)
        } else {
            max(dst.width() / bw, dst.height() / bh)
        }
        val finalScale = baseScale * transform.zoom.coerceIn(0.6f, 2.5f) * kenBurnsScale.coerceAtLeast(1f)
        val paint = Paint(BITMAP_PAINT_FLAGS).apply {
            if (colorFilter != null) this.colorFilter = colorFilter
        }
        canvas.save()
        canvas.clipRect(dst)
        canvas.translate(
            dst.centerX() + transform.panX.coerceIn(-0.4f, 0.4f) * dst.width(),
            dst.centerY() + transform.panY.coerceIn(-0.4f, 0.4f) * dst.height(),
        )
        canvas.rotate(transform.rotationDeg.coerceIn(-30f, 30f))
        canvas.scale(if (transform.mirror) -finalScale else finalScale, finalScale)
        canvas.drawBitmap(bmp, -bw * 0.5f, -bh * 0.5f, paint)
        canvas.restore()
    }

    private fun drawPersonShadowAndCutout(
        canvas: Canvas,
        cutout: Bitmap,
        dst: RectF,
        photoTransform: PosterPhotoTransform,
        kenBurnsScale: Float,
        photoColorFilter: ColorMatrixColorFilter?,
        glass: PosterGlassStyle,
    ) {
        if (cutout.isRecycled || cutout.width <= 0 || cutout.height <= 0) return
        val strength = glass.shadowStrength.coerceIn(0f, 1f)
        if (strength > 0.04f) {
            runCatching {
                val alphaBmp = cutout.extractAlpha()
                try {
                    val dirRad = Math.toRadians(glass.shadowDirectionDeg.toDouble())
                    val dist = dst.width() * (0.012f + glass.shadowDistance.coerceIn(0f, 1f) * 0.042f)
                    val sdx = cos(dirRad).toFloat() * dist
                    val sdy = sin(dirRad).toFloat() * dist
                    val shadowColor = when (glass.shadowTone) {
                        PosterShadowTone.WARM -> Color.argb((strength * 120).toInt().coerceIn(0, 145), 32, 16, 10)
                        PosterShadowTone.COVER, PosterShadowTone.NEUTRAL -> Color.argb((strength * 125).toInt().coerceIn(0, 150), 4, 6, 10)
                    }
                    val bw = alphaBmp.width.toFloat().coerceAtLeast(1f)
                    val bh = alphaBmp.height.toFloat().coerceAtLeast(1f)
                    val baseScale = if (photoTransform.fitToScreen) {
                        kotlin.math.min(dst.width() / bw, dst.height() / bh)
                    } else {
                        max(dst.width() / bw, dst.height() / bh)
                    }
                    val finalScale = baseScale * photoTransform.zoom.coerceIn(0.6f, 2.5f) * kenBurnsScale.coerceAtLeast(1f)
                    val shadowPaint = Paint(BITMAP_PAINT_FLAGS).apply {
                        this.colorFilter = android.graphics.PorterDuffColorFilter(shadowColor, PorterDuff.Mode.SRC_IN)
                        maskFilter = BlurMaskFilter(max(4f, dst.width() * (0.015f + glass.shadowBlur * 0.03f)), BlurMaskFilter.Blur.NORMAL)
                    }
                    canvas.save()
                    canvas.clipRect(dst)
                    canvas.translate(
                        dst.centerX() + photoTransform.panX.coerceIn(-0.4f, 0.4f) * dst.width() + sdx,
                        dst.centerY() + photoTransform.panY.coerceIn(-0.4f, 0.4f) * dst.height() + sdy,
                    )
                    canvas.rotate(photoTransform.rotationDeg.coerceIn(-30f, 30f))
                    canvas.scale(if (photoTransform.mirror) -finalScale else finalScale, finalScale)
                    canvas.drawBitmap(alphaBmp, -bw * 0.5f, -bh * 0.5f, shadowPaint)
                    canvas.restore()
                } finally {
                    if (!alphaBmp.isRecycled) alphaBmp.recycle()
                }
            }
        }
        drawPhotoTransformedBitmap(canvas, cutout, dst, photoTransform, kenBurnsScale, photoColorFilter)
    }

    private fun drawGlowHalos(
        canvas: Canvas,
        w: Int,
        h: Int,
        config: PosterConfig,
        tints: List<Int?>,
    ) {
        val glow = config.look.glow.coerceIn(0f, 1f)
        if (glow <= 0.02f) return
        val slots = config.slots.take(PosterConfig.MAX_SONGS)
        slots.forEachIndexed { idx, slot ->
            val tint = tints.getOrNull(idx) ?: Color.rgb(172, 188, 224)
            val cx = slot.xFrac * w
            val cy = slot.yFrac * h
            val r = w * 0.44f * slot.scale.coerceIn(0.6f, 1.4f)
            val alpha = (glow * 120).toInt().coerceIn(0, 150)
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                shader = RadialGradient(
                    cx, cy, r,
                    intArrayOf(
                        Color.argb(alpha, Color.red(tint), Color.green(tint), Color.blue(tint)),
                        Color.TRANSPARENT,
                    ),
                    null,
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawCircle(cx, cy, r, p)
        }
    }

    private fun drawKeyLight(canvas: Canvas, w: Int, h: Int, keyLight: Float) {
        val kl = keyLight.coerceIn(0f, 1f)
        if (kl <= 0.02f) return
        val alpha = (kl * 86).toInt().coerceIn(0, 110)
        val radius = max(w, h) * 0.65f
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = RadialGradient(
                w * 0.22f, h * 0.14f, radius,
                intArrayOf(Color.argb(alpha, 255, 250, 242), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    }

    private fun drawGrainOverlay(canvas: Canvas, w: Int, h: Int, grain: Float) {
        val g = grain.coerceIn(0f, 1f)
        if (g <= 0.02f) return
        val dotCount = (2800 * g).toInt().coerceIn(200, 3200)
        val dotPaint = Paint().apply {
            strokeWidth = max(1.2f, w * 0.0014f)
        }
        var state = 0x517CC1B7L
        val maxAlpha = (g * 48).toInt().coerceIn(8, 60)
        repeat(dotCount) { i ->
            state = state * 6364136223846793005L + 1442695040888963407L
            val fx = ((state ushr 33) and 0xFFFFL) / 65535f
            val fy = ((state ushr 17) and 0xFFFFL) / 65535f
            val bright = (i and 1) == 0
            dotPaint.color = if (bright) Color.argb(maxAlpha, 255, 255, 255) else Color.argb(maxAlpha, 12, 12, 16)
            canvas.drawPoint(fx * w, fy * h, dotPaint)
        }
    }

    private fun drawStickerItems(
        canvas: Canvas,
        w: Int,
        h: Int,
        stickers: List<PosterStickerItem>,
        stickerBitmaps: Map<String, Bitmap>,
    ) {
        if (stickers.isEmpty()) return
        stickers.take(PosterStickerItem.MAX_STICKERS).forEach { st ->
            val cx = st.xFrac * w
            val cy = st.yFrac * h
            val sizePx = w * 0.14f * st.size.coerceIn(0.4f, 2.4f)
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(st.rotationDeg)
            if (st.mirror) canvas.scale(-1f, 1f)
            when (st.kind) {
                PosterStickerKind.SPARKLE -> {
                    drawCornerStarGlint(canvas, 0f, 0f, sizePx * 0.55f, intensity = 0.92f)
                }
                PosterStickerKind.BIRD -> {
                    val wingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(235, 245, 247, 252)
                        style = Paint.Style.STROKE
                        strokeWidth = max(2.2f, sizePx * 0.075f)
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                    }
                    val p = Path().apply {
                        moveTo(-sizePx * 0.45f, -sizePx * 0.12f)
                        quadTo(-sizePx * 0.18f, -sizePx * 0.36f, 0f, 0f)
                        quadTo(sizePx * 0.18f, -sizePx * 0.36f, sizePx * 0.45f, -sizePx * 0.12f)
                    }
                    canvas.drawPath(p, wingPaint)
                }
                PosterStickerKind.USER_PHOTO -> {
                    val bmp = stickerBitmaps[st.uid]?.takeIf { !it.isRecycled }
                    if (bmp != null) {
                        val aspect = bmp.height.toFloat().coerceAtLeast(1f) / bmp.width.toFloat().coerceAtLeast(1f)
                        val drawW = sizePx * 1.45f
                        val drawH = drawW * aspect
                        val rect = RectF(-drawW * 0.5f, -drawH * 0.5f, drawW * 0.5f, drawH * 0.5f)
                        drawRoundedArtwork(canvas, bmp, rect, drawW * 0.12f)
                    }
                }
            }
            canvas.restore()
        }
    }

    private fun drawTextItems(
        canvas: Canvas,
        w: Int,
        h: Int,
        texts: List<PosterTextItem>,
        boldTf: Typeface,
        regularTf: Typeface,
    ) {
        if (texts.isEmpty()) return
        texts.take(PosterTextItem.MAX_TEXTS).forEach { item ->
            val label = item.text.trim()
            if (label.isEmpty()) return@forEach
            val cx = item.xFrac * w
            val cy = item.yFrac * h
            val textSizePx = w * 0.056f * item.size.coerceIn(0.5f, 2.2f)
            val paint = TextPaint(TEXT_PAINT_FLAGS).apply {
                color = item.colorArgb
                textSize = textSizePx
                typeface = when (item.style) {
                    PosterTextStyle.CLEAN -> regularTf
                    PosterTextStyle.BOLD, PosterTextStyle.HIGHLIGHT, PosterTextStyle.OUTLINE -> boldTf
                    PosterTextStyle.SERIF -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
                }
                setShadowLayer(w * 0.008f, 0f, w * 0.003f, Color.argb(135, 0, 0, 0))
            }
            val tw = paint.measureText(label)
            val fm = paint.fontMetrics
            val baselineY = -(fm.ascent + fm.descent) * 0.5f

            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(item.rotationDeg)
            when (item.style) {
                PosterTextStyle.HIGHLIGHT -> {
                    val padX = textSizePx * 0.45f
                    val padY = textSizePx * 0.28f
                    val box = RectF(-tw * 0.5f - padX, fm.ascent + baselineY - padY * 0.5f, tw * 0.5f + padX, fm.descent + baselineY + padY * 0.5f)
                    val bgLuminance = (0.299f * Color.red(item.colorArgb) + 0.587f * Color.green(item.colorArgb) + 0.114f * Color.blue(item.colorArgb))
                    val pillColor = if (bgLuminance > 140f) Color.argb(205, 16, 18, 24) else Color.argb(218, 245, 247, 250)
                    canvas.drawRoundRect(box, textSizePx * 0.36f, textSizePx * 0.36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pillColor })
                }
                PosterTextStyle.OUTLINE -> {
                    val strokePaint = TextPaint(paint).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = max(2.2f, textSizePx * 0.11f)
                        color = Color.argb(210, 12, 14, 20)
                    }
                    canvas.drawText(label, -tw * 0.5f, baselineY, strokePaint)
                }
                else -> Unit
            }
            canvas.drawText(label, -tw * 0.5f, baselineY, paint)
            canvas.restore()
        }
    }

    internal fun computeCardTimestamps(durationMs: Long, progress: Float): Pair<String, String> {
        val totalSec = if (durationMs >= 1_000L) (durationMs / 1000L).toInt() else 225
        val clampedProgress = progress.coerceIn(0f, 1f)
        val elapsedSec = (totalSec * clampedProgress).toInt().coerceIn(0, totalSec)
        val remSec = (totalSec - elapsedSec).coerceAtLeast(0)
        val elapsedText = String.format(Locale.US, "%d:%02d", elapsedSec / 60, elapsedSec % 60)
        val remText = String.format(Locale.US, "-%d:%02d", remSec / 60, remSec % 60)
        return elapsedText to remText
    }

    private fun truncate(text: String, paint: TextPaint, maxW: Float): String {
        if (paint.measureText(text) <= maxW) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxW) end--
        return text.substring(0, end) + "…"
    }

    private suspend fun loadHighResArtworkBitmap(
        context: Context,
        rawUrl: String,
        client: OkHttpClient,
        maxDim: Int,
    ): Bitmap? {
        val upgraded = SubjectCutoutEngine.upgradeArtworkUrlForHighRes(rawUrl)
        if (upgraded != rawUrl) {
            loadUriBitmap(context, Uri.parse(upgraded), client, maxDim)?.let { return it }
        }
        return loadUriBitmap(context, Uri.parse(rawUrl), client, maxDim)
    }

    private suspend fun loadUriBitmap(
        context: Context,
        uri: Uri,
        client: OkHttpClient,
        maxDim: Int,
        targetWidth: Int? = null,
        targetHeight: Int? = null,
    ): Bitmap? {
        val scheme = uri.scheme?.lowercase().orEmpty()
        return if (scheme == "http" || scheme == "https") {
            runCatching {
                val bytes = client.newCall(Request.Builder().url(uri.toString()).get().build()).execute().use { res ->
                    if (!res.isSuccessful) return null
                    res.body.bytes()
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val sample = if (targetWidth != null && targetHeight != null) {
                    SubjectCutoutEngine.computeSampleSizeForCanvas(
                        rawWidth = bounds.outWidth,
                        rawHeight = bounds.outHeight,
                        targetWidth = targetWidth,
                        targetHeight = targetHeight,
                        maxLongSide = max(maxDim, 3840),
                    )
                } else {
                    SubjectCutoutEngine.computeSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            }.getOrNull()
        } else if (targetWidth != null && targetHeight != null) {
            SubjectCutoutEngine.decodeSafeOrientedBitmapForCanvas(
                context = context,
                uri = uri,
                targetWidth = targetWidth,
                targetHeight = targetHeight,
                maxLongSide = max(maxDim, 3840),
            )
        } else {
            SubjectCutoutEngine.decodeSafeOrientedBitmap(context, uri, maxDim)
        }
    }

    /**
     * Computes aspect-ratio-preserving blur buffer dimensions so non-square photos (e.g. 9:16
     * portraits or 16:9 landscapes) are NEVER squashed into 1:1 squares during fast box blur.
     */
    internal fun computeProportionalBlurSize(
        srcWidth: Int,
        srcHeight: Int,
        maxDim: Int = 360,
    ): Pair<Int, Int> {
        if (srcWidth <= 0 || srcHeight <= 0) return 16 to 16
        val safeMax = maxDim.coerceIn(32, 1080).toFloat()
        val longest = max(srcWidth, srcHeight).toFloat()
        val quarterCap = if (maxDim <= 360) 0.25f else 0.50f
        val scale = minOf(quarterCap, safeMax / longest).coerceAtMost(1f)
        val outW = (srcWidth * scale).roundToInt().coerceAtLeast(16)
        val outH = (srcHeight * scale).roundToInt().coerceAtLeast(16)
        return outW to outH
    }

    internal fun fastBoxBlur(src: Bitmap, radius: Int, maxDim: Int = 360): Bitmap {
        if (src.isRecycled || src.width <= 1 || src.height <= 1) {
            return Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        }
        val (smallW, smallH) = computeProportionalBlurSize(src.width, src.height, maxDim)
        val scaled = Bitmap.createScaledBitmap(src, smallW, smallH, true)
        val w = scaled.width
        val h = scaled.height
        val pix = IntArray(w * h)
        val tmp = IntArray(w * h)
        scaled.getPixels(pix, 0, w, 0, 0, w, h)
        if (scaled !== src) scaled.recycle()

        val r = radius.coerceIn(2, 16)
        val div = r * 2 + 1
        val wMax = w - 1
        val hMax = h - 1
        repeat(2) {
            for (y in 0 until h) {
                var sr = 0
                var sg = 0
                var sb = 0
                val row = y * w
                for (i in -r..r) {
                    val p = pix[row + i.coerceIn(0, wMax)]
                    sr += (p ushr 16) and 0xFF
                    sg += (p ushr 8) and 0xFF
                    sb += p and 0xFF
                }
                for (x in 0 until w) {
                    tmp[row + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                    val outP = pix[row + (x - r).coerceIn(0, wMax)]
                    val inP = pix[row + (x + r + 1).coerceIn(0, wMax)]
                    sr += ((inP ushr 16) and 0xFF) - ((outP ushr 16) and 0xFF)
                    sg += ((inP ushr 8) and 0xFF) - ((outP ushr 8) and 0xFF)
                    sb += (inP and 0xFF) - (outP and 0xFF)
                }
            }
            for (x in 0 until w) {
                var sr = 0
                var sg = 0
                var sb = 0
                for (i in -r..r) {
                    val p = tmp[i.coerceIn(0, hMax) * w + x]
                    sr += (p ushr 16) and 0xFF
                    sg += (p ushr 8) and 0xFF
                    sb += p and 0xFF
                }
                for (y in 0 until h) {
                    pix[y * w + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                    val outP = tmp[(y - r).coerceIn(0, hMax) * w + x]
                    val inP = tmp[(y + r + 1).coerceIn(0, hMax) * w + x]
                    sr += ((inP ushr 16) and 0xFF) - ((outP ushr 16) and 0xFF)
                    sg += ((inP ushr 8) and 0xFF) - ((outP ushr 8) and 0xFF)
                    sb += (inP and 0xFF) - (outP and 0xFF)
                }
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pix, 0, w, 0, 0, w, h)
        return out
    }

    private fun androidColor(c: androidx.compose.ui.graphics.Color): Int =
        Color.rgb((c.red * 255).toInt().coerceIn(0, 255), (c.green * 255).toInt().coerceIn(0, 255), (c.blue * 255).toInt().coerceIn(0, 255))

    suspend fun savePosterToGallery(context: Context, bitmap: Bitmap): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val nowMs = System.currentTimeMillis()
            val nowSec = nowMs / 1000L
            val fileName = "Lirava_Poster_$nowMs.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.TITLE, "Lirava Story Poster")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Lirava Posters")
                    put(MediaStore.Images.Media.WIDTH, bitmap.width)
                    put(MediaStore.Images.Media.HEIGHT, bitmap.height)
                    put(MediaStore.Images.Media.DATE_TAKEN, nowMs)
                    put(MediaStore.Images.Media.DATE_ADDED, nowSec)
                    put(MediaStore.Images.Media.DATE_MODIFIED, nowSec)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val uri = resolver.insert(collection, values)
                    ?: error("Unable to create file in Gallery")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                            error("Failed to write PNG to Gallery")
                        }
                        out.flush()
                    } ?: error("Unable to open Gallery output stream")
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    values.put(MediaStore.Images.Media.DATE_MODIFIED, System.currentTimeMillis() / 1000L)
                    resolver.update(uri, values, null, null)
                } catch (e: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
                "Saved to Gallery · Pictures/Lirava Posters"
            } else {
                @Suppress("DEPRECATION")
                val publicDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "Lirava Posters",
                )
                if (!publicDir.exists() && !publicDir.mkdirs()) {
                    error("Storage permission is required to save to Gallery")
                }
                val outFile = File(publicDir, fileName)
                FileOutputStream(outFile).use { fos ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                        error("Failed to write PNG to Gallery")
                    }
                    fos.flush()
                }
                runCatching {
                    MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf("image/png"), null)
                }
                "Saved to Gallery · Pictures/Lirava Posters"
            }
        }
    }

    suspend fun sharePosterPng(context: Context, bitmap: Bitmap, tracks: List<Track>): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
                val outFile = File(dir, "lirava_story_poster.png")
                FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                    fos.flush()
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
                val summary = tracks.take(PosterConfig.MAX_SONGS).joinToString(" · ") { "${it.title} - ${it.artist}" }
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    if (summary.isNotBlank()) putExtra(Intent.EXTRA_TEXT, summary)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                withContext(Dispatchers.Main) {
                    context.startActivity(Intent.createChooser(shareIntent, "Share Poster PNG"))
                }
            }
        }
}
