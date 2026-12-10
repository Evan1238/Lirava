package com.lirava.music.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.lirava.music.ui.components.AppleTrackContextMenu
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirava.music.designsystem.components.AppleEqualizerBars
import com.lirava.music.designsystem.components.TrackArtwork
import com.lirava.music.designsystem.components.appleOverlayChrome
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.designsystem.theme.tr
import com.lirava.music.model.AlbumSummary
import com.lirava.music.model.ArtistSummary
import com.lirava.music.model.AudioQualityTier
import com.lirava.music.model.FolderSummary
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.model.UserPlaylist

enum class LibrarySection(val label: String, val labelId: String) {
    FAVORITES("Favorites", "Favorit"),
    DOWNLOADS("Downloads", "Unduhan"),
    PLAYLISTS("Playlists", "Daftar Putar"),
    HISTORY("History", "Riwayat"),
    SONGS("On Device", "Di Perangkat"),
    ALBUMS("Albums", "Album"),
    ARTISTS("Artists", "Artis"),
    FOLDERS("Folders", "Folder"),
}

@Composable
fun LibrarySection.localizedLabel(): String = tr(label, labelId)

enum class LibrarySortOrder(val label: String, val labelId: String) {
    DEFAULT("Default", "Bawaan"),
    TITLE("Title A–Z", "Judul A–Z"),
    ARTIST("Artist A–Z", "Artis A–Z"),
    DURATION("Duration", "Durasi"),
}

fun sortLibraryTracks(tracks: List<Track>, order: LibrarySortOrder): List<Track> = when (order) {
    LibrarySortOrder.DEFAULT -> tracks
    LibrarySortOrder.TITLE -> tracks.sortedBy { it.title.lowercase() }
    LibrarySortOrder.ARTIST -> tracks.sortedBy { it.artist.lowercase() }
    LibrarySortOrder.DURATION -> tracks.sortedByDescending { it.durationMs }
}

