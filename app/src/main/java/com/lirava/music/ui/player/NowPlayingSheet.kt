package com.lirava.music.ui.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lirava.music.data.db.TrackBookmark
import com.lirava.music.data.lyrics.LyricsRepository
import com.lirava.music.data.lyrics.LyricsTranslator
import com.lirava.music.designsystem.components.AppleThinScrubber
import com.lirava.music.designsystem.components.AppleThinVolumeBar
import com.lirava.music.designsystem.components.ArtworkMeshPalette
import com.lirava.music.designsystem.components.AudioSignalPill
import com.lirava.music.designsystem.components.MeshGradientBackdrop
import com.lirava.music.designsystem.components.TrackArtwork
import com.lirava.music.designsystem.components.appleOverlayChrome
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.icons.AppleSfIcons
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalReduceAnimations
import com.lirava.music.designsystem.theme.tr
import com.lirava.music.model.AudioQualityTier
import com.lirava.music.model.AudioSettings
import com.lirava.music.model.AutoPlayMode
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.model.formatDurationMs
import com.lirava.music.playback.AbLoopState
import com.lirava.music.playback.ActiveStreamRoute
import com.lirava.music.playback.AudioSignalInfo
import com.lirava.music.playback.AutomixLiveState
import com.lirava.music.playback.NetworkTransportType
import com.lirava.music.playback.PlaybackUiState
import com.lirava.music.playback.RepeatModeState
import com.lirava.music.playback.SleepTimerPreset
import com.lirava.music.playback.SleepTimerState
import com.lirava.music.playback.dac.UsbDacStatus
import com.lirava.music.playback.dsp.LivePcmTelemetry
import com.lirava.music.playback.dsp.LosslessAuthenticity
import com.lirava.music.ui.components.AppleTrackContextMenu
import com.lirava.music.ui.share.LyricCardSharer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class PlayerSubPanel {
    COVER,
    LYRICS,
    QUEUE,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingSheet(
    playback: PlaybackUiState,
    positionMsFlow: StateFlow<Long>,
    liveTelemetryFlow: StateFlow<LivePcmTelemetry> = remember { MutableStateFlow(LivePcmTelemetry()) },
    activeRouteFlow: StateFlow<ActiveStreamRoute?> = remember { MutableStateFlow(null) },
    automixStateFlow: StateFlow<AutomixLiveState> = remember { MutableStateFlow(AutomixLiveState()) },
    dacStatus: UsbDacStatus = UsbDacStatus(),
    settings: AudioSettings,
    sleepTimer: SleepTimerState,
    abLoop: AbLoopState,
    bookmarks: List<TrackBookmark>,
    isPinned: Boolean,
    hasCustomPoster: Boolean,
    downloadedIds: Set<String>,
    downloadProgress: Map<String, Float>,
    lyricsRepository: LyricsRepository,
    lyricsTranslator: LyricsTranslator,
    palette: ArtworkMeshPalette,
    sheetProgress: Animatable<Float, AnimationVector1D>,
    onDismiss: () -> Unit,
    onSnapOpen: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekByDeltaMs: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onTogglePin: (Track) -> Unit,
    onChangePoster: (Track) -> Unit,
    onResetPoster: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onSaveQueueAsPlaylist: (String, List<Track>) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onRemoveDownload: (Track) -> Unit,
    onPlayQueueItem: (Int) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onClearUpcomingQueue: () -> Unit,
    onSetSleepTimer: (SleepTimerPreset) -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onTogglePureDirect: (Boolean) -> Unit = {},
    onSetVocalFocus: (Float) -> Unit = {},
    onFindHigherQuality: suspend (Track) -> List<Track> = { emptyList() },
    onHotSwapTrack: (Track) -> Unit = {},
    onSetLoopA: () -> Unit,
    onSetLoopB: () -> Unit,
    onClearLoop: () -> Unit,
    onAddBookmark: (Long, String) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenDriveMode: () -> Unit,
    onOpenPosterStudio: () -> Unit,
    onOpenPosterWithLyrics: (List<String>) -> Unit = {},
    isDesktopPaired: Boolean = false,
    desktopDeviceName: String? = null,
    onHandoffToLaptop: () -> Unit = {},
    onStartRadio: () -> Unit = {},
    onToggleAutoplay: (Boolean) -> Unit,
    onToggleAutomix: (Boolean) -> Unit = {},
    onVolumeChange: (Float) -> Unit,
    hideCoverArtwork: Boolean = false,
    onCoverArtworkBoundsChanged: (Rect) -> Unit = {},
    onSubPanelChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val track = playback.currentTrack ?: return
    val liveTelemetry by liveTelemetryFlow.collectAsStateWithLifecycle()
    val activeRoute by activeRouteFlow.collectAsStateWithLifecycle()
    val automixState by automixStateFlow.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val reduceAnimations = LocalReduceAnimations.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var subPanel by remember { mutableStateOf(PlayerSubPanel.COVER) }
    var fullBleedCover by remember { mutableStateOf(true) }
    var showPipelineDialog by remember { mutableStateOf(false) }
    var showControlsSheet by remember { mutableStateOf(false) }
    var showSaveQueueDialog by remember { mutableStateOf(false) }
    var trackMenuExpanded by remember { mutableStateOf(false) }
    var sheetHeightPx by remember { mutableFloatStateOf(2000f) }
    val velocityTracker = remember { VelocityTracker() }
    val sheetCornerPx = with(density) { 28.dp.toPx() }
    val swipeSkipThresholdPx = with(density) { 105.dp.toPx() }
    val artworkSwipeX = remember { Animatable(0f) }
    val isFavorite = track.id in playback.favoriteIds
    val isDownloaded = track.id in downloadedIds
    val activeDlProgress = downloadProgress[track.id]

    LaunchedEffect(track.id) {
        artworkSwipeX.snapTo(0f)
    }

    LaunchedEffect(subPanel) {
        onSubPanelChanged(subPanel == PlayerSubPanel.COVER)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged {
                if (it.height > 0) sheetHeightPx = it.height.toFloat()
            }
            .graphicsLayer {
                val p = sheetProgress.value.coerceIn(0f, 1f)
                translationY = (1f - p) * sheetHeightPx
                val corner = if (p < 0.995f) sheetCornerPx else 0f
                clip = corner > 0f
                shape = RoundedCornerShape(topStart = corner, topEnd = corner)
            }
            .pointerInput(subPanel) {
                if (subPanel == PlayerSubPanel.COVER) {
                    detectVerticalDragGestures(
                        onDragStart = { velocityTracker.resetTracking() },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val deltaProgress = -dragAmount / sheetHeightPx.coerceAtLeast(1f)
                            scope.launch {
                                sheetProgress.snapTo((sheetProgress.value + deltaProgress).coerceIn(0f, 1f))
                            }
                        },
                        onDragEnd = {
                            val velY = velocityTracker.calculateVelocity().y
                            if (velY > 950f || sheetProgress.value < 0.72f) {
                                onDismiss()
                            } else {
                                onSnapOpen()
                            }
                        },
                        onDragCancel = { onSnapOpen() },
                    )
                }
            },
    ) {
        MeshGradientBackdrop(palette = palette)

        if (subPanel == PlayerSubPanel.COVER && fullBleedCover) {
            val bleedScale = animateFloatAsState(
                targetValue = if (playback.isPlaying) 1.0f else 0.97f,
                animationSpec = spring(
                    dampingRatio = if (reduceAnimations) 1f else 0.78f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                label = "bleedArtScale",
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.66f)
                    .align(Alignment.TopCenter),
            ) {
                AnimatedContent(
                    targetState = track,
                    contentKey = { it.id },
                    transitionSpec = {
                        (fadeIn() + scaleIn(initialScale = 0.96f)) togetherWith
                            (fadeOut() + scaleOut(targetScale = 0.98f))
                    },
                    label = "bleedTrackMorph",
                ) { animatedTrack ->
                    TrackArtwork(
                        artworkUri = animatedTrack.artworkUri,
                        artworkKey = animatedTrack.id,
                        contentDescription = animatedTrack.album,
                        modifier = Modifier
                            .fillMaxSize()
                            .onGloballyPositioned { coords ->
                                val r = coords.boundsInRoot()
                                if (r.width > 10f && r.height > 10f) {
                                    val restTop = r.top - (1f - sheetProgress.value.coerceIn(0f, 1f)) * sheetHeightPx
                                    onCoverArtworkBoundsChanged(Rect(r.left, restTop, r.right, restTop + r.height))
                                }
                            }
                            .graphicsLayer {
                                compositingStrategy = CompositingStrategy.Offscreen
                                val s = bleedScale.value
                                val dx = artworkSwipeX.value
                                scaleX = s
                                scaleY = s
                                translationX = dx * 0.65f
                                alpha = if (hideCoverArtwork) 0f else (1f - abs(dx) / 960f).coerceIn(0.65f, 1f)
                            }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0.0f to Color.Black,
                                        0.46f to Color.Black,
                                        0.86f to Color.Transparent,
                                        1.0f to Color.Transparent,
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            },
                        cornerRadius = 0.dp,
                        iconSize = 84.dp,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(100.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.30f), Color.Transparent),
                            ),
                        ),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Apple Music drag handle pill
            Box(
                modifier = Modifier
                    .padding(top = 4.dp, bottom = 10.dp)
                    .width(42.dp)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.44f))
                    .clickable(onClick = onDismiss),
            )

            if (subPanel != PlayerSubPanel.COVER) {
                CompactPlayingHeader(
                    track = track,
                    isFavorite = isFavorite,
                    onToggleFavorite = {
                        if (settings.hapticFeedback) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        onToggleFavorite(track.id)
                    },
                    onOpenMore = { trackMenuExpanded = true },
                    onCollapsePanel = { subPanel = PlayerSubPanel.COVER },
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            // Center adaptive content: Cover Art / Lyrics / Up Next
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = subPanel,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "playerPanel",
                ) { panel ->
                    when (panel) {
                        PlayerSubPanel.COVER -> {
                            val artScaleState = animateFloatAsState(
                                targetValue = if (playback.isPlaying) 1.0f else 0.80f,
                                animationSpec = spring(
                                    dampingRatio = if (reduceAnimations) 1f else 0.70f,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                                label = "artScale",
                            )
                            val prevTrack = playback.queue.getOrNull(playback.currentIndex - 1)
                            val nextTrack = playback.queue.getOrNull(playback.currentIndex + 1)
                            val latestSkipNext by rememberUpdatedState(onSkipNext)
                            val latestSkipPrev by rememberUpdatedState(onSkipPrevious)
                            val latestHaptics by rememberUpdatedState(settings.hapticFeedback)
                            val hasPrev by rememberUpdatedState(prevTrack != null)
                            val hasNext by rememberUpdatedState(nextTrack != null)

                            LaunchedEffect(track.id) {
                                if (artworkSwipeX.value != 0f) {
                                    artworkSwipeX.animateTo(
                                        0f,
                                        spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
                                    )
                                }
                            }

                            BoxWithConstraints(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(vertical = 8.dp)
                                    .pointerInput(track.id) {
                                        detectHorizontalDragGestures(
                                            onHorizontalDrag = { change, dragAmount ->
                                                change.consume()
                                                scope.launch {
                                                    val candidate = artworkSwipeX.value + dragAmount
                                                    val resist = when {
                                                        candidate < 0f && !hasNext -> 0.28f
                                                        candidate > 0f && !hasPrev -> 0.28f
                                                        else -> 1.0f
                                                    }
                                                    val next = (artworkSwipeX.value + dragAmount * resist).coerceIn(-360f, 360f)
                                                    artworkSwipeX.snapTo(next)
                                                }
                                            },
                                            onDragEnd = {
                                                val offsetX = artworkSwipeX.value
                                                if (offsetX <= -swipeSkipThresholdPx && hasNext) {
                                                    if (latestHaptics) {
                                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                    latestSkipNext()
                                                } else if (offsetX >= swipeSkipThresholdPx && hasPrev) {
                                                    if (latestHaptics) {
                                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                    latestSkipPrev()
                                                }
                                                scope.launch {
                                                    artworkSwipeX.animateTo(
                                                        0f,
                                                        spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
                                                    )
                                                }
                                            },
                                            onDragCancel = {
                                                scope.launch { artworkSwipeX.animateTo(0f) }
                                            },
                                        )
                                    }
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        fullBleedCover = !fullBleedCover
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                val peekOffsetPx = with(density) { (maxWidth * 0.94f).toPx() }
                                val dragPx = artworkSwipeX.value
                                val dragFrac = (abs(dragPx) / peekOffsetPx.coerceAtLeast(1f)).coerceIn(0f, 1f)

                                if (dragPx > 6f && prevTrack != null) {
                                    TrackArtwork(
                                        artworkUri = prevTrack.artworkUri,
                                        artworkKey = prevTrack.id,
                                        contentDescription = prevTrack.album,
                                        modifier = Modifier
                                            .fillMaxWidth(0.92f)
                                            .aspectRatio(1f)
                                            .graphicsLayer {
                                                val s = 0.84f + 0.12f * dragFrac
                                                scaleX = s
                                                scaleY = s
                                                translationX = -peekOffsetPx + dragPx
                                                alpha = (dragFrac * 1.15f).coerceIn(0f, 0.92f)
                                            },
                                        cornerRadius = 22.dp,
                                        iconSize = 72.dp,
                                    )
                                }

                                if (dragPx < -6f && nextTrack != null) {
                                    TrackArtwork(
                                        artworkUri = nextTrack.artworkUri,
                                        artworkKey = nextTrack.id,
                                        contentDescription = nextTrack.album,
                                        modifier = Modifier
                                            .fillMaxWidth(0.92f)
                                            .aspectRatio(1f)
                                            .graphicsLayer {
                                                val s = 0.84f + 0.12f * dragFrac
                                                scaleX = s
                                                scaleY = s
                                                translationX = peekOffsetPx + dragPx
                                                alpha = (dragFrac * 1.15f).coerceIn(0f, 0.92f)
                                            },
                                        cornerRadius = 22.dp,
                                        iconSize = 72.dp,
                                    )
                                }

                                if (!fullBleedCover) {
                                    AnimatedContent(
                                        targetState = track,
                                        contentKey = { it.id },
                                        transitionSpec = {
                                            (fadeIn() + scaleIn(initialScale = 0.94f)) togetherWith
                                                (fadeOut() + scaleOut(targetScale = 0.96f))
                                        },
                                        label = "classicTrackMorph",
                                    ) { animatedTrack ->
                                        TrackArtwork(
                                            artworkUri = animatedTrack.artworkUri,
                                            artworkKey = animatedTrack.id,
                                            contentDescription = animatedTrack.album,
                                            modifier = Modifier
                                                .fillMaxWidth(0.92f)
                                                .aspectRatio(1f)
                                                .onGloballyPositioned { coords ->
                                                    val r = coords.boundsInRoot()
                                                    if (r.width > 10f && r.height > 10f) {
                                                        val restTop = r.top - (1f - sheetProgress.value.coerceIn(0f, 1f)) * sheetHeightPx
                                                        onCoverArtworkBoundsChanged(Rect(r.left, restTop, r.right, restTop + r.height))
                                                    }
                                                }
                                                .graphicsLayer {
                                                    val s = artScaleState.value
                                                    val dx = artworkSwipeX.value
                                                    scaleX = s
                                                    scaleY = s
                                                    translationX = dx
                                                    rotationZ = (dx / 36f).coerceIn(-6f, 6f)
                                                    alpha = if (hideCoverArtwork) {
                                                        0f
                                                    } else {
                                                        (1f - abs(dx) / 900f).coerceIn(0.65f, 1f)
                                                    }
                                                }
                                                .shadow(
                                                    elevation = if (playback.isPlaying && !hideCoverArtwork) 28.dp else 10.dp,
                                                    shape = RoundedCornerShape(22.dp),
                                                    ambientColor = Color.Black.copy(alpha = 0.65f),
                                                    spotColor = Color.Black.copy(alpha = 0.75f),
                                                ),
                                            cornerRadius = 22.dp,
                                            iconSize = 72.dp,
                                        )
                                    }
                                }
                            }
                        }

                        PlayerSubPanel.LYRICS -> SyncedLyricsPanel(
                            track = track,
                            isPlaying = playback.isPlaying,
                            positionMsFlow = positionMsFlow,
                            settings = settings,
                            palette = palette,
                            lyricsRepository = lyricsRepository,
                            lyricsTranslator = lyricsTranslator,
                            onSeekTo = onSeekTo,
                            onSendLyricsToPoster = onOpenPosterWithLyrics,
                            vocalFocus = settings.vocalFocus,
                            onSetVocalFocus = onSetVocalFocus,
                        )

                        PlayerSubPanel.QUEUE -> UpNextPanel(
                            queue = playback.queue,
                            currentIndex = playback.currentIndex,
                            autoplayTrackIds = playback.autoplayTrackIds,
                            shuffleEnabled = playback.shuffleEnabled,
                            repeatMode = playback.repeatMode,
                            autoplayEnabled = settings.autoPlayMode != AutoPlayMode.OFF,
                            automixEnabled = settings.automixEnabled,
                            onToggleShuffle = onToggleShuffle,
                            onCycleRepeat = onCycleRepeat,
                            onToggleAutoplay = onToggleAutoplay,
                            onToggleAutomix = {
                                if (settings.hapticFeedback) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onToggleAutomix(!settings.automixEnabled)
                            },
                            onSelectIndex = onPlayQueueItem,
                            onRemoveIndex = onRemoveQueueItem,
                            onMoveIndex = onMoveQueueItem,
                            onClearUpcoming = onClearUpcomingQueue,
                            onRequestSaveQueue = { showSaveQueueDialog = true },
                        )
                    }
                }
            }

            if (subPanel == PlayerSubPanel.COVER) {
                Spacer(modifier = Modifier.height(10.dp))

                // Track title, artist, Star favorite, and More actions (hidden in Lyrics/Queue where CompactPlayingHeader handles it)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = 22.sp,
                                lineHeight = 27.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = track.artist,
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.5.sp, lineHeight = 21.sp),
                            color = Color.White.copy(alpha = 0.74f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .bouncableClick(pressedScale = 0.88f) {
                                if (settings.hapticFeedback) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                                onToggleFavorite(track.id)
                            }
                            .appleOverlayChrome(shape = CircleShape, onDarkBackdrop = true),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = "Favourite",
                            tint = if (isFavorite) LiravaPalette.AppleCrimson else Color.White,
                            modifier = Modifier.size(19.dp),
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .bouncableClick(pressedScale = 0.88f) { trackMenuExpanded = true }
                            .appleOverlayChrome(shape = CircleShape, onDarkBackdrop = true),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreHoriz,
                            contentDescription = "More actions",
                            tint = Color.White,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }

            // Active utility pills (Sleep Timer, Speed, A-B Loop)
            if (sleepTimer.active || abs(settings.playbackSpeed - 1.0f) > 0.02f || abLoop.pointAMs != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (abLoop.pointAMs != null) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f))
                                .border(0.6.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                .bouncableClick { showControlsSheet = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Repeat,
                                contentDescription = "A-B Loop",
                                tint = LiravaPalette.ChampagneBronze,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (abLoop.isActive) {
                                    "${formatDurationMs(abLoop.pointAMs)}–${formatDurationMs(abLoop.pointBMs ?: 0L)}"
                                } else {
                                    "A ${formatDurationMs(abLoop.pointAMs)}"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    if (sleepTimer.active) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f))
                                .border(0.6.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                .bouncableClick { showControlsSheet = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bedtime,
                                contentDescription = "Sleep Timer",
                                tint = LiravaPalette.ChampagneBronze,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = sleepTimer.formattedRemaining(),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    if (abs(settings.playbackSpeed - 1.0f) > 0.02f) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f))
                                .border(0.6.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                .bouncableClick { showControlsSheet = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = String.format(Locale.US, "%.2gx", settings.playbackSpeed),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = LiravaPalette.SilverMist,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Sleek Apple Music expanding thin scrubber with Paused / AutoMix / Lossless status pill
            AppleThinScrubber(
                positionMsFlow = positionMsFlow,
                durationMs = playback.durationMs,
                onSeekTo = onSeekTo,
                centerContent = if (!playback.isPlaying) {
                    {
                        Box(
                            modifier = Modifier
                                .appleOverlayChrome(shape = RoundedCornerShape(6.dp), onDarkBackdrop = true)
                                .bouncableClick(pressedScale = 0.94f) { showPipelineDialog = true }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = tr("Paused", "Dijeda"),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = Color.White.copy(alpha = 0.88f),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                } else if (automixState.isMixing) {
                    {
                        Row(
                            modifier = Modifier
                                .appleOverlayChrome(shape = RoundedCornerShape(6.dp), onDarkBackdrop = true)
                                .bouncableClick(pressedScale = 0.94f) { showControlsSheet = true }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = AppleSfIcons.AutoMixCircles,
                                contentDescription = null,
                                tint = LiravaPalette.AppleCrimson,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = tr("Mixing", "AutoMix"),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                } else if (settings.showAudioSignalPill) {
                    {
                        val sig = playback.activeSignalInfo
                        val isLosslessSignal = sig.tier == AudioQualityTier.LOSSLESS ||
                            sig.tier == AudioQualityTier.HI_RES_LOSSLESS ||
                            track.isLosslessCodec
                        val pillLabel = when {
                            sig.tier == AudioQualityTier.HI_RES_LOSSLESS ||
                                ((sig.sampleRateHz ?: 0) > 48_000 && isLosslessSignal) -> "Hi-Res Lossless"
                            isLosslessSignal -> "Lossless"
                            else -> sig.sourceLabel
                        }
                        Row(
                            modifier = Modifier
                                .appleOverlayChrome(shape = RoundedCornerShape(6.dp), onDarkBackdrop = true)
                                .bouncableClick(pressedScale = 0.94f) { showPipelineDialog = true }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (isLosslessSignal) {
                                Icon(
                                    imageVector = AppleSfIcons.LosslessWave,
                                    contentDescription = null,
                                    tint = LiravaPalette.ChampagneBronze,
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                            Text(
                                text = pillLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = if (isLosslessSignal) {
                                    LiravaPalette.ChampagneBronze
                                } else {
                                    Color.White.copy(alpha = 0.78f)
                                },
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                } else null,
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Primary 3-Button Centered Transport Controls (Apple SF Symbols + Play/Pause pop)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .bouncableClick(pressedScale = 0.88f, onClick = onSkipPrevious),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = AppleSfIcons.BackwardFill,
                        contentDescription = "Previous",
                        tint = Color.White,
                        modifier = Modifier.size(40.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .bouncableClick(pressedScale = 0.86f) {
                            if (settings.hapticFeedback) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onTogglePlayPause()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = playback.isPlaying,
                        transitionSpec = {
                            if (reduceAnimations) {
                                fadeIn() togetherWith fadeOut()
                            } else {
                                (scaleIn(initialScale = 0.75f, animationSpec = spring(dampingRatio = 0.65f, stiffness = 460f)) + fadeIn()) togetherWith
                                    (scaleOut(targetScale = 0.75f) + fadeOut())
                            }
                        },
                        label = "nowPlayingPlayPause",
                    ) { playing ->
                        Icon(
                            imageVector = if (playing) AppleSfIcons.PauseFill else AppleSfIcons.PlayFill,
                            contentDescription = if (playing) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(48.dp),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .bouncableClick(pressedScale = 0.88f, onClick = onSkipNext),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = AppleSfIcons.ForwardFill,
                        contentDescription = "Next",
                        tint = Color.White,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            AppleThinVolumeBar(
                volumeFraction = playback.volumeFraction,
                onVolumeChange = onVolumeChange,
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Bottom 3-Icon Bar (Lyrics · AirPlay/Audio Output · Queue) matching Apple Music iOS 26
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppleBottomGlyphButton(
                    icon = AppleSfIcons.LyricsBubble,
                    contentDescription = "Lyrics",
                    active = subPanel == PlayerSubPanel.LYRICS,
                    onClick = {
                        subPanel = if (subPanel == PlayerSubPanel.LYRICS) {
                            PlayerSubPanel.COVER
                        } else {
                            PlayerSubPanel.LYRICS
                        }
                    },
                )
                AppleBottomGlyphButton(
                    icon = AppleSfIcons.AirPlayAudio,
                    contentDescription = "Audio Output & Pipeline",
                    active = showPipelineDialog || dacStatus.isUsbConnected,
                    onClick = { showPipelineDialog = true },
                )
                AppleBottomGlyphButton(
                    icon = AppleSfIcons.QueueList,
                    contentDescription = "Playing Next",
                    active = subPanel == PlayerSubPanel.QUEUE,
                    onClick = {
                        subPanel = if (subPanel == PlayerSubPanel.QUEUE) {
                            PlayerSubPanel.COVER
                        } else {
                            PlayerSubPanel.QUEUE
                        }
                    },
                )
            }
        }
    }

    if (trackMenuExpanded) {
        AppleTrackContextMenu(
            track = track,
            isFavorite = isFavorite,
            isDownloaded = isDownloaded,
            downloadProgress = activeDlProgress,
            isPinned = isPinned,
            onDismiss = { trackMenuExpanded = false },
            onPlayNext = {},
            onAddToQueue = {},
            showPlayNext = false,
            showAddToQueue = false,
            onToggleFavorite = { onToggleFavorite(track.id) },
            onAddToPlaylist = { onAddToPlaylist(track) },
            onDownloadTrack = { onDownloadTrack(track) },
            onRemoveDownload = { onRemoveDownload(track) },
            onTogglePin = { onTogglePin(track) },
            onChangePoster = { onChangePoster(track) },
            onResetPoster = if (hasCustomPoster) ({ onResetPoster(track) }) else null,
            onShareTrack = { LyricCardSharer.shareTrackText(context, track) },
            onStartRadio = onStartRadio,
            onOpenPosterStudio = onOpenPosterStudio,
            onOpenControls = { showControlsSheet = true },
            isFullBleedCover = fullBleedCover,
            onToggleCoverStyle = { fullBleedCover = !fullBleedCover },
            onHandoffToLaptop = onHandoffToLaptop,
            laptopLabel = if (isDesktopPaired) {
                "Continue on ${desktopDeviceName ?: "Laptop"}"
            } else {
                "Connect Linux Laptop"
            },
            onOpenDriveMode = onOpenDriveMode,
        )
    }

    if (showPipelineDialog) {
        ModalBottomSheet(
            onDismissRequest = { showPipelineDialog = false },
            containerColor = Color(0xFF16161B),
            contentColor = Color.White,
        ) {
            AudioPipelineSheetContent(
                track = track,
                signal = playback.activeSignalInfo,
                telemetry = liveTelemetry,
                activeRoute = activeRoute,
                dacStatus = dacStatus,
                pureDirectEnabled = settings.pureDirectEnabled,
                onTogglePureDirect = onTogglePureDirect,
                onFindHigherQuality = onFindHigherQuality,
                onHotSwapTrack = { replacement ->
                    showPipelineDialog = false
                    onHotSwapTrack(replacement)
                },
            )
        }
    }

    if (showControlsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showControlsSheet = false },
            containerColor = Color(0xFF16161B),
            contentColor = Color.White,
        ) {
            PlayerControlsSheetContent(
                playbackSpeed = settings.playbackSpeed,
                pureDirectEnabled = settings.pureDirectEnabled,
                automixEnabled = settings.automixEnabled,
                automixState = automixState,
                vocalFocus = settings.vocalFocus,
                eqEnabled = settings.eqEnabled,
                eqPresetLabel = settings.eqPreset.label,
                sleepTimer = sleepTimer,
                abLoop = abLoop,
                bookmarks = bookmarks,
                currentPositionMs = positionMsFlow.value,
                onSetPlaybackSpeed = onSetPlaybackSpeed,
                onToggleAutomix = onToggleAutomix,
                onSetVocalFocus = onSetVocalFocus,
                onSetSleepTimer = onSetSleepTimer,
                onSeekByDeltaMs = onSeekByDeltaMs,
                onSeekTo = onSeekTo,
                onSetLoopA = onSetLoopA,
                onSetLoopB = onSetLoopB,
                onClearLoop = onClearLoop,
                onAddBookmark = { note -> onAddBookmark(positionMsFlow.value, note) },
                onDeleteBookmark = onDeleteBookmark,
                onOpenDriveMode = {
                    showControlsSheet = false
                    onOpenDriveMode()
                },
                onOpenEqualizer = {
                    showControlsSheet = false
                    onOpenEqualizer()
                },
            )
        }
    }

    if (showSaveQueueDialog) {
        var queuePlName by remember { mutableStateOf("Queue Mix") }
        AlertDialog(
            onDismissRequest = { showSaveQueueDialog = false },
            title = { Text("Save Queue as Playlist", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = queuePlName,
                    onValueChange = { queuePlName = it },
                    placeholder = { Text("Playlist name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveQueueAsPlaylist(queuePlName.trim().ifEmpty { "Queue Mix" }, playback.queue)
                        showSaveQueueDialog = false
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveQueueDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun CompactPlayingHeader(
    track: Track,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onOpenMore: () -> Unit,
    onCollapsePanel: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .bouncableClick(pressedScale = 0.98f, onClick = onCollapsePanel),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArtwork(
                artworkUri = track.artworkUri,
                artworkKey = track.id,
                contentDescription = track.album,
                modifier = Modifier.size(44.dp),
                cornerRadius = 10.dp,
                iconSize = 20.dp,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 16.5.sp),
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(34.dp)
                .appleOverlayChrome(shape = CircleShape, onDarkBackdrop = true)
                .bouncableClick(pressedScale = 0.88f, onClick = onToggleFavorite),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                contentDescription = "Favourite",
                tint = if (isFavorite) LiravaPalette.AppleCrimson else Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(34.dp)
                .appleOverlayChrome(shape = CircleShape, onDarkBackdrop = true)
                .bouncableClick(pressedScale = 0.88f, onClick = onOpenMore),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreHoriz,
                contentDescription = "More actions",
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun AppleBottomGlyphButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .bouncableClick(pressedScale = 0.88f, onClick = onClick)
            .clip(CircleShape)
            .background(if (active) Color.White else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) Color(0xFF14151A) else Color.White.copy(alpha = 0.68f),
            modifier = Modifier.size(21.dp),
        )
    }
}

@Composable
private fun UpNextPanel(
    queue: List<Track>,
    currentIndex: Int,
    autoplayTrackIds: Set<String>,
    shuffleEnabled: Boolean,
    repeatMode: RepeatModeState,
    autoplayEnabled: Boolean,
    automixEnabled: Boolean,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleAutoplay: (Boolean) -> Unit,
    onToggleAutomix: () -> Unit,
    onSelectIndex: (Int) -> Unit,
    onRemoveIndex: (Int) -> Unit,
    onMoveIndex: (Int, Int) -> Unit,
    onClearUpcoming: () -> Unit,
    onRequestSaveQueue: () -> Unit,
) {
    var filterQuery by remember { mutableStateOf("") }
    var showHistory by remember { mutableStateOf(false) }
    val hasHistory = currentIndex > 0
    val hasUpcoming = currentIndex in queue.indices && currentIndex < queue.lastIndex

    val indexedEntries = remember(queue, filterQuery) {
        val q = filterQuery.trim().lowercase()
        queue.mapIndexed { idx, t -> idx to t }.filter { (_, t) ->
            q.isEmpty() || t.title.lowercase().contains(q) || t.artist.lowercase().contains(q)
        }
    }
    val historyEntries = remember(indexedEntries, currentIndex) {
        indexedEntries.filter { (idx, _) -> idx < currentIndex }
    }
    val currentEntry = remember(indexedEntries, currentIndex) {
        indexedEntries.firstOrNull { (idx, _) -> idx == currentIndex }
    }
    val userUpcomingEntries = remember(indexedEntries, currentIndex, autoplayTrackIds) {
        indexedEntries.filter { (idx, tr) -> idx > currentIndex && tr.id !in autoplayTrackIds }
    }
    val autoplayEntries = remember(indexedEntries, currentIndex, autoplayTrackIds) {
        indexedEntries.filter { (idx, tr) -> idx > currentIndex && tr.id in autoplayTrackIds }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 4.dp),
    ) {
        // iOS 26/27 Apple Music 4-Pill Control Row: Shuffle · Repeat · Infinity (Autoplay) · Automix
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QueueModePill(
                icon = Icons.Rounded.Shuffle,
                desc = "Shuffle",
                active = shuffleEnabled,
                onClick = onToggleShuffle,
                modifier = Modifier.weight(1f),
            )
            QueueModePill(
                icon = if (repeatMode == RepeatModeState.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                desc = "Repeat",
                active = repeatMode != RepeatModeState.OFF,
                onClick = onCycleRepeat,
                modifier = Modifier.weight(1f),
            )
            QueueModePill(
                icon = Icons.Rounded.AllInclusive,
                desc = "AutoPlay",
                active = autoplayEnabled,
                onClick = { onToggleAutoplay(!autoplayEnabled) },
                modifier = Modifier.weight(1f),
            )
            QueueModePill(
                icon = AppleSfIcons.AutoMixCircles,
                desc = "AutoMix",
                active = automixEnabled,
                onClick = onToggleAutomix,
                modifier = Modifier.weight(1f),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Continue Playing",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (autoplayEnabled) "Playing similar music automatically" else "${queue.size} songs in queue",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 15.sp),
                    color = Color.White.copy(alpha = 0.62f),
                    maxLines = 1,
                )
            }
            if (hasHistory) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = if (showHistory) 0.24f else 0.10f))
                        .bouncableClick { showHistory = !showHistory }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = if (showHistory) "Hide history" else "Show history",
                        tint = Color.White.copy(alpha = if (showHistory) 1f else 0.72f),
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            if (queue.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .bouncableClick(onClick = onRequestSaveQueue)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Save",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            if (hasUpcoming) {
                Text(
                    text = "Clear",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .bouncableClick(onClick = onClearUpcoming)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                )
            }
        }
        if (queue.size >= 5) {
            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = { Text("Filter queue...", fontSize = 13.sp, color = Color.White.copy(alpha = 0.5f)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(16.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Color.White.copy(alpha = 0.35f),
                    unfocusedBorderColor = Color.White.copy(alpha = 0.15f),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
            )
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    val fade = 18.dp.toPx()
                    clipRect {
                        this@drawWithContent.drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black),
                                startY = 0f,
                                endY = fade,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(Color.Black, Color.Transparent),
                                startY = (size.height - fade).coerceAtLeast(0f),
                                endY = size.height,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                },
        ) {
            if (showHistory && historyEntries.isNotEmpty()) {
                item(key = "sec_history") {
                    Text(
                        text = "History (${historyEntries.size})",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White.copy(alpha = 0.54f),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                itemsIndexed(historyEntries, key = { _, pair -> "hist_${pair.second.id}_${pair.first}" }) { _, (index, item) ->
                    UpNextQueueTrackRow(
                        item = item,
                        index = index,
                        isCurrent = false,
                        dimmed = true,
                        canReorder = false,
                        moveUpTargetIndex = null,
                        moveDownTargetIndex = null,
                        onSelectIndex = onSelectIndex,
                        onMoveIndex = onMoveIndex,
                        onRemoveIndex = onRemoveIndex,
                    )
                }
            }

            currentEntry?.let { (index, item) ->
                item(key = "cur_${item.id}_$index") {
                    UpNextQueueTrackRow(
                        item = item,
                        index = index,
                        isCurrent = true,
                        dimmed = false,
                        canReorder = false,
                        moveUpTargetIndex = null,
                        moveDownTargetIndex = null,
                        onSelectIndex = onSelectIndex,
                        onMoveIndex = onMoveIndex,
                        onRemoveIndex = onRemoveIndex,
                    )
                }
            }

            itemsIndexed(userUpcomingEntries, key = { _, pair -> "up_${pair.second.id}_${pair.first}" }) { pos, (index, item) ->
                val upTarget = userUpcomingEntries.getOrNull(pos - 1)?.first
                val downTarget = userUpcomingEntries.getOrNull(pos + 1)?.first
                UpNextQueueTrackRow(
                    item = item,
                    index = index,
                    isCurrent = false,
                    dimmed = false,
                    canReorder = filterQuery.isBlank(),
                    moveUpTargetIndex = upTarget,
                    moveDownTargetIndex = downTarget,
                    onSelectIndex = onSelectIndex,
                    onMoveIndex = onMoveIndex,
                    onRemoveIndex = onRemoveIndex,
                )
            }

            item(key = "sec_autoplay") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "AutoPlay",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                            maxLines = 1,
                        )
                        Text(
                            text = if (autoplayEnabled) {
                                "Similar music will continue playing"
                            } else {
                                "Off · stops at end of queue"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.60f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = if (autoplayEnabled) 0.28f else 0.10f))
                            .border(
                                width = 0.8.dp,
                                color = Color.White.copy(alpha = if (autoplayEnabled) 0.58f else 0.18f),
                                shape = CircleShape,
                            )
                            .bouncableClick { onToggleAutoplay(!autoplayEnabled) }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AllInclusive,
                            contentDescription = if (autoplayEnabled) "Disable AutoPlay" else "Enable AutoPlay",
                            tint = Color.White.copy(alpha = if (autoplayEnabled) 1f else 0.58f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (autoplayEnabled) {
                itemsIndexed(autoplayEntries, key = { _, pair -> "ap_${pair.second.id}_${pair.first}" }) { pos, (index, item) ->
                    val upTarget = autoplayEntries.getOrNull(pos - 1)?.first
                    val downTarget = autoplayEntries.getOrNull(pos + 1)?.first
                    UpNextQueueTrackRow(
                        item = item,
                        index = index,
                        isCurrent = false,
                        dimmed = false,
                        canReorder = filterQuery.isBlank(),
                        moveUpTargetIndex = upTarget,
                        moveDownTargetIndex = downTarget,
                        onSelectIndex = onSelectIndex,
                        onMoveIndex = onMoveIndex,
                        onRemoveIndex = onRemoveIndex,
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueModePill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(36.dp)
            .then(
                if (active) {
                    Modifier
                        .clip(CircleShape)
                        .background(Color.White)
                } else {
                    Modifier.appleOverlayChrome(shape = CircleShape, onDarkBackdrop = true)
                },
            )
            .bouncableClick(pressedScale = 0.94f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = desc,
            tint = if (active) Color.Black else Color.White,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun UpNextQueueTrackRow(
    item: Track,
    index: Int,
    isCurrent: Boolean,
    dimmed: Boolean,
    canReorder: Boolean,
    moveUpTargetIndex: Int?,
    moveDownTargetIndex: Int?,
    onSelectIndex: (Int) -> Unit,
    onMoveIndex: (Int, Int) -> Unit,
    onRemoveIndex: (Int) -> Unit,
) {
    val rowAlpha = if (dimmed) 0.68f else 1f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = rowAlpha }
            .background(if (isCurrent) Color.White.copy(alpha = 0.12f) else Color.Transparent)
            .clickable { onSelectIndex(index) }
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArtwork(
            artworkUri = item.artworkUri,
            artworkKey = item.id,
            contentDescription = item.album,
            modifier = Modifier.size(42.dp),
            cornerRadius = 9.dp,
            iconSize = 18.dp,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 14.5.sp,
                    lineHeight = 19.sp,
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${item.artist} · ${item.formattedDuration()}",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 15.5.sp),
                color = Color.White.copy(alpha = 0.68f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!isCurrent && canReorder) {
            if (moveUpTargetIndex != null) {
                IconButton(
                    onClick = { onMoveIndex(index, moveUpTargetIndex) },
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Move up",
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (moveDownTargetIndex != null) {
                IconButton(
                    onClick = { onMoveIndex(index, moveDownTargetIndex) },
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Move down",
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            IconButton(
                onClick = { onRemoveIndex(index) },
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove from queue",
                    tint = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun PlayerControlsSheetContent(
    playbackSpeed: Float,
    pureDirectEnabled: Boolean,
    automixEnabled: Boolean,
    automixState: AutomixLiveState,
    vocalFocus: Float,
    eqEnabled: Boolean,
    eqPresetLabel: String,
    sleepTimer: SleepTimerState,
    abLoop: AbLoopState,
    bookmarks: List<TrackBookmark>,
    currentPositionMs: Long,
    onSetPlaybackSpeed: (Float) -> Unit,
    onToggleAutomix: (Boolean) -> Unit,
    onSetVocalFocus: (Float) -> Unit,
    onSetSleepTimer: (SleepTimerPreset) -> Unit,
    onSeekByDeltaMs: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onSetLoopA: () -> Unit,
    onSetLoopB: () -> Unit,
    onClearLoop: () -> Unit,
    onAddBookmark: (String) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onOpenDriveMode: () -> Unit,
    onOpenEqualizer: () -> Unit,
) {
    val quickSpeeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 10.dp),
    ) {
        Text(
            text = "Playback Controls",
            style = MaterialTheme.typography.headlineMedium,
            color = Color.White,
        )
        Spacer(modifier = Modifier.height(14.dp))

        // Quick -10s / +10s Seek + Car / Drive Mode
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF232329))
                    .bouncableClick { onSeekByDeltaMs(-10_000L) }
                    .padding(vertical = 11.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Replay10, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("-10s", style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1, softWrap = false)
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF232329))
                    .bouncableClick { onSeekByDeltaMs(10_000L) }
                    .padding(vertical = 11.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Forward10, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("+10s", style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1, softWrap = false)
            }
            Row(
                modifier = Modifier
                    .weight(1.2f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF232329))
                    .bouncableClick(onClick = onOpenDriveMode)
                    .padding(vertical = 11.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.DirectionsCar, contentDescription = null, tint = LiravaPalette.ChampagneBronze, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("Drive", style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1, softWrap = false)
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 12.dp))

        // AutoMix DJ Dual-Deck Quick Toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (automixEnabled) LiravaPalette.AppleCrimson.copy(alpha = 0.22f) else Color(0xFF232329))
                .border(
                    width = 0.8.dp,
                    color = if (automixEnabled) LiravaPalette.AppleCrimson.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(14.dp),
                )
                .bouncableClick { onToggleAutomix(!automixEnabled) }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = AppleSfIcons.AutoMixCircles,
                    contentDescription = null,
                    tint = if (automixEnabled) LiravaPalette.AppleCrimson else Color.White,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "AutoMix DJ",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                    Text(
                        text = when {
                            automixState.isMixing -> tr("Mixing tracks live…", "Mencampur lagu sekarang…")
                            automixEnabled && automixState.detectedBpm != null ->
                                tr("Dual-deck active · ${automixState.detectedBpm} BPM", "Dual-deck aktif · ${automixState.detectedBpm} BPM")
                            automixEnabled -> tr("Overlapping BPM & bass-swap transitions", "Transisi tumpang tindih BPM & bass-swap")
                            else -> tr("Tap to enable seamless DJ transitions", "Ketuk untuk aktifkan transisi DJ halus")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.68f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = if (automixEnabled) tr("On", "Aktif") else tr("Off", "Mati"),
                style = MaterialTheme.typography.labelLarge,
                color = if (automixEnabled) LiravaPalette.AppleCrimson else Color.White.copy(alpha = 0.65f),
            )
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 12.dp))

        // A-B Section Loop Repeater
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Repeat, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("A–B Section Loop", style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
            Text(
                text = when {
                    abLoop.isActive && abLoop.pointAMs != null && abLoop.pointBMs != null ->
                        "${formatDurationMs(abLoop.pointAMs)} → ${formatDurationMs(abLoop.pointBMs)}"
                    abLoop.pointAMs != null -> "A: ${formatDurationMs(abLoop.pointAMs)}"
                    else -> "Off"
                },
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = if (abLoop.isActive) LiravaPalette.ChampagneBronze else Color.White.copy(alpha = 0.65f),
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (abLoop.pointAMs != null) Color.White else Color.White.copy(alpha = 0.10f))
                    .bouncableClick(onClick = onSetLoopA)
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = abLoop.pointAMs?.let { "A · ${formatDurationMs(it)}" } ?: "Set A",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (abLoop.pointAMs != null) Color.Black else Color.White,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (abLoop.pointBMs != null) Color.White else Color.White.copy(alpha = 0.10f))
                    .bouncableClick(onClick = onSetLoopB)
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = abLoop.pointBMs?.let { "B · ${formatDurationMs(it)}" } ?: "Set B",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (abLoop.pointBMs != null) Color.Black else Color.White,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Box(
                modifier = Modifier
                    .weight(0.75f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.10f))
                    .bouncableClick(onClick = onClearLoop)
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("Clear", style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1, softWrap = false)
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 12.dp))

        // Speed section
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Speed, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Playback Speed", style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
            Text(
                text = String.format(Locale.US, "%.2fx", playbackSpeed),
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = LiravaPalette.SilverMist,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            quickSpeeds.forEach { spd ->
                val selected = abs(playbackSpeed - spd) < 0.03f
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(if (selected) Color.White else Color.White.copy(alpha = 0.10f))
                        .bouncableClick { onSetPlaybackSpeed(spd) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "${spd}x",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = if (selected) Color.Black else Color.White,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        Slider(
            value = playbackSpeed,
            onValueChange = { onSetPlaybackSpeed((it * 20f).roundToInt() / 20f) },
            valueRange = AudioSettings.MIN_PLAYBACK_SPEED..AudioSettings.MAX_PLAYBACK_SPEED,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = 0.22f),
            ),
        )

        HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 10.dp))

        // Vocal & Instrument Focus (Real-time Mid/Side Bass-Preserving DSP)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Vocal & Instrument Focus", style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
            Text(
                text = when {
                    pureDirectEnabled -> "Bypassed"
                    vocalFocus <= -0.05f -> "Karaoke ${(-vocalFocus * 100f).roundToInt()}%"
                    vocalFocus >= 0.05f -> "Vocal +${(vocalFocus * 100f).roundToInt()}%"
                    else -> "Natural"
                },
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = LiravaPalette.SilverMist,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Karaoke" to -1.0f, "Natural" to 0.0f, "Vocal+" to 0.85f).forEach { (lbl, targetVal) ->
                val selected = !pureDirectEnabled && abs(vocalFocus - targetVal) < 0.15f
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(if (selected) Color.White else Color.White.copy(alpha = 0.10f))
                        .bouncableClick { onSetVocalFocus(targetVal) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = lbl,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) Color.Black else Color.White,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        Slider(
            value = if (pureDirectEnabled) 0f else vocalFocus,
            onValueChange = { onSetVocalFocus((it * 20f).roundToInt() / 20f) },
            valueRange = -1f..1f,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = 0.22f),
            ),
        )

        HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 10.dp))

        // Sleep Timer section
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Sleep Timer", style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
            Text(
                text = sleepTimer.formattedRemaining(),
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = if (sleepTimer.active) LiravaPalette.ChampagneBronze else Color.White.copy(alpha = 0.65f),
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        SleepTimerPreset.entries.chunked(4).forEach { rowPresets ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowPresets.forEach { preset ->
                    val isSelected = when {
                        preset == SleepTimerPreset.OFF -> !sleepTimer.active
                        preset == SleepTimerPreset.END_OF_TRACK -> sleepTimer.active && sleepTimer.endOfTrack
                        else -> false
                    }
                    val shortLabel = if (preset == SleepTimerPreset.END_OF_TRACK) "End Track" else preset.label
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) Color.White else Color.White.copy(alpha = 0.10f))
                            .bouncableClick { onSetSleepTimer(preset) }
                            .padding(horizontal = 4.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = shortLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) Color.Black else Color.White,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 10.dp))

        // Timestamp Bookmarks
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bookmark, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Bookmarks", style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
                    .bouncableClick {
                        onAddBookmark("At ${formatDurationMs(currentPositionMs)}")
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Pin Moment", style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1, softWrap = false)
            }
        }
        if (bookmarks.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                bookmarks.forEach { bm ->
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xFF232329))
                            .clickable { onSeekTo(bm.positionMs) }
                            .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = formatDurationMs(bm.positionMs),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = LiravaPalette.ChampagneBronze,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Delete bookmark",
                            tint = Color.White.copy(alpha = 0.6f),
                            modifier = Modifier
                                .size(14.dp)
                                .clickable { onDeleteBookmark(bm.id) },
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 10.dp))

        // Quick Equalizer link
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF232329))
                .bouncableClick(onClick = onOpenEqualizer)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Equalizer, contentDescription = null, tint = Color.White)
                Spacer(modifier = Modifier.width(10.dp))
                Text("10-Band Equalizer & Bass", style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
            Text(
                text = if (eqEnabled) eqPresetLabel else "Off",
                style = MaterialTheme.typography.labelLarge,
                color = LiravaPalette.SilverMist,
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun AudioPipelineSheetContent(
    track: Track,
    signal: AudioSignalInfo,
    telemetry: LivePcmTelemetry,
    activeRoute: ActiveStreamRoute?,
    dacStatus: UsbDacStatus,
    pureDirectEnabled: Boolean,
    onTogglePureDirect: (Boolean) -> Unit,
    onFindHigherQuality: suspend (Track) -> List<Track>,
    onHotSwapTrack: (Track) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var copiedNotice by remember { mutableStateOf(false) }
    var searchingSources by remember { mutableStateOf(false) }
    var upgradedSources by remember(track.id) { mutableStateOf<List<Track>?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Real-Time Signal Path",
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .bouncableClick {
                        val summary = buildString {
                            appendLine("${track.title} - ${track.artist}")
                            appendLine("Source: ${signal.sourceLabel} · ${track.audioSpecSummary()}")
                            appendLine("Live PCM: ${telemetry.pcmFormatLabel()} (${telemetry.authenticity.label})")
                            appendLine("DSP: ${signal.dspChain} · Peak ${String.format(Locale.US, "%.1f", telemetry.peakDbfs)} dBFS · DR ${String.format(Locale.US, "%.1f", telemetry.dynamicRangeDb)} dB")
                            appendLine("Output: ${signal.outputTarget} (${dacStatus.hardwareOutputRateHz / 1000} kHz)")
                        }
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Lirava Signal Specs", summary))
                        copiedNotice = true
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy specs",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = if (copiedNotice) "Copied" else "Copy Specs",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = signal.tier.description,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.7f),
        )
        Spacer(modifier = Modifier.height(14.dp))

        // 1-Tap Pure Direct Bit-Transparent Toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(if (pureDirectEnabled) Color(0xFF2B2720) else Color(0xFF232329))
                .border(
                    width = 0.8.dp,
                    color = if (pureDirectEnabled) LiravaPalette.ChampagneBronze.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(16.dp),
                )
                .bouncableClick { onTogglePureDirect(!pureDirectEnabled) }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Rounded.HighQuality,
                    contentDescription = null,
                    tint = if (pureDirectEnabled) LiravaPalette.ChampagneBronze else Color.White,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = if (pureDirectEnabled) "Pure Direct Active" else "Pure Direct Mode",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                    )
                    Text(
                        text = if (pureDirectEnabled) {
                            "Bit-transparent bytes · EQ & DSP bypassed"
                        } else {
                            "Tap to bypass all EQ/DSP for raw original samples"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (pureDirectEnabled) LiravaPalette.ChampagneBronze else Color.White.copy(alpha = 0.14f))
                    .padding(horizontal = 11.dp, vertical = 5.dp),
            ) {
                Text(
                    text = if (pureDirectEnabled) "ON" else "OFF",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (pureDirectEnabled) Color.Black else Color.White,
                    softWrap = false,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Live Real-Time PCM Authenticity & Ultrasonic Proof Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF1F2026))
                .border(0.6.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Verified,
                        contentDescription = null,
                        tint = when (telemetry.authenticity) {
                            LosslessAuthenticity.VERIFIED_HIRES,
                            LosslessAuthenticity.VERIFIED_LOSSLESS -> LiravaPalette.ChampagneBronze
                            LosslessAuthenticity.SUSPECTED_UPSAMPLE -> LiravaPalette.DestructiveMuted
                            else -> LiravaPalette.SilverMist
                        },
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = telemetry.authenticity.label,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                    )
                }
                Text(
                    text = if (telemetry.isBitTransparent) "1:1 BYTES" else "DSP ACTIVE",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (telemetry.isBitTransparent) LiravaPalette.ChampagneBronze else LiravaPalette.SilverMist,
                )
            }
            Text(
                text = telemetry.authenticity.detail,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.68f),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TelemetryMetricTile(
                    label = "LIVE PCM BUS",
                    value = telemetry.pcmFormatLabel(),
                    modifier = Modifier.weight(1f),
                )
                TelemetryMetricTile(
                    label = "TRUE PEAK",
                    value = if (telemetry.isActive) String.format(Locale.US, "%.1f dB", telemetry.peakDbfs) else "--",
                    modifier = Modifier.weight(1f),
                )
                TelemetryMetricTile(
                    label = "DYNAMICS",
                    value = if (telemetry.isActive) String.format(Locale.US, "DR %.1f", telemetry.dynamicRangeDb) else "--",
                    modifier = Modifier.weight(1f),
                )
            }

            // 7-Band High-Frequency & Ultrasonic Extension Proof Meter
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF14151A))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                val levels = telemetry.probeLevelsDb
                val count = levels.size.coerceAtLeast(1)
                val slotW = size.width / count.toFloat()
                val barW = slotW * 0.56f
                levels.forEachIndexed { idx, db ->
                    val frac = ((db + 96f) / 86f).coerceIn(0.06f, 1f)
                    val barH = size.height * frac
                    val x = idx * slotW + (slotW - barW) * 0.5f
                    val y = size.height - barH
                    val isUltrasonic = idx >= 4
                    drawRoundRect(
                        color = when {
                            db <= -90f -> Color.White.copy(alpha = 0.14f)
                            isUltrasonic -> LiravaPalette.ChampagneBronze
                            else -> LiravaPalette.SilverMist
                        },
                        topLeft = Offset(x, y),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(4f, 4f),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                listOf("10k", "15.5k", "17.5k", "19.2k", "21.5k", "26k", "32k").forEach { f ->
                    Text(
                        text = f,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 12.sp, fontFeatureSettings = "tnum"),
                        color = Color.White.copy(alpha = 0.58f),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (activeRoute != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF1D1F25))
                    .border(0.6.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = if (activeRoute.transport == NetworkTransportType.WIFI) {
                            Icons.Rounded.Wifi
                        } else {
                            Icons.Rounded.SignalCellularAlt
                        },
                        contentDescription = null,
                        tint = if (activeRoute.isLossless || activeRoute.upgradedFromYt) {
                            LiravaPalette.ChampagneBronze
                        } else {
                            Color.White
                        },
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "${activeRoute.transport.label} · ${activeRoute.appliedPreset.label}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (activeRoute.upgradedFromYt) {
                                "Auto-upgraded -> ${activeRoute.backendLabel}"
                            } else {
                                "Active policy -> ${activeRoute.backendLabel}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.68f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (activeRoute.isLossless) LiravaPalette.ChampagneBronze.copy(alpha = 0.20f)
                            else Color.White.copy(alpha = 0.10f),
                        )
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (activeRoute.isLossless) {
                            "LOSSLESS"
                        } else if (activeRoute.bitrateKbps > 0) {
                            "${activeRoute.bitrateKbps} kbps"
                        } else {
                            "DIRECT"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (activeRoute.isLossless) LiravaPalette.ChampagneBronze else Color.White,
                        softWrap = false,
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        PipelineStageCard(
            icon = Icons.Rounded.GraphicEq,
            stage = "1. SOURCE STREAM",
            title = "${signal.sourceLabel} · ${track.audioSpecSummary()}",
            detail = "Container: ${track.mimeType ?: "audio/*"} · ${signal.channelCount} ch",
        )
        PipelineConnector()
        PipelineStageCard(
            icon = Icons.Rounded.Tune,
            stage = "2. PCM BUS & AUDIO PROCESSING",
            title = signal.dspChain,
            detail = "${telemetry.pcmFormatLabel()} · ${if (telemetry.isBitTransparent) "Zero sample modification" else "64-bit Biquad DSP active"}",
        )
        PipelineConnector()
        PipelineStageCard(
            icon = Icons.Rounded.Headphones,
            stage = "3. HARDWARE OUTPUT & CLOCK",
            title = signal.outputTarget,
            detail = "HW Native: ${dacStatus.hardwareOutputRateHz / 1000} kHz · ${if (dacStatus.isClockMatched) "Sample-Rate Clock Matched" else "System Mixer"}",
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Mid-Song "Upgrade Source Quality" Hot-Swapper
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF232329))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.SwapHoriz, contentDescription = null, tint = LiravaPalette.ChampagneBronze, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text("Upgrade Source Quality", style = MaterialTheme.typography.titleMedium, color = Color.White)
                        Text("Switch to Local FLAC / Hi-Res / 320k at current timestamp", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.65f))
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White)
                        .bouncableClick {
                            if (searchingSources) return@bouncableClick
                            searchingSources = true
                            scope.launch {
                                upgradedSources = onFindHigherQuality(track)
                                searchingSources = false
                            }
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                ) {
                    if (searchingSources) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.Black)
                    } else {
                        Text("Find HD", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = Color.Black, softWrap = false)
                    }
                }
            }

            upgradedSources?.let { found ->
                if (found.isEmpty()) {
                    Text("No higher-quality alternate source found for this song.", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.65f))
                } else {
                    found.forEach { cand ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF18191E))
                                .clickable { onHotSwapTrack(cand) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${cand.source.label} · ${cand.audioSpecSummary()}", style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(cand.title, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Switch", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = LiravaPalette.ChampagneBronze, softWrap = false)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
    }
}

@Composable
private fun TelemetryMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF14151A))
            .padding(horizontal = 8.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, lineHeight = 11.sp),
            color = Color.White.copy(alpha = 0.56f),
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum", fontWeight = FontWeight.Bold),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PipelineStageCard(
    icon: ImageVector,
    stage: String,
    title: String,
    detail: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF232329))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = stage,
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.7.sp),
                color = LiravaPalette.SilverMist,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
                color = Color.White.copy(alpha = 0.68f),
            )
        }
    }
}

@Composable
private fun PipelineConnector() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.ArrowDownward,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.45f),
            modifier = Modifier.size(16.dp),
        )
    }
}
