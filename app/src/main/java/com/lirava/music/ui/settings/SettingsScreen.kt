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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDownload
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
import com.lirava.music.designsystem.icons.AppleSfIcons
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalIsIndonesian
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.designsystem.theme.tr
import com.lirava.music.designsystem.theme.trText
import com.lirava.music.model.AccentStyle
import com.lirava.music.model.AppLanguage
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
    LANGUAGE,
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
    val isId = LocalIsIndonesian.current
    var activePicker by remember { mutableStateOf<SettingsPickerKind?>(null) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var showWhatsNewSheet by remember { mutableStateOf(false) }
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
                    contentDescription = tr("Back", "Kembali"),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = tr("Settings", "Pengaturan"),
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
            // 1. Appearance, Language & Liquid Glass
            item {
                SettingsSectionHeader(tr("Appearance & Language", "Tampilan & Bahasa"))
                SettingsGroupCard {
                    SettingsRow(
                        title = tr("Language / Bahasa", "Bahasa Aplikasi"),
                        subtitle = tr("Switch app interface between English & Bahasa Indonesia", "Ubah bahasa antarmuka aplikasi"),
                        icon = Icons.Rounded.Translate,
                        valueText = if (isId) settings.appLanguage.labelId else settings.appLanguage.labelEn,
                        onClick = { activePicker = SettingsPickerKind.LANGUAGE },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Theme", "Tema"),
                        icon = Icons.Rounded.Brightness4,
                        valueText = settings.themeMode.label,
                        onClick = { activePicker = SettingsPickerKind.THEME },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Accent Style", "Gaya Aksen"),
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
                        title = tr("Show Audio Signal Pill", "Tampilkan Lencana Sinyal Audio"),
                        subtitle = tr("Interactive codec & DAC badge in Now Playing", "Lencana codec & DAC interaktif di Pemutar"),
                        icon = Icons.Rounded.GraphicEq,
                        checked = settings.showAudioSignalPill,
                        onCheckedChange = settingsRepository::setShowAudioSignalPill,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = tr("Reduce Animations", "Kurangi Animasi"),
                        subtitle = tr("Static mesh backdrop & instant tab transitions", "Latar belakang statis & transisi tab instan"),
                        icon = Icons.Rounded.Animation,
                        checked = settings.reduceAnimations,
                        onCheckedChange = settingsRepository::setReduceAnimations,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = tr("Haptic Feedback", "Getaran Haptik"),
                        icon = Icons.Rounded.Vibration,
                        checked = settings.hapticFeedback,
                        onCheckedChange = settingsRepository::setHapticFeedback,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = tr("iOS Emoji Style", "Gaya Emoji iOS"),
                        subtitle = tr("Use Apple-style emojis across UI, lyrics, and posters", "Gunakan emoji gaya iOS pada UI, lirik, dan poster"),
                        icon = Icons.Rounded.Mood,
                        checked = settings.useIosEmoji,
                        onCheckedChange = settingsRepository::setUseIosEmoji,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                }
            }

            // 2. Audio Quality
            item {
                SettingsSectionHeader(tr("Audio Quality", "Kualitas Audio"))
                SettingsGroupCard {
                    SettingsRow(
                        title = tr("Wi-Fi Streaming", "Streaming Wi-Fi"),
                        icon = Icons.Rounded.Wifi,
                        valueText = settings.wifiQuality.label,
                        onClick = { activePicker = SettingsPickerKind.WIFI_QUALITY },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Mobile Data Streaming", "Streaming Data Seluler"),
                        icon = Icons.Rounded.SignalCellularAlt,
                        valueText = settings.cellularQuality.label,
                        onClick = { activePicker = SettingsPickerKind.CELLULAR_QUALITY },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Downloads", "Unduhan"),
                        icon = Icons.Rounded.Download,
                        valueText = settings.downloadQuality.label,
                        onClick = { activePicker = SettingsPickerKind.DOWNLOAD_QUALITY },
                    )
                }
            }

            // 3. Audio & Playback
            item {
                SettingsSectionHeader(tr("Audio & Playback", "Audio & Pemutaran"))
                SettingsGroupCard {
                    // iOS 26 Apple Music unified Song Transitions selector: Off · AutoMix · Crossfade
                    val transitionMode = when {
                        settings.automixEnabled -> 1
                        settings.crossfadeEnabled && settings.crossfadeSeconds > 0 -> 2
                        else -> 0
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = AppleSfIcons.AutoMixCircles,
                                contentDescription = null,
                                tint = tokens.accentColor,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = tr("Song Transitions", "Transisi Lagu"),
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = when (transitionMode) {
                                    1 -> "AutoMix"
                                    2 -> "Crossfade"
                                    else -> tr("Off", "Mati")
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.secondaryText,
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            listOf(
                                0 to tr("Off", "Mati"),
                                1 to "AutoMix",
                                2 to "Crossfade",
                            ).forEach { (mode, label) ->
                                val selected = transitionMode == mode
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                                        )
                                        .clickable {
                                            when (mode) {
                                                0 -> {
                                                    settingsRepository.setAutomixEnabled(false)
                                                    settingsRepository.setCrossfadeEnabled(false)
                                                }
                                                1 -> {
                                                    settingsRepository.setCrossfadeEnabled(false)
                                                    settingsRepository.setAutomixEnabled(true)
                                                }
                                                2 -> {
                                                    settingsRepository.setAutomixEnabled(false)
                                                    if (settings.crossfadeSeconds <= 0) {
                                                        settingsRepository.setCrossfadeSeconds(5)
                                                    }
                                                    settingsRepository.setCrossfadeEnabled(true)
                                                }
                                            }
                                        }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        color = if (selected) MaterialTheme.colorScheme.onSurface else tokens.secondaryText,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = when (transitionMode) {
                                1 -> tr(
                                    "AutoMix blends songs seamlessly like a DJ, matching rhythm and bass transitions.",
                                    "AutoMix memadukan lagu secara halus seperti DJ dengan transisi ritme dan bass.",
                                )
                                2 -> tr(
                                    "Smoothly fades out the current song while fading in the next.",
                                    "Mengecilkan lagu saat ini secara halus bersamaan dengan lagu berikutnya.",
                                )
                                else -> tr(
                                    "Play songs back to back with no overlap.",
                                    "Putar lagu berurutan tanpa tumpang tindih.",
                                )
                            },
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                            color = tokens.secondaryText,
                        )
                    }
                    if (transitionMode == 2) {
                        SettingsGroupDivider()
                        SettingsSliderRow(
                            title = tr("Crossfade Duration", "Durasi Crossfade"),
                            valueLabel = "${settings.crossfadeSeconds}s",
                            value = settings.crossfadeSeconds.toFloat(),
                            valueRange = 1f..12f,
                            steps = 10,
                            onValueChange = { settingsRepository.setCrossfadeSeconds(it.roundToInt()) },
                        )
                    }
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Sleep Timer", "Pengatur Waktu Tidur"),
                        subtitle = tr("Auto fade-out & pause after countdown or track end", "Otomatis mengecil & berhenti setelah hitung mundur"),
                        icon = Icons.Rounded.Bedtime,
                        valueText = sleepTimer.formattedRemaining(),
                        onClick = { activePicker = SettingsPickerKind.SLEEP_TIMER },
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = tr("Gapless Playback", "Pemutaran Tanpa Jeda"),
                        subtitle = tr("Zero gap on live albums & continuous mixes", "Tanpa jeda pada album live & mix bersambung"),
                        icon = Icons.Rounded.GraphicEq,
                        checked = settings.gaplessPlayback,
                        onCheckedChange = settingsRepository::setGaplessPlayback,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = tr("Skip Silence", "Lewati Bagian Hening"),
                        subtitle = tr("Active in Media3 playback engine", "Aktif di mesin pemutar Media3"),
                        icon = Icons.Rounded.FastForward,
                        checked = settings.skipSilence,
                        onCheckedChange = settingsRepository::setSkipSilence,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = "Sound Check (ReplayGain)",
                        subtitle = tr("Adaptive loudness leveling across tracks", "Penyesuaian volume otomatis antar lagu"),
                        icon = Icons.AutoMirrored.Rounded.VolumeUp,
                        checked = settings.soundCheckReplayGain,
                        onCheckedChange = settingsRepository::setSoundCheckReplayGain,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = tr("Autoplay", "Putar Otomatis"),
                        subtitle = tr("Continue playing similar music from YouTube Music when queue ends", "Lanjutkan lagu serupa saat antrean selesai"),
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
                        title = tr("Auto-Play on Headset / DAC Connect", "Putar Otomatis Saat Headset / DAC Terhubung"),
                        subtitle = tr("Resume music when earphones, Bluetooth, or USB DAC connect", "Lanjutkan musik saat earphone, Bluetooth, atau DAC terhubung"),
                        icon = Icons.Rounded.Headphones,
                        checked = settings.autoPlayOnConnect,
                        onCheckedChange = settingsRepository::setAutoPlayOnConnect,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                }
            }

            // 4. Output & DAC
            item {
                SettingsSectionHeader(tr("Output & DAC", "Output Audio & DAC"))
                SettingsGroupCard {
                    val eqSummary = buildList {
                        if (settings.eqEnabled) add(settings.eqPreset.label)
                        if (settings.bassBoostDb > 0.2f) add("Bass +${settings.bassBoostDb.toInt()}dB")
                        if (settings.spatialWidth > 0.05f) add("Spatial ${(settings.spatialWidth * 100).roundToInt()}%")
                    }.joinToString(" · ").ifEmpty { tr("Off", "Mati") }
                    SettingsRow(
                        title = tr("Equalizer, Bass & Spatial", "Equalizer, Bass & Spasial"),
                        subtitle = tr("64-bit 10-band EQ, 80 Hz sub-bass & soundstage width", "EQ 10-band 64-bit, sub-bass 80 Hz & lebar panggung"),
                        icon = Icons.Rounded.Equalizer,
                        valueText = eqSummary,
                        onClick = onOpenEqualizer,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = tr("Mono Audio Downmix", "Audio Mono"),
                        subtitle = tr("Combine Left & Right channels for single-ear listening", "Gabungkan saluran kiri & kanan"),
                        icon = Icons.Rounded.SurroundSound,
                        checked = settings.monoAudioEnabled,
                        onCheckedChange = settingsRepository::setMonoAudioEnabled,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = tr("Bit-Perfect USB DAC Output", "Output USB DAC Bit-Perfect"),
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
                        abs(settings.channelBalance) <= 0.02f -> tr("Center", "Tengah")
                        settings.channelBalance < 0f -> "L $balPct%"
                        else -> "R $balPct%"
                    }
                    SettingsSliderRow(
                        title = tr("Stereo Balance (L / R)", "Keseimbangan Stereo (Kiri / Kanan)"),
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
                SettingsSectionHeader(tr("Lyrics & Translation", "Lirik & Terjemahan"))
                SettingsGroupCard {
                    SettingsToggleRow(
                        title = tr("Word-Synced Lyrics", "Lirik Sinkron Per Kata"),
                        subtitle = tr("Apple Music-style syllable & word highlight", "Sorotan lirik kata demi kata"),
                        icon = Icons.Rounded.Lyrics,
                        checked = settings.wordSyncedLyrics,
                        onCheckedChange = settingsRepository::setWordSyncedLyrics,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsToggleRow(
                        title = tr("Auto-Translate Lyrics", "Terjemahkan Lirik Otomatis"),
                        subtitle = tr("Dual-layer translation below each line", "Terjemahan dua lapis di bawah setiap baris"),
                        icon = Icons.Rounded.Translate,
                        checked = settings.autoTranslateLyrics,
                        onCheckedChange = settingsRepository::setAutoTranslateLyrics,
                        hapticsEnabled = settings.hapticFeedback,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Translation Language", "Bahasa Terjemahan"),
                        icon = Icons.Rounded.Translate,
                        valueText = settings.translationLanguage,
                        onClick = { activePicker = SettingsPickerKind.TRANSLATION_LANGUAGE },
                    )
                    SettingsGroupDivider()
                    SettingsSliderRow(
                        title = tr("Lyrics Text Scale", "Ukuran Teks Lirik"),
                        valueLabel = "${(settings.lyricsFontScale * 100).roundToInt()}%",
                        value = settings.lyricsFontScale,
                        valueRange = AudioSettings.MIN_LYRICS_SCALE..AudioSettings.MAX_LYRICS_SCALE,
                        onValueChange = settingsRepository::setLyricsFontScale,
                    )
                }
            }

            // 6. Library & Storage
            item {
                SettingsSectionHeader(tr("Library & Storage", "Pustaka & Penyimpanan"))
                SettingsGroupCard {
                    SettingsRow(
                        title = tr("On-Device Library", "Pustaka Perangkat"),
                        subtitle = tr("$localTrackCount audio files indexed via MediaStore", "$localTrackCount file audio terindeks di perangkat"),
                        icon = Icons.Rounded.Folder,
                        showChevron = false,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = if (isScanning) tr("Scanning Device...", "Memindai Perangkat...") else tr("Rescan Local Music", "Pindai Ulang Musik Lokal"),
                        icon = Icons.Rounded.Refresh,
                        onClick = if (isScanning) null else onRescanLibrary,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Offline Downloads", "Unduhan Offline"),
                        subtitle = tr("$downloadedCount tracks · ${formatStorageSize(downloadedBytes)} stored privately", "$downloadedCount lagu · ${formatStorageSize(downloadedBytes)} tersimpan offline"),
                        icon = if (downloadedCount > 0) Icons.Rounded.DeleteSweep else Icons.Rounded.DownloadDone,
                        valueText = if (downloadedCount > 0) tr("Clear", "Hapus") else tr("Empty", "Kosong"),
                        showChevron = downloadedCount > 0,
                        onClick = if (downloadedCount > 0) {
                            { showClearDownloadsDialog = true }
                        } else null,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Temporary Cache & Posters", "Cache Sementara & Poster"),
                        subtitle = tr("Lyrics", "Lirik") + " ${formatStorageSize(storageBreakdown.lyricsCacheBytes)} · " + tr("Images", "Gambar") + " ${formatStorageSize(storageBreakdown.imageCacheBytes)} · Poster ${formatStorageSize(storageBreakdown.customArtBytes)}",
                        icon = Icons.Rounded.Storage,
                        valueText = if (storageBreakdown.totalTempCacheBytes > 0L) tr("Clear", "Bersihkan") else tr("Clean", "Bersih"),
                        showChevron = storageBreakdown.totalTempCacheBytes > 0L,
                        onClick = if (storageBreakdown.totalTempCacheBytes > 0L) onClearCaches else null,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Listening Insights", "Statistik Mendengar"),
                        subtitle = tr("Most played tracks, top artists & listening hours", "Lagu terbanyak diputar, artis teratas & jam dengar"),
                        icon = Icons.Rounded.BarChart,
                        valueText = tr("$totalPlays plays", "$totalPlays putar"),
                        onClick = onOpenStats,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Export Library Backup", "Ekspor Cadangan Pustaka"),
                        subtitle = backupNotice ?: tr("Save favorites & playlists as JSON file", "Simpan favorit & daftar putar ke file JSON"),
                        icon = Icons.Rounded.UploadFile,
                        onClick = onExportBackup,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Import Library Backup", "Impor Cadangan Pustaka"),
                        subtitle = tr("Restore favorites & playlists from a JSON backup", "Pulihkan favorit & daftar putar dari JSON"),
                        icon = Icons.Rounded.DownloadForOffline,
                        onClick = onImportBackup,
                    )
                }
            }

            // 7. Add-ons, Plugins & Story Poster Studio
            item {
                SettingsSectionHeader(tr("Plugins & Creative Studio", "Plugin & Studio Kreatif"))
                SettingsGroupCard {
                    SettingsRow(
                        title = tr("Add-ons & Plugins", "Add-on & Plugin"),
                        subtitle = "Hi-Res Online FLAC (OpenSubsonic, Radio), SponsorBlock, Webhooks",
                        icon = Icons.Rounded.Extension,
                        valueText = tr("$enabledAddonCount/$totalAddonCount active", "$enabledAddonCount/$totalAddonCount aktif"),
                        onClick = onOpenAddonHub,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Story Poster Studio",
                        subtitle = tr("Create Auvalys-style multi-song photo & blur posters", "Buat poster foto & video bergaya Auvalys"),
                        icon = Icons.Rounded.PhotoLibrary,
                        valueText = tr("Open", "Buka"),
                        onClick = onOpenPosterStudio,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Connect Spotify, YT & Playlists", "Hubungkan Spotify, YT & Daftar Putar"),
                        subtitle = tr("Link accounts, import Spotify/YT/M3U8/CSV or export playlists", "Tautkan akun, impor atau ekspor daftar putar"),
                        icon = Icons.Rounded.Sync,
                        valueText = connectSummary,
                        onClick = onOpenConnectServices,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Lirava Link · Linux Laptop", "Lirava Link · Laptop Linux"),
                        subtitle = tr("Two-way library sync, playback handoff, remote & LAN/USB transfer", "Sinkronisasi 2 arah, handoff & transfer LAN/USB"),
                        icon = Icons.Rounded.LaptopMac,
                        valueText = desktopSyncSummary,
                        onClick = onOpenDesktopSync,
                    )
                }
            }

            // 8. About (Apple iOS Settings style)
            item {
                SettingsSectionHeader(tr("About", "Tentang"))
                SettingsGroupCard {
                    val available = updateState.availableUpdate
                    SettingsRow(
                        title = tr("Software Update", "Pembaruan Perangkat Lunak"),
                        subtitle = when {
                            updateState.isChecking -> tr("Checking for updates…", "Memeriksa pembaruan…")
                            available != null -> tr("Lirava ${available.tagName} is available", "Lirava ${available.tagName} tersedia")
                            updateState.isUpToDateNotice -> tr("Lirava is up to date", "Lirava sudah versi terbaru")
                            !updateState.errorMessage.isNullOrBlank() -> updateState.errorMessage!!
                            else -> tr("Version ${BuildConfig.VERSION_NAME}", "Versi ${BuildConfig.VERSION_NAME}")
                        },
                        icon = Icons.Rounded.SystemUpdate,
                        valueText = when {
                            updateState.isChecking -> tr("Checking…", "Memeriksa…")
                            available != null -> available.tagName
                            updateState.isUpToDateNotice -> tr("Up to date", "Terbaru")
                            else -> tr("Check", "Periksa")
                        },
                        onClick = onCheckForUpdates,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("What's New in Lirava", "Yang Baru di Lirava"),
                        subtitle = tr("Explore the latest features in this version", "Lihat fitur terbaru di versi ini"),
                        icon = Icons.Rounded.AutoAwesome,
                        valueText = "v${BuildConfig.VERSION_NAME}",
                        onClick = { showWhatsNewSheet = true },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("About", "Tentang Lirava"),
                        subtitle = tr("Version, audio capabilities & developer", "Versi, kemampuan audio & pengembang"),
                        icon = Icons.Rounded.Info,
                        valueText = BuildConfig.VERSION_NAME,
                        onClick = { showAboutSheet = true },
                    )
                }
            }
        }
    }

    // Selection dialogs
    when (activePicker) {
        SettingsPickerKind.LANGUAGE -> OptionDialog(
            title = tr("App Language", "Bahasa Aplikasi"),
            options = AppLanguage.entries.map {
                Triple(it, trText(isId, it.labelEn, it.labelId), null)
            },
            selected = settings.appLanguage,
            onSelect = {
                settingsRepository.setAppLanguage(it)
                activePicker = null
            },
            onDismiss = { activePicker = null },
        )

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
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(LiravaPalette.AppleCrimson),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = AppleSfIcons.LosslessWave,
                        contentDescription = "Lirava",
                        tint = Color.White,
                        modifier = Modifier.size(36.dp),
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Lirava",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = tr("Version ${BuildConfig.VERSION_NAME}", "Versi ${BuildConfig.VERSION_NAME}"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.secondaryText,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = tr(
                        "A personal Hi-Res Lossless music experience with Liquid Glass design, AutoMix transitions, synced lyrics, and Story Poster Studio.",
                        "Pengalaman musik Hi-Res Lossless pribadi dengan desain Liquid Glass, transisi AutoMix, lirik tersinkronisasi, dan Story Poster Studio.",
                    ),
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 19.sp),
                    color = tokens.secondaryText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                Spacer(modifier = Modifier.height(20.dp))

                SettingsGroupCard {
                    SettingsRow(
                        title = tr("Name", "Nama"),
                        icon = Icons.Rounded.Info,
                        valueText = "Lirava",
                        showChevron = false,
                        onClick = null,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Version", "Versi"),
                        icon = Icons.Rounded.SystemUpdate,
                        valueText = BuildConfig.VERSION_NAME,
                        showChevron = false,
                        onClick = null,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Developer", "Pengembang"),
                        icon = Icons.Rounded.Person,
                        valueText = "vanxx",
                        showChevron = false,
                        onClick = null,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = tr("Audio Quality", "Kualitas Audio"),
                        icon = Icons.Rounded.GraphicEq,
                        valueText = "Hi-Res Lossless",
                        showChevron = false,
                        onClick = null,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        title = "Lirava Link",
                        icon = Icons.Rounded.LaptopMac,
                        valueText = "Android ↔ Desktop",
                        showChevron = false,
                        onClick = null,
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "© 2026 vanxx",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 14.dp),
                )
            }
        }
    }

    if (showWhatsNewSheet) {
        ModalBottomSheet(
            onDismissRequest = { showWhatsNewSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = tr("What's New in\nLirava", "Yang Baru di\nLirava"),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 28.sp,
                        lineHeight = 33.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = tr("Version ${BuildConfig.VERSION_NAME}", "Versi ${BuildConfig.VERSION_NAME}"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.secondaryText,
                )
                Spacer(modifier = Modifier.height(26.dp))

                val features = listOf(
                    Triple(
                        AppleSfIcons.AutoMixCircles,
                        tr("Seamless AutoMix", "AutoMix Lebih Halus"),
                        tr(
                            "Dual-deck transitions blend songs smoothly with rhythmic bass-swap filtering and zero silence between tracks.",
                            "Transisi dual-deck memadukan lagu secara mulus dengan bass-swap ritmis tanpa jeda hening antar lagu.",
                        ),
                    ),
                    Triple(
                        Icons.Rounded.AutoAwesome,
                        tr("Studio Poster Cutout", "Potongan Latar Poster Presisi"),
                        tr(
                            "Edge-aware subject matting removes background halos cleanly with sharper QHD photo and 1080p motion exports.",
                            "Pemisahan subjek presisi menghilangkan halo latar belakang dengan hasil ekspor foto QHD dan video 1080p lebih tajam.",
                        ),
                    ),
                    Triple(
                        Icons.Rounded.CloudDownload,
                        tr("Reliable Offline Downloads", "Unduhan Offline Lebih Andal"),
                        tr(
                            "Resumable chunked transfers with automatic source fallback keep playlists downloading smoothly even on unstable networks.",
                            "Transfer bertahap dengan resume otomatis dan cadangan sumber membuat unduhan lagu dan playlist jauh lebih stabil.",
                        ),
                    ),
                    Triple(
                        Icons.Rounded.Translate,
                        tr("Bahasa Indonesia & Smooth Lyrics", "Bahasa Indonesia & Lirik Halus"),
                        tr(
                            "Switch effortlessly between English and Bahasa Indonesia with fluid, jitter-free time-synced lyrics.",
                            "Ganti bahasa Inggris dan Indonesia langsung di Pengaturan dengan pergeseran lirik yang mulus.",
                        ),
                    ),
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    features.forEach { (icon, title, body) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(LiravaPalette.AppleCrimson.copy(alpha = 0.13f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = LiravaPalette.AppleCrimson,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = body,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 13.5.sp,
                                        lineHeight = 18.5.sp,
                                    ),
                                    color = tokens.secondaryText,
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(28.dp))
                Button(
                    onClick = { showWhatsNewSheet = false },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LiravaPalette.AppleCrimson,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Text(
                        text = tr("Continue", "Lanjutkan"),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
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
                Text(tr("Close", "Tutup"))
            }
        },
    )
}
