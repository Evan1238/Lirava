package com.lirava.music.ui.player

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lirava.music.data.lyrics.LyricLine
import com.lirava.music.data.lyrics.LyricsDocument
import com.lirava.music.data.lyrics.LyricsParser
import com.lirava.music.data.lyrics.LyricsRepository
import com.lirava.music.data.lyrics.LyricsSyncKind
import com.lirava.music.data.lyrics.LyricsTranslator
import com.lirava.music.data.lyrics.TranslationResult
import com.lirava.music.designsystem.components.ArtworkMeshPalette
import com.lirava.music.designsystem.components.appleOverlayChrome
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.icons.AppleSfIcons
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalLiravaDisplayFontFamily
import com.lirava.music.designsystem.theme.LocalReduceAnimations
import com.lirava.music.model.AudioSettings
import com.lirava.music.model.Track
import com.lirava.music.ui.share.LyricCardSharer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Apple Music-inspired synced lyrics panel with 60/120fps word-level highlighting,
 * distance blur/dimming, duet alignment, dual-layer translation, and timing offset tuning.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncedLyricsPanel(
    track: Track,
    isPlaying: Boolean,
    positionMsFlow: StateFlow<Long>,
    settings: AudioSettings,
    palette: ArtworkMeshPalette,
    lyricsRepository: LyricsRepository,
    lyricsTranslator: LyricsTranslator,
    onSeekTo: (Long) -> Unit,
    onSendLyricsToPoster: (List<String>) -> Unit = {},
    vocalFocus: Float = settings.vocalFocus,
    onSetVocalFocus: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val reduceAnimations = LocalReduceAnimations.current

    var document by remember(track.id) { mutableStateOf<LyricsDocument?>(null) }
    var isLoading by remember(track.id) { mutableStateOf(true) }
    var offsetMs by remember(track.id) { mutableLongStateOf(lyricsRepository.getOffsetMs(track.id)) }
    var showShareSheet by remember(track.id) { mutableStateOf(false) }
    var selectionMode by remember(track.id) { mutableStateOf(false) }
    var selectedIndices by remember(track.id) { mutableStateOf<List<Int>>(emptyList()) }

    var showTranslation by remember(track.id) { mutableStateOf(settings.autoTranslateLyrics) }
    var isTranslating by remember(track.id) { mutableStateOf(false) }
    var translatedLines by remember(track.id) { mutableStateOf<List<String>?>(null) }
    var translationNotice by remember(track.id) { mutableStateOf<String?>(null) }

    fun loadLyrics(forceRefresh: Boolean = false) {
        scope.launch {
            isLoading = true
            document = lyricsRepository.fetchLyrics(track, forceRefresh = forceRefresh)
            isLoading = false
        }
    }

    fun runTranslation() {
        val doc = document ?: return
        scope.launch {
            isTranslating = true
            translationNotice = null
            when (val res = lyricsTranslator.translate(track.id, doc.lines, settings.translationLanguage)) {
                is TranslationResult.Translated -> {
                    translatedLines = res.lines
                    showTranslation = true
                }
                is TranslationResult.SameLanguage -> {
                    translatedLines = null
                    showTranslation = false
                    translationNotice = "Already in ${res.language}"
                }
                TranslationResult.Unavailable -> {
                    showTranslation = false
                    translationNotice = "Translation unavailable"
                }
            }
            isTranslating = false
        }
    }

    LaunchedEffect(track.id) {
        loadLyrics()
    }

    LaunchedEffect(document, settings.autoTranslateLyrics, settings.translationLanguage) {
        if (document != null && settings.autoTranslateLyrics) {
            runTranslation()
        }
    }

    // Isolated smooth frame-interpolated lyric clock (active ONLY for timed lyrics while playing, scaled by playback speed)
    val lines = document?.lines.orEmpty()
    val isTimed = document != null && document?.syncKind != LyricsSyncKind.PLAIN

    val sampledPosMs by positionMsFlow.collectAsStateWithLifecycle()
    var framePosMs by remember(track.id) { mutableLongStateOf(sampledPosMs) }

    LaunchedEffect(sampledPosMs, isPlaying, track.id, isTimed, lines.isNotEmpty(), settings.playbackSpeed) {
        framePosMs = sampledPosMs
        if (isPlaying && isTimed && lines.isNotEmpty()) {
            val anchorWall = withFrameMillis { it }
            val anchorPos = sampledPosMs
            val speed = settings.playbackSpeed.coerceIn(0.5f, 2.0f)
            while (true) {
                val nowWall = withFrameMillis { it }
                framePosMs = anchorPos + ((nowWall - anchorWall) * speed).toLong()
            }
        }
    }

    val activeIndex by remember(lines, isTimed) {
        derivedStateOf {
            if (!isTimed || lines.isEmpty()) -1
            else findActiveLineIndex(lines, (framePosMs + offsetMs).coerceAtLeast(0L))
        }
    }

    val listState = rememberLazyListState()
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var isUserDragging by remember { mutableStateOf(false) }
    var userDragCooldownUntilMs by remember { mutableLongStateOf(0L) }
    var browseUnblurActive by remember(track.id) { mutableStateOf(false) }
    var showVocalSlider by remember(track.id) { mutableStateOf(false) }
    var showSyncControls by remember(track.id) { mutableStateOf(false) }

    LaunchedEffect(isUserDragging, userDragCooldownUntilMs) {
        if (isUserDragging) {
            browseUnblurActive = true
        } else if (userDragCooldownUntilMs > 0L) {
            val remaining = (userDragCooldownUntilMs - System.currentTimeMillis()).coerceAtLeast(0L)
            if (remaining > 0L) {
                browseUnblurActive = true
                delay(remaining)
            }
            if (!isUserDragging) {
                browseUnblurActive = false
            }
        } else {
            browseUnblurActive = false
        }
    }

    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    isUserDragging = true
                }
                is DragInteraction.Stop,
                is DragInteraction.Cancel -> {
                    isUserDragging = false
                    userDragCooldownUntilMs = System.currentTimeMillis() + 3_500L
                }
            }
        }
    }

    LaunchedEffect(activeIndex, document, selectionMode) {
        if (!selectionMode && activeIndex >= 0 && !isUserDragging && System.currentTimeMillis() > userDragCooldownUntilMs) {
            val targetIdx = (activeIndex - 1).coerceAtLeast(0)
            if (reduceAnimations) {
                listState.scrollToItem(targetIdx)
            } else {
                val visibleItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIndex }
                if (visibleItem != null && viewportHeightPx > 0) {
                    val desiredTop = (viewportHeightPx * 0.28f).toInt()
                    val delta = (visibleItem.offset - desiredTop).toFloat()
                    if (abs(delta) > 4f) {
                        listState.animateScrollBy(
                            value = delta,
                            animationSpec = tween(
                                durationMillis = 520,
                                easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f),
                            ),
                        )
                    }
                } else {
                    listState.animateScrollToItem(index = targetIdx, scrollOffset = 0)
                }
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (document != null && lines.isNotEmpty() && !isLoading) {
                        Modifier
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0.0f to Color.Transparent,
                                        0.11f to Color.Black,
                                        0.84f to Color.Black,
                                        1.0f to Color.Transparent,
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                isLoading -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.5.dp,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Finding synced lyrics...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.72f),
                        )
                    }
                }

                document == null || lines.isEmpty() -> {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.55f),
                            modifier = Modifier.size(36.dp),
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "No Lyrics Found",
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${track.title} · ${track.artist}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.65f),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = { loadLyrics(forceRefresh = true) },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White.copy(alpha = 0.18f),
                                contentColor = Color.White,
                            ),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retry")
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { viewportHeightPx = it.height },
                        contentPadding = PaddingValues(start = 2.dp, end = 8.dp, top = 44.dp, bottom = 120.dp),
                        verticalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        itemsIndexed(lines, key = { idx, l -> "${idx}_${l.startMs}" }) { index, line ->
                            val isActive = if (isTimed) index == activeIndex else true
                            val distance = if (activeIndex >= 0) abs(index - activeIndex) else 0
                            val translated = if (showTranslation) translatedLines?.getOrNull(index) else null
                            val activeTimeMs = if (isActive) (framePosMs + offsetMs).coerceAtLeast(0L) else -1L
                            val nextStartMs = lines.getOrNull(index + 1)?.startMs?.takeIf { it > line.startMs }
                            val isPicked = selectionMode && index in selectedIndices

                            LyricLineRow(
                                line = line,
                                nextLineStartMs = nextStartMs,
                                translatedText = translated,
                                isActive = isActive,
                                isTimed = isTimed,
                                distanceFromActive = distance,
                                wordSyncEnabled = settings.wordSyncedLyrics && isTimed && !line.isInstrumental,
                                selectionMode = selectionMode,
                                isSelected = isPicked,
                                isUserBrowsing = browseUnblurActive,
                                fontScale = settings.lyricsFontScale,
                                reduceAnimations = reduceAnimations,
                                currentTimeMs = activeTimeMs,
                                onClick = {
                                    if (selectionMode) {
                                        if (!line.isInstrumental && line.text.isNotBlank()) {
                                            selectedIndices = if (isPicked) {
                                                selectedIndices - index
                                            } else if (selectedIndices.size < 4) {
                                                selectedIndices + index
                                            } else {
                                                selectedIndices.drop(1) + index
                                            }
                                            if (selectedIndices.isEmpty()) selectionMode = false
                                        }
                                    } else if (isTimed && line.startMs >= 0L) {
                                        if (settings.hapticFeedback) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        val seekTarget = (line.startMs - offsetMs).coerceAtLeast(0L)
                                        onSeekTo(seekTarget)
                                    }
                                },
                                onLongClick = {
                                    if (!line.isInstrumental && line.text.isNotBlank()) {
                                        if (settings.hapticFeedback) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                        selectionMode = true
                                        if (index !in selectedIndices) {
                                            selectedIndices = if (selectedIndices.size < 4) {
                                                selectedIndices + index
                                            } else {
                                                selectedIndices.drop(1) + index
                                            }
                                        }
                                    }
                                },
                            )
                        }

                        item {
                            Spacer(modifier = Modifier.height(24.dp))
                            Text(
                                text = "Lyrics provided by ${document?.providerName} (${document?.syncKind?.label})",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        // Floating Apple Music Overlay Utility Controls
        AnimatedVisibility(
            visible = document != null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
        ) {
            if (selectionMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black.copy(alpha = 0.56f))
                        .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .bouncableClick(pressedScale = 0.94f) {
                                selectionMode = false
                                selectedIndices = emptyList()
                            }
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cancel",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${selectedIndices.size}/4",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Row(
                        modifier = Modifier
                            .bouncableClick(pressedScale = 0.94f) {
                                val chosen = selectedIndices.sorted().mapNotNull { lines.getOrNull(it)?.text }
                                if (chosen.isNotEmpty()) {
                                    selectionMode = false
                                    onSendLyricsToPoster(chosen)
                                }
                            }
                            .clip(CircleShape)
                            .background(Color.White)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = "Send to Story Poster",
                            tint = Color.Black,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Poster",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.Black,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .bouncableClick(pressedScale = 0.94f) {
                                val chosen = selectedIndices.sorted().mapNotNull { lines.getOrNull(it)?.text }
                                if (chosen.isNotEmpty()) {
                                    selectionMode = false
                                    scope.launch {
                                        LyricCardSharer.shareLyricCardAsync(context, track, chosen, palette)
                                    }
                                }
                            }
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.18f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Share Lyric Card",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Card",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                ) {
                    // Bottom-Left Floating Apple Translate Orb (long-press toggles compact Sync stepper)
                    Row(
                        modifier = Modifier.align(Alignment.BottomStart),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .then(
                                    if (showTranslation) {
                                        Modifier
                                            .clip(CircleShape)
                                            .background(Color.White)
                                    } else {
                                        Modifier.appleOverlayChrome(shape = CircleShape, onDarkBackdrop = true)
                                    },
                                )
                                .combinedClickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {
                                        if (showTranslation) {
                                            showTranslation = false
                                        } else if (translatedLines != null) {
                                            showTranslation = true
                                        } else if (!isTranslating) {
                                            runTranslation()
                                        }
                                    },
                                    onLongClick = {
                                        if (isTimed) {
                                            if (settings.hapticFeedback) {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            }
                                            showSyncControls = !showSyncControls
                                        }
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isTranslating) {
                                CircularProgressIndicator(
                                    color = if (showTranslation) Color.Black else Color.White,
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Translate,
                                    contentDescription = translationNotice ?: "Translate lyrics (hold for timing sync)",
                                    tint = if (showTranslation) Color(0xFF14151A) else Color.White,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }

                        AnimatedVisibility(visible = isTimed && showSyncControls) {
                            Row(
                                modifier = Modifier
                                    .height(36.dp)
                                    .appleOverlayChrome(shape = CircleShape, onDarkBackdrop = true)
                                    .padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            offsetMs = lyricsRepository.setOffsetMs(track.id, offsetMs - 250L)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Remove, contentDescription = "Delay lyrics", tint = Color.White, modifier = Modifier.size(14.dp))
                                }
                                Text(
                                    text = if (offsetMs == 0L) "Sync" else String.format(Locale.US, "%+.2fs", offsetMs / 1000f),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .clickable {
                                            offsetMs = lyricsRepository.setOffsetMs(track.id, 0L)
                                            showSyncControls = false
                                        }
                                        .padding(horizontal = 6.dp),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            offsetMs = lyricsRepository.setOffsetMs(track.id, offsetMs + 250L)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = "Advance lyrics", tint = Color.White, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }

                    // Bottom-Right Floating Apple Music Sing Vocal Slider + Mic Orb
                    if (onSetVocalFocus != null) {
                        Column(
                            modifier = Modifier.align(Alignment.BottomEnd),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AnimatedVisibility(
                                visible = showVocalSlider,
                                enter = fadeIn() + slideInVertically { it / 3 },
                                exit = fadeOut() + slideOutVertically { it / 3 },
                            ) {
                                AppleSingVocalPill(
                                    vocalFocus = vocalFocus,
                                    onVocalFocusChange = onSetVocalFocus,
                                )
                            }

                            val vocalAttenuated = vocalFocus < -0.02f
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .then(
                                        if (showVocalSlider || vocalAttenuated) {
                                            Modifier
                                                .clip(CircleShape)
                                                .background(Color.White)
                                        } else {
                                            Modifier.appleOverlayChrome(shape = CircleShape, onDarkBackdrop = true)
                                        },
                                    )
                                    .bouncableClick(pressedScale = 0.90f) {
                                        showVocalSlider = !showVocalSlider
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = AppleSfIcons.SingMic,
                                    contentDescription = "Apple Music Sing vocal control",
                                    tint = if (showVocalSlider || vocalAttenuated) Color(0xFF14151A) else Color.White,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showShareSheet) {
        ModalBottomSheet(
            onDismissRequest = { showShareSheet = false },
            containerColor = Color(0xFF16161B),
            contentColor = Color.White,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column {
                        Text(
                            text = "Share Lyric Card",
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                        )
                        Text(
                            text = "Select up to 4 lines (${selectedIndices.size}/4)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.65f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            enabled = selectedIndices.isNotEmpty(),
                            onClick = {
                                val chosen = selectedIndices.sorted().mapNotNull { lines.getOrNull(it)?.text }
                                showShareSheet = false
                                onSendLyricsToPoster(chosen)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White.copy(alpha = 0.16f),
                                contentColor = Color.White,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("To Poster", maxLines = 1)
                        }
                        Button(
                            enabled = selectedIndices.isNotEmpty(),
                            onClick = {
                                val chosen = selectedIndices.sorted().mapNotNull { lines.getOrNull(it)?.text }
                                showShareSheet = false
                                scope.launch {
                                    LyricCardSharer.shareLyricCardAsync(context, track, chosen, palette)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color.Black,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Share PNG", maxLines = 1)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                LazyColumn(
                    modifier = Modifier.height(340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(lines, key = { idx, _ -> "pick_$idx" }) { idx, line ->
                        if (!line.isInstrumental && line.text.isNotBlank()) {
                            val isSelected = idx in selectedIndices
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isSelected) Color.White.copy(alpha = 0.16f) else Color(0xFF222228))
                                    .clickable {
                                        selectedIndices = if (isSelected) {
                                            selectedIndices - idx
                                        } else if (selectedIndices.size < 4) {
                                            selectedIndices + idx
                                        } else {
                                            selectedIndices.drop(1) + idx
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (isSelected) LiravaPalette.ChampagneBronze else Color.White.copy(alpha = 0.45f),
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = line.text,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

internal fun mapSingSliderToVocalFocus(sliderFraction: Float): Float =
    (sliderFraction.coerceIn(0f, 1f) - 1f).coerceIn(-1f, 0f)

internal fun mapVocalFocusToSingSlider(vocalFocus: Float): Float =
    (1f + vocalFocus.coerceIn(-1f, 0f)).coerceIn(0f, 1f)

@Composable
private fun AppleSingVocalPill(
    vocalFocus: Float,
    onVocalFocusChange: (Float) -> Unit,
) {
    val clamped = mapVocalFocusToSingSlider(vocalFocus)
    var heightPx by remember { mutableFloatStateOf(154f) }

    Box(
        modifier = Modifier
            .width(54.dp)
            .height(154.dp)
            .appleOverlayChrome(shape = RoundedCornerShape(27.dp), onDarkBackdrop = true)
            .onSizeChanged { if (it.height > 0) heightPx = it.height.toFloat() }
            .pointerInput(onVocalFocusChange) {
                detectTapGestures { offset ->
                    val f = (1f - (offset.y / heightPx)).coerceIn(0f, 1f)
                    onVocalFocusChange(mapSingSliderToVocalFocus(f))
                }
            }
            .pointerInput(onVocalFocusChange) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    val f = (1f - (change.position.y / heightPx)).coerceIn(0f, 1f)
                    onVocalFocusChange(mapSingSliderToVocalFocus(f))
                }
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(clamped.coerceAtLeast(0.08f))
                .background(Color.White.copy(alpha = 0.92f)),
        )
        Icon(
            imageVector = AppleSfIcons.SingMic,
            contentDescription = "Vocal level",
            tint = if (clamped >= 0.28f) Color(0xFF14151A) else Color.White,
            modifier = Modifier
                .padding(bottom = 14.dp)
                .size(20.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LyricLineRow(
    line: LyricLine,
    nextLineStartMs: Long?,
    translatedText: String?,
    isActive: Boolean,
    isTimed: Boolean,
    distanceFromActive: Int,
    wordSyncEnabled: Boolean,
    selectionMode: Boolean,
    isSelected: Boolean,
    isUserBrowsing: Boolean,
    fontScale: Float,
    reduceAnimations: Boolean,
    currentTimeMs: Long,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val targetScale = if (selectionMode || isUserBrowsing || !isTimed || isActive) 1.0f else 0.95f
    val scaleState = animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(
            dampingRatio = if (reduceAnimations) 1f else 0.76f,
            stiffness = 280f,
        ),
        label = "lyricScale",
    )
    val floatYState = animateFloatAsState(
        targetValue = if (!selectionMode && !isUserBrowsing && isTimed && !isActive) 6f else 0f,
        animationSpec = spring(
            dampingRatio = if (reduceAnimations) 1f else 0.78f,
            stiffness = 280f,
        ),
        label = "lyricFloatY",
    )

    val inactiveAlpha = when {
        selectionMode -> if (isSelected) 1.0f else 0.58f
        isUserBrowsing && !isActive -> 0.76f
        !isTimed -> 0.92f
        isActive -> 1.0f
        distanceFromActive == 1 -> 0.44f
        distanceFromActive == 2 -> 0.30f
        else -> 0.20f
    }
    val alphaState = animateFloatAsState(
        targetValue = inactiveAlpha,
        animationSpec = tween(durationMillis = if (reduceAnimations) 0 else 280),
        label = "lyricAlpha",
    )

    val targetBlur = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        computeLyricBlurRadiusPx(
            distanceFromActive = distanceFromActive,
            isTimed = isTimed,
            isActive = isActive,
            selectionMode = selectionMode,
            isUserBrowsing = isUserBrowsing,
            reduceAnimations = reduceAnimations,
        )
    } else {
        0f
    }
    val blurState = animateFloatAsState(
        targetValue = targetBlur,
        animationSpec = tween(durationMillis = if (reduceAnimations) 0 else 240),
        label = "lyricBlur",
    )

    val align = if (line.isRightAligned) TextAlign.End else TextAlign.Start
    val origin = if (line.isRightAligned) TransformOrigin(1f, 0.5f) else TransformOrigin(0f, 0.5f)
    val effectiveWords = remember(line, nextLineStartMs, wordSyncEnabled) {
        if (wordSyncEnabled) LyricsParser.estimateWordTimings(line, nextLineStartMs) else emptyList()
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
                translationY = floatYState.value
                transformOrigin = origin
                alpha = alphaState.value
                val blurPx = blurState.value
                if (blurPx > 0.5f) {
                    renderEffect = BlurEffect(blurPx, blurPx)
                }
            }
            .clip(RoundedCornerShape(14.dp))
            .background(if (isSelected) Color.White.copy(alpha = 0.15f) else Color.Transparent)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = isTimed || !line.isInstrumental,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(vertical = 4.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectionMode && !line.isInstrumental && line.text.isNotBlank()) {
            Icon(
                imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isSelected) LiravaPalette.ChampagneBronze else Color.White.copy(alpha = 0.45f),
                modifier = Modifier
                    .padding(end = 10.dp)
                    .size(18.dp),
            )
        }
        val displayFontFamily = LocalLiravaDisplayFontFamily.current
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = if (line.isRightAligned) Alignment.End else Alignment.Start,
        ) {
            if (line.isInstrumental) {
                InstrumentalDots(isActive = isActive)
            } else {
                val baseFontSp = (31f * fontScale).sp
                val lineHeightSp = (38f * fontScale).sp

                if (!selectionMode && isActive && wordSyncEnabled && effectiveWords.isNotEmpty() && currentTimeMs >= 0L) {
                    val annotated = buildAnnotatedString {
                        effectiveWords.forEachIndexed { idx, word ->
                            if (idx > 0) append(" ")
                            val frac = when {
                                currentTimeMs >= word.endMs -> 1.0f
                                currentTimeMs <= word.startMs -> 0.0f
                                else -> {
                                    val span = (word.endMs - word.startMs).coerceAtLeast(1L).toFloat()
                                    ((currentTimeMs - word.startMs).toFloat() / span).coerceIn(0f, 1f)
                                }
                            }
                            val wordAlpha = 0.34f + 0.66f * frac
                            val isActiveWord = currentTimeMs in word.startMs..word.endMs
                            val liftFraction = if (isActiveWord && !reduceAnimations) {
                                BaselineShift(0.055f * sin(frac * PI).toFloat())
                            } else {
                                null
                            }
                            withStyle(
                                SpanStyle(
                                    color = Color.White.copy(alpha = wordAlpha),
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.95).sp,
                                    baselineShift = liftFraction,
                                    shadow = if (isActiveWord) {
                                        Shadow(
                                            color = Color.White.copy(alpha = 0.52f * frac),
                                            blurRadius = 16f,
                                        )
                                    } else {
                                        null
                                    },
                                ),
                            ) {
                                append(word.text)
                            }
                        }
                    }
                    Text(
                        text = annotated,
                        fontFamily = displayFontFamily,
                        fontSize = baseFontSp,
                        lineHeight = lineHeightSp,
                        letterSpacing = (-0.95).sp,
                        textAlign = align,
                    )
                } else {
                    Text(
                        text = line.text,
                        fontFamily = displayFontFamily,
                        fontSize = baseFontSp,
                        lineHeight = lineHeightSp,
                        letterSpacing = (-0.95).sp,
                        fontWeight = if (isActive || !isTimed || selectionMode) FontWeight.ExtraBold else FontWeight.Bold,
                        color = Color.White,
                        textAlign = align,
                    )
                }

                if (!translatedText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = translatedText,
                        fontFamily = displayFontFamily,
                        fontSize = (16f * fontScale).sp,
                        lineHeight = (21f * fontScale).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = if (isActive) 0.78f else 0.62f),
                        textAlign = align,
                    )
                }
            }
        }
    }
}

@Composable
private fun InstrumentalDots(isActive: Boolean) {
    val pulse = if (isActive) {
        val transition = rememberInfiniteTransition(label = "instDots")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 3f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "dotPhase",
        ).value
    } else {
        0f
    }

    Row(
        modifier = Modifier.padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { idx ->
            val proximity = if (isActive) {
                (1f - abs(pulse - idx).coerceAtMost(1f))
            } else {
                0f
            }
            val highlight = if (isActive) proximity * 0.65f + 0.35f else 0.35f
            val dotScale = if (isActive) 0.78f + 0.37f * proximity else 0.85f
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .graphicsLayer {
                        scaleX = dotScale
                        scaleY = dotScale
                    }
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = highlight)),
            )
        }
    }
}

internal fun computeLyricBlurRadiusPx(
    distanceFromActive: Int,
    isTimed: Boolean,
    isActive: Boolean,
    selectionMode: Boolean,
    isUserBrowsing: Boolean,
    reduceAnimations: Boolean,
): Float {
    if (selectionMode || isUserBrowsing || reduceAnimations || !isTimed || isActive) return 0f
    return when (distanceFromActive) {
        0 -> 0f
        1 -> 3.5f
        2 -> 6.5f
        else -> 9.5f
    }
}

internal fun findActiveLineIndex(lines: List<LyricLine>, posMs: Long): Int {
    var best = -1
    for (i in lines.indices) {
        if (lines[i].startMs <= posMs) {
            best = i
        } else {
            break
        }
    }
    return best
}
