package com.lirava.music.ui.detail

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lirava.music.data.download.PlaylistDownloadState
import com.lirava.music.data.download.computePlaylistDownloadState
import com.lirava.music.data.ytmusic.YtCollectionDetail
import com.lirava.music.data.ytmusic.YtItem
import com.lirava.music.data.ytmusic.YtItemKind
import com.lirava.music.designsystem.components.LiquidGlassSurface
import com.lirava.music.designsystem.components.LocalCustomArtworks
import com.lirava.music.designsystem.components.LocalLiravaBackdrop
import com.lirava.music.designsystem.components.TrackArtwork
import com.lirava.music.designsystem.components.appleOverlayChrome
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.components.liravaBackdropSource
import com.lirava.music.designsystem.components.rememberArtworkPalette
import com.lirava.music.designsystem.components.rememberLiravaBackdropState
import com.lirava.music.designsystem.icons.AppleSfIcons
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalLiravaDisplayFontFamily
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.designsystem.theme.tr
import com.lirava.music.model.AudioQualityTier
import com.lirava.music.model.Track
import com.lirava.music.ui.library.TrackListRow

/**
 * Computes rich, WCAG-safe full-page Apple Music iOS 26/27 background top and bottom colors
 * from an arbitrary extracted artwork [seedRgb], ensuring crisp readability behind white foreground text.
 */
internal fun deriveApplePageAccentColors(seedRgb: Int?): Pair<Color, Color> {
    if (seedRgb == null) {
        return Color(0xFF282C38) to Color(0xFF111319)
    }
    var r = (((seedRgb ushr 16) and 0xFF) / 255f).coerceAtLeast(0.05f)
    var g = (((seedRgb ushr 8) and 0xFF) / 255f).coerceAtLeast(0.04f)
    var b = ((seedRgb and 0xFF) / 255f).coerceAtLeast(0.06f)

    // Clamp relative luminance to <= 0.085f so #FFFFFF typography maintains >= 7:1 contrast
    val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
    if (lum > 0.085f && lum > 0.0001f) {
        val scale = 0.085f / lum
        r *= scale
        g *= scale
        b *= scale
    }
    val top = Color(
        red = r.coerceIn(0f, 0.42f),
        green = g.coerceIn(0f, 0.42f),
        blue = b.coerceIn(0f, 0.46f),
    )
    val bottom = Color(
        red = (top.red * 0.46f).coerceAtLeast(0.02f),
        green = (top.green * 0.46f).coerceAtLeast(0.02f),
        blue = (top.blue * 0.50f).coerceAtLeast(0.03f),
    )
    return top to bottom
}

internal fun formatCollectionDurationSummary(tracks: List<Track>): String {
    val count = tracks.size
    if (count == 0) return "0 songs"
    val songWord = if (count == 1) "song" else "songs"
    val totalMinutes = ((tracks.sumOf { it.durationMs.coerceAtLeast(0L) }) / 60_000L).toInt()
    return when {
        totalMinutes <= 0 -> "$count $songWord"
        totalMinutes < 60 -> "$count $songWord, $totalMinutes ${if (totalMinutes == 1) "minute" else "minutes"}"
        else -> {
            val hrs = totalMinutes / 60
            val mins = totalMinutes % 60
            val hrWord = if (hrs == 1) "hour" else "hours"
            if (mins == 0) "$count $songWord, $hrs $hrWord"
            else "$count $songWord, $hrs $hrWord $mins min"
        }
    }
}

