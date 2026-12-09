package com.lirava.music.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.lirava.music.designsystem.components.LiquidGlassSurface
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.designsystem.theme.LocalReduceAnimations
import com.lirava.music.model.Track
import kotlinx.coroutines.flow.StateFlow

/**
 * Pure scroll state machine for iOS 26 Apple Music dock morphing.
 * Negative Y deltas (scrolling upward into the feed) collapse the dock so the mini player
 * merges cleanly between the active tab orb and Search orb; positive Y deltas expand it back.
 */
class AppleDockScrollController(
    private val collapseThresholdPx: Float = 84f,
    private val expandThresholdPx: Float = 64f,
) {
    var isCollapsed: Boolean = false
        private set
    private var downAccumPx: Float = 0f
    private var upAccumPx: Float = 0f

    fun onScrollDeltaY(deltaY: Float, hasTrack: Boolean, atTop: Boolean = false): Boolean {
        if (!hasTrack || atTop) {
            resetExpanded()
            return isCollapsed
        }
        if (deltaY < -0.5f) {
            upAccumPx = 0f
            downAccumPx += -deltaY
            if (downAccumPx >= collapseThresholdPx) {
                isCollapsed = true
                downAccumPx = 0f
            }
        } else if (deltaY > 0.5f) {
            downAccumPx = 0f
            upAccumPx += deltaY
            if (upAccumPx >= expandThresholdPx) {
                isCollapsed = false
                upAccumPx = 0f
            }
        }
        return isCollapsed
    }

    fun expand() {
        resetExpanded()
    }

    private fun resetExpanded() {
        isCollapsed = false
        downAccumPx = 0f
        upAccumPx = 0f
    }
}

/**
 * Apple Music iOS 26 morphing bottom dock:
 * - Expanded (`collapsed == false`): Floating full-width mini player stacked above the 3-tab
 *   glass pill (`Home`, `New`, `Library`) and detached circular Search orb.
 * - Collapsed (`collapsed == true` while playing): The left tab pill shrinks smoothly into an
 *   active tab circular orb while the mini player glides down into the navbar center slot.
 */
@Composable
fun AppleLiquidBottomDock(
    selectedTab: LiravaTab,
    lastPillTab: LiravaTab,
    currentTrack: Track?,
    isPlaying: Boolean,
    positionMsFlow: StateFlow<Long>,
    durationMs: Long,
    collapsed: Boolean,
    hapticsEnabled: Boolean,
    sheetProgressValue: () -> Float,
    hideArtwork: Boolean,
    onSelectTab: (LiravaTab) -> Unit,
    onExpandDock: () -> Unit,
    onExpandPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onArtworkBoundsChanged: (Rect) -> Unit,
    onVerticalDrag: (Float) -> Unit,
    onVerticalDragEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    val reduceAnimations = LocalReduceAnimations.current
    val haptics = LocalHapticFeedback.current

    val targetCollapse = if (collapsed && currentTrack != null) 1f else 0f
    val p by animateFloatAsState(
        targetValue = targetCollapse,
        animationSpec = if (reduceAnimations) snap() else spring(dampingRatio = 0.82f, stiffness = 360f),
        label = "appleDockMorph",
    )

    val activeAccent = if (tokens.accentColor == Color.White && tokens.isDark) {
        Color.White
    } else {
        tokens.accentColor
    }

    val orbSize = 58.dp
    val gap = 10.dp
    val expandedHeight = if (currentTrack != null) 124.dp else 60.dp
    val collapsedHeight = 58.dp
    val dockHeight = lerp(expandedHeight, collapsedHeight, p)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(dockHeight),
    ) {
        val totalWidth = maxWidth
        val expandedTabWidth = (totalWidth - orbSize - gap).coerceAtLeast(orbSize)
        val tabBarWidth = lerp(expandedTabWidth, orbSize, p)
        val tabBarHeight = lerp(60.dp, orbSize, p)
        val collapsedOrbMode = p >= 0.70f

        val displayedOrbTab = if (selectedTab == LiravaTab.SEARCH) lastPillTab else selectedTab
        val leftOrbSelected = selectedTab != LiravaTab.SEARCH

        // 1. Left Tab Bar Pill <-> Collapsed Active Tab Orb
        LiquidGlassSurface(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .width(tabBarWidth)
                .height(tabBarHeight)
                .then(
                    if (collapsedOrbMode) {
                        Modifier.bouncableClick(pressedScale = 0.90f) {
                            if (hapticsEnabled) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onExpandDock()
                        }
                    } else {
                        Modifier
                    },
                ),
            shape = CircleShape,
            cornerRadius = 30.dp,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (p < 0.72f) {
                    val pillAlpha = (1f - p * 2.1f).coerceIn(0f, 1f)
                    FloatingGlassTabPillContent(
                        selectedTab = selectedTab,
                        onSelectTab = onSelectTab,
                        hapticsEnabled = hapticsEnabled,
                        activeAccent = activeAccent,
                        enabled = !collapsedOrbMode,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = pillAlpha },
                    )
                }
                if (p > 0.25f) {
                    val iconAlpha = ((p - 0.30f) / 0.50f).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = iconAlpha
                                val s = 0.85f + 0.15f * iconAlpha
                                scaleX = s
                                scaleY = s
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = displayedOrbTab.icon,
                            contentDescription = "Expand navigation",
                            tint = if (leftOrbSelected) activeAccent else tokens.secondaryText,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }

        // 2. Right Detached Search Orb
        val searchSelected = selectedTab == LiravaTab.SEARCH
        val searchTint = if (searchSelected) activeAccent else tokens.secondaryText
        val searchOverlay = if (searchSelected) {
            if (tokens.isDark) Color(0xFF282834) else Color(0xFFE6E6F0)
        } else {
            null
        }
        val searchSize = lerp(60.dp, orbSize, p)
        LiquidGlassSurface(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(searchSize)
                .bouncableClick(pressedScale = 0.92f) {
                    if (hapticsEnabled) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    onSelectTab(LiravaTab.SEARCH)
                },
            shape = CircleShape,
            cornerRadius = 30.dp,
            tintOverride = searchOverlay,
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = LiravaTab.SEARCH.label,
                    tint = searchTint,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        // 3. Floating Mini Player: Stacked above bar (p = 0) -> docked inside navbar (p = 1)
        if (currentTrack != null) {
            val collapsedMiniWidth = (totalWidth - (orbSize + gap) * 2).coerceAtLeast(132.dp)
            val miniWidth = lerp(totalWidth, collapsedMiniWidth, p)
            val miniOffsetX = lerp(0.dp, orbSize + gap, p)
            val miniOffsetY = -lerp(68.dp, 0.dp, p)

            FloatingMiniPlayer(
                track = currentTrack,
                isPlaying = isPlaying,
                positionMsFlow = positionMsFlow,
                durationMs = durationMs,
                onExpand = onExpandPlayer,
                onTogglePlayPause = onTogglePlayPause,
                onSkipNext = onSkipNext,
                onSkipPrevious = onSkipPrevious,
                hideArtwork = hideArtwork,
                onArtworkBoundsChanged = onArtworkBoundsChanged,
                onVerticalDrag = onVerticalDrag,
                onVerticalDragEnd = onVerticalDragEnd,
                compactFraction = p,
                horizontalOuterPadding = 0.dp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .width(miniWidth)
                    .offset(x = miniOffsetX, y = miniOffsetY)
                    .graphicsLayer {
                        alpha = (1f - sheetProgressValue() * 2.5f).coerceIn(0f, 1f)
                    },
            )
        }
    }
}
