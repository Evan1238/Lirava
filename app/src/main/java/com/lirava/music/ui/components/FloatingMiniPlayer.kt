package com.lirava.music.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lirava.music.designsystem.components.LiquidGlassSurface
import com.lirava.music.designsystem.components.TrackArtwork
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.icons.AppleSfIcons
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.designsystem.theme.LocalReduceAnimations
import com.lirava.music.model.Track
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Apple Music-style floating Liquid Glass mini player.
 * Reads [positionMsFlow] inside an isolated child composable so playback ticks
 * never trigger recomposition of the mini player or parent app shell.
 */
@Composable
fun FloatingMiniPlayer(
    track: Track,
    isPlaying: Boolean,
    positionMsFlow: StateFlow<Long>,
    durationMs: Long,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    hideArtwork: Boolean = false,
    onArtworkBoundsChanged: (Rect) -> Unit = {},
    onVerticalDrag: (Float) -> Unit = {},
    onVerticalDragEnd: () -> Unit = {},
    compactFraction: Float = 0f,
    horizontalOuterPadding: Dp = 16.dp,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    val scope = rememberCoroutineScope()
    val swipeOffsetX = remember { Animatable(0f) }
    val currentOnSkipNext by rememberUpdatedState(onSkipNext)
    val currentOnSkipPrevious by rememberUpdatedState(onSkipPrevious)
    val currentOnVerticalDrag by rememberUpdatedState(onVerticalDrag)
    val currentOnVerticalDragEnd by rememberUpdatedState(onVerticalDragEnd)
    val clampedCompact = compactFraction.coerceIn(0f, 1f)

    LaunchedEffect(track.id) {
        if (swipeOffsetX.value != 0f) {
            swipeOffsetX.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
            )
        }
    }

    LiquidGlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalOuterPadding)
            .height(lerp(54.dp, 58.dp, clampedCompact))
            .graphicsLayer {
                translationX = swipeOffsetX.value
            }
            .pointerInput(track.id) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var axis = 0 // 0=none, 1=horizontal, 2=vertical up, 3=vertical down (ignored)
                    var totalDx = 0f
                    var totalDy = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val delta = change.positionChange()
                        if (axis == 0) {
                            totalDx += delta.x
                            totalDy += delta.y
                            if (abs(totalDx) > slop || abs(totalDy) > slop) {
                                axis = if (abs(totalDy) > abs(totalDx)) {
                                    if (totalDy < 0f) 2 else 3
                                } else {
                                    1
                                }
                            }
                        }
                        if (axis == 1 && delta.x != 0f) {
                            change.consume()
                            scope.launch {
                                val next = (swipeOffsetX.value + delta.x * 0.65f).coerceIn(-160f, 160f)
                                swipeOffsetX.snapTo(next)
                            }
                        } else if (axis == 2 && delta.y != 0f) {
                            change.consume()
                            currentOnVerticalDrag(delta.y)
                        }
                    }
                    if (axis == 1) {
                        val delta = swipeOffsetX.value
                        if (delta < -72f) {
                            currentOnSkipNext()
                        } else if (delta > 72f) {
                            currentOnSkipPrevious()
                        }
                        scope.launch {
                            swipeOffsetX.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                            )
                        }
                    } else if (axis == 2) {
                        currentOnVerticalDragEnd()
                    }
                }
            }
            .bouncableClick(pressedScale = 0.98f, onClick = onExpand),
        shape = CircleShape,
        cornerRadius = 29.dp,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
            val showFastForward = !(clampedCompact > 0.45f && maxWidth < 236.dp)
            val artSize = lerp(38.dp, 34.dp, clampedCompact)
            val startPad = lerp(10.dp, 8.dp, clampedCompact)
            val endPad = lerp(8.dp, 4.dp, clampedCompact)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(start = startPad, end = endPad),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrackArtwork(
                    artworkUri = track.artworkUri,
                    artworkKey = track.id,
                    contentDescription = track.album,
                    modifier = Modifier
                        .size(artSize)
                        .onGloballyPositioned { coords ->
                            val b = coords.boundsInRoot()
                            if (b.width > 4f && b.height > 4f) {
                                onArtworkBoundsChanged(b)
                            }
                        }
                        .graphicsLayer { alpha = if (hideArtwork) 0f else 1f },
                    cornerRadius = 8.dp,
                    iconSize = 18.dp,
                )

                Spacer(modifier = Modifier.width(lerp(10.dp, 8.dp, clampedCompact)))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = if (clampedCompact > 0.5f) 13.5.sp else 14.5.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                        color = tokens.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val reduceAnimations = LocalReduceAnimations.current
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .size(if (clampedCompact > 0.5f) 38.dp else 40.dp)
                        .clip(CircleShape),
                ) {
                    AnimatedContent(
                        targetState = isPlaying,
                        transitionSpec = {
                            if (reduceAnimations) {
                                fadeIn() togetherWith fadeOut()
                            } else {
                                (scaleIn(initialScale = 0.72f, animationSpec = spring(dampingRatio = 0.65f, stiffness = 500f)) + fadeIn()) togetherWith
                                    (scaleOut(targetScale = 0.72f) + fadeOut())
                            }
                        },
                        label = "miniPlayPause",
                    ) { playing ->
                        Icon(
                            imageVector = if (playing) AppleSfIcons.PauseFill else AppleSfIcons.PlayFill,
                            contentDescription = if (playing) "Pause" else "Play",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(if (clampedCompact > 0.5f) 19.dp else 21.dp),
                        )
                    }
                }

                if (showFastForward) {
                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier
                            .size(if (clampedCompact > 0.5f) 34.dp else 38.dp)
                            .clip(CircleShape),
                    ) {
                        Icon(
                            imageVector = AppleSfIcons.ForwardFill,
                            contentDescription = "Next",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(if (clampedCompact > 0.5f) 18.dp else 20.dp),
                        )
                    }
                }
            }

            MiniPlayerProgressBar(
                positionMsFlow = positionMsFlow,
                durationMs = durationMs,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = lerp(24.dp, 18.dp, clampedCompact)),
            )
        }
    }
}

@Composable
private fun MiniPlayerProgressBar(
    positionMsFlow: StateFlow<Long>,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
    val progress = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = modifier
            .height(2.dp)
            .clip(CircleShape)
            .background(tokens.dividerColor.copy(alpha = 0.45f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress)
                .fillMaxHeight()
                .background(tokens.accentColor),
        )
    }
}
