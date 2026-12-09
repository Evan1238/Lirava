package com.lirava.music.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Brightness4
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirava.music.BuildConfig
import com.lirava.music.data.cache.StorageBreakdown
import com.lirava.music.data.download.formatStorageSize
import com.lirava.music.data.settings.SettingsRepository
import com.lirava.music.data.update.AppUpdateUiState
import com.lirava.music.designsystem.components.SettingsGroupCard
import com.lirava.music.designsystem.components.SettingsGroupDivider
import com.lirava.music.designsystem.components.SettingsRow
import com.lirava.music.designsystem.components.SettingsSectionHeader
import com.lirava.music.designsystem.components.SettingsSliderRow
import com.lirava.music.designsystem.components.SettingsToggleRow
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.model.AccentStyle
import com.lirava.music.model.AudioQualityPreset
import com.lirava.music.model.AudioSettings
import com.lirava.music.model.AutoPlayMode
import com.lirava.music.model.LiquidGlassMode
import com.lirava.music.model.LiravaChangelog
import com.lirava.music.model.ThemeMode
import com.lirava.music.playback.SleepTimerPreset
import com.lirava.music.playback.SleepTimerState
import com.lirava.music.playback.dac.UsbDacStatus
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class SettingsPickerKind {
    THEME,
    ACCENT,
    GLASS_MODE,
    WIFI_QUALITY,
    CELLULAR_QUALITY,
    DOWNLOAD_QUALITY,
    TRANSLATION_LANGUAGE,
    SLEEP_TIMER,
}

private val TRANSLATION_LANGUAGES = listOf(
    "Indonesian",
    "English",
    "Japanese",
    "Korean",
    "Spanish",
    "French",
    "German",
)

