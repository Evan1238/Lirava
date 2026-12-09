package com.lirava.music.designsystem.components

import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.designsystem.theme.LocalReduceAnimations
import com.lirava.music.model.AudioQualityTier
import com.lirava.music.model.formatDurationMs
import com.lirava.music.playback.AudioSignalInfo
import kotlinx.coroutines.flow.StateFlow

/**
 * Tactile Apple-style press spring scale applied solely in GPU graphicsLayer.
 */
fun Modifier.bouncableClick(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    onClick: () -> Unit,
): Modifier = composed {
    val reduceAnimations = LocalReduceAnimations.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && enabled && !reduceAnimations) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "bounceScale",
    )
    this
        .graphicsLayer {
            val s = scaleState.value
            scaleX = s
            scaleY = s
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick,
        )
}

/**
 * Apple Music-style ultra-clean thin scrubber that expands smoothly when pressed/dragged
 * and reads [positionMsFlow] locally so playback ticks never recompose parent screens.
 */
@Composable
fun AppleThinScrubber(
    positionMsFlow: StateFlow<Long>,
    durationMs: Long,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
    centerContent: (@Composable () -> Unit)? = null,
) {
    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
    val safeDuration = durationMs.coerceAtLeast(1L)
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var widthPx by remember { mutableFloatStateOf(1f) }

    val fraction = if (isDragging) {
        dragFraction
    } else {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    }
    val displayPos = if (isDragging) (dragFraction * safeDuration).toLong() else positionMs

    val trackHeightState = animateDpAsState(
        targetValue = if (isDragging) 10.dp else 6.dp,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium),
        label = "scrubberHeight",
    )
    val labelScaleState = animateFloatAsState(
        targetValue = if (isDragging) 1.07f else 1.0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "scrubberLabelScale",
    )
    val labelColor by animateColorAsState(
        targetValue = if (isDragging) Color.White else Color.White.copy(alpha = 0.68f),
        label = "scrubberLabelColor",
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(safeDuration) {
                    detectTapGestures { offset ->
                        val f = (offset.x / widthPx).coerceIn(0f, 1f)
                        onSeekTo((f * safeDuration).toLong())
                    }
                }
                .pointerInput(safeDuration) {
                    detectHorizontalDragGestures(
                        onDragStart = { start ->
                            isDragging = true
                            dragFraction = (start.x / widthPx).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFraction = (change.position.x / widthPx).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            onSeekTo((dragFraction * safeDuration).toLong())
                            isDragging = false
                        },
                        onDragCancel = { isDragging = false },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(trackHeightState.value),
            ) {
                val r = size.height * 0.5f
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.24f),
                    cornerRadius = CornerRadius(r, r),
                )
                val fillW = (size.width * fraction).coerceIn(0f, size.width)
                if (fillW > 0f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = if (isDragging) 1f else 0.90f),
                        size = Size(fillW, size.height),
                        cornerRadius = CornerRadius(r, r),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatDurationMs(displayPos),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = labelColor,
                modifier = Modifier.graphicsLayer {
                    val s = labelScaleState.value
                    scaleX = s
                    scaleY = s
                    translationY = if (isDragging) -1.5f else 0f
                },
            )
            if (centerContent != null) {
                centerContent()
            }
            Text(
                text = "-${formatDurationMs((durationMs - displayPos).coerceAtLeast(0L))}",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = labelColor,
                modifier = Modifier.graphicsLayer {
                    val s = labelScaleState.value
                    scaleX = s
                    scaleY = s
                    translationY = if (isDragging) -1.5f else 0f
                },
            )
        }
    }
}

/**
 * Matching sleek Apple Music expanding volume bar.
 */
@Composable
fun AppleThinVolumeBar(
    volumeFraction: Float,
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(volumeFraction) }
    var widthPx by remember { mutableFloatStateOf(1f) }
    val display = if (isDragging) dragFraction else volumeFraction

    val trackHeightState = animateDpAsState(
        targetValue = if (isDragging) 9.dp else 5.5.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
        label = "volHeight",
    )
    val leftIconScale = animateFloatAsState(
        targetValue = if (display <= 0.02f) 1.16f else 1.0f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
        label = "volDownPop",
    )
    val rightIconScale = animateFloatAsState(
        targetValue = if (display >= 0.98f) 1.16f else 1.0f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
        label = "volUpPop",
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.VolumeDown,
            contentDescription = null,
            tint = Color.White.copy(alpha = if (isDragging || display <= 0.02f) 0.96f else 0.62f),
            modifier = Modifier
                .size(18.dp)
                .graphicsLayer {
                    val s = leftIconScale.value
                    scaleX = s
                    scaleY = s
                },
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
                .height(24.dp)
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        onVolumeChange((offset.x / widthPx).coerceIn(0f, 1f))
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { start ->
                            isDragging = true
                            dragFraction = (start.x / widthPx).coerceIn(0f, 1f)
                            onVolumeChange(dragFraction)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFraction = (change.position.x / widthPx).coerceIn(0f, 1f)
                            onVolumeChange(dragFraction)
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(trackHeightState.value),
            ) {
                val r = size.height * 0.5f
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.22f),
                    cornerRadius = CornerRadius(r, r),
                )
                val fillW = (size.width * display.coerceIn(0f, 1f))
                if (fillW > 0f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.90f),
                        size = Size(fillW, size.height),
                        cornerRadius = CornerRadius(r, r),
                    )
                }
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
            contentDescription = null,
            tint = Color.White.copy(alpha = if (isDragging || display >= 0.98f) 0.96f else 0.62f),
            modifier = Modifier
                .size(18.dp)
                .graphicsLayer {
                    val s = rightIconScale.value
                    scaleX = s
                    scaleY = s
                },
        )
    }
}