@Composable
fun LibraryScreen(
    listState: LazyListState,
    localTracks: List<Track>,
    albums: List<AlbumSummary>,
    artists: List<ArtistSummary>,
    folders: List<FolderSummary>,
    favorites: List<Track>,
    downloads: List<Track>,
    downloadedIds: Set<String>,
    downloadProgress: Map<String, Float>,
    history: List<Track>,
    playlists: List<UserPlaylist>,
    favoriteIds: Set<String>,
    pinnedKeys: Set<String>,
    currentTrackId: String?,
    totalPlays: Int,
    bottomContentPadding: Dp,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onRemoveDownload: (Track) -> Unit,
    onShareTrack: (Track) -> Unit,
    onTogglePinTrack: (Track) -> Unit,
    onChangeTrackPoster: (Track) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onOpenPlaylist: (UserPlaylist) -> Unit,
    onOpenStats: () -> Unit,
    onOpenPosterStudio: () -> Unit,
    onOpenConnectServices: () -> Unit,
    isPlaying: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    var activeSection by remember { mutableStateOf<LibrarySection?>(null) }
    var sortOrder by remember { mutableStateOf(LibrarySortOrder.DEFAULT) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }

    val sortedFavorites = remember(favorites, sortOrder) { sortLibraryTracks(favorites, sortOrder) }
    val sortedDownloads = remember(downloads, sortOrder) { sortLibraryTracks(downloads, sortOrder) }
    val sortedLocal = remember(localTracks, sortOrder) { sortLibraryTracks(localTracks, sortOrder) }
    val recentGridTracks = remember(localTracks, favorites) {
        (localTracks + favorites).distinctBy { it.id }.take(12)
    }

    val appleLibraryOrder = listOf(
        LibrarySection.PLAYLISTS,
        LibrarySection.ARTISTS,
        LibrarySection.ALBUMS,
        LibrarySection.SONGS,
        LibrarySection.FAVORITES,
        LibrarySection.DOWNLOADS,
        LibrarySection.HISTORY,
        LibrarySection.FOLDERS,
    )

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
                    .padding(top = 14.dp, bottom = 6.dp),
            ) {
                if (activeSection != null) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .bouncableClick(pressedScale = 0.94f) { activeSection = null },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowBackIosNew,
                            contentDescription = "Back to Library",
                            tint = LiravaPalette.AppleCrimson,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = tr("Library", "Koleksi"),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = LiravaPalette.AppleCrimson,
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
                Text(
                    text = activeSection?.localizedLabel() ?: tr("Library", "Koleksi"),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(start = 20.dp, end = 76.dp),
                )
                Spacer(modifier = Modifier.height(10.dp))

                if (activeSection == null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .bouncableClick(pressedScale = 0.95f, onClick = onOpenStats)
                                .appleOverlayChrome(shape = CircleShape)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BarChart,
                                contentDescription = "Listening Insights",
                                tint = LiravaPalette.AppleCrimson,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (totalPlays > 0) "Insights · $totalPlays" else "Insights",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .bouncableClick(pressedScale = 0.95f, onClick = onOpenPosterStudio)
                                .appleOverlayChrome(shape = CircleShape)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = "Story Poster Studio",
                                tint = LiravaPalette.AppleCrimson,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Poster",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .bouncableClick(pressedScale = 0.95f, onClick = onOpenConnectServices)
                                .appleOverlayChrome(shape = CircleShape)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Sync,
                                contentDescription = "Import / Export & Connect",
                                tint = LiravaPalette.AppleCrimson,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Import / Sync",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                } else if (
                    activeSection == LibrarySection.FAVORITES ||
                    activeSection == LibrarySection.DOWNLOADS ||
                    activeSection == LibrarySection.SONGS
                ) {
                    val activeList = when (activeSection) {
                        LibrarySection.FAVORITES -> sortedFavorites
                        LibrarySection.DOWNLOADS -> sortedDownloads
                        else -> sortedLocal
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (activeList.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .bouncableClick(pressedScale = 0.96f) {
                                        onPlayTracks(activeList, 0)
                                    }
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(LiravaPalette.AppleCrimson)
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = tr("Play", "Putar"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .bouncableClick(pressedScale = 0.96f) {
                                        onPlayTracks(activeList.shuffled(), 0)
                                    }
                                    .appleOverlayChrome(shape = RoundedCornerShape(12.dp))
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Shuffle, null, tint = LiravaPalette.AppleCrimson, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = tr("Shuffle", "Acak"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = LiravaPalette.AppleCrimson,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .bouncableClick(pressedScale = 0.95f) {
                                    val nextIdx = (sortOrder.ordinal + 1) % LibrarySortOrder.entries.size
                                    sortOrder = LibrarySortOrder.entries[nextIdx]
                                }
                                .appleOverlayChrome(shape = RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Sort,
                                contentDescription = tr("Sort", "Urutkan"),
                                tint = LiravaPalette.AppleCrimson,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = tr(sortOrder.label, sortOrder.labelId),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        if (activeSection == null) {
            // 1:1 Apple Music iOS Library Category List (Crimson icons + ChevronRight)
            itemsIndexed(appleLibraryOrder, key = { _, s -> "cat_${s.name}" }) { idx, section ->
                val count = when (section) {
                    LibrarySection.FAVORITES -> favorites.size
                    LibrarySection.DOWNLOADS -> downloads.size
                    LibrarySection.PLAYLISTS -> playlists.size
                    LibrarySection.HISTORY -> history.size
                    LibrarySection.SONGS -> localTracks.size
                    LibrarySection.ALBUMS -> albums.size
                    LibrarySection.ARTISTS -> artists.size
                    LibrarySection.FOLDERS -> folders.size
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { activeSection = section }
                            .padding(horizontal = 20.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = when (section) {
                                LibrarySection.FAVORITES -> Icons.Rounded.Favorite
                                LibrarySection.DOWNLOADS -> Icons.Rounded.DownloadDone
                                LibrarySection.PLAYLISTS -> Icons.AutoMirrored.Rounded.PlaylistPlay
                                LibrarySection.HISTORY -> Icons.Rounded.History
                                LibrarySection.SONGS -> Icons.Rounded.MusicNote
                                LibrarySection.ALBUMS -> Icons.Rounded.Album
                                LibrarySection.ARTISTS -> Icons.Rounded.Person
                                LibrarySection.FOLDERS -> Icons.Rounded.Folder
                            },
                            contentDescription = null,
                            tint = LiravaPalette.AppleCrimson,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = section.localizedLabel(),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Normal,
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f),
                        )
                        if (count > 0) {
                            Text(
                                text = "$count",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.secondaryText,
                                modifier = Modifier.padding(end = 6.dp),
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = tokens.secondaryText.copy(alpha = 0.65f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    if (idx < appleLibraryOrder.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 56.dp, end = 20.dp),
                            thickness = 0.5.dp,
                            color = tokens.dividerColor,
                        )
                    }
                }
            }

            if (recentGridTracks.isNotEmpty()) {
                item {
                    Text(
                        text = tr("Recently Added", "Baru Ditambahkan"),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 12.dp),
                    )
                }
                items(recentGridTracks.chunked(2), key = { row -> "grid_${row.first().id}" }) { pair ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        pair.forEach { tr ->
                            val idxInPool = recentGridTracks.indexOf(tr).coerceAtLeast(0)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .bouncableClick(pressedScale = 0.96f) {
                                        onPlayTracks(recentGridTracks, idxInPool)
                                    },
                            ) {
                                TrackArtwork(
                                    artworkUri = tr.artworkUri,
                                    artworkKey = tr.id,
                                    contentDescription = tr.album,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(164.dp),
                                    cornerRadius = 12.dp,
                                    iconSize = 36.dp,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = tr.title,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = tr.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        } else when (activeSection!!) {
            LibrarySection.FAVORITES -> {
                if (sortedFavorites.isEmpty()) {
                    item { EmptySectionNotice("Tap the heart icon on any track to save it permanently here.") }
                } else {
                    itemsIndexed(sortedFavorites, key = { _, t -> "fav_${t.id}" }) { index, track ->
                        TrackListRow(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            isFavorite = true,
                            isDownloaded = track.id in downloadedIds,
                            downloadProgress = downloadProgress[track.id],
                            onClick = { onPlayTracks(sortedFavorites, index) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onDownloadTrack = { onDownloadTrack(track) },
                            onRemoveDownload = { onRemoveDownload(track) },
                            isPinned = "track:${track.id}" in pinnedKeys,
                            onTogglePin = { onTogglePinTrack(track) },
                            onChangePoster = { onChangeTrackPoster(track) },
                            onShareTrack = { onShareTrack(track) },
                        )
                    }
                }
            }

            LibrarySection.DOWNLOADS -> {
                if (sortedDownloads.isEmpty()) {
                    item { EmptySectionNotice("Download songs from YouTube Music via the ⋯ menu for offline listening.") }
                } else {
                    itemsIndexed(sortedDownloads, key = { _, t -> "dl_${t.id}" }) { index, track ->
                        TrackListRow(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            isFavorite = track.id in favoriteIds,
                            isDownloaded = true,
                            downloadProgress = downloadProgress[track.id],
                            onClick = { onPlayTracks(sortedDownloads, index) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onDownloadTrack = { onDownloadTrack(track) },
                            onRemoveDownload = { onRemoveDownload(track) },
                            isPinned = "track:${track.id}" in pinnedKeys,
                            onTogglePin = { onTogglePinTrack(track) },
                            onChangePoster = { onChangeTrackPoster(track) },
                            onShareTrack = { onShareTrack(track) },
                        )
                    }
                }
            }

            LibrarySection.PLAYLISTS -> {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp)
                            .bouncableClick(pressedScale = 0.97f) { showCreatePlaylistDialog = true }
                            .clip(RoundedCornerShape(16.dp))
                            .background(tokens.cardColor)
                            .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(16.dp))
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(tokens.accentColor.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = tokens.accentColor)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Create New Playlist",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (playlists.isEmpty()) {
                    item { EmptySectionNotice("No playlists yet. Create one or add any track via the ⋯ menu.") }
                } else {
                    items(playlists, key = { it.id }) { pl ->
                        CollectionRow(
                            title = pl.name,
                            subtitle = "${pl.tracks.size} songs",
                            artworkUri = pl.tracks.firstOrNull()?.artworkUri,
                            artworkKey = "playlist:${pl.id}",
                            onClick = { onOpenPlaylist(pl) },
                        )
                    }
                }
            }

            LibrarySection.HISTORY -> {
                if (history.isEmpty()) {
                    item { EmptySectionNotice("Your recently played songs will appear here.") }
                } else {
                    itemsIndexed(history, key = { idx, t -> "hist_${t.id}_$idx" }) { index, track ->
                        TrackListRow(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            isFavorite = track.id in favoriteIds,
                            isDownloaded = track.id in downloadedIds,
                            downloadProgress = downloadProgress[track.id],
                            onClick = { onPlayTracks(history, index) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onDownloadTrack = { onDownloadTrack(track) },
                            onRemoveDownload = { onRemoveDownload(track) },
                        )
                    }
                }
            }

            LibrarySection.SONGS -> {
                if (sortedLocal.isEmpty()) {
                    item { EmptySectionNotice("No local audio files found on this device.") }
                } else {
                    itemsIndexed(sortedLocal, key = { _, t -> t.id }) { index, track ->
                        TrackListRow(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            isFavorite = track.id in favoriteIds,
                            onClick = { onPlayTracks(sortedLocal, index) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            isPinned = "track:${track.id}" in pinnedKeys,
                            onTogglePin = { onTogglePinTrack(track) },
                            onChangePoster = { onChangeTrackPoster(track) },
                            onShareTrack = { onShareTrack(track) },
                        )
                    }
                }
            }

            LibrarySection.ALBUMS -> {
                if (albums.isEmpty()) {
                    item { EmptySectionNotice("No local albums available.") }
                } else {
                    itemsIndexed(albums, key = { idx, a -> "${a.id}_${a.name}_$idx" }) { _, album ->
                        CollectionRow(
                            title = album.name,
                            subtitle = "${album.artist} · ${album.trackCount} tracks",
                            artworkUri = album.artworkUri,
                            onClick = { if (album.tracks.isNotEmpty()) onPlayTracks(album.tracks, 0) },
                        )
                    }
                }
            }

            LibrarySection.ARTISTS -> {
                if (artists.isEmpty()) {
                    item { EmptySectionNotice("No local artists available.") }
                } else {
                    itemsIndexed(artists, key = { idx, a -> "${a.name}_$idx" }) { _, artist ->
                        CollectionRow(
                            title = artist.name,
                            subtitle = "${artist.albumCount} albums · ${artist.trackCount} tracks",
                            artworkUri = artist.artworkUri,
                            onClick = { if (artist.tracks.isNotEmpty()) onPlayTracks(artist.tracks, 0) },
                        )
                    }
                }
            }

            LibrarySection.FOLDERS -> {
                if (folders.isEmpty()) {
                    item { EmptySectionNotice("No local audio folders found.") }
                } else {
                    itemsIndexed(folders, key = { idx, f -> "${f.name}_$idx" }) { _, folder ->
                        CollectionRow(
                            title = folder.name,
                            subtitle = "${folder.trackCount} audio files",
                            artworkUri = folder.tracks.firstOrNull()?.artworkUri,
                            onClick = { if (folder.tracks.isNotEmpty()) onPlayTracks(folder.tracks, 0) },
                        )
                    }
                }
            }
        }
    }

    if (showCreatePlaylistDialog) {
        var nameInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text("New Playlist", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    placeholder = { Text("Playlist name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreatePlaylist(nameInput.trim().ifEmpty { "My Playlist" })
                        showCreatePlaylistDialog = false
                    },
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
fun TrackListRow(
    track: Track,
    isCurrent: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    isDownloaded: Boolean = false,
    downloadProgress: Float? = null,
    onDownloadTrack: (() -> Unit)? = null,
    onRemoveDownload: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    isPinned: Boolean = false,
    onTogglePin: (() -> Unit)? = null,
    onChangePoster: (() -> Unit)? = null,
    onShareTrack: (() -> Unit)? = null,
    trackNumber: Int? = null,
    onDarkSurface: Boolean = false,
    isPlaying: Boolean = true,
) {
    val tokens = LocalLiravaTokens.current
    var menuExpanded by remember { mutableStateOf(false) }

    val rowTitleColor = when {
        isCurrent && onDarkSurface -> Color.White
        isCurrent -> LiravaPalette.AppleCrimson
        onDarkSurface -> Color.White
        else -> MaterialTheme.colorScheme.onBackground
    }
    val rowSubColor = if (onDarkSurface) Color.White.copy(alpha = 0.70f) else tokens.secondaryText
    val rowDividerColor = if (onDarkSurface) Color.White.copy(alpha = 0.14f) else tokens.dividerColor
    val dividerStartPad = if (trackNumber != null) 54.dp else 83.dp

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (trackNumber != null) {
                Box(
                    modifier = Modifier.width(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isCurrent) {
                        AppleEqualizerBars(
                            isPlaying = isPlaying,
                            color = if (onDarkSurface) Color.White else LiravaPalette.AppleCrimson,
                        )
                    } else {
                        Text(
                            text = "$trackNumber",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = rowSubColor,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
            } else {
                Box(
                    modifier = Modifier.size(50.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    TrackArtwork(
                        artworkUri = track.artworkUri,
                        artworkKey = track.id,
                        contentDescription = track.album,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 11.dp,
                        iconSize = 22.dp,
                    )
                    if (isCurrent) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(11.dp))
                                .background(Color.Black.copy(alpha = 0.44f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            AppleEqualizerBars(
                                isPlaying = isPlaying,
                                color = Color.White,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(13.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 15.5.sp,
                        lineHeight = 20.sp,
                    ),
                    color = rowTitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if ((track.source == TrackSource.LOCAL || track.source == TrackSource.HIRES_ONLINE) &&
                        (track.qualityTier == AudioQualityTier.LOSSLESS ||
                            track.qualityTier == AudioQualityTier.HI_RES_LOSSLESS)
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (track.qualityTier == AudioQualityTier.HI_RES_LOSSLESS) {
                                        LiravaPalette.ChampagneBronze.copy(alpha = 0.20f)
                                    } else {
                                        LiravaPalette.SilverMist.copy(alpha = 0.16f)
                                    },
                                )
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = track.codecLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 12.sp),
                                color = if (track.qualityTier == AudioQualityTier.HI_RES_LOSSLESS) {
                                    LiravaPalette.ChampagneBronze
                                } else {
                                    LiravaPalette.SilverMist
                                },
                            )
                        }
                    }
                    val durationPart = if (track.durationMs > 0L) " · ${track.formattedDuration()}" else ""
                    Text(
                        text = "${track.artist}$durationPart",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                        color = rowSubColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (downloadProgress != null) {
                CircularProgressIndicator(
                    progress = { downloadProgress.coerceIn(0.05f, 1f) },
                    color = if (onDarkSurface) Color.White else tokens.accentColor,
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(18.dp),
                )
            } else if (isDownloaded) {
                Icon(
                    imageVector = Icons.Rounded.ArrowCircleDown,
                    contentDescription = "Downloaded",
                    tint = rowSubColor.copy(alpha = 0.85f),
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .size(16.dp),
                )
            }

            IconButton(onClick = { menuExpanded = true }) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = "Track actions",
                    tint = rowSubColor,
                )
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(start = dividerStartPad, end = 20.dp),
            thickness = 0.45.dp,
            color = rowDividerColor,
        )
    }

    if (menuExpanded) {
        AppleTrackContextMenu(
            track = track,
            isFavorite = isFavorite,
            isDownloaded = isDownloaded,
            downloadProgress = downloadProgress,
            isPinned = isPinned,
            onDismiss = { menuExpanded = false },
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            onToggleFavorite = onToggleFavorite,
            onAddToPlaylist = onAddToPlaylist,
            onDownloadTrack = onDownloadTrack,
            onRemoveDownload = onRemoveDownload,
            onRemoveFromPlaylist = onRemoveFromPlaylist,
            onTogglePin = onTogglePin,
            onChangePoster = onChangePoster,
            onShareTrack = onShareTrack,
        )
    }
}

@Composable
private fun CollectionRow(
    title: String,
    subtitle: String,
    artworkUri: String?,
    onClick: () -> Unit,
    artworkKey: String? = null,
) {
    val tokens = LocalLiravaTokens.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArtwork(
                artworkUri = artworkUri,
                artworkKey = artworkKey,
                contentDescription = title,
                modifier = Modifier.size(54.dp),
                cornerRadius = 12.dp,
                iconSize = 24.dp,
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                    color = tokens.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 88.dp, end = 20.dp),
            thickness = 0.45.dp,
            color = tokens.dividerColor,
        )
    }
}

@Composable
private fun EmptySectionNotice(message: String) {
    val tokens = LocalLiravaTokens.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = tokens.secondaryText,
        )
    }
}
