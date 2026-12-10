package com.lirava.music.ui.explore

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirava.music.data.ytmusic.YtItem
import com.lirava.music.data.ytmusic.YtItemKind
import com.lirava.music.data.ytmusic.YtShelf
import com.lirava.music.designsystem.components.TrackArtwork
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.designsystem.theme.tr
import com.lirava.music.model.Track

@Composable
fun NewScreen(
    listState: LazyListState,
    exploreShelves: List<YtShelf>,
    isLoading: Boolean,
    errorMessage: String?,
    bottomContentPadding: Dp,
    onRefresh: () -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onOpenYtItem: (YtItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = bottomContentPadding),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 20.dp, end = 76.dp, top = 14.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = tr("New", "Baru"),
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = tr("Explore & New Releases", "Jelajahi & Rilisan Baru"),
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.secondaryText,
                    )
                }
            }
        }

        if (isLoading && exploreShelves.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = tokens.accentColor)
                }
            }
        } else if (!errorMessage.isNullOrBlank() && exploreShelves.isEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(tokens.cardColor)
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = tokens.secondaryText)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr("Explore Unavailable Offline", "Jelajah Tidak Tersedia Offline"),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            text = tr("Connect to the internet and tap Retry.", "Hubungkan ke internet lalu ketuk Coba Lagi."),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.secondaryText,
                        )
                    }
                    Button(onClick = onRefresh, shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(tr("Retry", "Coba Lagi"))
                    }
                }
            }
        } else {
            items(exploreShelves, key = { "explore_${it.title}" }) { shelf ->
                Text(
                    text = shelf.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 12.dp),
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(shelf.items, key = { "${shelf.title}_${it.id}_${it.title}" }) { item ->
                        val radius = if (item.kind == YtItemKind.ARTIST) 76.dp else 16.dp
                        Column(
                            modifier = Modifier
                                .width(152.dp)
                                .bouncableClick(pressedScale = 0.96f) {
                                    if (item.kind == YtItemKind.SONG && item.videoId != null) {
                                        item.toTrack()?.let { onPlayTracks(listOf(it), 0) }
                                    } else {
                                        onOpenYtItem(item)
                                    }
                                },
                        ) {
                            TrackArtwork(
                                artworkUri = item.artworkUri,
                                contentDescription = item.title,
                                modifier = Modifier.size(152.dp),
                                cornerRadius = radius,
                                iconSize = 42.dp,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = item.title,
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
                                text = item.subtitle,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
                                color = tokens.secondaryText,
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
