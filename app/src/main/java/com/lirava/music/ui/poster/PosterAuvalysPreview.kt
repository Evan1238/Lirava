package com.lirava.music.ui.poster

import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter as AndroidColorMatrixColorFilter
import android.graphics.Matrix as AndroidMatrix
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.VolumeMute
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.lirava.music.designsystem.components.ArtworkMeshPalette
import com.lirava.music.designsystem.components.TrackArtwork
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
internal fun AuvalysPosterStagePreview(
    config: PosterConfig,
    selectedTrackId: String?,
    selectedTextUid: String?,
    selectedStickerUid: String?,
    previewBgFrame: Bitmap?,
    blurredBgFrame: Bitmap?,
    cutoutBitmap: Bitmap?,
    stickerBitmaps: Map<String, Bitmap>,
    cardTints: Map<String, Color>,
    palette: ArtworkMeshPalette,
    animateMotion: Boolean,
    livePhaseProvider: () -> Float,
    videoBgUri: String?,
    isVideoPlaying: Boolean,
    onSelectCard: (String) -> Unit,
    onTransformCard: (String, Float, Float, Float, Float) -> Unit,
    onSelectText: (String) -> Unit,
    onTransformText: (String, Float, Float, Float, Float) -> Unit,
    onSelectSticker: (String) -> Unit,
    onTransformSticker: (String, Float, Float, Float, Float) -> Unit,
    onClearSelection: () -> Unit = {},
    onTransformPhoto: (Float, Float, Float, Float) -> Unit = { _, _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val cmFilter = remember(config.adjustments, config.look.grade) {
        ColorFilter.colorMatrix(ColorMatrix(config.combinedColorMatrix().array))
    }
    val previewImageBitmap = remember(previewBgFrame) {
        previewBgFrame?.takeIf { !it.isRecycled }?.asImageBitmap()
    }
    val blurredImageBitmap = remember(blurredBgFrame) {
        blurredBgFrame?.takeIf { !it.isRecycled }?.asImageBitmap()
    }
    val cutoutImageBitmap = remember(cutoutBitmap) {
        cutoutBitmap?.takeIf { !it.isRecycled }?.asImageBitmap()
    }
    var videoSurfaceReady by remember(videoBgUri) { mutableStateOf(false) }
    val currentClearSelection by rememberUpdatedState(onClearSelection)
    val currentTransformPhoto by rememberUpdatedState(onTransformPhoto)
    val currentCanTransformBg by rememberUpdatedState(
        config.backgroundUri != null && config.backgroundStyle == PosterBackgroundStyle.ORIGINAL,
    )

    BoxWithConstraints(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(
                when (config.backgroundStyle) {
                    PosterBackgroundStyle.PLAIN -> Brush.radialGradient(
                        listOf(Color(0xFF1D202A), Color(0xFF0A0B0F)),
                    )
                    else -> Brush.linearGradient(listOf(palette.primary, palette.secondary, Color(0xFF0C0C10)))
                },
            )
            .border(0.8.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(20.dp)),
    ) {
        val boxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val boxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val photoT = config.photoTransform
        val photoContentScale = if (photoT.fitToScreen) ContentScale.Fit else ContentScale.Crop
        val effectiveBgBlur = if (config.backgroundStyle == PosterBackgroundStyle.ORIGINAL) {
            val dofBlur = if (config.enableSubjectCutout && cutoutImageBitmap != null) {
                (config.glass.depthOfField * 0.72f).coerceIn(0f, 0.72f)
            } else {
                0f
            }
            maxOf(config.adjustments.blur, dofBlur)
        } else {
            0f
        }

        // Empty-canvas gesture catcher: tap deselects overlays; drag/pinch pans & zooms background photo/video
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(boxW, boxH) {
                    detectTapGestures { currentClearSelection() }
                }
                .pointerInput(boxW, boxH) {
                    detectTransformGestures { _, pan, zoom, rotation ->
                        if (currentCanTransformBg) {
                            currentTransformPhoto(pan.x / boxW, pan.y / boxH, zoom, rotation)
                        }
                    }
                },
        )

        // Layer 1: Background Style (Original / Blurred Cover / Gradient / Plain) + Ken Burns + Portrait DoF Bokeh
        if (previewImageBitmap != null &&
            (config.backgroundStyle == PosterBackgroundStyle.ORIGINAL || config.backgroundStyle == PosterBackgroundStyle.BLURRED_COVER)
        ) {
            val useHardwareBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && effectiveBgBlur > 0.05f
            Image(
                bitmap = previewImageBitmap,
                contentDescription = null,
                contentScale = photoContentScale,
                colorFilter = cmFilter,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val phase = if (animateMotion && !config.backgroundIsVideo) livePhaseProvider() else 0f
                        val kb = if (animateMotion && !config.backgroundIsVideo) {
                            1f + 0.04f * ((sin(phase * 2f * PI.toFloat()) + 1f) * 0.5f)
                        } else 1f
                        val z = photoT.zoom.coerceIn(0.65f, 2.8f) * kb
                        scaleX = if (photoT.mirror) -z else z
                        scaleY = z
                        translationX = photoT.panX * boxW
                        translationY = photoT.panY * boxH
                        rotationZ = photoT.rotationDeg
                    }
                    .then(
                        if (useHardwareBlur) Modifier.blur((effectiveBgBlur * 16f).dp) else Modifier,
                    ),
            )
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
                effectiveBgBlur > 0.05f &&
                blurredImageBitmap != null &&
                videoBgUri.isNullOrBlank()
            ) {
                Image(
                    bitmap = blurredImageBitmap,
                    contentDescription = null,
                    contentScale = photoContentScale,
                    colorFilter = cmFilter,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val phase = if (animateMotion && !config.backgroundIsVideo) livePhaseProvider() else 0f
                            val kb = if (animateMotion && !config.backgroundIsVideo) {
                                1f + 0.04f * ((sin(phase * 2f * PI.toFloat()) + 1f) * 0.5f)
                            } else 1f
                            val z = photoT.zoom.coerceIn(0.65f, 2.8f) * kb
                            scaleX = if (photoT.mirror) -z else z
                            scaleY = z
                            translationX = photoT.panX * boxW
                            translationY = photoT.panY * boxH
                            rotationZ = photoT.rotationDeg
                            alpha = effectiveBgBlur.coerceIn(0f, 1f)
                        },
                )
            }
        }

        if (!videoBgUri.isNullOrBlank() && config.backgroundStyle == PosterBackgroundStyle.ORIGINAL) {
            LiveVideoBackdropView(
                uriString = videoBgUri,
                isPlaying = isVideoPlaying,
                adjustments = config.adjustments,
                colorGrade = config.look.grade,
                photoTransform = photoT,
                effectiveBlur = effectiveBgBlur,
                onFirstFrameRendered = { videoSurfaceReady = true },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val z = photoT.zoom.coerceIn(0.65f, 2.8f)
                        scaleX = if (photoT.mirror) -z else z
                        scaleY = z
                        translationX = photoT.panX * boxW
                        translationY = photoT.panY * boxH
                        rotationZ = photoT.rotationDeg
                        alpha = if (videoSurfaceReady) 1f else 0f
                    },
            )
        }

        if (config.adjustments.dim > 0.01f &&
            (config.backgroundStyle == PosterBackgroundStyle.ORIGINAL || config.backgroundStyle == PosterBackgroundStyle.BLURRED_COVER)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = config.adjustments.dim)),
            )
        }
        if (config.adjustments.vignette > 0.02f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = config.adjustments.vignette * 0.8f)),
                        ),
                    ),
            )
        }

        // Glow Halos behind floating player cards
        if (config.look.glow > 0.02f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val g = config.look.glow.coerceIn(0f, 1f)
                config.slots.take(PosterConfig.MAX_SONGS).forEach { slot ->
                    val tint = cardTints[slot.track.id] ?: Color(0xFFACBBE0)
                    val cx = slot.xFrac * size.width
                    val cy = slot.yFrac * size.height
                    val r = size.width * 0.44f * slot.scale.coerceIn(0.6f, 1.4f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(tint.copy(alpha = g * 0.45f), Color.Transparent),
                            center = Offset(cx, cy),
                            radius = r,
                        ),
                        radius = r,
                        center = Offset(cx, cy),
                    )
                }
            }
        }

        // Layer 2: Behind-Subject Floating Auvalys Glass Player Cards
        config.slots.forEachIndexed { idx, slot ->
            if (slot.behindSubject) {
                key(slot.track.id) {
                    AuvalysFloatingGlassCard(
                        slot = slot,
                        idx = idx,
                        boxW = boxW,
                        boxH = boxH,
                        config = config,
                        blurredImageBitmap = blurredImageBitmap,
                        bgColorFilter = cmFilter,
                        adaptiveTint = cardTints[slot.track.id],
                        animateMotion = animateMotion,
                        livePhaseProvider = livePhaseProvider,
                        isSelected = slot.track.id == selectedTrackId,
                        onSelect = { onSelectCard(slot.track.id) },
                        onTransform = { dx, dy, zoom, rot ->
                            onTransformCard(slot.track.id, dx / boxW, dy / boxH, zoom, rot)
                        },
                    )
                }
            }
        }

        // Layer 3: Foreground Subject Cutout overlapping behind-subject cards
        if (config.backgroundStyle == PosterBackgroundStyle.ORIGINAL &&
            config.enableSubjectCutout &&
            cutoutImageBitmap != null
        ) {
            Image(
                bitmap = cutoutImageBitmap,
                contentDescription = "Subject Cutout",
                contentScale = photoContentScale,
                colorFilter = cmFilter,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val phase = if (animateMotion && !config.backgroundIsVideo) livePhaseProvider() else 0f
                        val kb = if (animateMotion && !config.backgroundIsVideo) {
                            1f + 0.04f * ((sin(phase * 2f * PI.toFloat()) + 1f) * 0.5f)
                        } else 1f
                        val z = photoT.zoom.coerceIn(0.6f, 2.5f) * kb
                        scaleX = if (photoT.mirror) -z else z
                        scaleY = z
                        translationX = photoT.panX * boxW
                        translationY = photoT.panY * boxH
                        rotationZ = photoT.rotationDeg
                    },
            )
        }

        // Layer 4: In-Front Auvalys Cards
        config.slots.forEachIndexed { idx, slot ->
            if (!slot.behindSubject) {
                key(slot.track.id) {
                    AuvalysFloatingGlassCard(
                        slot = slot,
                        idx = idx,
                        boxW = boxW,
                        boxH = boxH,
                        config = config,
                        blurredImageBitmap = blurredImageBitmap,
                        bgColorFilter = cmFilter,
                        adaptiveTint = cardTints[slot.track.id],
                        animateMotion = animateMotion,
                        livePhaseProvider = livePhaseProvider,
                        isSelected = slot.track.id == selectedTrackId,
                        onSelect = { onSelectCard(slot.track.id) },
                        onTransform = { dx, dy, zoom, rot ->
                            onTransformCard(slot.track.id, dx / boxW, dy / boxH, zoom, rot)
                        },
                    )
                }
            }
        }

        // Studio Key Light radial falloff
        if (config.look.keyLight > 0.02f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color(0xFFFFFAF2).copy(alpha = (config.look.keyLight * 0.30f).coerceIn(0f, 0.42f)),
                                Color.Transparent,
                            ),
                            center = Offset(boxW * 0.22f, boxH * 0.14f),
                            radius = maxOf(boxW, boxH) * 0.65f,
                        ),
                    ),
            )
        }

        // Interactive Stickers Overlay
        config.stickers.take(PosterStickerItem.MAX_STICKERS).forEach { sticker ->
            key(sticker.uid) {
                val bmp = stickerBitmaps[sticker.uid]?.takeIf { !it.isRecycled }?.asImageBitmap()
                PosterStickerOverlayItem(
                    sticker = sticker,
                    bitmap = bmp,
                    boxW = boxW,
                    boxH = boxH,
                    isSelected = sticker.uid == selectedStickerUid,
                    onSelect = { onSelectSticker(sticker.uid) },
                    onTransform = { dx, dy, zoom, rot ->
                        onTransformSticker(sticker.uid, dx / boxW, dy / boxH, zoom, rot)
                    },
                )
            }
        }

        // Interactive Custom Texts Overlay
        config.texts.take(PosterTextItem.MAX_TEXTS).forEach { item ->
            key(item.uid) {
                PosterTextOverlayItem(
                    item = item,
                    boxW = boxW,
                    boxH = boxH,
                    isSelected = item.uid == selectedTextUid,
                    onSelect = { onSelectText(item.uid) },
                    onTransform = { dx, dy, zoom, rot ->
                        onTransformText(item.uid, dx / boxW, dy / boxH, zoom, rot)
                    },
                )
            }
        }

        // Subtle Film Grain overlay
        if (config.look.grain > 0.02f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val g = config.look.grain.coerceIn(0f, 1f)
                val count = (450 * g).toInt().coerceIn(40, 520)
                var seed = 0x517CC1B7L
                val dotAlpha = (g * 0.18f).coerceIn(0.03f, 0.24f)
                repeat(count) { i ->
                    seed = seed * 6364136223846793005L + 1442695040888963407L
                    val fx = ((seed ushr 33) and 0xFFFFL) / 65535f
                    val fy = ((seed ushr 17) and 0xFFFFL) / 65535f
                    drawCircle(
                        color = if ((i and 1) == 0) Color.White.copy(alpha = dotAlpha) else Color.Black.copy(alpha = dotAlpha),
                        radius = 0.9f,
                        center = Offset(fx * size.width, fy * size.height),
                    )
                }
            }
        }

        // Bottom Scrim + Caption + Lirava Watermark
        if (config.caption.isNotBlank() || config.showWatermark) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.56f))))
                    .padding(bottom = 14.dp, top = 16.dp, start = 16.dp, end = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (config.caption.isNotBlank()) {
                    Text(
                        text = config.caption,
                        color = Color.White,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.28f))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                if (config.showWatermark) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                        Text("Lirava", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun LiveVideoBackdropView(
    uriString: String,
    isPlaying: Boolean,
    adjustments: PosterPhotoAdjustments,
    colorGrade: PosterColorGrade,
    photoTransform: PosterPhotoTransform = PosterPhotoTransform(),
    effectiveBlur: Float = adjustments.blur,
    onFirstFrameRendered: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val currentIsPlaying by rememberUpdatedState(isPlaying)
    val currentFitToScreen by rememberUpdatedState(photoTransform.fitToScreen)
    val currentOnReady by rememberUpdatedState(onFirstFrameRendered)
    val playerRef = remember(uriString) { arrayOfNulls<MediaPlayer>(1) }
    val preparedRef = remember(uriString) { booleanArrayOf(false) }
    val surfaceRef = remember(uriString) { arrayOfNulls<Surface>(1) }
    val videoSizeRef = remember(uriString) { intArrayOf(0, 0) }
    val textureViewRef = remember(uriString) { arrayOfNulls<TextureView>(1) }

    fun applyCenterCrop(tv: TextureView) {
        val vw = tv.width
        val vh = tv.height
        val vidW = videoSizeRef[0]
        val vidH = videoSizeRef[1]
        if (vw <= 0 || vh <= 0 || vidW <= 0 || vidH <= 0) return
        val scale = if (currentFitToScreen) {
            minOf(vw.toFloat() / vidW, vh.toFloat() / vidH)
        } else {
            maxOf(vw.toFloat() / vidW, vh.toFloat() / vidH)
        }
        val matrix = AndroidMatrix()
        matrix.setScale((vidW * scale) / vw, (vidH * scale) / vh, vw * 0.5f, vh * 0.5f)
        tv.setTransform(matrix)
    }

    LaunchedEffect(photoTransform.fitToScreen, uriString) {
        textureViewRef[0]?.let { applyCenterCrop(it) }
    }

    LaunchedEffect(isPlaying, uriString) {
        val mp = playerRef[0]
        if (mp != null && preparedRef[0]) {
            runCatching {
                if (isPlaying && !mp.isPlaying) {
                    mp.start()
                } else if (!isPlaying && mp.isPlaying) {
                    mp.pause()
                }
            }
        }
    }

    LaunchedEffect(adjustments, colorGrade, effectiveBlur, uriString) {
        val tv = textureViewRef[0] ?: return@LaunchedEffect
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val combined = adjustments.toAndroidColorMatrix().apply { postConcat(colorGrade.toColorMatrix()) }
            val colorFx = RenderEffect.createColorFilterEffect(AndroidColorMatrixColorFilter(combined))
            val finalFx = if (effectiveBlur > 0.05f) {
                val r = (effectiveBlur * 22f).coerceIn(1f, 32f)
                RenderEffect.createChainEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP), colorFx)
            } else {
                colorFx
            }
            tv.setRenderEffect(finalFx)
        }
    }

    DisposableEffect(uriString) {
        onDispose {
            preparedRef[0] = false
            playerRef[0]?.let { mp ->
                runCatching { if (mp.isPlaying) mp.stop() }
                runCatching { mp.release() }
            }
            playerRef[0] = null
            surfaceRef[0]?.let { runCatching { it.release() } }
            surfaceRef[0] = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                val tv = this
                textureViewRef[0] = tv
                isOpaque = true
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                        val s = Surface(st)
                        surfaceRef[0] = s
                        runCatching {
                            val mp = MediaPlayer().apply {
                                setSurface(s)
                                setVolume(0f, 0f)
                                isLooping = true
                                setOnVideoSizeChangedListener { _, w, h ->
                                    videoSizeRef[0] = w
                                    videoSizeRef[1] = h
                                    applyCenterCrop(tv)
                                }
                                setOnInfoListener { _, what, _ ->
                                    if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                                        currentOnReady()
                                    }
                                    false
                                }
                                setOnPreparedListener { readyMp ->
                                    preparedRef[0] = true
                                    videoSizeRef[0] = readyMp.videoWidth
                                    videoSizeRef[1] = readyMp.videoHeight
                                    applyCenterCrop(tv)
                                    if (currentIsPlaying) {
                                        readyMp.start()
                                    }
                                    currentOnReady()
                                }
                                setDataSource(context, Uri.parse(uriString))
                                prepareAsync()
                            }
                            playerRef[0] = mp
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                        applyCenterCrop(tv)
                    }

                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        preparedRef[0] = false
                        playerRef[0]?.let { mp ->
                            runCatching { if (mp.isPlaying) mp.stop() }
                            runCatching { mp.release() }
                        }
                        playerRef[0] = null
                        surfaceRef[0]?.let { runCatching { it.release() } }
                        surfaceRef[0] = null
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                }
            }
        },
        update = { tv ->
            textureViewRef[0] = tv
            applyCenterCrop(tv)
        },
    )
}

