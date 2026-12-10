package com.lirava.music.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lirava.music.model.AccentStyle
import com.lirava.music.model.AppLanguage
import com.lirava.music.model.AudioQualityPreset
import com.lirava.music.model.AudioSettings
import com.lirava.music.model.AutoPlayMode
import com.lirava.music.model.LiquidGlassMode
import com.lirava.music.model.ThemeMode
import com.lirava.music.playback.dsp.EqPreset
import com.lirava.music.playback.dsp.EqualizerPresets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lirava_settings",
)

/**
 * Persists and exposes [AudioSettings] via Jetpack DataStore.
 */
class SettingsRepository(context: Context) {

    private val dataStore = context.applicationContext.settingsDataStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settings: StateFlow<AudioSettings> = dataStore.data
        .map { prefs ->
            AudioSettings(
                appLanguage = enumOrDefault(prefs[KEY_APP_LANGUAGE], AppLanguage.SYSTEM),
                themeMode = enumOrDefault(prefs[KEY_THEME_MODE], ThemeMode.DARK),
                accentStyle = enumOrDefault(prefs[KEY_ACCENT_STYLE], AccentStyle.MONOCHROME_GLASS),
                liquidGlassMode = enumOrDefault(prefs[KEY_GLASS_MODE], LiquidGlassMode.FULL),
                wifiQuality = enumOrDefault(prefs[KEY_WIFI_QUALITY], AudioQualityPreset.HI_RES_LOSSLESS),
                cellularQuality = enumOrDefault(prefs[KEY_CELLULAR_QUALITY], AudioQualityPreset.HIGH_QUALITY),
                downloadQuality = enumOrDefault(prefs[KEY_DOWNLOAD_QUALITY], AudioQualityPreset.LOSSLESS),
                crossfadeEnabled = prefs[KEY_CROSSFADE_ENABLED] ?: false,
                crossfadeSeconds = AudioSettings.clampCrossfade(prefs[KEY_CROSSFADE_SECONDS] ?: 6),
                automixEnabled = prefs[KEY_AUTOMIX_ENABLED] ?: false,
                gaplessPlayback = prefs[KEY_GAPLESS] ?: true,
                skipSilence = prefs[KEY_SKIP_SILENCE] ?: false,
                soundCheckReplayGain = prefs[KEY_SOUND_CHECK] ?: false,
                bitPerfectUsbEnabled = prefs[KEY_BIT_PERFECT_USB] ?: false,
                pureDirectEnabled = prefs[KEY_PURE_DIRECT] ?: false,
                vocalFocus = AudioSettings.clampVocalFocus(prefs[KEY_VOCAL_FOCUS] ?: 0.0f),
                autoDeviceProfileEnabled = prefs[KEY_AUTO_DEVICE_PROFILE] ?: true,
                eqEnabled = prefs[KEY_EQ_ENABLED] ?: false,
                eqPreset = enumOrDefault(prefs[KEY_EQ_PRESET], EqPreset.FLAT),
                eqBandGainsDb = EqualizerPresets.decodeBandGains(prefs[KEY_EQ_BANDS]),
                bassBoostDb = AudioSettings.clampBassBoost(prefs[KEY_BASS_BOOST_DB] ?: 0.0f),
                spatialWidth = AudioSettings.clampSpatialWidth(prefs[KEY_SPATIAL_WIDTH] ?: 0.0f),
                monoAudioEnabled = prefs[KEY_MONO_AUDIO] ?: false,
                showVisualizer = false,
                autoPlayOnConnect = prefs[KEY_AUTO_PLAY_CONNECT] ?: false,
                autoPlayMode = enumOrDefault(prefs[KEY_AUTO_PLAY_MODE], AutoPlayMode.SMART_MIX),
                playbackSpeed = AudioSettings.clampPlaybackSpeed(prefs[KEY_PLAYBACK_SPEED] ?: 1.0f),
                channelBalance = AudioSettings.clampChannelBalance(prefs[KEY_CHANNEL_BALANCE] ?: 0.0f),
                wordSyncedLyrics = prefs[KEY_WORD_SYNCED_LYRICS] ?: true,
                autoTranslateLyrics = prefs[KEY_AUTO_TRANSLATE_LYRICS] ?: false,
                translationLanguage = prefs[KEY_TRANSLATION_LANGUAGE] ?: "Indonesian",
                lyricsFontScale = AudioSettings.clampLyricsScale(prefs[KEY_LYRICS_FONT_SCALE] ?: 1.0f),
                showAudioSignalPill = prefs[KEY_SHOW_SIGNAL_PILL] ?: true,
                reduceAnimations = prefs[KEY_REDUCE_ANIMATIONS] ?: false,
                hapticFeedback = prefs[KEY_HAPTICS] ?: true,
                useIosEmoji = prefs[KEY_USE_IOS_EMOJI] ?: true,
            )
        }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = AudioSettings(),
        )

    fun setAppLanguage(language: AppLanguage) = update { it[KEY_APP_LANGUAGE] = language.name }
    fun setThemeMode(mode: ThemeMode) = update { it[KEY_THEME_MODE] = mode.name }
    fun setAccentStyle(style: AccentStyle) = update { it[KEY_ACCENT_STYLE] = style.name }
    fun setLiquidGlassMode(mode: LiquidGlassMode) = update { it[KEY_GLASS_MODE] = mode.name }
    fun setWifiQuality(preset: AudioQualityPreset) = update { it[KEY_WIFI_QUALITY] = preset.name }
    fun setCellularQuality(preset: AudioQualityPreset) = update { it[KEY_CELLULAR_QUALITY] = preset.name }
    fun setDownloadQuality(preset: AudioQualityPreset) = update { it[KEY_DOWNLOAD_QUALITY] = preset.name }
    fun setCrossfadeEnabled(enabled: Boolean) = update { it[KEY_CROSSFADE_ENABLED] = enabled }
    fun setCrossfadeSeconds(seconds: Int) = update {
        it[KEY_CROSSFADE_SECONDS] = AudioSettings.clampCrossfade(seconds)
    }
    fun setAutomixEnabled(enabled: Boolean) = update { it[KEY_AUTOMIX_ENABLED] = enabled }
    fun setGaplessPlayback(enabled: Boolean) = update { it[KEY_GAPLESS] = enabled }
    fun setSkipSilence(enabled: Boolean) = update { it[KEY_SKIP_SILENCE] = enabled }
    fun setSoundCheckReplayGain(enabled: Boolean) = update { it[KEY_SOUND_CHECK] = enabled }
    fun setBitPerfectUsbEnabled(enabled: Boolean) = update { it[KEY_BIT_PERFECT_USB] = enabled }
    fun setEqEnabled(enabled: Boolean) = update { it[KEY_EQ_ENABLED] = enabled }
    fun setEqPreset(preset: EqPreset) = update { prefs ->
        prefs[KEY_EQ_PRESET] = preset.name
        if (preset != EqPreset.CUSTOM) {
            prefs[KEY_EQ_BANDS] = EqualizerPresets.encodeBandGains(preset.gainsDb)
        }
    }

    fun setEqBandGain(bandIndex: Int, gainDb: Float) = update { prefs ->
        if (bandIndex !in 0 until EqualizerPresets.BAND_COUNT) return@update
        val current = EqualizerPresets.decodeBandGains(prefs[KEY_EQ_BANDS]).toMutableList()
        current[bandIndex] = EqualizerPresets.clampGainDb(gainDb)
        prefs[KEY_EQ_PRESET] = EqPreset.CUSTOM.name
        prefs[KEY_EQ_BANDS] = EqualizerPresets.encodeBandGains(current)
    }

    fun resetEq() = update { prefs ->
        prefs[KEY_EQ_PRESET] = EqPreset.FLAT.name
        prefs[KEY_EQ_BANDS] = EqualizerPresets.encodeBandGains(EqPreset.FLAT.gainsDb)
    }

    fun setBassBoostDb(db: Float) = update {
        it[KEY_BASS_BOOST_DB] = AudioSettings.clampBassBoost(db)
    }

    fun setSpatialWidth(width: Float) = update {
        it[KEY_SPATIAL_WIDTH] = AudioSettings.clampSpatialWidth(width)
    }

    fun setMonoAudioEnabled(enabled: Boolean) = update { it[KEY_MONO_AUDIO] = enabled }
    fun setShowVisualizer(enabled: Boolean) = update { it[KEY_SHOW_VISUALIZER] = enabled }
    fun setAutoPlayOnConnect(enabled: Boolean) = update { it[KEY_AUTO_PLAY_CONNECT] = enabled }

    fun setPlaybackSpeed(speed: Float) = update {
        it[KEY_PLAYBACK_SPEED] = AudioSettings.clampPlaybackSpeed(speed)
    }

    fun setChannelBalance(balance: Float) = update {
        it[KEY_CHANNEL_BALANCE] = AudioSettings.clampChannelBalance(balance)
    }

    fun setWordSyncedLyrics(enabled: Boolean) = update { it[KEY_WORD_SYNCED_LYRICS] = enabled }
    fun setAutoTranslateLyrics(enabled: Boolean) = update { it[KEY_AUTO_TRANSLATE_LYRICS] = enabled }
    fun setTranslationLanguage(language: String) = update { it[KEY_TRANSLATION_LANGUAGE] = language }
    fun setLyricsFontScale(scale: Float) = update {
        it[KEY_LYRICS_FONT_SCALE] = AudioSettings.clampLyricsScale(scale)
    }
    fun setAutoPlayMode(mode: AutoPlayMode) = update { it[KEY_AUTO_PLAY_MODE] = mode.name }
    fun setShowAudioSignalPill(enabled: Boolean) = update { it[KEY_SHOW_SIGNAL_PILL] = enabled }
    fun setReduceAnimations(enabled: Boolean) = update { it[KEY_REDUCE_ANIMATIONS] = enabled }
    fun setHapticFeedback(enabled: Boolean) = update { it[KEY_HAPTICS] = enabled }
    fun setUseIosEmoji(enabled: Boolean) = update { it[KEY_USE_IOS_EMOJI] = enabled }
    fun setPureDirectEnabled(enabled: Boolean) = update { it[KEY_PURE_DIRECT] = enabled }
    fun setVocalFocus(focus: Float) = update {
        it[KEY_VOCAL_FOCUS] = AudioSettings.clampVocalFocus(focus)
    }
    fun setAutoDeviceProfileEnabled(enabled: Boolean) = update { it[KEY_AUTO_DEVICE_PROFILE] = enabled }

    fun applyDeviceProfile(profile: DeviceAudioProfile) = update { prefs ->
        prefs[KEY_PURE_DIRECT] = profile.pureDirect
        prefs[KEY_EQ_ENABLED] = profile.eqEnabled
        prefs[KEY_EQ_PRESET] = profile.eqPreset.name
        prefs[KEY_EQ_BANDS] = EqualizerPresets.encodeBandGains(profile.eqBandGainsDb)
        prefs[KEY_BASS_BOOST_DB] = AudioSettings.clampBassBoost(profile.bassBoostDb)
        prefs[KEY_SPATIAL_WIDTH] = AudioSettings.clampSpatialWidth(profile.spatialWidth)
        prefs[KEY_VOCAL_FOCUS] = AudioSettings.clampVocalFocus(profile.vocalFocus)
        prefs[KEY_SOUND_CHECK] = profile.soundCheck
    }

    private fun update(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        scope.launch {
            dataStore.edit(block)
        }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, fallback: T): T =
        if (raw == null) fallback else runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)

    companion object {
        private val KEY_APP_LANGUAGE = stringPreferencesKey("app_language")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_ACCENT_STYLE = stringPreferencesKey("accent_style")
        private val KEY_GLASS_MODE = stringPreferencesKey("glass_mode")
        private val KEY_WIFI_QUALITY = stringPreferencesKey("wifi_quality")
        private val KEY_CELLULAR_QUALITY = stringPreferencesKey("cellular_quality")
        private val KEY_DOWNLOAD_QUALITY = stringPreferencesKey("download_quality")
        private val KEY_CROSSFADE_ENABLED = booleanPreferencesKey("crossfade_enabled")
        private val KEY_CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        private val KEY_AUTOMIX_ENABLED = booleanPreferencesKey("automix_enabled")
        private val KEY_GAPLESS = booleanPreferencesKey("gapless_playback")
        private val KEY_SKIP_SILENCE = booleanPreferencesKey("skip_silence")
        private val KEY_SOUND_CHECK = booleanPreferencesKey("sound_check")
        private val KEY_BIT_PERFECT_USB = booleanPreferencesKey("bit_perfect_usb")
        private val KEY_PURE_DIRECT = booleanPreferencesKey("pure_direct_enabled")
        private val KEY_VOCAL_FOCUS = floatPreferencesKey("vocal_focus")
        private val KEY_AUTO_DEVICE_PROFILE = booleanPreferencesKey("auto_device_profile")
        private val KEY_EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        private val KEY_EQ_PRESET = stringPreferencesKey("eq_preset")
        private val KEY_EQ_BANDS = stringPreferencesKey("eq_bands")
        private val KEY_BASS_BOOST_DB = floatPreferencesKey("bass_boost_db")
        private val KEY_SPATIAL_WIDTH = floatPreferencesKey("spatial_width")
        private val KEY_MONO_AUDIO = booleanPreferencesKey("mono_audio")
        private val KEY_SHOW_VISUALIZER = booleanPreferencesKey("show_visualizer")
        private val KEY_AUTO_PLAY_CONNECT = booleanPreferencesKey("auto_play_connect")
        private val KEY_AUTO_PLAY_MODE = stringPreferencesKey("auto_play_mode")
        private val KEY_PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        private val KEY_CHANNEL_BALANCE = floatPreferencesKey("channel_balance")
        private val KEY_WORD_SYNCED_LYRICS = booleanPreferencesKey("word_synced_lyrics")
        private val KEY_AUTO_TRANSLATE_LYRICS = booleanPreferencesKey("auto_translate_lyrics")
        private val KEY_TRANSLATION_LANGUAGE = stringPreferencesKey("translation_language")
        private val KEY_LYRICS_FONT_SCALE = floatPreferencesKey("lyrics_font_scale")
        private val KEY_SHOW_SIGNAL_PILL = booleanPreferencesKey("show_signal_pill")
        private val KEY_REDUCE_ANIMATIONS = booleanPreferencesKey("reduce_animations")
        private val KEY_HAPTICS = booleanPreferencesKey("haptics")
        private val KEY_USE_IOS_EMOJI = booleanPreferencesKey("use_ios_emoji")
    }
}