/**
 * Rounded iOS-style toggle switch with smooth thumb animation.
 */
@Composable
fun IosSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    hapticsEnabled: Boolean = true,
) {
    val tokens = LocalLiravaTokens.current
    val haptics = LocalHapticFeedback.current
    val activeTrack = when {
        tokens.accentColor == Color.White -> LiravaPalette.DarkSwitchTrackOn
        tokens.accentColor == Color.Black -> LiravaPalette.LightSwitchTrackOn
        else -> tokens.accentColor
    }
    val activeThumb = when {
        tokens.accentColor == Color.White -> LiravaPalette.DarkSwitchThumbOn
        tokens.accentColor == Color.Black -> Color.White
        else -> tokens.onAccentColor
    }

    val trackColor by animateColorAsState(
        targetValue = if (checked) activeTrack else if (tokens.isDark) Color(0xFF39393D) else Color(0xFFD1D1D6),
        label = "switchTrack",
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) activeThumb else Color.White,
        label = "switchThumbColor",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "switchThumb",
    )

    Box(
        modifier = modifier
            .size(width = 50.dp, height = 30.dp)
            .clip(CircleShape)
            .background(trackColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(26.dp)
                .clip(CircleShape)
                .background(thumbColor),
        )
    }
}

@Composable
fun SettingsSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
        ),
        color = tokens.secondaryText,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
fun SettingsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalLiravaTokens.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(tokens.cardColor)
            .border(
                width = 0.5.dp,
                color = if (tokens.isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.05f),
                shape = RoundedCornerShape(20.dp),
            ),
        content = content,
    )
}

@Composable
fun SettingsGroupDivider() {
    val tokens = LocalLiravaTokens.current
    HorizontalDivider(
        modifier = Modifier.padding(start = 58.dp),
        thickness = 0.5.dp,
        color = tokens.dividerColor,
    )
}

@Composable
fun SquircleIconBadge(
    icon: ImageVector,
    tint: Color? = null,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    val shape = RoundedCornerShape(9.dp)
    val bgBrush = when {
        tint != null -> Brush.verticalGradient(
            colors = listOf(tint.copy(alpha = 0.24f), tint.copy(alpha = 0.12f)),
        )
        tokens.isDark -> Brush.verticalGradient(
            colors = listOf(LiravaPalette.DarkBadgeGradientTop, LiravaPalette.DarkBadgeGradientBottom),
        )
        else -> Brush.verticalGradient(
            colors = listOf(LiravaPalette.LightBadgeGradientTop, LiravaPalette.LightBadgeGradientBottom),
        )
    }
    val glyphTint = tint ?: if (tokens.isDark) Color.White.copy(alpha = 0.92f) else Color(0xFF1C1C1E)
    val borderColor = if (tokens.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)

    Box(
        modifier = modifier
            .size(32.dp)
            .clip(shape)
            .background(bgBrush)
            .border(0.5.dp, borderColor, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = glyphTint,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
fun SettingsRow(
    title: String,
    icon: ImageVector,
    iconTint: Color? = null,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    valueText: String? = null,
    showChevron: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val tokens = LocalLiravaTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SquircleIconBadge(icon = icon, tint = iconTint)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 20.sp),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
                    color = tokens.secondaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!valueText.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 124.dp),
            )
        }
        if (showChevron && onClick != null) {
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = tokens.secondaryText,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun SettingsToggleRow(
    title: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    iconTint: Color? = null,
    subtitle: String? = null,
    hapticsEnabled: Boolean = true,
) {
    val tokens = LocalLiravaTokens.current
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable {
                if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SquircleIconBadge(icon = icon, tint = iconTint)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 20.sp),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
                    color = tokens.secondaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        IosSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            hapticsEnabled = hapticsEnabled,
        )
    }
}

