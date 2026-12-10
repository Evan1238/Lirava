package com.lirava.music.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirava.music.designsystem.components.LiquidGlassSurface
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.icons.AppleSfIcons
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.designsystem.theme.LocalReduceAnimations
import com.lirava.music.designsystem.theme.tr
import com.lirava.music.model.LiquidGlassMode
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

enum class LiravaTab(
    val label: String,
    val labelId: String,
    val icon: ImageVector,
) {
    HOME("Home", "Beranda", AppleSfIcons.HomeFill),
    NEW("New", "Baru", AppleSfIcons.NewGridFill),
    LIBRARY("Library", "Koleksi", AppleSfIcons.LibraryStack),
    SEARCH("Search", "Cari", Icons.Rounded.Search),
}

@Composable
fun LiravaTab.localizedLabel(): String = tr(label, labelId)

internal val PILL_TABS = listOf(LiravaTab.HOME, LiravaTab.NEW, LiravaTab.LIBRARY)

/**
 * Apple Music iOS 26 / BitChord-inspired floating Liquid Glass bottom bar:
 * 3-tab refracting glass pill with lifted elastic selection lens (tap + horizontal drag)
 * beside an independent circular Search glass orb.
 */
@Composable
fun FloatingGlassTabBar(
    selectedTab: LiravaTab,
    onSelectTab: (LiravaTab) -> Unit,
    hapticsEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    val haptics = LocalHapticFeedback.current

    val activeAccent = if (tokens.accentColor == Color.White && tokens.isDark) {
        Color.White
    } else {
        tokens.accentColor
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LiquidGlassSurface(
            modifier = Modifier
                .weight(1f)
                .height(60.dp),
            shape = CircleShape,
            cornerRadius = 30.dp,
        ) {
            FloatingGlassTabPillContent(
                selectedTab = selectedTab,
                onSelectTab = onSelectTab,
                hapticsEnabled = hapticsEnabled,
                activeAccent = activeAccent,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        val searchSelected = selectedTab == LiravaTab.SEARCH
        val searchTint = if (searchSelected) activeAccent else tokens.secondaryText
        val searchOverlay = if (searchSelected) {
            if (tokens.isDark) Color(0xFF282834) else Color(0xFFE6E6F0)
        } else {
            null
        }
        LiquidGlassSurface(
            modifier = Modifier
                .size(60.dp)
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
    }
}

@Composable
internal fun FloatingGlassTabPillContent(
    selectedTab: LiravaTab,
    onSelectTab: (LiravaTab) -> Unit,
    hapticsEnabled: Boolean,
    activeAccent: Color,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    val reduceAnimations = LocalReduceAnimations.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val pillIndex = PILL_TABS.indexOf(selectedTab)
    val latestOnSelectTab by rememberUpdatedState(onSelectTab)
    val latestHapticsEnabled by rememberUpdatedState(hapticsEnabled)
    val latestEnabled by rememberUpdatedState(enabled)

    val positionAnim = remember { Animatable(pillIndex.coerceAtLeast(0).toFloat()) }
    val liftAnim = remember { Animatable(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var lastHapticTab by remember { mutableIntStateOf(pillIndex.coerceAtLeast(0)) }

    LaunchedEffect(pillIndex, reduceAnimations) {
        if (pillIndex >= 0 && !isDragging) {
            if (reduceAnimations) {
                positionAnim.snapTo(pillIndex.toFloat())
                liftAnim.snapTo(0f)
            } else {
                val dist = abs(positionAnim.value - pillIndex)
                if (dist > 0.05f) {
                    launch {
                        liftAnim.animateTo(1f, spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium))
                        liftAnim.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow))
                    }
                }
                positionAnim.animateTo(
                    targetValue = pillIndex.toFloat(),
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
                )
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier.padding(5.dp),
    ) {
        val tabWidthPx = with(density) { (maxWidth / PILL_TABS.size).toPx() }.coerceAtLeast(1f)
        val tabWidth = maxWidth / PILL_TABS.size

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(tabWidthPx, enabled) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { start ->
                            if (!latestEnabled) return@detectHorizontalDragGestures
                            isDragging = true
                            val touched = (start.x / tabWidthPx).coerceIn(0f, (PILL_TABS.size - 1).toFloat())
                            lastHapticTab = touched.roundToInt()
                            scope.launch {
                                positionAnim.snapTo(touched)
                                liftAnim.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium))
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            if (!latestEnabled) return@detectHorizontalDragGestures
                            change.consume()
                            val targetPos = (change.position.x / tabWidthPx - 0.5f)
                                .coerceIn(0f, (PILL_TABS.size - 1).toFloat())
                            val rounded = targetPos.roundToInt().coerceIn(0, PILL_TABS.lastIndex)
                            if (rounded != lastHapticTab) {
                                lastHapticTab = rounded
                                if (latestHapticsEnabled) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                latestOnSelectTab(PILL_TABS[rounded])
                            }
                            scope.launch { positionAnim.snapTo(targetPos) }
                        },
                        onDragEnd = {
                            isDragging = false
                            val targetIdx = positionAnim.value.roundToInt().coerceIn(0, PILL_TABS.lastIndex)
                            if (latestEnabled) {
                                latestOnSelectTab(PILL_TABS[targetIdx])
                            }
                            scope.launch {
                                launch {
                                    positionAnim.animateTo(
                                        targetIdx.toFloat(),
                                        spring(dampingRatio = 0.78f, stiffness = 420f),
                                    )
                                }
                                liftAnim.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow))
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                            val targetIdx = positionAnim.value.roundToInt().coerceIn(0, PILL_TABS.lastIndex)
                            scope.launch {
                                launch {
                                    positionAnim.animateTo(
                                        targetIdx.toFloat(),
                                        spring(dampingRatio = 0.78f, stiffness = 420f),
                                    )
                                }
                                liftAnim.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow))
                            }
                        },
                    )
                },
        ) {
            if (pillIndex >= 0 || isDragging) {
                val indicatorFill = when (tokens.glassMode) {
                    LiquidGlassMode.FULL -> if (tokens.isDark) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.08f)
                    LiquidGlassMode.FROST_LITE -> if (tokens.isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.07f)
                    LiquidGlassMode.OFF -> if (tokens.isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)
                }
                val rimColor = when (tokens.glassMode) {
                    LiquidGlassMode.FULL -> if (tokens.isDark) {
                        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.56f), Color.White.copy(alpha = 0.12f)))
                    } else {
                        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.96f), Color.Black.copy(alpha = 0.08f)))
                    }
                    LiquidGlassMode.FROST_LITE -> {
                        val c = if (tokens.isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.08f)
                        Brush.verticalGradient(listOf(c, c))
                    }
                    LiquidGlassMode.OFF -> {
                        val c = if (tokens.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
                        Brush.verticalGradient(listOf(c, c))
                    }
                }

                Box(
                    modifier = Modifier
                        .width(tabWidth)
                        .fillMaxHeight()
                        .graphicsLayer {
                            val lift = liftAnim.value
                            translationX = positionAnim.value * tabWidthPx
                            scaleX = 1f + lift * 0.06f
                            scaleY = 1f + lift * 0.10f
                        }
                        .clip(RoundedCornerShape(26.dp))
                        .background(indicatorFill)
                        .border(
                            width = 0.65.dp,
                            brush = rimColor,
                            shape = RoundedCornerShape(26.dp),
                        ),
                )
            }

            Row(modifier = Modifier.fillMaxSize()) {
                PILL_TABS.forEach { tab ->
                    val selected = tab == selectedTab
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) activeAccent else tokens.secondaryText,
                        label = "tabColor_${tab.name}",
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(26.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                enabled = enabled,
                            ) {
                                if (hapticsEnabled) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onSelectTab(tab)
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        val tabLabel = tab.localizedLabel()
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tabLabel,
                            tint = contentColor,
                            modifier = Modifier.size(21.dp),
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = tabLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                lineHeight = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = contentColor,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
