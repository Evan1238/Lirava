package com.lirava.music.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirava.music.data.db.ListeningStatsSummary
import com.lirava.music.data.db.PinnedItem
import com.lirava.music.data.db.PinnedKind
import com.lirava.music.data.ytmusic.YtItem
import com.lirava.music.designsystem.theme.tr
import com.lirava.music.data.ytmusic.YtItemKind
import com.lirava.music.data.ytmusic.YtShelf
import com.lirava.music.designsystem.components.TrackArtwork
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.model.AudioQualityTier
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource

private data class SmartMixItem(
    val title: String,
    val subtitle: String,
    val tracks: List<Track>,
    val artworkUri: String?,
    val artworkKey: String?,
)

@Composable
fun HomeScreen(
    listState: LazyListState,
    ytShelves: List<YtShelf>,
    isLoadingYt: Boolean,
    ytError: String?,
    pinnedItems: List<PinnedItem>,
    listeningStats: ListeningStatsSummary,
    historyTracks: List<Track>,
    localTracks: List<Track>,
    hiResTracks: List<Track>,
    hasAudioPermission: Boolean,
    bottomContentPadding: Dp,
    onRefreshYt: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenPosterStudio: () -> Unit,
    onOpenConnectServices: () -> Unit,
    onOpenAddonHub: () -> Unit,
    isDesktopLinked: Boolean = false,
    onOpenDesktopSync: () -> Unit = {},
    onOpenPinnedItem: (PinnedItem) -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onOpenYtItem: (YtItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    val firstShelfItems = ytShelves.firstOrNull()?.items.orEmpty()
    val heroItems = if (firstShelfItems.isNotEmpty()) firstShelfItems.take(8) else emptyList()
    val remainingShelves = if (ytShelves.size > 1) ytShelves.drop(1) else emptyList()

    val validHistoryTracks = remember(historyTracks) {
        historyTracks.filter { it.durationMs >= 30_000L }
    }
    val orderedHiResTracks = remember(hiResTracks) {
        val realSongs = hiResTracks.filter { it.durationMs > 0L }
        val liveStreams = hiResTracks.filter { it.durationMs == 0L }
        realSongs + liveStreams
    }

    val smartMixes = remember(listeningStats, localTracks, validHistoryTracks) {
        buildList {
            val topPlayed = listeningStats.topTracks.map { it.track }.filter { it.durationMs >= 30_000L }
            if (topPlayed.size >= 2) {
                add(
                    SmartMixItem(
                        title = "Heavy Rotation",
                        subtitle = "${topPlayed.size} most played tracks",
                        tracks = topPlayed,
                        artworkUri = topPlayed.first().artworkUri,
                        artworkKey = topPlayed.first().id,
                    ),
                )
            }
            val losslessTracks = localTracks.filter {
                it.qualityTier == AudioQualityTier.LOSSLESS || it.qualityTier == AudioQualityTier.HI_RES_LOSSLESS
            }
            if (losslessTracks.isNotEmpty()) {
                add(
                    SmartMixItem(
                        title = "Lossless Vault",
                        subtitle = "${losslessTracks.size} Hi-Res / FLAC tracks",
                        tracks = losslessTracks.shuffled(),
                        artworkUri = losslessTracks.first().artworkUri,
                        artworkKey = losslessTracks.first().id,
                    ),
                )
            }
            if (validHistoryTracks.size >= 3) {
                add(
                    SmartMixItem(
                        title = "Rediscover Mix",
                        subtitle = "${validHistoryTracks.size} recent favorites",
                        tracks = validHistoryTracks.shuffled(),
                        artworkUri = validHistoryTracks.first().artworkUri,
                        artworkKey = validHistoryTracks.first().id,
                    ),
                )
            }
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = bottomContentPadding),
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 20.dp, end = 76.dp, top = 14.dp, bottom = 10.dp),
            ) {
                Text(
                    text = tr("Home", "Beranda"),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .bouncableClick(pressedScale = 0.95f, onClick = onOpenPosterStudio)
                            .clip(CircleShape)
                            .background(tokens.cardColor)
                            .border(0.6.dp, tokens.dividerColor, CircleShape)
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = tokens.accentColor, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Poster", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, softWrap = false, maxLines = 1)
                    }
                    Row(
                        modifier = Modifier
                            .bouncableClick(pressedScale = 0.95f, onClick = onOpenDesktopSync)
                            .clip(CircleShape)
                            .background(tokens.cardColor)
                            .border(0.6.dp, tokens.dividerColor, CircleShape)
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.LaptopMac,
                            contentDescription = null,
                            tint = if (isDesktopLinked) Color(0xFF34C759) else tokens.accentColor,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Laptop", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, softWrap = false, maxLines = 1)
                        if (isDesktopLinked) {
                            Spacer(modifier = Modifier.width(5.dp))
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF34C759)),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .bouncableClick(pressedScale = 0.95f, onClick = onOpenConnectServices)
                            .clip(CircleShape)
                            .background(tokens.cardColor)
                            .border(0.6.dp, tokens.dividerColor, CircleShape)
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.LibraryMusic, contentDescription = null, tint = tokens.accentColor, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(tr("Import", "Impor"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, softWrap = false, maxLines = 1)
                    }
                    Row(
                        modifier = Modifier
                            .bouncableClick(pressedScale = 0.95f, onClick = onOpenAddonHub)
                            .clip(CircleShape)
                            .background(tokens.cardColor)
                            .border(0.6.dp, tokens.dividerColor, CircleShape)
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Extension, contentDescription = null, tint = tokens.accentColor, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Add-ons", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, softWrap = false, maxLines = 1)
                    }
                }
            }
        }

        // Pinned Quick Access (Tracks & Playlists)
        if (pinnedItems.isNotEmpty()) {
            item {
                SectionTitle(title = tr("Pinned", "Disematkan"))
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pinnedItems.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            pair.forEach { pinned ->
                                val keyOverride = if (pinned.kind == PinnedKind.TRACK) {
                                    pinned.track?.id
                                } else {
                                    pinned.playlistId?.let { "playlist:$it" }
                                }
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .bouncableClick(pressedScale = 0.96f) { onOpenPinnedItem(pinned) }
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(tokens.cardColor)
                                        .border(0.5.dp, tokens.dividerColor, RoundedCornerShape(14.dp))
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TrackArtwork(
                                        artworkUri = pinned.artworkUri,
                                        artworkKey = keyOverride,
                                        contentDescription = pinned.label,
                                        modifier = Modifier.size(44.dp),
                                        cornerRadius = 9.dp,
                                        iconSize = 20.dp,
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = pinned.label,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.PushPin,
                                                contentDescription = null,
                                                tint = LiravaPalette.ChampagneBronze,
                                                modifier = Modifier.size(11.dp),
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text(
                                                text = pinned.subtitle,
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                                                color = tokens.secondaryText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // YouTube Music Top Picks Hero Carousel (put music first, not blank radio tiles)
        if (heroItems.isNotEmpty()) {
            item {
                SectionTitle(
                    title = ytShelves.firstOrNull()?.title ?: "Top Picks for You",
                    actionLabel = "Refresh",
                    onAction = onRefreshYt,
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(heroItems, key = { "hero_${it.id}_${it.title}" }) { item ->
                        TopPickYtHeroCard(
                            item = item,
                            onClick = {
                                if (item.kind == YtItemKind.SONG && item.videoId != null) {
                                    item.toTrack()?.let { onPlayTracks(listOf(it), 0) }
                                } else {
                                    onOpenYtItem(item)
                                }
                            },
                        )
                    }
                }
            }
        } else if (isLoadingYt) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 28.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = tokens.accentColor,
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.4.dp,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Loading YouTube Music feed...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.secondaryText,
                    )
                }
            }
        } else if (!ytError.isNullOrBlank()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(tokens.cardColor)
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = tokens.secondaryText)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "YouTube Music Feed Unavailable",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            text = "Check your internet connection or tap Retry.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.secondaryText,
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Button(
                        onClick = onRefreshYt,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Retry", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // Recently Played from SQLite play history (filtered against short SFX/radio)
        if (validHistoryTracks.isNotEmpty()) {
            item {
                SectionTitle(title = "Recently Played")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(validHistoryTracks.take(12), key = { idx, t -> "hist_${t.id}_$idx" }) { index, track ->
                        ShelfSquareCard(
                            title = track.title,
                            subtitle = track.artist,
                            artworkUri = track.artworkUri,
                            artworkKey = track.id,
                            badge = if (track.source == TrackSource.LOCAL) track.codecLabel else null,
                            isArtist = false,
                            onClick = { onPlayTracks(listOf(track), 0) },
                        )
                    }
                }
            }
        }

        // Hi-Res & HD Online Streaming Shelf (JioSaavn 320k, Audius Hi-Fi, Archive FLAC, OpenSubsonic)
        if (orderedHiResTracks.isNotEmpty()) {
            item {
                SectionTitle(
                    title = "Hi-Res & HD Online",
                    actionLabel = "Add-ons",
                    onAction = onOpenAddonHub,
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(orderedHiResTracks.take(16), key = { idx, t -> "hires_${t.id}_$idx" }) { index, track ->
                        val badgeLabel = when (track.qualityTier) {
                            AudioQualityTier.HI_RES_LOSSLESS -> "24-BIT"
                            AudioQualityTier.LOSSLESS -> "FLAC"
                            AudioQualityTier.HIGH -> "320K"
                            AudioQualityTier.STANDARD -> "HD"
                        }
                        ShelfSquareCard(
                            title = track.title,
                            subtitle = track.artist,
                            artworkUri = track.artworkUri,
                            artworkKey = track.id,
                            badge = badgeLabel,
                            isArtist = false,
                            onClick = { onPlayTracks(listOf(track), 0) },
                        )
                    }
                }
            }
        }

        // Smart Auto-Mixes (Personal dynamic playlists)
        if (smartMixes.isNotEmpty()) {
            item {
                SectionTitle(title = "Smart Mixes")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(smartMixes, key = { it.title }) { mix ->
                        ShelfSquareCard(
                            title = mix.title,
                            subtitle = mix.subtitle,
                            artworkUri = mix.artworkUri,
                            artworkKey = mix.artworkKey,
                            badge = "MIX",
                            isArtist = false,
                            onClick = { onPlayTracks(mix.tracks, 0) },
                        )
                    }
                }
            }
        }

        // Remaining YouTube Music Home Shelves
        items(remainingShelves, key = { "shelf_${it.title}" }) { shelf ->
            SectionTitle(title = shelf.title)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(shelf.items, key = { "${shelf.title}_${it.id}_${it.title}" }) { item ->
                    ShelfSquareCard(
                        title = item.title,
                        subtitle = item.subtitle,
                        artworkUri = item.artworkUri,
                        badge = null,
                        isArtist = item.kind == YtItemKind.ARTIST,
                        onClick = {
                            if (item.kind == YtItemKind.SONG && item.videoId != null) {
                                item.toTrack()?.let { onPlayTracks(listOf(it), 0) }
                            } else {
                                onOpenYtItem(item)
                            }
                        },
                    )
                }
            }
        }

        // Local Device Music section
        if (!hasAudioPermission) {
            item {
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(tokens.cardColor)
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "On-Device Hi-Res Files",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            text = "Grant audio permission to include your local FLAC/MP3 tracks.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.secondaryText,
                        )
                    }
                    Button(
                        onClick = onRequestPermission,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.accentColor,
                            contentColor = tokens.onAccentColor,
                        ),
                    ) {
                        Text("Allow")
                    }
                }
            }
        } else if (localTracks.isNotEmpty()) {
            item {
                SectionTitle(
                    title = "On Your Device",
                    actionLabel = "Library",
                    onAction = onOpenLibrary,
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(localTracks.take(10), key = { _, t -> "local_${t.id}" }) { index, track ->
                        ShelfSquareCard(
                            title = track.title,
                            subtitle = track.artist,
                            artworkUri = track.artworkUri,
                            artworkKey = track.id,
                            badge = track.codecLabel,
                            isArtist = false,
                            onClick = { onPlayTracks(localTracks, index) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopPickYtHeroCard(
    item: YtItem,
    onClick: () -> Unit,
) {
    val tokens = LocalLiravaTokens.current
    val eyebrow = when (item.kind) {
        YtItemKind.ALBUM -> "Featured Album"
        YtItemKind.PLAYLIST -> "Made for You"
        YtItemKind.ARTIST -> "Spotlight Artist"
        YtItemKind.SONG -> "Listen Again"
    }
    Box(
        modifier = Modifier
            .width(216.dp)
            .height(286.dp)
            .bouncableClick(pressedScale = 0.96f, onClick = onClick)
            .shadow(10.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(18.dp)),
    ) {
        TrackArtwork(
            artworkUri = item.artworkUri,
            contentDescription = item.title,
            modifier = Modifier.fillMaxSize(),
            cornerRadius = 18.dp,
            iconSize = 58.dp,
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.42f to Color.Transparent,
                        0.76f to Color.Black.copy(alpha = 0.72f),
                        1.0f to Color.Black.copy(alpha = 0.90f),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(14.dp),
        ) {
            Text(
                text = eyebrow,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    lineHeight = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = Color.White.copy(alpha = 0.78f),
                maxLines = 1,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 16.5.sp,
                    lineHeight = 20.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.subtitle.isNotBlank()) {
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
                    color = Color.White.copy(alpha = 0.80f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ShelfSquareCard(
    title: String,
    subtitle: String,
    artworkUri: String?,
    badge: String?,
    isArtist: Boolean,
    onClick: () -> Unit,
    artworkKey: String? = null,
) {
    val tokens = LocalLiravaTokens.current
    val radius = if (isArtist) 76.dp else 16.dp
    Column(
        modifier = Modifier
            .width(152.dp)
            .bouncableClick(pressedScale = 0.96f, onClick = onClick),
    ) {
        Box(modifier = Modifier.size(152.dp)) {
            TrackArtwork(
                artworkUri = artworkUri,
                artworkKey = artworkKey,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = radius,
                iconSize = 42.dp,
            )
            if (!badge.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 12.sp),
                        color = Color.White,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 14.5.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
            color = tokens.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SectionTitle(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val tokens = LocalLiravaTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onAction != null) Modifier.bouncableClick(onClick = onAction) else Modifier)
            .padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = tokens.secondaryText,
                modifier = Modifier.size(20.dp),
            )
        }
        if (actionLabel != null && onAction != null) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = tokens.accentColor,
                modifier = Modifier
                    .bouncableClick(onClick = onAction)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}