@Composable
fun DetailScreen(
    title: String,
    subtitle: String,
    artworkUri: String?,
    kind: YtItemKind,
    detail: YtCollectionDetail?,
    customTracks: List<Track>?,
    isLoading: Boolean,
    errorMessage: String?,
    isUserPlaylist: Boolean,
    currentTrackId: String?,
    favoriteIds: Set<String>,
    downloadedIds: Set<String>,
    downloadProgress: Map<String, Float>,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onDeleteUserPlaylist: (() -> Unit)?,
    onRenameUserPlaylist: ((String) -> Unit)? = null,
    playlistArtworkKey: String? = null,
    isPlaylistPinned: Boolean = false,
    hasCustomPoster: Boolean = false,
    onTogglePinPlaylist: (() -> Unit)? = null,
    onChangePlaylistPoster: (() -> Unit)? = null,
    onResetPlaylistPoster: (() -> Unit)? = null,
    onExportPlaylist: (() -> Unit)? = null,
    onRemoveFromPlaylist: ((Track) -> Unit)? = null,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onRemoveDownload: (Track) -> Unit,
    onDownloadPlaylist: ((List<Track>) -> Unit)? = null,
    onCancelPlaylistDownload: ((List<Track>) -> Unit)? = null,
    onAddMusicToPlaylist: (() -> Unit)? = null,
    onShareTrack: ((Track) -> Unit)? = null,
    onOpenYtItem: (YtItem) -> Unit,
    isPlaying: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val customArtworks = LocalCustomArtworks.current
    val context = LocalContext.current
    val tracks = customTracks ?: detail?.tracks.orEmpty()
    val effectiveTitle = detail?.title ?: title
    val effectiveSubtitle = detail?.subtitle?.ifBlank { subtitle } ?: subtitle
    val effectiveArt = detail?.artworkUri ?: artworkUri
    val resolvedArtForPalette = playlistArtworkKey?.let { customArtworks[it] } ?: effectiveArt
    val effectiveKind = detail?.kind ?: kind
    var showRenameDialog by remember { mutableStateOf(false) }
    var showCollectionMenu by remember { mutableStateOf(false) }
    val detailBackdropState = rememberLiravaBackdropState()
    val listState = rememberLazyListState()
    val scrolledPastHero by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 360
        }
    }
    val playlistDlState = remember(tracks, downloadedIds, downloadProgress) {
        computePlaylistDownloadState(tracks, downloadedIds, downloadProgress)
    }
    val displayFontFamily = LocalLiravaDisplayFontFamily.current

    val extractedPalette = rememberArtworkPalette(resolvedArtForPalette)
    val hasArtwork = !resolvedArtForPalette.isNullOrBlank()
    val (accentTop, accentBottom) = remember(extractedPalette, hasArtwork) {
        deriveApplePageAccentColors(if (hasArtwork) extractedPalette.primary.toArgb() else null)
    }
    val accentMid = remember(accentTop, accentBottom) {
        Color(
            red = (accentTop.red * 0.72f + accentBottom.red * 0.28f),
            green = (accentTop.green * 0.72f + accentBottom.green * 0.28f),
            blue = (accentTop.blue * 0.72f + accentBottom.blue * 0.28f),
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(accentTop, accentMid, accentBottom)))
                .liravaBackdropSource(detailBackdropState),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomContentPadding),
            ) {
                // iOS 26/27 Hero Section
                item {
                    when (effectiveKind) {
                        YtItemKind.ARTIST -> {
                            val latestRelease = detail?.relatedShelves?.firstOrNull()?.items?.firstOrNull()
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(350.dp),
                            ) {
                                TrackArtwork(
                                    artworkUri = effectiveArt,
                                    artworkKey = playlistArtworkKey,
                                    contentDescription = effectiveTitle,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                        .drawWithContent {
                                            drawContent()
                                            drawRect(
                                                brush = Brush.verticalGradient(
                                                    0.0f to Color.Black,
                                                    0.42f to Color.Black,
                                                    0.94f to Color.Transparent,
                                                    1.0f to Color.Transparent,
                                                ),
                                                blendMode = BlendMode.DstIn,
                                            )
                                        },
                                    cornerRadius = 0.dp,
                                    iconSize = 84.dp,
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(108.dp)
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent),
                                            ),
                                        ),
                                )
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = effectiveTitle,
                                        style = MaterialTheme.typography.headlineLarge.copy(
                                            fontSize = 32.sp,
                                            lineHeight = 37.sp,
                                            letterSpacing = (-0.75).sp,
                                            fontWeight = FontWeight.ExtraBold,
                                        ),
                                        color = Color.White,
                                        textAlign = TextAlign.Center,
                                    )
                                    if (effectiveSubtitle.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = effectiveSubtitle,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White.copy(alpha = 0.78f),
                                            textAlign = TextAlign.Center,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            // iOS 27 Artist Centered 3-Circle Cluster: Shuffle | ▶ White 62dp | Add Queue
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                DetailGlassCircleBtn(
                                    icon = Icons.Rounded.Shuffle,
                                    desc = "Shuffle",
                                    enabled = tracks.isNotEmpty(),
                                    onClick = { onPlayTracks(tracks.shuffled(), 0) },
                                )
                                Box(
                                    modifier = Modifier
                                        .size(62.dp)
                                        .shadow(14.dp, CircleShape)
                                        .clip(CircleShape)
                                        .background(if (tracks.isNotEmpty()) Color.White else Color.White.copy(alpha = 0.35f))
                                        .bouncableClick(enabled = tracks.isNotEmpty(), pressedScale = 0.92f) {
                                            onPlayTracks(tracks, 0)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = AppleSfIcons.PlayFill,
                                        contentDescription = "Play",
                                        tint = Color.Black,
                                        modifier = Modifier.size(30.dp),
                                    )
                                }
                                DetailGlassCircleBtn(
                                    icon = Icons.Rounded.Add,
                                    desc = "Add Next Track to Queue",
                                    enabled = tracks.isNotEmpty(),
                                    onClick = { tracks.firstOrNull()?.let(onAddToQueue) },
                                )
                            }

                            if (latestRelease != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 6.dp)
                                        .appleOverlayChrome(shape = RoundedCornerShape(18.dp), onDarkBackdrop = true)
                                        .bouncableClick(pressedScale = 0.97f) { onOpenYtItem(latestRelease) }
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TrackArtwork(
                                        artworkUri = latestRelease.artworkUri,
                                        contentDescription = latestRelease.title,
                                        modifier = Modifier.size(64.dp),
                                        cornerRadius = 11.dp,
                                        iconSize = 24.dp,
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "LATEST RELEASE",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                lineHeight = 13.sp,
                                                letterSpacing = 0.6.sp,
                                            ),
                                            color = Color.White.copy(alpha = 0.68f),
                                        )
                                        Text(
                                            text = latestRelease.title,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontSize = 15.5.sp,
                                                lineHeight = 19.5.sp,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = Color.White,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (latestRelease.subtitle.isNotBlank()) {
                                            Text(
                                                text = latestRelease.subtitle,
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 15.5.sp),
                                                color = Color.White.copy(alpha = 0.72f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.70f),
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }

                            if (tracks.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Top Songs",
                                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                                        color = Color.White,
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.72f),
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }

                        YtItemKind.ALBUM -> {
                            val hasLosslessTrack = tracks.any {
                                it.qualityTier == AudioQualityTier.LOSSLESS ||
                                    it.qualityTier == AudioQualityTier.HI_RES_LOSSLESS ||
                                    it.isLosslessCodec
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(330.dp),
                            ) {
                                TrackArtwork(
                                    artworkUri = effectiveArt,
                                    artworkKey = playlistArtworkKey,
                                    contentDescription = effectiveTitle,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                        .drawWithContent {
                                            drawContent()
                                            drawRect(
                                                brush = Brush.verticalGradient(
                                                    0.0f to Color.Black,
                                                    0.45f to Color.Black,
                                                    0.94f to Color.Transparent,
                                                    1.0f to Color.Transparent,
                                                ),
                                                blendMode = BlendMode.DstIn,
                                            )
                                        },
                                    cornerRadius = 0.dp,
                                    iconSize = 80.dp,
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(104.dp)
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent),
                                            ),
                                        ),
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = effectiveTitle,
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontSize = 25.sp,
                                        lineHeight = 30.sp,
                                        letterSpacing = (-0.6).sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                )
                                if (effectiveSubtitle.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = effectiveSubtitle,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 20.sp),
                                        color = Color.White.copy(alpha = 0.86f),
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (hasLosslessTrack) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = AppleSfIcons.LosslessWave,
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.72f),
                                            modifier = Modifier.size(13.dp),
                                        )
                                        Text(
                                            text = "Lossless",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                                            color = Color.White.copy(alpha = 0.74f),
                                        )
                                    }
                                }
                                detail?.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 17.5.sp),
                                        color = Color.White.copy(alpha = 0.76f),
                                        textAlign = TextAlign.Center,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                                ApplePillActionRow(
                                    tracks = tracks,
                                    playlistDownloadState = playlistDlState,
                                    onDownloadPlaylist = onDownloadPlaylist?.let { cb -> { cb(tracks) } },
                                    onCancelPlaylistDownload = onCancelPlaylistDownload?.let { cb -> { cb(tracks) } },
                                    rightActionIcon = Icons.Rounded.Add,
                                    rightActionDesc = "Queue first song",
                                    rightActionEnabled = tracks.isNotEmpty(),
                                    onRightAction = { tracks.firstOrNull()?.let(onAddToQueue) },
                                    onPlay = { onPlayTracks(tracks, 0) },
                                    onShuffle = { onPlayTracks(tracks.shuffled(), 0) },
                                )
                                if (playlistDlState.isDownloading) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = tr(
                                            "Downloading ${playlistDlState.downloadedCount}/${playlistDlState.totalDownloadable} songs...",
                                            "Mengunduh ${playlistDlState.downloadedCount}/${playlistDlState.totalDownloadable} lagu...",
                                        ),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                                        color = Color.White.copy(alpha = 0.78f),
                                        textAlign = TextAlign.Center,
                                    )
                                }
                                Spacer(modifier = Modifier.height(14.dp))
                            }
                        }

                        YtItemKind.PLAYLIST, YtItemKind.SONG -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .statusBarsPadding()
                                    .padding(top = 58.dp, start = 24.dp, end = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(232.dp)
                                        .then(
                                            if (isUserPlaylist && onChangePlaylistPoster != null) {
                                                Modifier.bouncableClick(pressedScale = 0.97f, onClick = onChangePlaylistPoster)
                                            } else Modifier,
                                        ),
                                ) {
                                    TrackArtwork(
                                        artworkUri = effectiveArt,
                                        artworkKey = playlistArtworkKey,
                                        contentDescription = effectiveTitle,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .shadow(24.dp, RoundedCornerShape(16.dp)),
                                        cornerRadius = 16.dp,
                                        iconSize = 68.dp,
                                    )
                                    if (isUserPlaylist && onChangePlaylistPoster != null) {
                                        Row(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(10.dp)
                                                .appleOverlayChrome(shape = CircleShape, onDarkBackdrop = true)
                                                .padding(horizontal = 10.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Image,
                                                contentDescription = "Change Cover",
                                                tint = Color.White,
                                                modifier = Modifier.size(13.dp),
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Poster", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                        }
                                    }
                                }
                                if (isUserPlaylist && hasCustomPoster && onResetPlaylistPoster != null) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    TextButton(onClick = onResetPlaylistPoster) {
                                        Text("Reset Custom Poster", color = Color.White.copy(alpha = 0.78f))
                                    }
                                }

                                Spacer(modifier = Modifier.height(18.dp))

                                Text(
                                    text = effectiveTitle,
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontFamily = displayFontFamily,
                                        fontSize = 24.sp,
                                        lineHeight = 30.sp,
                                        letterSpacing = (-0.6).sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                )
                                if (effectiveSubtitle.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = effectiveSubtitle,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp, lineHeight = 20.sp),
                                        color = Color.White.copy(alpha = 0.80f),
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (tracks.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = formatCollectionDurationSummary(tracks),
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
                                        color = Color.White.copy(alpha = 0.62f),
                                        textAlign = TextAlign.Center,
                                    )
                                }
                                detail?.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 17.5.sp),
                                        color = Color.White.copy(alpha = 0.76f),
                                        textAlign = TextAlign.Center,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                Spacer(modifier = Modifier.height(16.dp))
                                ApplePillActionRow(
                                    tracks = tracks,
                                    playlistDownloadState = playlistDlState,
                                    onDownloadPlaylist = onDownloadPlaylist?.let { cb -> { cb(tracks) } },
                                    onCancelPlaylistDownload = onCancelPlaylistDownload?.let { cb -> { cb(tracks) } },
                                    rightActionIcon = if (isUserPlaylist && onChangePlaylistPoster != null) {
                                        Icons.Rounded.Image
                                    } else {
                                        Icons.Rounded.Add
                                    },
                                    rightActionDesc = if (isUserPlaylist) "Change Playlist Poster" else "Add to Queue",
                                    rightActionEnabled = if (isUserPlaylist && onChangePlaylistPoster != null) true else tracks.isNotEmpty(),
                                    onRightAction = {
                                        if (isUserPlaylist && onChangePlaylistPoster != null) {
                                            onChangePlaylistPoster()
                                        } else {
                                            tracks.firstOrNull()?.let(onAddToQueue)
                                        }
                                    },
                                    onPlay = { onPlayTracks(tracks, 0) },
                                    onShuffle = { onPlayTracks(tracks.shuffled(), 0) },
                                )
                                if (playlistDlState.isDownloading) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = tr(
                                            "Downloading ${playlistDlState.downloadedCount}/${playlistDlState.totalDownloadable} songs...",
                                            "Mengunduh ${playlistDlState.downloadedCount}/${playlistDlState.totalDownloadable} lagu...",
                                        ),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                                        color = Color.White.copy(alpha = 0.78f),
                                        textAlign = TextAlign.Center,
                                    )
                                }
                                Spacer(modifier = Modifier.height(14.dp))
                            }
                        }
                    }
                }

                if (isLoading && tracks.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = Color.White)
                        }
                    }
                } else if (!errorMessage.isNullOrBlank() && tracks.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 36.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White.copy(alpha = 0.78f),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                } else if (tracks.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 36.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "No tracks in this collection.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White.copy(alpha = 0.75f),
                            )
                        }
                    }
                } else {
                    itemsIndexed(tracks, key = { idx, t -> "${t.id}_$idx" }) { index, track ->
                        TrackListRow(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            isFavorite = track.id in favoriteIds,
                            isDownloaded = track.id in downloadedIds,
                            downloadProgress = downloadProgress[track.id],
                            trackNumber = if (effectiveKind == YtItemKind.ALBUM) index + 1 else null,
                            onDarkSurface = true,
                            onClick = { onPlayTracks(tracks, index) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onDownloadTrack = { onDownloadTrack(track) },
                            onRemoveDownload = { onRemoveDownload(track) },
                            onRemoveFromPlaylist = onRemoveFromPlaylist?.let { cb -> { cb(track) } },
                            onShareTrack = onShareTrack?.let { cb -> { cb(track) } },
                        )
                    }

                    if (isUserPlaylist && onAddMusicToPlaylist != null) {
                        item {
                            AddMusicPlaylistRow(onClick = onAddMusicToPlaylist)
                        }
                    }

                    item {
                        Text(
                            text = formatCollectionDurationSummary(tracks),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
                            color = Color.White.copy(alpha = 0.56f),
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                        )
                    }
                }

                if (tracks.isEmpty() && isUserPlaylist && onAddMusicToPlaylist != null) {
                    item {
                        AddMusicPlaylistRow(onClick = onAddMusicToPlaylist)
                    }
                }

                // Related shelves (Albums / Singles / Similar Artists)
                detail?.relatedShelves?.forEach { shelf ->
                    item {
                        Text(
                            text = shelf.title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 12.dp),
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(shelf.items, key = { "${shelf.title}_${it.id}" }) { ytItem ->
                                Column(
                                    modifier = Modifier
                                        .width(142.dp)
                                        .bouncableClick(pressedScale = 0.96f) { onOpenYtItem(ytItem) },
                                ) {
                                    val r = if (ytItem.kind == YtItemKind.ARTIST) 71.dp else 16.dp
                                    TrackArtwork(
                                        artworkUri = ytItem.artworkUri,
                                        contentDescription = ytItem.title,
                                        modifier = Modifier.size(142.dp),
                                        cornerRadius = r,
                                        iconSize = 36.dp,
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = ytItem.title,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontSize = 14.sp,
                                            lineHeight = 18.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = ytItem.subtitle,
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 15.5.sp),
                                        color = Color.White.copy(alpha = 0.72f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Live AGSL Floating Liquid Glass Top Navigation Overlay
        CompositionLocalProvider(LocalLiravaBackdrop provides detailBackdropState) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LiquidGlassSurface(
                    modifier = Modifier
                        .size(40.dp)
                        .bouncableClick(pressedScale = 0.90f, onClick = onBack),
                    shape = CircleShape,
                    cornerRadius = 20.dp,
                    tintOverride = Color(0xFF14161D),
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = AppleSfIcons.ChevronLeft,
                            contentDescription = "Back",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = scrolledPastHero,
                        enter = fadeIn() + slideInVertically { -it / 2 },
                        exit = fadeOut() + slideOutVertically { -it / 2 },
                    ) {
                        LiquidGlassSurface(
                            modifier = Modifier,
                            shape = CircleShape,
                            cornerRadius = 20.dp,
                            tintOverride = Color(0xFF14161D),
                        ) {
                            Text(
                                text = effectiveTitle,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 15.sp,
                                    lineHeight = 19.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            )
                        }
                    }
                }

                LiquidGlassSurface(
                    modifier = Modifier,
                    shape = CircleShape,
                    cornerRadius = 20.dp,
                    tintOverride = Color(0xFF14161D),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isUserPlaylist && onTogglePinPlaylist != null) {
                            GlassBarIconBtn(
                                icon = Icons.Rounded.PushPin,
                                desc = if (isPlaylistPinned) "Unpin playlist" else "Pin playlist",
                                tint = if (isPlaylistPinned) LiravaPalette.ChampagneBronze else Color.White,
                                onClick = onTogglePinPlaylist,
                            )
                        }
                        GlassBarIconBtn(
                            icon = AppleSfIcons.IosShare,
                            desc = "Share $effectiveTitle",
                            tint = Color.White,
                            onClick = {
                                val firstTrack = tracks.firstOrNull()
                                if (onShareTrack != null && firstTrack != null && tracks.size == 1) {
                                    onShareTrack(firstTrack)
                                } else {
                                    val summary = buildString {
                                        append(effectiveTitle)
                                        if (effectiveSubtitle.isNotBlank()) append(" — ").append(effectiveSubtitle)
                                        if (tracks.isNotEmpty()) append(" (${tracks.size} songs)")
                                    }
                                    runCatching {
                                        context.startActivity(
                                            Intent.createChooser(
                                                Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(Intent.EXTRA_TEXT, summary)
                                                },
                                                "Share Collection",
                                            ),
                                        )
                                    }
                                }
                            },
                        )
                        GlassBarIconBtn(
                            icon = Icons.Rounded.MoreHoriz,
                            desc = "More options",
                            tint = Color.White,
                            onClick = { showCollectionMenu = true },
                        )
                    }
                }
            }
        }
    }

    if (showCollectionMenu) {
        DetailCollectionMenuDialog(
            title = effectiveTitle,
            subtitle = effectiveSubtitle,
            artworkUri = effectiveArt,
            artworkKey = playlistArtworkKey,
            trackCount = tracks.size,
            isUserPlaylist = isUserPlaylist,
            isPlaylistPinned = isPlaylistPinned,
            hasCustomPoster = hasCustomPoster,
            hasTracks = tracks.isNotEmpty(),
            playlistDownloadState = playlistDlState,
            onDownloadAll = onDownloadPlaylist?.let { cb -> { cb(tracks) } },
            onCancelDownloads = onCancelPlaylistDownload?.let { cb -> { cb(tracks) } },
            onDismiss = { showCollectionMenu = false },
            onPlayAll = { if (tracks.isNotEmpty()) onPlayTracks(tracks, 0) },
            onShuffleAll = { if (tracks.isNotEmpty()) onPlayTracks(tracks.shuffled(), 0) },
            onAddAllToQueue = { tracks.forEach { onAddToQueue(it) } },
            onTogglePin = onTogglePinPlaylist,
            onRename = if (onRenameUserPlaylist != null) ({ showRenameDialog = true }) else null,
            onChangePoster = onChangePlaylistPoster,
            onResetPoster = if (hasCustomPoster) onResetPlaylistPoster else null,
            onExportPlaylist = onExportPlaylist,
            onDeletePlaylist = onDeleteUserPlaylist,
        )
    }

    if (showRenameDialog && onRenameUserPlaylist != null) {
        var newName by remember(effectiveTitle) { mutableStateOf(effectiveTitle) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename Playlist", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text("Playlist name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = newName.trim()
                        if (trimmed.isNotEmpty()) onRenameUserPlaylist(trimmed)
                        showRenameDialog = false
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun GlassBarIconBtn(
    icon: ImageVector,
    desc: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .bouncableClick(pressedScale = 0.88f, onClick = onClick)
            .clip(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = desc,
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun DetailGlassCircleBtn(
    icon: ImageVector,
    desc: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .then(
                if (enabled) {
                    Modifier.appleOverlayChrome(shape = CircleShape, onDarkBackdrop = true)
                } else {
                    Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                },
            )
            .bouncableClick(enabled = enabled, pressedScale = 0.90f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = desc,
            tint = Color.White.copy(alpha = if (enabled) 1f else 0.4f),
            modifier = Modifier.size(21.dp),
        )
    }
}

@Composable
private fun AddMusicPlaylistRow(
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .bouncableClick(pressedScale = 0.98f, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(LiravaPalette.AppleCrimson),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add Music",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = "Add Music",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = LiravaPalette.AppleCrimson,
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 68.dp, end = 20.dp),
            thickness = 0.5.dp,
            color = Color.White.copy(alpha = 0.12f),
        )
    }
}

@Composable
private fun ApplePillActionRow(
    tracks: List<Track>,
    playlistDownloadState: PlaylistDownloadState,
    onDownloadPlaylist: (() -> Unit)?,
    onCancelPlaylistDownload: (() -> Unit)?,
    rightActionIcon: ImageVector,
    rightActionDesc: String,
    rightActionEnabled: Boolean,
    onRightAction: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
) {
    val hasTracks = tracks.isNotEmpty()
    val useBatchDownloadOrb = playlistDownloadState.hasDownloadableTracks && onDownloadPlaylist != null
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DetailGlassCircleBtn(
            icon = Icons.Rounded.Shuffle,
            desc = "Shuffle",
            enabled = hasTracks,
            onClick = onShuffle,
        )
        Row(
            modifier = Modifier
                .width(168.dp)
                .height(46.dp)
                .shadow(10.dp, CircleShape)
                .clip(CircleShape)
                .background(if (hasTracks) Color.White else Color.White.copy(alpha = 0.35f))
                .bouncableClick(enabled = hasTracks, pressedScale = 0.95f, onClick = onPlay),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = AppleSfIcons.PlayFill,
                contentDescription = null,
                tint = Color.Black,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = tr("Play", "Putar"),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.Black,
            )
        }
        if (useBatchDownloadOrb) {
            when {
                playlistDownloadState.isDownloading -> {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .appleOverlayChrome(shape = CircleShape, onDarkBackdrop = true)
                            .bouncableClick(
                                enabled = onCancelPlaylistDownload != null,
                                pressedScale = 0.90f,
                                onClick = { onCancelPlaylistDownload?.invoke() },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            progress = { playlistDownloadState.aggregateProgress.coerceIn(0.06f, 1f) },
                            modifier = Modifier.size(30.dp),
                            color = LiravaPalette.AppleCrimson,
                            trackColor = Color.White.copy(alpha = 0.24f),
                            strokeWidth = 2.6.dp,
                        )
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cancel playlist download",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                playlistDownloadState.isAllDownloaded -> {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .appleOverlayChrome(shape = CircleShape, onDarkBackdrop = true),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DownloadDone,
                            contentDescription = "All songs downloaded",
                            tint = Color(0xFF34C759),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                else -> {
                    DetailGlassCircleBtn(
                        icon = AppleSfIcons.DownloadArrow,
                        desc = "Download all songs in playlist",
                        enabled = true,
                        onClick = onDownloadPlaylist,
                    )
                }
            }
        } else {
            DetailGlassCircleBtn(
                icon = rightActionIcon,
                desc = rightActionDesc,
                enabled = rightActionEnabled,
                onClick = onRightAction,
            )
        }
    }
}