@Composable
private fun AuvalysFloatingGlassCard(
    slot: PosterCardSlot,
    idx: Int,
    boxW: Float,
    boxH: Float,
    config: PosterConfig,
    blurredImageBitmap: ImageBitmap?,
    bgColorFilter: ColorFilter?,
    adaptiveTint: Color?,
    animateMotion: Boolean,
    livePhaseProvider: () -> Float,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onTransform: (Float, Float, Float, Float) -> Unit,
) {
    val density = LocalDensity.current
    val currentSlot by rememberUpdatedState(slot)
    val currentTransform by rememberUpdatedState(onTransform)
    val currentSelect by rememberUpdatedState(onSelect)
    val currentAnimate by rememberUpdatedState(animateMotion)

    val isMinimalPill = config.cardStyle == PosterCardStyle.MINIMAL_TAG
    val cardWpx = if (isMinimalPill) boxW * 0.56f else boxW * 0.365f
    // Auvalys 440x660 (2:3) card proportion
    val cardHpx = if (isMinimalPill) boxW * 0.16f else cardWpx * 1.50f
    val cardWdp = with(density) { cardWpx.toDp() }
    val cardHdp = with(density) { cardHpx.toDp() }
    val boxWdp = with(density) { boxW.toDp() }
    val boxHdp = with(density) { boxH.toDp() }

    val glass = config.glass
    val cornerDp: Dp = if (isMinimalPill) {
        with(density) { (cardHpx * 0.28f).toDp() }
    } else {
        with(density) { (cardWpx * ((18f + glass.corners.coerceIn(0f, 1f) * 42f) / 440f)).toDp() }
    }

    val isDarkText = config.cardTheme == PosterCardTheme.FROST_LIGHT
    val tintColor = if (config.adaptiveCardTint && adaptiveTint != null) adaptiveTint else Color(0xFFAEB2BE)
    val opacity = ((glass.opacity * 0.55f + config.cardOpacity * 0.45f) * 0.85f + glass.frost * 0.15f).coerceIn(0.24f, 0.96f)
    val (topCardColor, botCardColor) = when (config.cardTheme) {
        PosterCardTheme.LIQUID_FROST -> {
            Color(
                red = (tintColor.red * 0.34f + 0.49f).coerceAtMost(1f),
                green = (tintColor.green * 0.34f + 0.50f).coerceAtMost(1f),
                blue = (tintColor.blue * 0.38f + 0.55f).coerceAtMost(1f),
                alpha = (opacity * 0.66f).coerceIn(0.26f, 0.84f),
            ) to Color(
                red = (tintColor.red * 0.42f + 0.20f).coerceAtMost(1f),
                green = (tintColor.green * 0.42f + 0.22f).coerceAtMost(1f),
                blue = (tintColor.blue * 0.46f + 0.27f).coerceAtMost(1f),
                alpha = (opacity * 0.80f).coerceIn(0.32f, 0.90f),
            )
        }
        PosterCardTheme.FROST_LIGHT -> {
            Color(0xFFF6F7FB).copy(alpha = (opacity * 0.93f).coerceIn(0.55f, 0.96f)) to
                Color(0xFFE0E4EC).copy(alpha = (opacity * 0.89f).coerceIn(0.50f, 0.94f))
        }
        PosterCardTheme.DARK_GLASS -> {
            tintColor.copy(alpha = (opacity * 0.86f).coerceIn(0.45f, 0.94f)) to
                Color(0xFF14161D).copy(alpha = (opacity * 0.84f).coerceIn(0.42f, 0.92f))
        }
        PosterCardTheme.SOLID_GRAPHITE -> {
            Color(0xFF22242C).copy(alpha = (opacity * 0.96f).coerceIn(0.65f, 0.98f)) to
                Color(0xFF14161C).copy(alpha = (opacity * 0.96f).coerceIn(0.65f, 0.98f))
        }
    }

    // Auvalys exact typography tokens (#FFC3C9D4 header, #FFF5F7FA title, #FFA3AAB7 artist)
    val hdrColor = if (isDarkText) Color(0xFF535866) else Color(0xFFC3C9D4)
    val textPrim = if (isDarkText) Color(0xFF14161D) else Color(0xFFF5F7FA)
    val textSec = if (isDarkText) Color(0xFF2B2E38) else Color(0xFFA3AAB7)

    val progress = (0.36f + (idx * 0.12f) % 0.34f)
    val (elapsedLabel, remLabel) = PosterRenderer.computeCardTimestamps(slot.track.durationMs, progress)
    val shadowElevDp = (4f + glass.shadowStrength * 14f + glass.shadowBlur * 6f).dp

    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    x = (slot.xFrac * boxW - cardWpx * 0.5f).roundToInt(),
                    y = (slot.yFrac * boxH - cardHpx * 0.5f).roundToInt(),
                )
            }
            .size(width = cardWdp, height = cardHdp)
            .graphicsLayer {
                val (fyNorm, ft) = PosterRenderer.computeContinuousCardMotion(
                    motionPhase = livePhaseProvider(),
                    idx = idx,
                    animateMotion = animateMotion,
                )
                cameraDistance = (8f + (1f - glass.perspective.coerceIn(0f, 1f)) * 22f) * density.density
                rotationY = slot.tiltSideDeg.coerceIn(-45f, 45f)
                rotationX = slot.tiltForwardDeg.coerceIn(-45f, 45f)
                scaleX = slot.scale
                scaleY = slot.scale
                translationY = fyNorm * (boxH * 0.012f)
                rotationZ = slot.rotationDeg + ft
            }
            .pointerInput(slot.track.id) {
                detectTapGestures { currentSelect() }
            }
            .pointerInput(slot.track.id) {
                detectTransformGestures { _, pan, zoom, rotation ->
                    currentSelect()
                    val (_, ft) = PosterRenderer.computeContinuousCardMotion(
                        motionPhase = livePhaseProvider(),
                        idx = idx,
                        animateMotion = currentAnimate,
                    )
                    val (dx, dy) = PosterCardSlot.localPanToCanvasDelta(
                        panX = pan.x,
                        panY = pan.y,
                        rotationDeg = currentSlot.rotationDeg + ft,
                        scale = currentSlot.scale,
                    )
                    currentTransform(dx, dy, zoom, rotation)
                }
            },
    ) {
        val rimBoost = 0.55f + config.look.rim.coerceIn(0f, 1f) * 0.45f
        val isChromaticGlass = config.cardTheme == PosterCardTheme.LIQUID_FROST || config.cardTheme == PosterCardTheme.FROST_LIGHT
        val rimBrush = if (isChromaticGlass && !isSelected) {
            Brush.linearGradient(
                listOf(
                    Color(0xFFFFE7D9).copy(alpha = (0.94f * rimBoost).coerceAtMost(1f)),
                    Color(0xFFD8F6FF).copy(alpha = (0.46f * rimBoost).coerceAtMost(1f)),
                    Color(0xFFE6DCFF).copy(alpha = (0.76f * rimBoost).coerceAtMost(1f)),
                ),
            )
        } else {
            Brush.linearGradient(
                listOf(
                    if (isSelected) Color.White else Color.White.copy(alpha = (0.94f * rimBoost).coerceAtMost(1f)),
                    Color.White.copy(alpha = (0.28f * rimBoost).coerceAtMost(1f)),
                    Color.White.copy(alpha = (0.68f * rimBoost).coerceAtMost(1f)),
                ),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .shadow(shadowElevDp, RoundedCornerShape(cornerDp))
                .clip(RoundedCornerShape(cornerDp)),
        ) {
            if (blurredImageBitmap != null && config.cardTheme != PosterCardTheme.SOLID_GRAPHITE) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val (_, ft) = PosterRenderer.computeContinuousCardMotion(
                                motionPhase = livePhaseProvider(),
                                idx = idx,
                                animateMotion = animateMotion,
                            )
                            val inv = 1f / slot.scale.coerceAtLeast(0.25f)
                            scaleX = inv
                            scaleY = inv
                            rotationZ = -(slot.rotationDeg + ft)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        bitmap = blurredImageBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        colorFilter = bgColorFilter,
                        modifier = Modifier
                            .requiredSize(width = boxWdp, height = boxHdp)
                            .graphicsLayer {
                                val (fyNorm, _) = PosterRenderer.computeContinuousCardMotion(
                                    motionPhase = livePhaseProvider(),
                                    idx = idx,
                                    animateMotion = animateMotion,
                                )
                                translationX = (0.5f - slot.xFrac) * boxW
                                translationY = (0.5f - slot.yFrac) * boxH - fyNorm * (boxH * 0.012f)
                            },
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(listOf(topCardColor, botCardColor))),
            )

            // Cover radial internal ambient glow
            if (config.photoTransform.cardLight > 0.02f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    tintColor.copy(alpha = (config.photoTransform.cardLight * 0.36f).coerceIn(0f, 0.45f)),
                                    Color.Transparent,
                                ),
                                center = Offset(cardWpx * 0.5f, cardHpx * 0.34f),
                                radius = cardWpx * 0.68f,
                            ),
                        ),
                )
            }

            // Diagonal glass reflection
            if (glass.reflection > 0.02f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = (glass.reflection * 0.25f).coerceIn(0f, 0.34f)),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(0.6.dp, Color.Black.copy(alpha = 0.26f), RoundedCornerShape(cornerDp))
                    .padding(0.5.dp)
                    .border(if (isSelected) 1.5.dp else 0.95.dp, rimBrush, RoundedCornerShape(cornerDp)),
            )

            if (isMinimalPill) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrackArtwork(
                        artworkUri = slot.track.artworkUri,
                        artworkKey = slot.track.id,
                        contentDescription = slot.track.title,
                        modifier = Modifier.size(cardHdp - 10.dp),
                        cornerRadius = 6.dp,
                        iconSize = 14.dp,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(slot.track.title, color = textPrim, fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(slot.track.artist, color = textSec, fontSize = 6.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 7.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                        ) {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = hdrColor, modifier = Modifier.size(7.dp))
                            Text("Lirava", color = hdrColor, fontSize = 5.5.sp, fontWeight = FontWeight.Bold)
                        }
                        Text("•••", color = hdrColor, fontSize = 5.5.sp)
                    }

                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (config.cardStyle == PosterCardStyle.VINYL_GLASS) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.74f)
                                    .aspectRatio(1f)
                                    .offset(y = (-4).dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF141418))
                                    .border(0.6.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                            )
                        }
                        TrackArtwork(
                            artworkUri = slot.track.artworkUri,
                            artworkKey = slot.track.id,
                            contentDescription = slot.track.title,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .shadow(4.dp, RoundedCornerShape(6.dp))
                                .border(0.5.dp, Color.White.copy(alpha = 0.42f), RoundedCornerShape(6.dp)),
                            cornerRadius = 6.dp,
                            iconSize = 18.dp,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(slot.track.title, color = textPrim, fontSize = 7.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(slot.track.artist, color = textSec, fontSize = 5.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Rounded.FavoriteBorder, contentDescription = null, tint = textSec, modifier = Modifier.size(8.dp))
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .clip(CircleShape)
                                    .background(textPrim.copy(alpha = 0.25f)),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progress)
                                    .height(2.dp)
                                    .clip(CircleShape)
                                    .background(textPrim),
                            )
                            val knobOffset = (maxWidth - 4.5.dp) * progress
                            Box(
                                modifier = Modifier
                                    .offset(x = knobOffset)
                                    .size(4.5.dp)
                                    .clip(CircleShape)
                                    .background(textPrim),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(elapsedLabel, color = textSec, fontSize = 4.8.sp)
                            Text(remLabel, color = textSec, fontSize = 4.8.sp)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.FastRewind, contentDescription = null, tint = textPrim, modifier = Modifier.size(9.dp))
                        Icon(Icons.Rounded.Pause, contentDescription = null, tint = textPrim, modifier = Modifier.size(10.dp))
                        Icon(Icons.Rounded.FastForward, contentDescription = null, tint = textPrim, modifier = Modifier.size(9.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Rounded.VolumeMute, contentDescription = null, tint = textSec, modifier = Modifier.size(6.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(2.dp)
                                .clip(CircleShape)
                                .background(textPrim.copy(alpha = 0.25f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.66f)
                                    .height(2.dp)
                                    .clip(CircleShape)
                                    .background(textPrim),
                            )
                        }
                        Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = textSec, modifier = Modifier.size(6.dp))
                    }
                }
            }

            // Live sparkle star & optical lens streak on top-left corner
            if (config.enableCornerGlint && (config.look.sparkle > 0.02f || config.look.streak > 0.02f)) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cornerOffset = Offset(size.width * 0.09f, size.width * 0.09f)
                    if (config.look.sparkle > 0.02f) {
                        val sp = config.look.sparkle.coerceIn(0f, 1f)
                        val r = size.width * (0.12f + sp * 0.14f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(Color.White.copy(alpha = 0.85f * sp), Color.Transparent),
                                center = cornerOffset,
                                radius = r * 0.7f,
                            ),
                            radius = r * 0.7f,
                            center = cornerOffset,
                        )
                        rotate(28f, pivot = cornerOffset) {
                            drawLine(
                                color = Color.White.copy(alpha = 0.9f * sp),
                                start = cornerOffset - Offset(r, 0f),
                                end = cornerOffset + Offset(r, 0f),
                                strokeWidth = 1.6f,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = Color.White.copy(alpha = 0.9f * sp),
                                start = cornerOffset - Offset(0f, r * 0.85f),
                                end = cornerOffset + Offset(0f, r * 0.85f),
                                strokeWidth = 1.6f,
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                    if (config.look.streak > 0.02f) {
                        val st = config.look.streak.coerceIn(0f, 1f)
                        val len = size.width * (0.28f + st * 0.28f)
                        rotate(-14f, pivot = cornerOffset) {
                            drawLine(
                                brush = Brush.horizontalGradient(
                                    listOf(Color.Transparent, Color(0xFFE8F2FF).copy(alpha = 0.75f * st), Color.Transparent),
                                    startX = cornerOffset.x - len,
                                    endX = cornerOffset.x + len,
                                ),
                                start = cornerOffset - Offset(len, 0f),
                                end = cornerOffset + Offset(len, 0f),
                                strokeWidth = 2.2f,
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PosterTextOverlayItem(
    item: PosterTextItem,
    boxW: Float,
    boxH: Float,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onTransform: (Float, Float, Float, Float) -> Unit,
) {
    val currentItem by rememberUpdatedState(item)
    val currentSelect by rememberUpdatedState(onSelect)
    val currentTransform by rememberUpdatedState(onTransform)
    val textColor = Color(item.colorArgb)
    val isLightText = textColor.luminance() > 0.55f
    val fontSize = (15f * item.size.coerceIn(0.5f, 2.2f)).sp
    var measuredSize by remember(item.uid) { mutableStateOf(IntSize.Zero) }

    Box(
        modifier = Modifier
            .offset {
                val halfW = if (measuredSize.width > 0) measuredSize.width * 0.5f else 64f
                val halfH = if (measuredSize.height > 0) measuredSize.height * 0.5f else 20f
                IntOffset(
                    x = (item.xFrac * boxW - halfW).roundToInt(),
                    y = (item.yFrac * boxH - halfH).roundToInt(),
                )
            }
            .onSizeChanged { measuredSize = it }
            .graphicsLayer { rotationZ = item.rotationDeg }
            .pointerInput(item.uid) { detectTapGestures { currentSelect() } }
            .pointerInput(item.uid) {
                detectTransformGestures { _, pan, zoom, rot ->
                    currentSelect()
                    val (dx, dy) = PosterCardSlot.localPanToCanvasDelta(
                        panX = pan.x,
                        panY = pan.y,
                        rotationDeg = currentItem.rotationDeg,
                        scale = 1f,
                    )
                    currentTransform(dx, dy, zoom, rot)
                }
            }
            .then(
                if (isSelected) {
                    Modifier.border(1.dp, Color.White.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                } else Modifier,
            )
            .then(
                if (item.style == PosterTextStyle.HIGHLIGHT) {
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isLightText) Color(0xCC101218) else Color(0xDAF5F7FA))
                } else Modifier,
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = item.text,
            color = textColor,
            fontSize = fontSize,
            fontFamily = if (item.style == PosterTextStyle.SERIF) FontFamily.Serif else FontFamily.Default,
            fontWeight = when (item.style) {
                PosterTextStyle.CLEAN -> FontWeight.Medium
                else -> FontWeight.Bold
            },
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PosterStickerOverlayItem(
    sticker: PosterStickerItem,
    bitmap: ImageBitmap?,
    boxW: Float,
    boxH: Float,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onTransform: (Float, Float, Float, Float) -> Unit,
) {
    val density = LocalDensity.current
    val currentSticker by rememberUpdatedState(sticker)
    val currentSelect by rememberUpdatedState(onSelect)
    val currentTransform by rememberUpdatedState(onTransform)
    val sizePx = boxW * 0.14f * sticker.size.coerceIn(0.4f, 2.4f)
    val sizeDp = with(density) { sizePx.toDp() }

    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    x = (sticker.xFrac * boxW - sizePx * 0.5f).roundToInt(),
                    y = (sticker.yFrac * boxH - sizePx * 0.5f).roundToInt(),
                )
            }
            .size(sizeDp)
            .graphicsLayer {
                rotationZ = sticker.rotationDeg
                scaleX = if (sticker.mirror) -1f else 1f
            }
            .pointerInput(sticker.uid) { detectTapGestures { currentSelect() } }
            .pointerInput(sticker.uid) {
                detectTransformGestures { _, pan, zoom, rot ->
                    currentSelect()
                    val (dx, dy) = PosterCardSlot.localPanToCanvasDelta(
                        panX = pan.x,
                        panY = pan.y,
                        rotationDeg = currentSticker.rotationDeg,
                        scale = 1f,
                        mirrored = currentSticker.mirror,
                    )
                    currentTransform(dx, dy, zoom, rot)
                }
            }
            .then(
                if (isSelected) {
                    Modifier.border(1.dp, Color.White.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                } else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        when (sticker.kind) {
            PosterStickerKind.SPARKLE -> Canvas(modifier = Modifier.fillMaxSize()) {
                val c = Offset(size.width * 0.5f, size.height * 0.5f)
                val r = size.minDimension * 0.44f
                drawCircle(
                    brush = Brush.radialGradient(listOf(Color.White.copy(alpha = 0.85f), Color.Transparent), c, r),
                    radius = r,
                    center = c,
                )
                rotate(28f, pivot = c) {
                    drawLine(Color.White, c - Offset(r, 0f), c + Offset(r, 0f), strokeWidth = 2.4f, cap = StrokeCap.Round)
                    drawLine(Color.White, c - Offset(0f, r * 0.85f), c + Offset(0f, r * 0.85f), strokeWidth = 2.4f, cap = StrokeCap.Round)
                }
            }
            PosterStickerKind.BIRD -> Canvas(modifier = Modifier.fillMaxSize()) {
                val p = Path().apply {
                    moveTo(size.width * 0.1f, size.height * 0.42f)
                    quadraticTo(size.width * 0.34f, size.height * 0.20f, size.width * 0.5f, size.height * 0.5f)
                    quadraticTo(size.width * 0.66f, size.height * 0.20f, size.width * 0.9f, size.height * 0.42f)
                }
                drawPath(p, color = Color(0xFFF5F7FC), style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            PosterStickerKind.USER_PHOTO -> {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = sticker.kind.label,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(8.dp)),
                    )
                }
            }
        }
    }
}
