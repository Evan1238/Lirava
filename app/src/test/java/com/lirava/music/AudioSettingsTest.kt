package com.lirava.music

import com.lirava.music.model.AccentStyle
import com.lirava.music.model.AudioSettings
import com.lirava.music.model.LiquidGlassMode
import com.lirava.music.model.ThemeMode
import com.lirava.music.playback.dsp.EqPreset
import com.lirava.music.playback.dsp.EqualizerPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSettingsTest {

    @Test
    fun `default settings match Monochrome Liquid Glass signature`() {
        val defaults = AudioSettings()
        assertEquals(ThemeMode.DARK, defaults.themeMode)
        assertEquals(AccentStyle.MONOCHROME_GLASS, defaults.accentStyle)
        assertEquals(LiquidGlassMode.FULL, defaults.liquidGlassMode)
        assertTrue(defaults.gaplessPlayback)
        assertTrue(defaults.showAudioSignalPill)
        assertFalse(defaults.crossfadeEnabled)
        assertEquals(6, defaults.crossfadeSeconds)
        assertEquals(EqPreset.FLAT, defaults.eqPreset)
        assertEquals(EqualizerPresets.BAND_COUNT, defaults.eqBandGainsDb.size)
    }

    @Test
    fun `clamps crossfade duration and lyrics scale within bounds`() {
        assertEquals(0, AudioSettings.clampCrossfade(-4))
        assertEquals(7, AudioSettings.clampCrossfade(7))
        assertEquals(12, AudioSettings.clampCrossfade(30))

        assertEquals(AudioSettings.MIN_LYRICS_SCALE, AudioSettings.clampLyricsScale(0.2f), 0.001f)
        assertEquals(1.15f, AudioSettings.clampLyricsScale(1.15f), 0.001f)
        assertEquals(AudioSettings.MAX_LYRICS_SCALE, AudioSettings.clampLyricsScale(2.5f), 0.001f)
    }
}