@Composable
private fun DetailCollectionMenuDialog(
    title: String,
    subtitle: String,
    artworkUri: String?,
    artworkKey: String?,
    trackCount: Int,
    isUserPlaylist: Boolean,
    isPlaylistPinned: Boolean,
    hasCustomPoster: Boolean,
    hasTracks: Boolean,
    playlistDownloadState: PlaylistDownloadState,
    onDownloadAll: (() -> Unit)?,
    onCancelDownloads: (() -> Unit)?,
    onDismiss: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onAddAllToQueue: () -> Unit,
    onTogglePin: (() -> Unit)?,
    onRename: (() -> Unit)?,
    onChangePoster: (() -> Unit)?,
    onResetPoster: (() -> Unit)?,
    onExportPlaylist: (() -> Unit)?,
    onDeletePlaylist: (() -> Unit)?,
) {
    val tokens = LocalLiravaTokens.current
    val primaryText = if (tokens.isDark) Color.White else Color(0xFF14161D)
    val secondaryText = if (tokens.isDark) Color.White.copy(alpha = 0.65f) else Color(0xFF5A5E6B)
    val dividerColor = if (tokens.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.60f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .padding(horizontal = 24.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 380.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(20.dp, RoundedCornerShape(22.dp))
                        .appleOverlayChrome(shape = RoundedCornerShape(22.dp))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrackArtwork(
                        artworkUri = artworkUri,
                        artworkKey = artworkKey,
                        contentDescription = title,
                        modifier = Modifier.size(58.dp),
                        cornerRadius = 12.dp,
                        iconSize = 24.dp,
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 16.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = primaryText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = subtitle.ifBlank { "$trackCount songs" },
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 16.5.sp),
                            color = secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .shadow(22.dp, RoundedCornerShape(22.dp))
                        .appleOverlayChrome(shape = RoundedCornerShape(22.dp))
                        .verticalScroll(rememberScrollState()),
                ) {
                    DetailMenuActionRow(
                        icon = AppleSfIcons.PlayFill,
                        label = "Play All",
                        tint = primaryText,
                        enabled = hasTracks,
                        onClick = {
                            onDismiss()
                            onPlayAll()
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                    DetailMenuActionRow(
                        icon = Icons.Rounded.Shuffle,
                        label = "Shuffle",
                        tint = primaryText,
                        enabled = hasTracks,
                        onClick = {
                            onDismiss()
                            onShuffleAll()
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                    DetailMenuActionRow(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        label = "Add All to Queue",
                        tint = primaryText,
                        enabled = hasTracks,
                        onClick = {
                            onDismiss()
                            onAddAllToQueue()
                        },
                    )
                    if (playlistDownloadState.hasDownloadableTracks && !playlistDownloadState.isAllDownloaded) {
                        if (playlistDownloadState.isDownloading && onCancelDownloads != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            DetailMenuActionRow(
                                icon = Icons.Rounded.Close,
                                label = "Cancel Downloads (${playlistDownloadState.downloadedCount}/${playlistDownloadState.totalDownloadable})",
                                tint = LiravaPalette.DestructiveMuted,
                                onClick = {
                                    onDismiss()
                                    onCancelDownloads()
                                },
                            )
                        } else if (onDownloadAll != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            DetailMenuActionRow(
                                icon = AppleSfIcons.DownloadArrow,
                                label = "Download All Songs",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onDownloadAll()
                                },
                            )
                        }
                    }
                    if (isUserPlaylist) {
                        if (onTogglePin != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            DetailMenuActionRow(
                                icon = Icons.Rounded.PushPin,
                                label = if (isPlaylistPinned) "Unpin from Home" else "Pin to Home",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onTogglePin()
                                },
                            )
                        }
                        if (onRename != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            DetailMenuActionRow(
                                icon = Icons.Rounded.Edit,
                                label = "Rename Playlist",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onRename()
                                },
                            )
                        }
                        if (onChangePoster != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            DetailMenuActionRow(
                                icon = Icons.Rounded.Image,
                                label = "Change Custom Poster",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onChangePoster()
                                },
                            )
                        }
                        if (hasCustomPoster && onResetPoster != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            DetailMenuActionRow(
                                icon = Icons.Rounded.DeleteOutline,
                                label = "Reset Custom Poster",
                                tint = LiravaPalette.DestructiveMuted,
                                onClick = {
                                    onDismiss()
                                    onResetPoster()
                                },
                            )
                        }
                        if (onExportPlaylist != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            DetailMenuActionRow(
                                icon = Icons.Rounded.UploadFile,
                                label = "Export Playlist (M3U8)",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onExportPlaylist()
                                },
                            )
                        }
                        if (onDeletePlaylist != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            DetailMenuActionRow(
                                icon = Icons.Rounded.DeleteOutline,
                                label = "Delete Playlist",
                                tint = LiravaPalette.DestructiveMuted,
                                onClick = {
                                    onDismiss()
                                    onDeletePlaylist()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailMenuActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) tint else tint.copy(alpha = 0.4f),
            modifier = Modifier.size(21.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.5.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = if (enabled) tint else tint.copy(alpha = 0.4f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