/**
 * Full iOS-style grouped Settings screen modeled after Apple Music & BitChord.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AudioSettings,
    settingsRepository: SettingsRepository,
    dacStatus: UsbDacStatus,
    sleepTimer: SleepTimerState,
    localTrackCount: Int,
    downloadedCount: Int,
    downloadedBytes: Long,
    storageBreakdown: StorageBreakdown,
    totalPlays: Int,
    enabledAddonCount: Int,
    totalAddonCount: Int,
    isScanning: Boolean,
    backupNotice: String? = null,
    onRescanLibrary: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenAddonHub: () -> Unit,
    onOpenPosterStudio: () -> Unit,
    onOpenConnectServices: () -> Unit,
    connectSummary: String,
    onOpenDesktopSync: () -> Unit = {},
    desktopSyncSummary: String = "Pair",
    updateState: AppUpdateUiState = AppUpdateUiState(),
    onCheckForUpdates: () -> Unit = {},
    onSetSleepTimer: (SleepTimerPreset) -> Unit,
    onClearDownloads: () -> Unit,
    onClearCaches: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    var activePicker by remember { mutableStateOf<SettingsPickerKind?>(null) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var showChangelog by remember { mutableStateOf(false) }
    var showClearDownloadsDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        // Top Navigation Bar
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
                text = "Settings",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 36.dp),
        ) {
            // 1. Appearance & Liquid Glass
            item {
                SettingsSectionHeader("Appearance & Liquid Glass")
                SettingsGroupCard {
                    SettingsRow(
                        title = "Theme",
                        icon = Icons.Rounded.Brightness4,
                        valueText = settings.themeMode.label,
                        onClick = { activePicker = SettingsPickerKind.THEME },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Accent Style",
                        subtitle = settings.accentStyle.subtitle,
                        icon = Icons.Rounded.Palette,
                        valueText = settings.accentStyle.label,
                        onClick = { activePicker = SettingsPickerKind.ACCENT },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Liquid Glass",
                        subtitle = settings.liquidGlassMode.subtitle,
                        icon = Icons.Rounded.BlurOn,
                        valueText = settings.liquidGlassMode.label,
                        onClick = { activePicker = SettingsPickerKind.GLASS_MODE },
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = "Show Audio Signal Pill",
                        subtitle = "Interactive codec & DAC badge in Now Playing",
                        icon = Icons.Rounded.GraphicEq,
                        checked = settings.showAudioSignalPill,
                        onCheckedChange = settingsRepository::setShowAudioSignalPill,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = "Reduce Animations",
                        subtitle = "Static mesh backdrop & instant tab transitions",
                        icon = Icons.Rounded.Animation,
                        checked = settings.reduceAnimations,
                        onCheckedChange = settingsRepository::setReduceAnimations,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = "Haptic Feedback",
                        icon = Icons.Rounded.Vibration,
                        checked = settings.hapticFeedback,
                        onCheckedChange = settingsRepository::setHapticFeedback,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = "iOS Emoji Style",
                        subtitle = "Use Apple-style emojis across UI, lyrics, and posters",
                        icon = Icons.Rounded.Mood,
                        checked = settings.useIosEmoji,
                        onCheckedChange = settingsRepository::setUseIosEmoji,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                }
            }

            // 2. Audio Quality
            item {
                SettingsSectionHeader("Audio Quality")
                SettingsGroupCard {
                    SettingsRow(
                        title = "Wi-Fi Streaming",
                        icon = Icons.Rounded.Wifi,
                        valueText = settings.wifiQuality.label,
                        onClick = { activePicker = SettingsPickerKind.WIFI_QUALITY },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Mobile Data Streaming",
                        icon = Icons.Rounded.SignalCellularAlt,
                        valueText = settings.cellularQuality.label,
                        onClick = { activePicker = SettingsPickerKind.CELLULAR_QUALITY },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Downloads",
                        icon = Icons.Rounded.Download,
                        valueText = settings.downloadQuality.label,
                        onClick = { activePicker = SettingsPickerKind.DOWNLOAD_QUALITY },
                    )
                }
            }

            // 3. Audio & Playback
            item {
                SettingsSectionHeader("Audio & Playback")
                SettingsGroupCard {
                    SettingsToggleRow(
                        title = "Crossfade",
                        subtitle = "Equal-power blend between consecutive songs",
                        icon = Icons.Rounded.Waves,
                        checked = settings.crossfadeEnabled,
                        onCheckedChange = settingsRepository::setCrossfadeEnabled,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    if (settings.crossfadeEnabled) {
                        SettingsGroupDivider()
                        SettingsSliderRow(
                            title = "Crossfade Duration",
                            valueLabel = "${settings.crossfadeSeconds}s",
                            value = settings.crossfadeSeconds.toFloat(),
                            valueRange = 0f..12f,
                            steps = 11,
                            onValueChange = { settingsRepository.setCrossfadeSeconds(it.roundToInt()) },
                        )
                    }
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = "Automix DJ",
                        subtitle = "Real-time BPM & energy-drop phrase transitions",
                        icon = Icons.Rounded.Tune,
                        checked = settings.automixEnabled,
                        onCheckedChange = settingsRepository::setAutomixEnabled,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Sleep Timer",
                        subtitle = "Auto fade-out & pause after countdown or track end",
                        icon = Icons.Rounded.Bedtime,
                        valueText = sleepTimer.formattedRemaining(),
                        onClick = { activePicker = SettingsPickerKind.SLEEP_TIMER },
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = "Gapless Playback",
                        subtitle = "Zero gap on live albums & continuous mixes",
                        icon = Icons.Rounded.GraphicEq,
                        checked = settings.gaplessPlayback,
                        onCheckedChange = settingsRepository::setGaplessPlayback,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = "Skip Silence",
                        subtitle = "Active in Media3 playback engine",
                        icon = Icons.Rounded.FastForward,
                        checked = settings.skipSilence,
                        onCheckedChange = settingsRepository::setSkipSilence,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = "Sound Check (ReplayGain)",
                        subtitle = "Adaptive loudness leveling across tracks",
                        icon = Icons.AutoMirrored.Rounded.VolumeUp,
                        checked = settings.soundCheckReplayGain,
                        onCheckedChange = settingsRepository::setSoundCheckReplayGain,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = "Autoplay",
                        subtitle = "Continue playing similar music from YouTube Music when queue ends",
                        icon = Icons.Rounded.AllInclusive,
                        checked = settings.autoPlayMode != AutoPlayMode.OFF,
                        onCheckedChange = { enabled ->
                            settingsRepository.setAutoPlayMode(
                                if (enabled) AutoPlayMode.SMART_MIX else AutoPlayMode.OFF,
                            )
                        },
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = "Auto-Play on Headset / DAC Connect",
                        subtitle = "Resume music when earphones, Bluetooth, or USB DAC connect",
                        icon = Icons.Rounded.Headphones,
                        checked = settings.autoPlayOnConnect,
                        onCheckedChange = settingsRepository::setAutoPlayOnConnect,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                }
            }

            // 4. Output & DAC
            item {
                SettingsSectionHeader("Output & DAC")
                SettingsGroupCard {
                    val eqSummary = buildList {
                        if (settings.eqEnabled) add(settings.eqPreset.label)
                        if (settings.bassBoostDb > 0.2f) add("Bass +${settings.bassBoostDb.toInt()}dB")
                        if (settings.spatialWidth > 0.05f) add("Spatial ${(settings.spatialWidth * 100).roundToInt()}%")
                    }.joinToString(" · ").ifEmpty { "Off" }
                    SettingsRow(
                        title = "Equalizer, Bass & Spatial",
                        subtitle = "64-bit 10-band EQ, 80 Hz sub-bass & soundstage width",
                        icon = Icons.Rounded.Equalizer,
                        valueText = eqSummary,
                        onClick = onOpenEqualizer,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = "Mono Audio Downmix",
                        subtitle = "Combine Left & Right channels for single-ear listening",
                        icon = Icons.Rounded.SurroundSound,
                        checked = settings.monoAudioEnabled,
                        onCheckedChange = settingsRepository::setMonoAudioEnabled,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = "Bit-Perfect USB DAC Output",
                        subtitle = dacStatus.statusDetail,
                        icon = Icons.Rounded.Usb,
                        iconTint = if (dacStatus.isBitPerfectActive) LiravaPalette.ChampagneBronze else null,
                        checked = settings.bitPerfectUsbEnabled,
                        onCheckedChange = settingsRepository::setBitPerfectUsbEnabled,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    val balPct = (abs(settings.channelBalance) * 100f).roundToInt()
                    val balLabel = when {
                        abs(settings.channelBalance) <= 0.02f -> "Center"
                        settings.channelBalance < 0f -> "L $balPct%"
                        else -> "R $balPct%"
                    }
                    SettingsSliderRow(
                        title = "Stereo Balance (L / R)",
                        valueLabel = balLabel,
                        value = settings.channelBalance,
                        valueRange = -1f..1f,
                        onValueChange = { raw ->
                            val snapped = if (abs(raw) < 0.05f) 0f else raw
                            settingsRepository.setChannelBalance(snapped)
                        },
                    )
                }
            }

            // 5. Lyrics & Translation
            item {
                SettingsSectionHeader("Lyrics & Translation")
                SettingsGroupCard {
                    SettingsToggleRow(
                        title = "Word-Synced Lyrics",
                        subtitle = "Apple Music-style syllable & word highlight",
                        icon = Icons.Rounded.Lyrics,
                        checked = settings.wordSyncedLyrics,
                        onCheckedChange = settingsRepository::setWordSyncedLyrics,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = "Auto-Translate Lyrics",
                        subtitle = "Dual-layer translation below each line",
                        icon = Icons.Rounded.Translate,
                        checked = settings.autoTranslateLyrics,
                        onCheckedChange = settingsRepository::setAutoTranslateLyrics,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Translation Language",
                        icon = Icons.Rounded.Translate,
                        valueText = settings.translationLanguage,
                        onClick = { activePicker = SettingsPickerKind.TRANSLATION_LANGUAGE },
                    )
                    SettingsGroupDivider()
                    SettingsSliderRow(
                        title = "Lyrics Text Scale",
                        valueLabel = "${(settings.lyricsFontScale * 100).roundToInt()}%",
                        value = settings.lyricsFontScale,
                        valueRange = AudioSettings.MIN_LYRICS_SCALE..AudioSettings.MAX_LYRICS_SCALE,
                        onValueChange = settingsRepository::setLyricsFontScale,
                    )
                }
            }

            // 6. Library & Storage
            item {
                SettingsSectionHeader("Library & Storage")
                SettingsGroupCard {
                    SettingsRow(
                        title = "On-Device Library",
                        subtitle = "$localTrackCount audio files indexed via MediaStore",
                        icon = Icons.Rounded.Folder,
                        showChevron = false,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = if (isScanning) "Scanning Device..." else "Rescan Local Music",
                        icon = Icons.Rounded.Refresh,
                        onClick = if (isScanning) null else onRescanLibrary,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Offline Downloads",
                        subtitle = "$downloadedCount tracks · ${formatStorageSize(downloadedBytes)} stored privately",
                        icon = if (downloadedCount > 0) Icons.Rounded.DeleteSweep else Icons.Rounded.DownloadDone,
                        valueText = if (downloadedCount > 0) "Clear" else "Empty",
                        showChevron = downloadedCount > 0,
                        onClick = if (downloadedCount > 0) {
                            { showClearDownloadsDialog = true }
                        } else null,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Temporary Cache & Posters",
                        subtitle = "Lyrics ${formatStorageSize(storageBreakdown.lyricsCacheBytes)} · Images ${formatStorageSize(storageBreakdown.imageCacheBytes)} · Posters ${formatStorageSize(storageBreakdown.customArtBytes)}",
                        icon = Icons.Rounded.Storage,
                        valueText = if (storageBreakdown.totalTempCacheBytes > 0L) "Clear" else "Clean",
                        showChevron = storageBreakdown.totalTempCacheBytes > 0L,
                        onClick = if (storageBreakdown.totalTempCacheBytes > 0L) onClearCaches else null,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Listening Insights",
                        subtitle = "Most played tracks, top artists & listening hours",
                        icon = Icons.Rounded.BarChart,
                        valueText = "$totalPlays plays",
                        onClick = onOpenStats,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Export Library Backup",
                        subtitle = backupNotice ?: "Save favorites & playlists as JSON file",
                        icon = Icons.Rounded.UploadFile,
                        onClick = onExportBackup,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Import Library Backup",
                        subtitle = "Restore favorites & playlists from a JSON backup",
                        icon = Icons.Rounded.DownloadForOffline,
                        onClick = onImportBackup,
                    )
                }
            }

            // 7. Add-ons, Plugins & Story Poster Studio
            item {
                SettingsSectionHeader("Plugins & Creative Studio")
                SettingsGroupCard {
                    SettingsRow(
                        title = "Add-ons & Plugins",
                        subtitle = "Hi-Res Online FLAC (OpenSubsonic, Radio), SponsorBlock, Webhooks",
                        icon = Icons.Rounded.Extension,
                        valueText = "$enabledAddonCount/$totalAddonCount active",
                        onClick = onOpenAddonHub,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Story Poster Studio",
                        subtitle = "Create Auvalys-style multi-song photo & blur posters",
                        icon = Icons.Rounded.PhotoLibrary,
                        valueText = "Open",
                        onClick = onOpenPosterStudio,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Connect Spotify, YT & Playlists",
                        subtitle = "Link accounts, import Spotify/YT/M3U8/CSV or export playlists",
                        icon = Icons.Rounded.Sync,
                        valueText = connectSummary,
                        onClick = onOpenConnectServices,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Lirava Link · Linux Laptop",
                        subtitle = "Two-way library sync, playback handoff, remote & LAN/USB transfer",
                        icon = Icons.Rounded.LaptopMac,
                        valueText = desktopSyncSummary,
                        onClick = onOpenDesktopSync,
                    )
                }
            }

            // 8. About & Changelog
            item {
                SettingsSectionHeader("About")
                SettingsGroupCard {
                    val available = updateState.availableUpdate
                    SettingsRow(
                        title = "Check for Updates",
                        subtitle = when {
                            updateState.isChecking -> "Checking GitHub Releases..."
                            available != null -> "Update ${available.tagName} is ready to install"
                            updateState.isUpToDateNotice -> "You are running the latest version (v${BuildConfig.VERSION_NAME})"
                            !updateState.errorMessage.isNullOrBlank() -> updateState.errorMessage!!
                            else -> "Checks public GitHub Releases automatically"
                        },
                        icon = Icons.Rounded.SystemUpdate,
                        valueText = when {
                            updateState.isChecking -> "Checking…"
                            available != null -> available.tagName
                            updateState.isUpToDateNotice -> "Up to date"
                            else -> "Check"
                        },
                        onClick = onCheckForUpdates,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "About Lirava",
                        subtitle = "Developed by vanxx · App info & audio engine",
                        icon = Icons.Rounded.Info,
                        valueText = "v${BuildConfig.VERSION_NAME}",
                        onClick = { showAboutSheet = true },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Changelog & Release Notes",
                        subtitle = "${LiravaChangelog.releases.size} releases · Latest feature updates",
                        icon = Icons.Rounded.History,
                        valueText = LiravaChangelog.releases.firstOrNull()?.version,
                        onClick = { showChangelog = true },
                    )
                }
            }
        }
    }

    // Selection dialogs
    when (activePicker) {
        SettingsPickerKind.THEME -> OptionDialog(
            title = "Theme",
            options = ThemeMode.entries.map { Triple(it, it.label, null) },
            selected = settings.themeMode,
            onSelect = {
                settingsRepository.setThemeMode(it)
                activePicker = null
            },
            onDismiss = { activePicker = null },
        )

        SettingsPickerKind.ACCENT -> OptionDialog(
            title = "Accent Style",
            options = AccentStyle.entries.map { Triple(it, it.label, it.subtitle) },
            selected = settings.accentStyle,
            onSelect = {
                settingsRepository.setAccentStyle(it)
                activePicker = null
            },
            onDismiss = { activePicker = null },
        )

        SettingsPickerKind.GLASS_MODE -> OptionDialog(
            title = "Liquid Glass",
            options = LiquidGlassMode.entries.map { Triple(it, it.label, it.subtitle) },
            selected = settings.liquidGlassMode,
            onSelect = {
                settingsRepository.setLiquidGlassMode(it)
                activePicker = null
            },
            onDismiss = { activePicker = null },
        )

        SettingsPickerKind.WIFI_QUALITY -> OptionDialog(
            title = "Wi-Fi Streaming Quality",
            options = AudioQualityPreset.entries.map { Triple(it, it.label, it.subtitle) },
            selected = settings.wifiQuality,
            onSelect = {
                settingsRepository.setWifiQuality(it)
                activePicker = null
            },
            onDismiss = { activePicker = null },
        )

        SettingsPickerKind.CELLULAR_QUALITY -> OptionDialog(
            title = "Mobile Data Quality",
            options = AudioQualityPreset.entries.map { Triple(it, it.label, it.subtitle) },
            selected = settings.cellularQuality,
            onSelect = {
                settingsRepository.setCellularQuality(it)
                activePicker = null
            },
            onDismiss = { activePicker = null },
        )

        SettingsPickerKind.DOWNLOAD_QUALITY -> OptionDialog(
            title = "Download Quality",
            options = AudioQualityPreset.entries.map { Triple(it, it.label, it.subtitle) },
            selected = settings.downloadQuality,
            onSelect = {
                settingsRepository.setDownloadQuality(it)
                activePicker = null
            },
            onDismiss = { activePicker = null },
        )

        SettingsPickerKind.TRANSLATION_LANGUAGE -> OptionDialog(
            title = "Lyrics Translation Language",
            options = TRANSLATION_LANGUAGES.map { Triple(it, it, null) },
            selected = settings.translationLanguage,
            onSelect = {
                settingsRepository.setTranslationLanguage(it)
                activePicker = null
            },
            onDismiss = { activePicker = null },
        )

        SettingsPickerKind.SLEEP_TIMER -> OptionDialog(
            title = "Sleep Timer",
            options = SleepTimerPreset.entries.map { preset ->
                val sub = when (preset) {
                    SleepTimerPreset.OFF -> "Disable active countdown"
                    SleepTimerPreset.END_OF_TRACK -> "Pause automatically after current track"
                    else -> "Fade out gently after ${preset.label}"
                }
                Triple(preset, preset.label, sub)
            },
            selected = sleepTimer.preset,
            onSelect = {
                onSetSleepTimer(it)
                activePicker = null
            },
            onDismiss = { activePicker = null },
        )

        null -> Unit
    }

    if (showClearDownloadsDialog) {
        AlertDialog(
            onDismissRequest = { showClearDownloadsDialog = false },
            title = { Text("Clear Offline Downloads?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Remove $downloadedCount downloaded tracks (${formatStorageSize(downloadedBytes)}) from offline storage?",
                    color = tokens.secondaryText,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearDownloads()
                        showClearDownloadsDialog = false
                    },
                ) {
                    Text("Clear All", color = LiravaPalette.DestructiveMuted)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDownloadsDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showAboutSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAboutSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(LiravaPalette.AppleCrimson),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = "Lirava Emblem",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Lirava",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(tokens.cardColor)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} · Build ${BuildConfig.VERSION_CODE}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = tokens.accentColor,
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Hi-Res Lossless music player with Liquid Glass design, time-synced lyrics, and Story Poster Studio. Built for audio clarity and a clean, personal listening experience.",
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 18.5.sp),
                    color = tokens.secondaryText,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(18.dp))

                SettingsGroupCard {
                    SettingsRow(
                        title = "Developer",
                        subtitle = "Lirava Independent Developer",
                        icon = Icons.Rounded.Person,
                        valueText = "vanxx",
                        showChevron = false,
                        onClick = null,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Audio Engine",
                        subtitle = "Media3 Float32 PCM · Pure Direct · 10-Band EQ",
                        icon = Icons.Rounded.GraphicEq,
                        valueText = "Hi-Res",
                        showChevron = false,
                        onClick = null,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Poster Studio",
                        subtitle = "QHD PNG & 1080p 30fps MP4 · Auvalys · Best Part",
                        icon = Icons.Rounded.PhotoLibrary,
                        valueText = "2m",
                        showChevron = false,
                        onClick = null,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Sync",
                        subtitle = "Lirava Link (Android ↔ Linux Desktop)",
                        icon = Icons.Rounded.LaptopMac,
                        valueText = "LAN/USB",
                        showChevron = false,
                        onClick = null,
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = {
                        showAboutSheet = false
                        showChangelog = true
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("View Changelog", fontWeight = FontWeight.SemiBold)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Built for music lovers · © 2026 vanxx",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 14.dp),
                )
            }
        }
    }

    if (showChangelog) {
        ModalBottomSheet(
            onDismissRequest = { showChangelog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Text(
                    text = "Lirava Changelog",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Current build: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.secondaryText,
                )
                Spacer(modifier = Modifier.height(14.dp))

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(LiravaChangelog.releases, key = { it.version }) { release ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(tokens.cardColor)
                                .padding(16.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = release.version,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = tokens.accentColor,
                                )
                                Text(
                                    text = release.date,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.secondaryText,
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = release.headline,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            release.highlights.forEach { bullet ->
                                Text(
                                    text = "• $bullet",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 17.5.sp),
                                    color = tokens.secondaryText,
                                    modifier = Modifier.padding(vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> OptionDialog(
    title: String,
    options: List<Triple<T, String, String?>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = LocalLiravaTokens.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                options.forEach { (value, label, subtitle) ->
                    val isSelected = value == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(value) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    lineHeight = 20.sp,
                                ),
                            )
                            if (!subtitle.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 15.5.sp),
                                    color = tokens.secondaryText,
                                )
                            }
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Selected",
                                tint = tokens.accentColor,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}