@Composable
fun SettingsSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    steps: Int = 0,
) {
    val tokens = LocalLiravaTokens.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.accentColor,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = tokens.accentColor,
                inactiveTrackColor = tokens.dividerColor,
            ),
        )
    }
}

/**
 * Lirava's signature interactive codec & audio signal badge.
 */
@Composable
fun AudioSignalPill(
    signal: AudioSignalInfo,
    specSummary: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val badgeColor = when (signal.tier) {
        AudioQualityTier.HI_RES_LOSSLESS -> LiravaPalette.ChampagneBronze
        AudioQualityTier.LOSSLESS -> LiravaPalette.SilverMist
        AudioQualityTier.HIGH -> Color.White.copy(alpha = 0.88f)
        AudioQualityTier.STANDARD -> Color.White.copy(alpha = 0.72f)
    }

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .border(0.6.dp, Color.White.copy(alpha = 0.28f), CircleShape)
            .bouncableClick(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = null,
            tint = badgeColor,
            modifier = Modifier.size(15.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = specSummary,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.35.sp,
            ),
            color = Color.White.copy(alpha = 0.94f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Provides user-overridden custom poster URIs keyed by `track.id` or `"playlist:<id>"`.
 */
val LocalCustomArtworks = staticCompositionLocalOf<Map<String, String>> { emptyMap() }

/**
 * Displays album artwork via Coil 3, user custom poster override (via [artworkKey]),
 * or rich procedural cover art for `preview://` showcase tracks.
 */
@Composable
fun TrackArtwork(
    artworkUri: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    artworkKey: String? = null,
    cornerRadius: Dp = 12.dp,
    iconSize: Dp = 24.dp,
) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(cornerRadius)
    val customOverride = artworkKey?.let { LocalCustomArtworks.current[it] }
    val resolvedUri = customOverride ?: artworkUri
    val isPreview = resolvedUri?.startsWith("preview://") == true

    val model = remember(resolvedUri) {
        if (resolvedUri == null || isPreview) null
        else ImageRequest.Builder(context)
            .data(Uri.parse(resolvedUri))
            .crossfade(true)
            .build()
    }

    if (isPreview && resolvedUri != null) {
        val pal = remember(resolvedUri) { previewPaletteForUri(resolvedUri) }
        Box(
            modifier = modifier
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(pal.accent.copy(alpha = 0.88f), pal.primary, pal.secondary),
                    ),
                )
                .border(0.6.dp, Color.White.copy(alpha = 0.22f), shape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.14f),
                    radius = size.minDimension * 0.34f,
                    center = Offset(size.width * 0.72f, size.height * 0.28f),
                )
                drawCircle(
                    color = pal.tertiary.copy(alpha = 0.45f),
                    radius = size.minDimension * 0.42f,
                    center = Offset(size.width * 0.24f, size.height * 0.78f),
                )
            }
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = contentDescription,
                tint = Color.White.copy(alpha = 0.92f),
                modifier = Modifier.size(iconSize),
            )
        }
        return
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF23232B), Color(0xFF141418)),
                ),
            )
            .border(0.5.dp, Color.White.copy(alpha = 0.12f), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (model == null) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = contentDescription,
                tint = Color.White.copy(alpha = 0.45f),
                modifier = Modifier.size(iconSize),
            )
        } else {
            SubcomposeAsyncImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                error = {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = contentDescription,
                            tint = Color.White.copy(alpha = 0.45f),
                            modifier = Modifier.size(iconSize),
                        )
                    }
                },
            )
        }
    }
}

/**
 * Live 3-bar Apple Music active track equalizer indicator.
 * Animates smoothly when [isPlaying] is true and rests at a calm silhouette when paused.
 */
@Composable
fun AppleEqualizerBars(
    isPlaying: Boolean,
    color: Color = Color.White,
    modifier: Modifier = Modifier,
) {
    val reduceAnimations = LocalReduceAnimations.current
    val transition = if (isPlaying && !reduceAnimations) {
        rememberInfiniteTransition(label = "appleEqBars")
    } else {
        null
    }

    val bar1 = transition?.animateFloat(
        initialValue = 0.30f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "eqBar1",
    )?.value ?: 0.42f

    val bar2 = transition?.animateFloat(
        initialValue = 0.92f,
        targetValue = 0.28f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "eqBar2",
    )?.value ?: 0.72f

    val bar3 = transition?.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.88f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 480, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "eqBar3",
    )?.value ?: 0.35f

    Row(
        modifier = modifier.height(14.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        listOf(bar1, bar2, bar3).forEach { frac ->
            val h = (14f * frac.coerceIn(0.24f, 1f)).dp
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(h)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(color),
            )
        }
    }
}
