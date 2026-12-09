package com.lirava.music.ui.addons

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lirava.music.data.addons.AddonCategory
import com.lirava.music.data.addons.AddonManager
import com.lirava.music.data.addons.AddonManifest
import com.lirava.music.data.addons.BuiltInAddons
import com.lirava.music.designsystem.components.IosSwitch
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.model.Track
import kotlinx.coroutines.launch

/**
 * Modular Plugins & Add-ons Hub for Lirava with explicit high-contrast dark & light theme tokens:
 * manage Hi-Res Online FLAC endpoints (OpenSubsonic / Radio / Custom JSON),
 * SponsorBlock, ListenBrainz, Webhooks, or install custom plugins via URL / JSON.
 */
@Composable
fun AddonHubScreen(
    addonManager: AddonManager,
    onPlayDirectHiResTrack: (Track) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val tokens = LocalLiravaTokens.current
    val addons by addonManager.addons.collectAsStateWithLifecycle()

    val onBg = MaterialTheme.colorScheme.onBackground
    val onSurf = MaterialTheme.colorScheme.onSurface
    val subText = tokens.secondaryText

    var selectedCategory by remember { mutableStateOf<AddonCategory?>(null) }
    var editingAddon by remember { mutableStateOf<AddonManifest?>(null) }
    var showInstallDialog by remember { mutableStateOf(false) }
    var testNotice by remember { mutableStateOf<String?>(null) }

    var directStreamUrl by remember { mutableStateOf("") }
    var directStreamTitle by remember { mutableStateOf("") }

    val filteredAddons = remember(addons, selectedCategory) {
        if (selectedCategory == null) addons else addons.filter { it.category == selectedCategory }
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
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = onSurf,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Add-ons & Plugins",
                        style = MaterialTheme.typography.titleMedium,
                        color = onBg,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${addons.count { it.enabled }}/${addons.size} active",
                        style = MaterialTheme.typography.labelSmall,
                        color = subText,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .bouncableClick(pressedScale = 0.94f) { showInstallDialog = true }
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Install",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                        softWrap = false,
                    )
                }
            }
        }

        // Category pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CategoryPill(
                label = "All",
                selected = selectedCategory == null,
                onClick = { selectedCategory = null },
            )
            AddonCategory.entries.forEach { cat ->
                CategoryPill(
                    label = cat.label,
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                )
            }
        }

        testNotice?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Direct Hi-Res Stream Launcher
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(tokens.cardColor)
                    .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Play Direct Hi-Res Stream URL",
                    style = MaterialTheme.typography.bodyMedium,
                    color = onSurf,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Stream any remote .flac, .alac, .wav, or HLS audio URL directly in lossless.",
                    style = MaterialTheme.typography.labelSmall,
                    color = subText,
                )
                OutlinedTextField(
                    value = directStreamUrl,
                    onValueChange = { directStreamUrl = it },
                    placeholder = { Text("https://.../track.flac", color = subText) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = directStreamTitle,
                        onValueChange = { directStreamTitle = it },
                        placeholder = { Text("Title (optional)", color = subText) },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .bouncableClick(pressedScale = 0.94f) {
                                val tr = addonManager.buildDirectHiResTrack(directStreamUrl, directStreamTitle)
                                if (tr != null) {
                                    onPlayDirectHiResTrack(tr)
                                } else {
                                    testNotice = "Enter a valid http:// or https:// stream URL"
                                }
                            }
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Stream",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimary,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            // Add-on cards
            filteredAddons.forEach { addon ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(tokens.cardColor)
                        .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(18.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).padding(end = 10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Extension,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = addon.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = onSurf,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${addon.category.label} · v${addon.version} · ${addon.author}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = subText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        IosSwitch(
                            checked = addon.enabled,
                            onCheckedChange = { addonManager.toggleAddon(addon.id, it) },
                        )
                    }

                    if (addon.description.isNotBlank()) {
                        Text(
                            text = addon.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = subText,
                        )
                    }

                    HorizontalDivider(color = tokens.dividerColor)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (addon.config.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { editingAddon = addon }
                                    .background(MaterialTheme.colorScheme.surface)
                                    .border(0.5.dp, tokens.dividerColor, RoundedCornerShape(12.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Rounded.Settings, contentDescription = null, tint = onSurf, modifier = Modifier.size(14.dp))
                                    Text("Configure", style = MaterialTheme.typography.labelSmall, color = onSurf, softWrap = false)
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    testNotice = "Testing ${addon.name}..."
                                    scope.launch { testNotice = addonManager.testAddon(addon.id) }
                                }
                                .background(MaterialTheme.colorScheme.surface)
                                .border(0.5.dp, tokens.dividerColor, RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text("Test", style = MaterialTheme.typography.labelSmall, color = onSurf, softWrap = false)
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        if (!addon.isBuiltIn) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { addonManager.removeCustomAddon(addon.id) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = null,
                                        tint = LiravaPalette.DestructiveMuted,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        "Remove",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LiravaPalette.DestructiveMuted,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    editingAddon?.let { target ->
        val draft = remember(target.id) {
            mutableStateMapOf<String, String>().apply { putAll(target.config) }
        }
        AlertDialog(
            onDismissRequest = { editingAddon = null },
            containerColor = tokens.cardColor,
            titleContentColor = onSurf,
            textContentColor = onSurf,
            title = { Text("Configure ${target.name}", color = onSurf) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    target.config.keys.forEach { key ->
                        if (key == "autoUpgradeYt") {
                            val checked = draft[key]?.equals("true", ignoreCase = true) != false
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Auto Hi-Res Upgrade YT", style = MaterialTheme.typography.bodySmall, color = onSurf)
                                IosSwitch(
                                    checked = checked,
                                    onCheckedChange = { draft[key] = if (it) "true" else "false" },
                                )
                            }
                        } else {
                            val isSecret = key.contains("password", true) || key.contains("token", true) || key.contains("auth", true)
                            var reveal by remember(key) { mutableStateOf(false) }
                            OutlinedTextField(
                                value = draft[key].orEmpty(),
                                onValueChange = { draft[key] = it },
                                label = { Text(key) },
                                singleLine = true,
                                colors = fieldColors,
                                visualTransformation = if (isSecret && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
                                trailingIcon = if (isSecret) {
                                    {
                                        IconButton(onClick = { reveal = !reveal }) {
                                            Icon(
                                                imageVector = if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = "Toggle visibility",
                                                tint = onSurf,
                                            )
                                        }
                                    }
                                } else null,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        addonManager.updateConfig(target.id, draft.toMap())
                        testNotice = "Saved settings for ${target.name}"
                        editingAddon = null
                    },
                ) { Text("Save", color = MaterialTheme.colorScheme.primary) }
            },
            dismissButton = {
                TextButton(onClick = { editingAddon = null }) { Text("Cancel", color = subText) }
            },
        )
    }

    if (showInstallDialog) {
        var urlInput by remember { mutableStateOf("") }
        var jsonInput by remember { mutableStateOf("") }
        var dialogErr by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showInstallDialog = false },
            containerColor = tokens.cardColor,
            titleContentColor = onSurf,
            textContentColor = onSurf,
            title = { Text("Install Custom Add-on", color = onSurf) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("Manifest JSON URL (https://...)") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Or paste JSON manifest directly:", style = MaterialTheme.typography.labelSmall, color = subText)
                    OutlinedTextField(
                        value = jsonInput,
                        onValueChange = { jsonInput = it },
                        label = { Text("Add-on JSON") },
                        minLines = 4,
                        maxLines = 8,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { jsonInput = BuiltInAddons.SAMPLE_HIRES_JSON }) {
                            Text("Hi-Res Template", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                        }
                        TextButton(onClick = { jsonInput = BuiltInAddons.SAMPLE_LYRICS_JSON }) {
                            Text("Lyrics Template", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                        }
                    }
                    dialogErr?.let { err ->
                        Text(err, style = MaterialTheme.typography.labelSmall, color = LiravaPalette.DestructiveMuted)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            val res = when {
                                urlInput.isNotBlank() -> addonManager.installFromUrl(urlInput)
                                jsonInput.isNotBlank() -> addonManager.installFromJson(jsonInput)
                                else -> Result.failure(IllegalArgumentException("Provide a URL or JSON manifest"))
                            }
                            res.fold(
                                onSuccess = {
                                    testNotice = "Installed add-on: ${it.name}"
                                    showInstallDialog = false
                                },
                                onFailure = {
                                    dialogErr = it.message ?: "Invalid add-on manifest"
                                },
                            )
                        }
                    },
                ) { Text("Install", color = MaterialTheme.colorScheme.primary) }
            },
            dismissButton = {
                TextButton(onClick = { showInstallDialog = false }) { Text("Cancel", color = subText) }
            },
        )
    }
}

@Composable
private fun CategoryPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tokens = LocalLiravaTokens.current
    Box(
        modifier = Modifier
            .bouncableClick(pressedScale = 0.94f) { onClick() }
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary else tokens.cardColor)
            .border(0.6.dp, if (selected) Color.Transparent else tokens.dividerColor, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            softWrap = false,
            maxLines = 1,
        )
    }
}
