package com.lirava.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lirava.music.designsystem.components.TrackArtwork
import com.lirava.music.designsystem.components.appleOverlayChrome
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.icons.AppleSfIcons
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.designsystem.theme.LocalReduceAnimations
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource

/**
 * Apple Music iOS 26 Floating Track Context Menu matching the top song preview card
 * plus bottom 3-column Quick Actions (Add · Favourite · Share) and vertical action sheet.
 */
@Composable
fun AppleTrackContextMenu(
    track: Track,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    downloadProgress: Float?,
    isPinned: Boolean,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownloadTrack: (() -> Unit)? = null,
    onRemoveDownload: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onTogglePin: (() -> Unit)? = null,
    onChangePoster: (() -> Unit)? = null,
    onResetPoster: (() -> Unit)? = null,
    onShareTrack: (() -> Unit)? = null,
    onStartRadio: (() -> Unit)? = null,
    onOpenPosterStudio: (() -> Unit)? = null,
    onOpenControls: (() -> Unit)? = null,
    isFullBleedCover: Boolean? = null,
    onToggleCoverStyle: (() -> Unit)? = null,
    onHandoffToLaptop: (() -> Unit)? = null,
    laptopLabel: String? = null,
    onOpenDriveMode: (() -> Unit)? = null,
    showPlayNext: Boolean = true,
    showAddToQueue: Boolean = true,
) {
    val tokens = LocalLiravaTokens.current
    val reduceAnimations = LocalReduceAnimations.current
    val sheetBg = if (tokens.isDark) Color(0xFF1E1F25) else Color(0xFFF6F7FB)
    val primaryText = if (tokens.isDark) Color.White else Color(0xFF14161D)
    val secondaryText = if (tokens.isDark) Color.White.copy(alpha = 0.65f) else Color(0xFF5A5E6B)
    val dividerColor = if (tokens.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)

    var showCreditsDialog by remember { mutableStateOf(false) }
    val entranceScale = remember { Animatable(if (reduceAnimations) 1f else 0.88f) }
    val entranceAlpha = remember { Animatable(if (reduceAnimations) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reduceAnimations) {
            entranceScale.animateTo(1f, spring(dampingRatio = 0.76f, stiffness = 420f))
            entranceAlpha.animateTo(1f)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .padding(horizontal = 24.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (!showCreditsDialog) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 380.dp)
                        .graphicsLayer {
                            val s = entranceScale.value
                            scaleX = s
                            scaleY = s
                            alpha = entranceAlpha.value
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Top Track Preview Card
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(20.dp, RoundedCornerShape(22.dp))
                            .appleOverlayChrome(shape = RoundedCornerShape(22.dp))
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TrackArtwork(
                            artworkUri = track.artworkUri,
                            artworkKey = track.id,
                            contentDescription = track.album,
                            modifier = Modifier.size(62.dp),
                            cornerRadius = 12.dp,
                            iconSize = 26.dp,
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 16.sp,
                                    lineHeight = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = primaryText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = track.artist,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 16.5.sp),
                                color = secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (track.album.isNotBlank()) {
                                Text(
                                    text = track.album,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 15.5.sp),
                                    color = secondaryText.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Bottom Floating Menu Card: 3 Quick Actions + Vertical Action List
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 440.dp)
                            .shadow(22.dp, RoundedCornerShape(22.dp))
                            .appleOverlayChrome(shape = RoundedCornerShape(22.dp))
                            .verticalScroll(rememberScrollState()),
                    ) {
                        // Quick Actions: Add · Favourite · Share
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            QuickMenuAction(
                                icon = Icons.Rounded.AddCircle,
                                label = "Add",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    if (showAddToQueue) onAddToQueue() else onAddToPlaylist()
                                },
                                modifier = Modifier.weight(1f),
                            )
                            QuickMenuAction(
                                icon = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                label = if (isFavorite) "Favourited" else "Favourite",
                                tint = if (isFavorite) LiravaPalette.AppleCrimson else primaryText,
                                onClick = {
                                    onDismiss()
                                    onToggleFavorite()
                                },
                                modifier = Modifier.weight(1f),
                            )
                            QuickMenuAction(
                                icon = AppleSfIcons.IosShare,
                                label = "Share",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    if (onShareTrack != null) onShareTrack() else onAddToPlaylist()
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }

                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                        ContextMenuRow(
                            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            label = "Add to a Playlist",
                            tint = primaryText,
                            onClick = {
                                onDismiss()
                                onAddToPlaylist()
                            },
                        )

                        if (showPlayNext) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            ContextMenuRow(
                                icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                label = "Play Next",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onPlayNext()
                                },
                            )
                        }

                        if (showAddToQueue) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            ContextMenuRow(
                                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                label = "Add to Queue",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onAddToQueue()
                                },
                            )
                        }

                        if (onStartRadio != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            ContextMenuRow(
                                icon = Icons.Rounded.AllInclusive,
                                label = "Create Station",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onStartRadio()
                                },
                            )
                        }

                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                        ContextMenuRow(
                            icon = Icons.Rounded.Info,
                            label = "View Credits",
                            tint = primaryText,
                            onClick = { showCreditsDialog = true },
                        )

                        if (onOpenPosterStudio != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            ContextMenuRow(
                                icon = Icons.Rounded.AutoFixHigh,
                                label = "Story Poster Studio",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onOpenPosterStudio()
                                },
                            )
                        }

                        if (onOpenControls != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            ContextMenuRow(
                                icon = Icons.Rounded.Tune,
                                label = "Playback Controls & EQ",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onOpenControls()
                                },
                            )
                        }

                        if (onToggleCoverStyle != null && isFullBleedCover != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            ContextMenuRow(
                                icon = Icons.Rounded.Fullscreen,
                                label = if (isFullBleedCover) "Classic Cover Art" else "Full-Bleed Artwork",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onToggleCoverStyle()
                                },
                            )
                        }

                        if (track.source == TrackSource.YOUTUBE_MUSIC) {
                            if (isDownloaded && onRemoveDownload != null) {
                                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                                ContextMenuRow(
                                    icon = Icons.Rounded.DeleteOutline,
                                    label = "Remove Download",
                                    tint = LiravaPalette.DestructiveMuted,
                                    onClick = {
                                        onDismiss()
                                        onRemoveDownload()
                                    },
                                )
                            } else if (!isDownloaded && onDownloadTrack != null) {
                                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                                ContextMenuRow(
                                    icon = Icons.Rounded.Download,
                                    label = if (downloadProgress != null) "Downloading..." else "Download Offline",
                                    tint = primaryText,
                                    enabled = downloadProgress == null,
                                    onClick = {
                                        onDismiss()
                                        onDownloadTrack()
                                    },
                                )
                            }
                        }

                        if (onTogglePin != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            ContextMenuRow(
                                icon = Icons.Rounded.PushPin,
                                label = if (isPinned) "Unpin from Home" else "Pin to Home",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onTogglePin()
                                },
                            )
                        }

                        if (onChangePoster != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            ContextMenuRow(
                                icon = Icons.Rounded.Image,
                                label = "Change Song Poster",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onChangePoster()
                                },
                            )
                        }

                        if (onResetPoster != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            ContextMenuRow(
                                icon = Icons.Rounded.DeleteOutline,
                                label = "Reset Song Poster",
                                tint = LiravaPalette.DestructiveMuted,
                                onClick = {
                                    onDismiss()
                                    onResetPoster()
                                },
                            )
                        }

                        if (onHandoffToLaptop != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            ContextMenuRow(
                                icon = Icons.Rounded.LaptopMac,
                                label = laptopLabel ?: "Connect Linux Laptop",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onHandoffToLaptop()
                                },
                            )
                        }

                        if (onOpenDriveMode != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            ContextMenuRow(
                                icon = Icons.Rounded.DirectionsCar,
                                label = "Car / Drive Mode",
                                tint = primaryText,
                                onClick = {
                                    onDismiss()
                                    onOpenDriveMode()
                                },
                            )
                        }

                        if (onRemoveFromPlaylist != null) {
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            ContextMenuRow(
                                icon = Icons.Rounded.PlaylistRemove,
                                label = "Remove from Playlist",
                                tint = LiravaPalette.DestructiveMuted,
                                onClick = {
                                    onDismiss()
                                    onRemoveFromPlaylist()
                                },
                            )
                        }
                    }
                }
            } else {
                AlertDialog(
                    onDismissRequest = {
                        showCreditsDialog = false
                        onDismiss()
                    },
                    containerColor = sheetBg,
                    titleContentColor = primaryText,
                    textContentColor = primaryText,
                    title = { Text("Song Credits", fontWeight = FontWeight.Bold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CreditLine("Title", track.title, primaryText, secondaryText)
                            CreditLine("Artist", track.artist, primaryText, secondaryText)
                            if (track.album.isNotBlank()) {
                                CreditLine("Album", track.album, primaryText, secondaryText)
                            }
                            CreditLine("Duration", track.formattedDuration(), primaryText, secondaryText)
                            CreditLine("Audio Quality", track.audioSpecSummary(), primaryText, secondaryText)
                            CreditLine("Codec / Format", track.mimeType ?: "audio/*", primaryText, secondaryText)
                            CreditLine("Source", track.source.label, primaryText, secondaryText)
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showCreditsDialog = false
                                onDismiss()
                            },
                        ) {
                            Text("Done", color = LiravaPalette.AppleCrimson, fontWeight = FontWeight.SemiBold)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun CreditLine(
    label: String,
    value: String,
    primaryText: Color,
    secondaryText: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
            color = secondaryText,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = primaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QuickMenuAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .bouncableClick(pressedScale = 0.92f, onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(23.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, lineHeight = 14.sp),
            color = tint,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun ContextMenuRow(
    icon: ImageVector,
    label: String,
    tint: Color,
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
