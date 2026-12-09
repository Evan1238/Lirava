package com.lirava.music

import com.lirava.music.playback.CrossfadeMath
import com.lirava.music.playback.dsp.EqPreset
import com.lirava.music.playback.dsp.EqualizerPresets
import com.lirava.music.playback.dsp.PeakingBiquadFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class EqualizerDspTest {

    @Test
    fun `equalizer presets normalize and round-trip cleanly`() {
        assertEquals(10, EqualizerPresets.BAND_FREQUENCIES_HZ.size)
        assertEquals(10, EqualizerPresets.BAND_LABELS.size)

        val clamped = EqualizerPresets.normalizeBands(listOf(-25f, 18f, 3.5f, Float.NaN))
        assertEquals(10, clamped.size)
        assertEquals(EqualizerPresets.MIN_GAIN_DB, clamped[0], 0.001f)
        assertEquals(EqualizerPresets.MAX_GAIN_DB, clamped[1], 0.001f)
        assertEquals(3.5f, clamped[2], 0.001f)
        assertEquals(0f, clamped[3], 0.001f)

        val encoded = EqualizerPresets.encodeBandGains(EqPreset.BASS_BOOST.gainsDb)
        val decoded = EqualizerPresets.decodeBandGains(encoded)
        assertEquals(EqPreset.BASS_BOOST.gainsDb, decoded)
    }

    @Test
    fun `biquad filter passes flat unity and stays finite at extreme sample rates`() {
        val flatFilter = PeakingBiquadFilter()
        flatFilter.configure(sampleRateHz = 48_000, centerFreqHz = 1_000.0, gainDb = 0.0)
        assertTrue(flatFilter.isBypass)
        assertEquals(0.42, flatFilter.processSample(0, 0.42), 1e-9)

        val rates = listOf(44_100, 48_000, 96_000, 192_000)
        for (sr in rates) {
            val f = PeakingBiquadFilter()
            f.configure(sampleRateHz = sr, centerFreqHz = 62.0, q = 1.41, gainDb = 12.0)
            for (n in 0 until 256) {
                val sample = 0.5 * sin(2.0 * PI * 62.0 * n / sr.toDouble())
                val outL = f.processSample(0, sample)
                val outR = f.processSample(1, sample)
                assertTrue("Sample must be finite at $sr Hz", outL.isFinite() && outR.isFinite())
            }
        }
    }

    @Test
    fun `crossfade math produces smooth monotonic fade out and fade in`() {
        // Mid-track stays unity
        assertEquals(
            1f,
            CrossfadeMath.computeGain(
                positionMs = 60_000L,
                durationMs = 180_000L,
                crossfadeSeconds = 6,
                fadeInActive = false,
            ),
            0.001f,
        )

        // Disabled crossfade stays unity
        assertEquals(
            1f,
            CrossfadeMath.computeGain(
                positionMs = 179_000L,
                durationMs = 180_000L,
                crossfadeSeconds = 0,
                fadeInActive = true,
            ),
            0.001f,
        )

        // Fade-out decreases monotonically approaching durationMs
        val g1 = CrossfadeMath.computeGain(175_000L, 180_000L, crossfadeSeconds = 6, fadeInActive = false)
        val g2 = CrossfadeMath.computeGain(178_000L, 180_000L, crossfadeSeconds = 6, fadeInActive = false)
        val g3 = CrossfadeMath.computeGain(179_900L, 180_000L, crossfadeSeconds = 6, fadeInActive = false)
        assertTrue(g1 in 0.5f..0.99f)
        assertTrue(g1 > g2 && g2 > g3)

        // Fade-in rises monotonically after auto transition
        val f1 = CrossfadeMath.computeGain(200L, 180_000L, crossfadeSeconds = 6, fadeInActive = true)
        val f2 = CrossfadeMath.computeGain(1_500L, 180_000L, crossfadeSeconds = 6, fadeInActive = true)
        val f3 = CrossfadeMath.computeGain(5_000L, 180_000L, crossfadeSeconds = 6, fadeInActive = true)
        assertTrue(f1 < f2 && f2 <= f3)
        assertEquals(1f, f3, 0.001f)
    }
}
