package com.lirava.music.model

import androidx.compose.runtime.Immutable
import com.lirava.music.playback.dsp.EqPreset

enum class AppLanguage(val code: String, val labelEn: String, val labelId: String) {
    SYSTEM("system", "Follow System", "Ikuti Sistem"),
    ENGLISH("en", "English", "English"),
    INDONESIAN("id", "Indonesian", "Bahasa Indonesia"),
}

enum class ThemeMode(val label: String) {
    SYSTEM("Follow System"),
    DARK("OLED Dark"),
    LIGHT("Crisp Light"),
}

enum class AccentStyle(val label: String, val subtitle: String) {
    MONOCHROME_GLASS(
        label = "Monochrome Glass",
        subtitle = "Pure black & white glass (BitChord signature)",
    ),
    APPLE_CRIMSON(
        label = "Apple Crimson",
        subtitle = "Classic vibrant red (#FA2D48) controls",
    ),
    ADAPTIVE_ARTWORK(
        label = "Adaptive Cover",
        subtitle = "Accent follows the playing album artwork",
    ),
}

enum class LiquidGlassMode(val label: String, val subtitle: String) {
    FULL("Full Liquid Glass", "Refractive frosted surfaces & edge highlights"),
    FROST_LITE("Frost Lite", "Lighter translucent blur for battery savings"),
    OFF("Solid Surface", "Opaque dark/light cards without blur"),
}

enum class AudioQualityPreset(val label: String, val subtitle: String) {
    HIGH_EFFICIENCY("High Efficiency", "AAC 128 kbps · Saves data"),
    HIGH_QUALITY("High Quality", "AAC / Opus 256 kbps"),
    LOSSLESS("Lossless", "ALAC / FLAC up to 24-bit/48 kHz"),
    HI_RES_LOSSLESS("Hi-Res Lossless", "Up to 24-bit/192 kHz (External DAC recommended)"),
}

enum class AutoPlayMode(val label: String, val subtitle: String) {
    SMART_MIX("Smart Mix", "Blends genre, artist & listening taste"),
    SAME_GENRE("Same Genre", "Matches the current genre & mood"),
    SIMILAR_ARTIST("Similar Artist", "Prioritizes same & related artists"),
    HI_RES_FIRST("Hi-Res First", "Prioritizes lossless FLAC / 24-bit tracks"),
    DISCOVERY("Fresh Discovery", "Avoids recently played songs"),
    OFF("Manual Only", "Stops at the end of your queue"),
}

/**
 * Persisted user preferences modeled after Apple Music's settings structure
 * plus Lirava's own Liquid Glass & Audio Signal Path features.
 */
@Immutable
data class AudioSettings(
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentStyle: AccentStyle = AccentStyle.MONOCHROME_GLASS,
    val liquidGlassMode: LiquidGlassMode = LiquidGlassMode.FULL,
    val wifiQuality: AudioQualityPreset = AudioQualityPreset.HI_RES_LOSSLESS,
    val cellularQuality: AudioQualityPreset = AudioQualityPreset.HIGH_QUALITY,
    val downloadQuality: AudioQualityPreset = AudioQualityPreset.LOSSLESS,
    val crossfadeEnabled: Boolean = false,
    val crossfadeSeconds: Int = 6,
    val automixEnabled: Boolean = false,
    val gaplessPlayback: Boolean = true,
    val skipSilence: Boolean = false,
    val soundCheckReplayGain: Boolean = false,
    val bitPerfectUsbEnabled: Boolean = false,
    val pureDirectEnabled: Boolean = false,
    val vocalFocus: Float = 0.0f,
    val autoDeviceProfileEnabled: Boolean = true,
    val eqEnabled: Boolean = false,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val eqBandGainsDb: List<Float> = EqPreset.FLAT.gainsDb,
    val bassBoostDb: Float = 0.0f,
    val spatialWidth: Float = 0.0f,
    val monoAudioEnabled: Boolean = false,
    val showVisualizer: Boolean = false,
    val autoPlayOnConnect: Boolean = false,
    val autoPlayMode: AutoPlayMode = AutoPlayMode.SMART_MIX,
    val playbackSpeed: Float = 1.0f,
    val channelBalance: Float = 0.0f,
    val wordSyncedLyrics: Boolean = true,
    val autoTranslateLyrics: Boolean = false,
    val translationLanguage: String = "Indonesian",
    val lyricsFontScale: Float = 1.0f,
    val showAudioSignalPill: Boolean = true,
    val reduceAnimations: Boolean = false,
    val hapticFeedback: Boolean = true,
    val useIosEmoji: Boolean = true,
) {
    companion object {
        const val MIN_CROSSFADE_SECONDS = 0
        const val MAX_CROSSFADE_SECONDS = 12
        const val MIN_LYRICS_SCALE = 0.85f
        const val MAX_LYRICS_SCALE = 1.45f
        const val MIN_PLAYBACK_SPEED = 0.5f
        const val MAX_PLAYBACK_SPEED = 2.0f
        const val MAX_BASS_BOOST_DB = 10.0f

        fun clampCrossfade(seconds: Int): Int =
            seconds.coerceIn(MIN_CROSSFADE_SECONDS, MAX_CROSSFADE_SECONDS)

        fun clampLyricsScale(scale: Float): Float =
            scale.coerceIn(MIN_LYRICS_SCALE, MAX_LYRICS_SCALE)

        fun clampPlaybackSpeed(speed: Float): Float =
            speed.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED)

        fun clampChannelBalance(balance: Float): Float =
            balance.coerceIn(-1f, 1f)

        fun clampBassBoost(db: Float): Float =
            db.coerceIn(0f, MAX_BASS_BOOST_DB)

        fun clampSpatialWidth(width: Float): Float =
            width.coerceIn(0f, 1f)

        fun clampVocalFocus(focus: Float): Float =
            focus.coerceIn(-1f, 1f)
    }
}
