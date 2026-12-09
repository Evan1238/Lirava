package com.lirava.music.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirava.music.data.db.ListeningStatsSummary
import com.lirava.music.designsystem.components.SettingsSectionHeader
import com.lirava.music.designsystem.components.TrackArtwork
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.model.Track

/**
 * Apple Music Replay-inspired cumulative listening stats screen in Lirava's solid/gradient UI.
 */
@Composable
fun ListeningStatsScreen(
    stats: ListeningStatsSummary,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onResetStats: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    var showResetDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(tokens.cardColor),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "Listening Insights",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            if (stats.totalPlays > 0) {
                TextButton(onClick = { showResetDialog = true }) {
                    Text("Reset", color = LiravaPalette.DestructiveMuted)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 36.dp),
        ) {
            // Top Summary Cards
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatSummaryTile(
                        label = "Listen Time",
                        value = formatListenHours(stats.totalListenMs),
                        modifier = Modifier.weight(1f),
                    )
                    StatSummaryTile(
                        label = "Total Plays",
                        value = stats.totalPlays.toString(),
                        modifier = Modifier.weight(1f),
                    )
                    StatSummaryTile(
                        label = "Artists",
                        value = stats.uniqueArtists.toString(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (stats.totalPlays == 0) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 54.dp, horizontal = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Play songs from YouTube Music or your device to build your personal Listening Insights.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = tokens.secondaryText,
                        )
                    }
                }
            } else {
                // Top Artists
                if (stats.topArtists.isNotEmpty()) {
                    item {
                        SettingsSectionHeader("Top Artists")
                        val maxArtistPlays = (stats.topArtists.maxOfOrNull { it.playCount } ?: 1).coerceAtLeast(1)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(tokens.cardColor)
                                .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(20.dp))
                                .padding(vertical = 6.dp),
                        ) {
                            stats.topArtists.forEachIndexed { idx, artistStat ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = if (idx == 0) tokens.accentColor else tokens.secondaryText,
                                        modifier = Modifier.width(24.dp),
                                    )
                                    TrackArtwork(
                                        artworkUri = artistStat.artworkUri,
                                        contentDescription = artistStat.artist,
                                        modifier = Modifier.size(44.dp),
                                        cornerRadius = 22.dp,
                                        iconSize = 20.dp,
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = artistStat.artist,
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 14.5.sp,
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "${artistStat.playCount} plays",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFeatureSettings = "tnum",
                                                ),
                                                color = tokens.secondaryText,
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                        val frac = (artistStat.playCount.toFloat() / maxArtistPlays.toFloat())
                                            .coerceIn(0.08f, 1f)
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(5.dp)
                                                .clip(CircleShape)
                                                .background(tokens.dividerColor),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth(frac)
                                                    .fillMaxHeight()
                                                    .clip(CircleShape)
                                                    .background(
                                                        Brush.horizontalGradient(
                                                            colors = listOf(
                                                                LiravaPalette.SilverMist,
                                                                tokens.accentColor,
                                                            ),
                                                        ),
                                                    ),
                                            )
                                        }
                                    }
                                }
                                if (idx < stats.topArtists.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 52.dp, end = 14.dp),
                                        thickness = 0.5.dp,
                                        color = tokens.dividerColor,
                                    )
                                }
                            }
                        }
                    }
                }

                // Most Played Tracks
                if (stats.topTracks.isNotEmpty()) {
                    item {
                        SettingsSectionHeader("Most Played Songs")
                    }
                    val allTopTracks = stats.topTracks.map { it.track }
                    itemsIndexed(stats.topTracks, key = { _, s -> "stat_${s.track.id}" }) { index, stat ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .bouncableClick(pressedScale = 0.98f) {
                                    onPlayTracks(allTopTracks, index)
                                }
                                .clip(RoundedCornerShape(16.dp))
                                .background(tokens.cardColor)
                                .border(0.5.dp, tokens.dividerColor, RoundedCornerShape(16.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${index + 1}",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = if (index < 3) tokens.accentColor else tokens.secondaryText,
                                modifier = Modifier.width(26.dp),
                            )
                            TrackArtwork(
                                artworkUri = stat.track.artworkUri,
                                contentDescription = stat.track.album,
                                modifier = Modifier.size(46.dp),
                                cornerRadius = 10.dp,
                                iconSize = 20.dp,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stat.track.title,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.5.sp,
                                        lineHeight = 19.sp,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${stat.track.artist} · ${stat.playCount} plays",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
                                    color = tokens.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play",
                                tint = tokens.secondaryText,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset Listening Insights?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This clears cumulative play counts and listening duration across ${stats.uniqueTracks} tracks.",
                    color = tokens.secondaryText,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onResetStats()
                        showResetDialog = false
                    },
                ) {
                    Text("Reset", color = LiravaPalette.DestructiveMuted)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun StatSummaryTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    val gradient = if (tokens.isDark) {
        listOf(LiravaPalette.DarkBadgeGradientTop, LiravaPalette.DarkCard)
    } else {
        listOf(LiravaPalette.LightBadgeGradientTop, LiravaPalette.LightCard)
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.verticalGradient(gradient))
            .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                fontFeatureSettings = "tnum",
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tokens.secondaryText,
            maxLines = 1,
        )
    }
}

private fun formatListenHours(totalMs: Long): String {
    val totalMinutes = (totalMs / 60_000L).toInt().coerceAtLeast(0)
    val hours = totalMinutes / 60
    val mins = totalMinutes % 60
    return when {
        hours > 0 -> "${hours}h ${mins}m"
        else -> "${mins}m"
    }
}
