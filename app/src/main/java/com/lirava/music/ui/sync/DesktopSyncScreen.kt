package com.lirava.music.ui.sync

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lirava.music.data.sync.DesktopSyncManager
import com.lirava.music.data.sync.DesktopSyncProtocol
import com.lirava.music.designsystem.components.TrackArtwork
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.model.Track
import com.lirava.music.model.formatDurationMs
import kotlin.math.roundToInt

/**
 * Bidirectional HP <-> Linux Desktop synchronization screen ("Lirava Link").
 */
@Composable
fun DesktopSyncScreen(
    syncManager: DesktopSyncManager,
    currentPhoneTrack: Track?,
    localTracks: List<Track>,
    onPlayLaptopTrackOnPhone: (List<Track>, Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    val discoveredHosts by syncManager.discoveredHosts.collectAsStateWithLifecycle()
    val isScanning by syncManager.isScanning.collectAsStateWithLifecycle()
    val pairedConfig by syncManager.pairedConfig.collectAsStateWithLifecycle()
    val isConnected by syncManager.isConnected.collectAsStateWithLifecycle()
    val laptopPlayback by syncManager.laptopPlayback.collectAsStateWithLifecycle()
    val laptopLibrary by syncManager.laptopLibrary.collectAsStateWithLifecycle()
    val lastSyncSummary by syncManager.lastSyncSummary.collectAsStateWithLifecycle()
    val isBusy by syncManager.isBusy.collectAsStateWithLifecycle()
    val statusMessage by syncManager.statusMessage.collectAsStateWithLifecycle()
    val errorMessage by syncManager.errorMessage.collectAsStateWithLifecycle()

    var manualEndpoint by rememberSaveable { mutableStateOf("") }
    var pinInput by rememberSaveable { mutableStateOf("") }
    var qrLinkInput by rememberSaveable { mutableStateOf("") }
    var volumeDraft by remember { mutableFloatStateOf(laptopPlayback.volume.toFloat()) }

    LaunchedEffect(laptopPlayback.volume) {
        volumeDraft = laptopPlayback.volume.toFloat()
    }

    LaunchedEffect(pairedConfig) {
        if (pairedConfig == null) {
            syncManager.scanLan()
        } else {
            syncManager.fetchLaptopLibrary()
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = LiravaPalette.AppleCrimson,
        unfocusedBorderColor = tokens.dividerColor,
        focusedTextColor = MaterialTheme.colorScheme.onSurface,
        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
        cursorColor = LiravaPalette.AppleCrimson,
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(tokens.cardColor)
                    .border(0.6.dp, tokens.dividerColor, CircleShape)
                    .bouncableClick(pressedScale = 0.88f, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowBackIosNew,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Lirava Link",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Phone ↔ Linux Laptop Sync",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText,
                )
            }
            val badgeBg = when {
                isConnected -> Color(0xFF28A745).copy(alpha = 0.16f)
                pairedConfig != null -> LiravaPalette.ChampagneBronze.copy(alpha = 0.18f)
                else -> tokens.cardColor
            }
            val badgeText = when {
                isConnected -> Color(0xFF34C759)
                pairedConfig != null -> LiravaPalette.ChampagneBronze
                else -> tokens.secondaryText
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(badgeBg)
                    .border(0.6.dp, badgeText.copy(alpha = 0.45f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    text = when {
                        isConnected -> "Connected"
                        pairedConfig != null -> "Offline"
                        else -> "Unpaired"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = badgeText,
                )
            }
        }

        AnimatedVisibility(visible = !statusMessage.isNullOrBlank() || !errorMessage.isNullOrBlank()) {
            val isErr = !errorMessage.isNullOrBlank()
            val msg = errorMessage ?: statusMessage.orEmpty()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isErr) LiravaPalette.DestructiveMuted.copy(alpha = 0.15f)
                        else Color(0xFF34C759).copy(alpha = 0.14f),
                    )
                    .border(
                        0.6.dp,
                        if (isErr) LiravaPalette.DestructiveMuted.copy(alpha = 0.4f)
                        else Color(0xFF34C759).copy(alpha = 0.4f),
                        RoundedCornerShape(14.dp),
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isErr) LiravaPalette.DestructiveMuted else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (isBusy) {
                    Spacer(Modifier.width(8.dp))
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = LiravaPalette.AppleCrimson,
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val paired = pairedConfig
            if (paired == null) {
                // 1) Auto-discovered laptops over Wi-Fi LAN or USB ADB
                item {
                    SectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Wifi,
                                contentDescription = null,
                                tint = LiravaPalette.AppleCrimson,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Laptops on Network & USB",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = { syncManager.scanLan() },
                                enabled = !isScanning,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                if (isScanning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text("Scan")
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        if (discoveredHosts.isEmpty()) {
                            Text(
                                text = if (isScanning) {
                                    "Scanning for Lirava Linux on Wi-Fi & USB ADB tunnel..."
                                } else {
                                    "No laptops detected automatically yet. Launch Lirava Linux on the same Wi-Fi network or connect over USB."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.secondaryText,
                            )
                        } else {
                            discoveredHosts.forEach { host ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(tokens.cardColor.copy(alpha = 0.7f))
                                        .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(14.dp))
                                        .bouncableClick(pressedScale = 0.97f) {
                                            manualEndpoint = "${host.host}:${host.port}"
                                        }
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = if (host.viaUsb) Icons.Rounded.Usb else Icons.Rounded.LaptopMac,
                                        contentDescription = null,
                                        tint = LiravaPalette.AppleCrimson,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = host.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "${host.host}:${host.port} · v${host.version}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.secondaryText,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(LiravaPalette.AppleCrimson.copy(alpha = 0.14f))
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = if (host.viaUsb) "USB ADB" else "Wi-Fi LAN",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = LiravaPalette.AppleCrimson,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 2) Manual IP + 6-digit PIN pairing
                item {
                    SectionCard {
                        Text(
                            text = "Connect with 6-Digit PIN",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Open the Lirava Link tab in Lirava Linux to view your laptop IP and 6-digit PIN.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.secondaryText,
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = manualEndpoint,
                            onValueChange = { manualEndpoint = it },
                            label = { Text("Laptop IP & Port (e.g. 192.168.0.102:48731)") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { if (it.length <= 8) pinInput = it.filter { ch -> ch.isDigit() } },
                            label = { Text("6-Digit PIN from Laptop") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                val parsed = DesktopSyncProtocol.parseManualEndpoint(manualEndpoint)
                                val host = parsed?.first ?: manualEndpoint.trim()
                                val port = parsed?.second ?: DesktopSyncProtocol.DEFAULT_HTTP_PORT
                                syncManager.pairWithPin(host, port, pinInput)
                            },
                            enabled = !isBusy && manualEndpoint.isNotBlank() && pinInput.length >= 4,
                            colors = ButtonDefaults.buttonColors(containerColor = LiravaPalette.AppleCrimson),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Connect Laptop", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // 3) Paste QR / Pairing Link
                item {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.QrCode2, null, tint = LiravaPalette.ChampagneBronze)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Or Paste QR Pairing Link",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = qrLinkInput,
                            onValueChange = { qrLinkInput = it },
                            label = { Text("lirava://pair?host=...&port=48731&pin=...") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { syncManager.pairFromQrOrLink(qrLinkInput) },
                            enabled = !isBusy && qrLinkInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Pair from QR Link")
                        }
                    }
                }

                // 4) USB ADB & Linux Quick Guide
                item {
                    SectionCard {
                        Text(
                            text = "Quick Connection Tips (Wi-Fi & USB Cable)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "• Wi-Fi / Hotspot: Make sure phone and laptop are on the same network, then open Lirava Linux.\n" +
                                "• USB Cable (no Wi-Fi): Run in your Linux terminal:\n" +
                                "  adb reverse tcp:48731 tcp:48731\n" +
                                "  then tap Scan or enter 127.0.0.1:48731.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.secondaryText,
                        )
                    }
                }
            } else {
                // Paired Device Header Card
                item {
                    SectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(LiravaPalette.AppleCrimson.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LaptopMac,
                                    contentDescription = null,
                                    tint = LiravaPalette.AppleCrimson,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = paired.deviceName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "${paired.host}:${paired.port}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.secondaryText,
                                )
                            }
                            if (!isConnected) {
                                OutlinedButton(
                                    onClick = { syncManager.connectWebSocket() },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text("Reconnect")
                                }
                                Spacer(Modifier.width(6.dp))
                            }
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(LiravaPalette.DestructiveMuted.copy(alpha = 0.14f))
                                    .bouncableClick(pressedScale = 0.90f) { syncManager.unpair() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LinkOff,
                                    contentDescription = "Unpair Laptop",
                                    tint = LiravaPalette.DestructiveMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                // Handoff & 2-Way Library Sync Actions
                item {
                    SectionCard {
                        Text(
                            text = "Handoff & Two-Way Sync",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(10.dp))

                        Button(
                            onClick = { syncManager.handoffCurrentToLaptop() },
                            enabled = !isBusy && currentPhoneTrack != null,
                            colors = ButtonDefaults.buttonColors(containerColor = LiravaPalette.AppleCrimson),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.Computer, null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = currentPhoneTrack?.let { "Continue on Laptop: ${it.title}" }
                                    ?: "Play a Song on Phone to Hand Off",
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { syncManager.requestHandoffFromLaptop() },
                                enabled = !isBusy && laptopPlayback.currentTrack != null,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.PhoneAndroid, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Pull to Phone", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { syncManager.syncLibraryNow() },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Sync, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sync Library", maxLines = 1)
                            }
                        }

                        lastSyncSummary?.let { summary ->
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Last synced: ${summary.mergedFavoritesCount} favorites · ${summary.mergedPlaylistsCount} playlists " +
                                    "(+${summary.favoritesAddedOnLaptop} fav / +${summary.playlistsAddedOnLaptop} pl to laptop)",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.secondaryText,
                            )
                        }
                    }
                }

                // Live Laptop Remote Control
                item {
                    SectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Remote Control Laptop",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            val pureActive = laptopPlayback.pureDirect
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(
                                        if (pureActive) LiravaPalette.ChampagneBronze.copy(alpha = 0.2f)
                                        else tokens.cardColor,
                                    )
                                    .border(
                                        0.6.dp,
                                        if (pureActive) LiravaPalette.ChampagneBronze else tokens.dividerColor,
                                        CircleShape,
                                    )
                                    .bouncableClick(pressedScale = 0.94f) {
                                        syncManager.sendRemoteAction("pure_direct", !pureActive)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.HighQuality,
                                        null,
                                        tint = if (pureActive) LiravaPalette.ChampagneBronze else tokens.secondaryText,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (pureActive) "Pure Direct ON" else "Pure Direct OFF",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (pureActive) LiravaPalette.ChampagneBronze else tokens.secondaryText,
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        val laptopTrack = laptopPlayback.currentTrack
                        if (laptopTrack != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TrackArtwork(
                                    artworkUri = laptopTrack.artworkUri,
                                    contentDescription = laptopTrack.title,
                                    modifier = Modifier.size(54.dp),
                                    cornerRadius = 12.dp,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = laptopTrack.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${laptopTrack.artist} · ${laptopTrack.audioSpecSummary()}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${formatDurationMs(laptopPlayback.positionMs)} / ${formatDurationMs(laptopPlayback.durationMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LiravaPalette.AppleCrimson,
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "Laptop is ready for playback, or pick a song below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.secondaryText,
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RemoteCircleButton(
                                icon = Icons.Rounded.SkipPrevious,
                                contentDescription = "Previous on Laptop",
                                onClick = { syncManager.sendRemoteAction("prev") },
                            )
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .background(LiravaPalette.AppleCrimson)
                                    .bouncableClick(pressedScale = 0.90f) {
                                        syncManager.sendRemoteAction("toggle")
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (laptopPlayback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = "Play or Pause Laptop",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                            RemoteCircleButton(
                                icon = Icons.Rounded.SkipNext,
                                contentDescription = "Next on Laptop",
                                onClick = { syncManager.sendRemoteAction("next") },
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.VolumeUp,
                                null,
                                tint = tokens.secondaryText,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Slider(
                                value = volumeDraft,
                                onValueChange = { volumeDraft = it },
                                onValueChangeFinished = {
                                    syncManager.sendRemoteAction("volume", volumeDraft.roundToInt())
                                },
                                valueRange = 0f..100f,
                                colors = SliderDefaults.colors(
                                    thumbColor = LiravaPalette.AppleCrimson,
                                    activeTrackColor = LiravaPalette.AppleCrimson,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${volumeDraft.roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.secondaryText,
                            )
                        }
                    }
                }

                // Upload Local Phone Audio -> Linux ~/Music/Lirava Sync
                if (localTracks.isNotEmpty()) {
                    item {
                        SectionCard {
                            Text(
                                text = "Send Phone Songs to Laptop Folder",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Saved automatically to ~/Music/Lirava Sync on your Linux laptop.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.secondaryText,
                            )
                            Spacer(Modifier.height(8.dp))
                            localTracks.take(12).forEachIndexed { idx, track ->
                                if (idx > 0) {
                                    HorizontalDivider(color = tokens.dividerColor.copy(alpha = 0.5f))
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TrackArtwork(
                                        artworkUri = track.artworkUri,
                                        contentDescription = track.title,
                                        modifier = Modifier.size(40.dp),
                                        cornerRadius = 8.dp,
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${track.artist} · ${track.audioSpecSummary()}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.secondaryText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(LiravaPalette.AppleCrimson.copy(alpha = 0.14f))
                                            .bouncableClick(pressedScale = 0.90f) {
                                                syncManager.uploadLocalTrackToLaptop(track)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Rounded.CloudUpload,
                                            contentDescription = "Upload to Laptop",
                                            tint = LiravaPalette.AppleCrimson,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Laptop Local Library Streamable on Phone
                item {
                    SectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Laptop Library (${laptopLibrary.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = { syncManager.fetchLaptopLibrary() },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text("Refresh")
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        if (laptopLibrary.isEmpty()) {
                            Text(
                                text = "No local songs indexed on your Linux laptop yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.secondaryText,
                            )
                        } else {
                            laptopLibrary.take(40).forEachIndexed { idx, track ->
                                if (idx > 0) {
                                    HorizontalDivider(color = tokens.dividerColor.copy(alpha = 0.5f))
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .bouncableClick(pressedScale = 0.98f) {
                                            onPlayLaptopTrackOnPhone(laptopLibrary, idx)
                                        }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TrackArtwork(
                                        artworkUri = track.artworkUri,
                                        contentDescription = track.title,
                                        modifier = Modifier.size(40.dp),
                                        cornerRadius = 8.dp,
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${track.artist} · ${track.audioSpecSummary()}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.secondaryText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = track.formattedDuration(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.secondaryText,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionCard(
    content: @Composable () -> Unit,
) {
    val tokens = LocalLiravaTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(tokens.cardColor)
            .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) {
        content()
    }
}

@Composable
private fun RemoteCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val tokens = LocalLiravaTokens.current
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(tokens.cardColor)
            .border(0.6.dp, tokens.dividerColor, CircleShape)
            .bouncableClick(pressedScale = 0.90f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp),
        )
    }
}
