package com.lirava.music.ui.sync

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lirava.music.data.sync.PlaylistExportFormat
import com.lirava.music.data.sync.PlaylistTransferCodec
import com.lirava.music.data.sync.ServiceSyncManager
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.model.Track
import com.lirava.music.model.UserPlaylist
import kotlinx.coroutines.launch

/**
 * Beginner-friendly ("ramah orang awam") Connect & Playlist Sync Hub:
 * 1. Tempel Link Spotify / YT Music (plus auto-capture dari Share Android & tombol Tempel Clipboard)
 * 2. Impor dari File atau Tulis/Tempel Daftar Lagu dari WhatsApp/Catatan
 * 3. Login 1-tap YouTube Music lewat browser internal (tanpa salin cookie manual)
 * 4. Opsi Lanjutan tersembunyi rapi untuk Token Spotify OAuth / Cookie manual
 */
@Composable
fun ConnectServicesScreen(
    syncManager: ServiceSyncManager,
    playlists: List<UserPlaylist>,
    localTracks: List<Track>,
    hiResTracks: List<Track>,
    externalNotice: String?,
    initialSharedUrl: String? = null,
    onConsumeSharedUrl: () -> Unit = {},
    onImportPlaylistFile: () -> Unit,
    onExportPlaylist: (UserPlaylist, PlaylistExportFormat) -> Unit,
    onYtAccountConnected: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokens = LocalLiravaTokens.current
    val syncState by syncManager.state.collectAsStateWithLifecycle()
    val importProgress by syncManager.importProgress.collectAsStateWithLifecycle()

    val onBg = MaterialTheme.colorScheme.onBackground
    val onSurf = MaterialTheme.colorScheme.onSurface
    val subText = tokens.secondaryText

    var linkInput by remember { mutableStateOf("") }
    var showHowToCopy by remember { mutableStateOf(false) }
    var showTextImportDialog by remember { mutableStateOf(false) }
    var manualPlaylistTitle by remember { mutableStateOf("New Playlist") }
    var manualTracksText by remember { mutableStateOf("") }

    var showYtWebLogin by remember { mutableStateOf(false) }
    var showAdvancedOptions by remember { mutableStateOf(false) }

    var spotifyTokenInput by remember { mutableStateOf("") }
    var ytCookieInput by remember { mutableStateOf("") }
    var revealSpToken by remember { mutableStateOf(false) }
    var revealYtCookie by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    fun importLinkNow(rawUrl: String) {
        val clean = rawUrl.trim()
        if (clean.isEmpty() || importProgress != null) return
        scope.launch {
            syncManager.importFromUrl(clean, localTracks, hiResTracks)
                .onSuccess { res ->
                    statusBanner = "Imported \"${res.playlistName}\" (${res.matchedCount}/${res.totalCount} matched)"
                    linkInput = ""
                }
                .onFailure { statusBanner = "Import failed: ${it.message}" }
        }
    }

    LaunchedEffect(initialSharedUrl) {
        val incoming = initialSharedUrl?.trim()
        if (!incoming.isNullOrBlank()) {
            linkInput = incoming
            onConsumeSharedUrl()
            importLinkNow(incoming)
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = onSurf,
        unfocusedTextColor = onSurf,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = tokens.dividerColor,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedLabelColor = subText,
        focusedPlaceholderColor = subText,
        unfocusedPlaceholderColor = subText,
        cursorColor = MaterialTheme.colorScheme.primary,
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
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .bouncableClick(pressedScale = 0.88f) { onBack() }
                        .clip(CircleShape)
                        .background(tokens.cardColor)
                        .border(0.6.dp, tokens.dividerColor, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = onSurf, modifier = Modifier.size(20.dp))
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Import & Sync Playlists",
                        style = MaterialTheme.typography.titleMedium,
                        color = onBg,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Spotify, YouTube Music & Music Files",
                        style = MaterialTheme.typography.labelSmall,
                        color = subText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (syncState.spotifyConnected || syncState.ytConnected) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .bouncableClick(pressedScale = 0.90f) {
                            scope.launch { syncManager.refreshConnectedPlaylists() }
                        }
                        .clip(CircleShape)
                        .background(tokens.cardColor)
                        .border(0.6.dp, tokens.dividerColor, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh playlists", tint = onSurf, modifier = Modifier.size(18.dp))
                }
            }
        }

        (importProgress ?: statusBanner ?: externalNotice)?.let { banner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (importProgress != null) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                }
                Text(
                    text = banner,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Easiest Way: Paste Playlist Link
            SyncSectionCard(
                title = "1. Paste Spotify or YT Music Link",
                subtitle = "Fastest method: copy a playlist link from Spotify or YouTube Music and paste it here, or use Android Share -> Lirava.",
            ) {
                OutlinedTextField(
                    value = linkInput,
                    onValueChange = { linkInput = it },
                    placeholder = { Text("Paste Spotify or YT Music playlist link here...", color = subText) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .bouncableClick(pressedScale = 0.96f) {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                                if (!clipText.isNullOrBlank()) {
                                    linkInput = clipText
                                    if (clipText.contains("http://") || clipText.contains("https://")) {
                                        importLinkNow(clipText)
                                    } else {
                                        statusBanner = "Text pasted. Tap Import Now."
                                    }
                                } else {
                                    statusBanner = "Clipboard is empty — copy a playlist link first."
                                }
                            }
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(14.dp))
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = null, tint = onSurf, modifier = Modifier.size(16.dp))
                            Text("Paste Link", style = MaterialTheme.typography.labelMedium, color = onSurf, softWrap = false)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .bouncableClick(pressedScale = 0.96f) { importLinkNow(linkInput) }
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Rounded.Link, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                            Text("Import Now", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary, softWrap = false)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showHowToCopy = !showHowToCopy }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.HelpOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                    Text(
                        text = if (showHowToCopy) "Hide quick guide" else "How to copy a link (2 easy steps)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (showHowToCopy) {
                    Text(
                        text = "1. Open a playlist in Spotify or YouTube Music.\n" +
                            "2. Tap Share and choose Lirava directly, or Copy Link and tap Paste Link above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = subText,
                    )
                }
            }

            // 2. Import from File or Text Tracklist
            SyncSectionCard(
                title = "2. From File or Tracklist Notes",
                subtitle = "Have a playlist file (.m3u8, .csv, .json) or song list in Notes? Pick a file or paste it.",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .bouncableClick(pressedScale = 0.96f) { onImportPlaylistFile() }
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(14.dp))
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Rounded.Download, contentDescription = null, tint = onSurf, modifier = Modifier.size(16.dp))
                            Text("Choose File", style = MaterialTheme.typography.labelMedium, color = onSurf, softWrap = false)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .bouncableClick(pressedScale = 0.96f) { showTextImportDialog = true }
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(14.dp))
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Rounded.EditNote, contentDescription = null, tint = onSurf, modifier = Modifier.size(16.dp))
                            Text("Type Song List", style = MaterialTheme.typography.labelMedium, color = onSurf, softWrap = false)
                        }
                    }
                }
            }

            // 3. 1-Tap YouTube Music Account Login
            SyncSectionCard(
                title = if (syncState.ytConnected) "3. YouTube Music · Connected" else "3. Sign In to YouTube Music",
                subtitle = if (syncState.ytConnected) {
                    "Tap any YouTube Music playlist below to save it into Lirava."
                } else {
                    "Sign in with your Google account to sync your Home feed and personal playlists."
                },
            ) {
                if (!syncState.ytConnected) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .bouncableClick(pressedScale = 0.96f) { showYtWebLogin = true }
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Login, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(17.dp))
                            Text("Sign In to YouTube Music", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = LiravaPalette.ChampagneBronze, modifier = Modifier.size(16.dp))
                        Text("Google account connected (${syncState.ytPlaylists.size} playlists found)", style = MaterialTheme.typography.labelSmall, color = subText)
                    }
                    syncState.ytPlaylists.forEach { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .clickable {
                                    if (importProgress != null) return@clickable
                                    scope.launch {
                                        syncManager.importYtPlaylistById(pl.id, pl.name)
                                            .onSuccess { res ->
                                                statusBanner = "Imported \"${res.playlistName}\" (${res.matchedCount} songs)"
                                            }
                                            .onFailure { statusBanner = "Import failed: ${it.message}" }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(pl.name, style = MaterialTheme.typography.bodySmall, color = onSurf, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text("Import", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                syncManager.disconnectYtMusic()
                                statusBanner = "Disconnected from YouTube Music"
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text("Sign Out YouTube Music", style = MaterialTheme.typography.labelSmall, color = LiravaPalette.DestructiveMuted)
                    }
                }

                if (syncState.spotifyConnected) {
                    HorizontalDivider(color = tokens.dividerColor)
                    Text(
                        text = "Spotify Playlists (${syncState.spotifyUser ?: "User"})",
                        style = MaterialTheme.typography.labelSmall,
                        color = onSurf,
                        fontWeight = FontWeight.SemiBold,
                    )
                    syncState.spotifyPlaylists.forEach { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .clickable {
                                    if (importProgress != null) return@clickable
                                    scope.launch {
                                        syncManager.importSpotifyPlaylistById(pl.id, pl.name, localTracks, hiResTracks)
                                            .onSuccess { res ->
                                                statusBanner = "Imported \"${res.playlistName}\" (${res.matchedCount}/${res.totalCount})"
                                            }
                                            .onFailure { statusBanner = "Import failed: ${it.message}" }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pl.name, style = MaterialTheme.typography.bodySmall, color = onSurf, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                pl.trackCount?.let { cnt -> Text("$cnt songs", style = MaterialTheme.typography.labelSmall, color = subText) }
                            }
                            Text("Import", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                syncManager.disconnectSpotify()
                                statusBanner = "Disconnected from Spotify"
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text("Disconnect Spotify", style = MaterialTheme.typography.labelSmall, color = LiravaPalette.DestructiveMuted)
                    }
                }
            }

            // 4. Export Lirava Playlists
            SyncSectionCard(
                title = "4. Export / Back Up My Playlists",
                subtitle = "Save Lirava playlists to M3U8, JSON, or CSV files for easy sharing or backup.",
            ) {
                if (playlists.isEmpty()) {
                    Text("No playlists yet. Create or import a playlist first.", style = MaterialTheme.typography.labelSmall, color = subText)
                } else {
                    playlists.forEachIndexed { idx, pl ->
                        if (idx > 0) HorizontalDivider(color = tokens.dividerColor)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pl.name, style = MaterialTheme.typography.bodySmall, color = onSurf, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${pl.tracks.size} songs", style = MaterialTheme.typography.labelSmall, color = subText)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PlaylistExportFormat.entries.forEach { fmt ->
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.surface)
                                            .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(12.dp))
                                            .clickable { onExportPlaylist(pl, fmt) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = onSurf, modifier = Modifier.size(13.dp))
                                        Text(fmt.label, style = MaterialTheme.typography.labelSmall, color = onSurf, softWrap = false)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Advanced Options
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(tokens.cardColor)
                    .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAdvancedOptions = !showAdvancedOptions },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Advanced Options (Manual Token / Cookie)", style = MaterialTheme.typography.bodyMedium, color = onSurf, fontWeight = FontWeight.SemiBold)
                        Text("For advanced users — enter a Spotify OAuth token or YT Music cookie.", style = MaterialTheme.typography.labelSmall, color = subText)
                    }
                    Icon(
                        imageVector = if (showAdvancedOptions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = onSurf,
                    )
                }

                if (showAdvancedOptions) {
                    if (!syncState.spotifyConnected) {
                        OutlinedTextField(
                            value = spotifyTokenInput,
                            onValueChange = { spotifyTokenInput = it },
                            label = { Text("Spotify OAuth Access Token") },
                            singleLine = true,
                            colors = fieldColors,
                            visualTransformation = if (revealSpToken) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { revealSpToken = !revealSpToken }) {
                                    Icon(
                                        imageVector = if (revealSpToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Reveal",
                                        tint = onSurf,
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .bouncableClick(pressedScale = 0.96f) {
                                    scope.launch {
                                        syncManager.connectSpotify(spotifyTokenInput)
                                            .onSuccess {
                                                statusBanner = "Connected to Spotify as $it"
                                                spotifyTokenInput = ""
                                            }
                                            .onFailure { statusBanner = "Spotify error: ${it.message}" }
                                    }
                                }
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Verify Spotify Token", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary)
                        }
                    }

                    if (!syncState.ytConnected) {
                        OutlinedTextField(
                            value = ytCookieInput,
                            onValueChange = { ytCookieInput = it },
                            label = { Text("YouTube Music Cookie (SAPISID)") },
                            singleLine = true,
                            colors = fieldColors,
                            visualTransformation = if (revealYtCookie) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { revealYtCookie = !revealYtCookie }) {
                                    Icon(
                                        imageVector = if (revealYtCookie) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Reveal",
                                        tint = onSurf,
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .bouncableClick(pressedScale = 0.96f) {
                                    scope.launch {
                                        syncManager.connectYtMusic(ytCookieInput)
                                            .onSuccess { list ->
                                                statusBanner = "Connected to YouTube Music (${list.size} playlists)"
                                                ytCookieInput = ""
                                                onYtAccountConnected()
                                            }
                                            .onFailure { statusBanner = "YT Music error: ${it.message}" }
                                    }
                                }
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(14.dp))
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Verify Manual Cookie", style = MaterialTheme.typography.labelMedium, color = onSurf)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    // Dialog: Type / Paste Line-by-Line Tracklist
    if (showTextImportDialog) {
        AlertDialog(
            onDismissRequest = { showTextImportDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = onSurf,
            textContentColor = onSurf,
            title = { Text("Type / Paste Tracklist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter 1 song per line (format: Artist - Song Title, or just the song title).",
                        style = MaterialTheme.typography.bodySmall,
                        color = subText,
                    )
                    OutlinedTextField(
                        value = manualPlaylistTitle,
                        onValueChange = { manualPlaylistTitle = it },
                        label = { Text("Playlist Name") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = manualTracksText,
                        onValueChange = { manualTracksText = it },
                        placeholder = { Text("The 1975 - About You\nNIKI - La La Lost You\nTulus - Hati-Hati di Jalan", color = subText) },
                        minLines = 5,
                        maxLines = 8,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = PlaylistTransferCodec.parseImportedFile(
                            fileName = "${manualPlaylistTitle.ifBlank { "New Playlist" }}.txt",
                            content = manualTracksText,
                        )
                        if (parsed != null) {
                            showTextImportDialog = false
                            scope.launch {
                                syncManager.importFromParsedData(parsed, localTracks, hiResTracks)
                                    .onSuccess { res ->
                                        statusBanner = "Imported \"${res.playlistName}\" (${res.matchedCount}/${res.totalCount} songs)"
                                        manualTracksText = ""
                                    }
                                    .onFailure { statusBanner = "Import failed: ${it.message}" }
                            }
                        } else {
                            statusBanner = "Tracklist is still empty."
                        }
                    },
                ) {
                    Text("Import Playlist", color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTextImportDialog = false }) {
                    Text("Cancel", color = subText)
                }
            },
        )
    }

    // 1-Tap WebView Google Login for YouTube Music
    if (showYtWebLogin) {
        YtMusicWebLoginDialog(
            onCookieCaptured = { cookie ->
                showYtWebLogin = false
                scope.launch {
                    syncManager.connectYtMusic(cookie)
                        .onSuccess { list ->
                            statusBanner = "Signed in to YouTube Music (${list.size} playlists ready)"
                            onYtAccountConnected()
                        }
                        .onFailure { statusBanner = "Failed to read account session: ${it.message}" }
                }
            },
            onDismiss = { showYtWebLogin = false },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YtMusicWebLoginDialog(
    onCookieCaptured: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = LocalLiravaTokens.current
    val onSurf = MaterialTheme.colorScheme.onSurface
    var captured by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        var webViewRef by remember { mutableStateOf<WebView?>(null) }
        DisposableEffect(Unit) {
            onDispose {
                runCatching {
                    webViewRef?.apply {
                        stopLoading()
                        clearHistory()
                        destroy()
                    }
                }
                webViewRef = null
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sign In to YouTube Music",
                        style = MaterialTheme.typography.titleMedium,
                        color = onSurf,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Sign in with Google — window closes automatically on success.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = onSurf)
                }
            }

            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    CookieManager.getInstance().setAcceptCookie(true)
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean = !isTrustedGoogleAuthUrl(request?.url?.toString())

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (captured) return
                                val cookie = runCatching {
                                    CookieManager.getInstance().getCookie("https://music.youtube.com")
                                }.getOrNull().orEmpty()
                                val hasAuth = cookie.contains("SAPISID=") ||
                                    cookie.contains("__Secure-3PAPISID=") ||
                                    cookie.contains("__Secure-1PAPISID=")
                                if (hasAuth && isYoutubeMusicOrigin(url)) {
                                    captured = true
                                    onCookieCaptured(cookie)
                                }
                            }
                        }
                        loadUrl("https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com%2F")
                        webViewRef = this
                    }
                },
            )
        }
    }
}

@Composable
private fun SyncSectionCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit,
) {
    val tokens = LocalLiravaTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(tokens.cardColor)
            .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
        content()
    }
}

private val TRUSTED_GOOGLE_AUTH_HOSTS = setOf(
    "accounts.google.com",
    "accounts.youtube.com",
    "music.youtube.com",
    "youtube.com",
    "google.com",
    "gstatic.com",
    "googleapis.com",
    "gvt1.com",
    "googleusercontent.com",
)

internal fun isTrustedGoogleAuthUrl(rawUrl: String?): Boolean {
    if (rawUrl.isNullOrBlank()) return false
    val parsed = runCatching { java.net.URI(rawUrl.trim()) }.getOrNull() ?: return false
    if (!parsed.scheme.equals("https", ignoreCase = true)) return false
    val host = parsed.host?.lowercase()?.trimEnd('.') ?: return false
    return TRUSTED_GOOGLE_AUTH_HOSTS.any { allowed ->
        host == allowed || host.endsWith(".$allowed")
    }
}

internal fun isYoutubeMusicOrigin(rawUrl: String?): Boolean {
    if (rawUrl.isNullOrBlank()) return false
    val parsed = runCatching { java.net.URI(rawUrl.trim()) }.getOrNull() ?: return false
    if (!parsed.scheme.equals("https", ignoreCase = true)) return false
    return parsed.host?.lowercase()?.trimEnd('.') == "music.youtube.com"
}
