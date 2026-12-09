package com.lirava.music

import com.lirava.music.model.AudioSettings
import com.lirava.music.playback.AbLoopState
import com.lirava.music.playback.dsp.LowShelfBiquadFilter
import com.lirava.music.playback.dsp.SpectrumAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class Phase7FeaturesTest {

    @Test
    fun spectrumAnalyzerReturns16BoundedBarsAndResets() {
        val analyzer = SpectrumAnalyzer()
        val rate = 48_000
        // Feed ~1200 frames of 80 Hz + 2.5 kHz sine waves
        for (i in 0 until 1200) {
            val s = 0.4 * sin(2.0 * PI * 80.0 * i / rate) +
                0.35 * sin(2.0 * PI * 2500.0 * i / rate)
            analyzer.onSample(s, rate)
        }
        val bars = analyzer.snapshot()
        assertEquals(SpectrumAnalyzer.BAND_COUNT, bars.size)
        bars.forEach { bar ->
            assertTrue("Bar must be finite and in [0..1], got $bar", bar.isFinite() && bar in 0f..1f)
        }
        assertTrue("Expected audible energy in bars", bars.maxOrNull()!! > 0.05f)

        analyzer.reset()
        val cleared = analyzer.snapshot()
        assertTrue(cleared.all { it == 0f })
    }

    @Test
    fun lowShelfFilterIsUnityOnBypassAndBoostsFiniteAtHighSampleRates() {
        val filter = LowShelfBiquadFilter()
        filter.configure(sampleRateHz = 48_000, gainDb = 0.0)
        assertTrue(filter.isBypass)
        assertEquals(0.42, filter.processSample(0, 0.42), 1e-9)

        for (rate in listOf(48_000, 192_000)) {
            filter.resetState()
            filter.configure(sampleRateHz = rate, cutoffFreqHz = 80.0, gainDb = 6.0)
            assertFalse(filter.isBypass)
            var peakOut = 0.0
            for (i in 0 until (rate / 10)) {
                val input = 0.25 * sin(2.0 * PI * 60.0 * i / rate)
                val out = filter.processSample(0, input)
                assertTrue("Output must remain finite at $rate Hz", out.isFinite())
                if (kotlin.math.abs(out) > peakOut) peakOut = kotlin.math.abs(out)
            }
            assertTrue("Expected low-shelf boost above 0.25 input amplitude at $rate Hz, got $peakOut", peakOut > 0.35)
        }
    }

    @Test
    fun abLoopStateRequiresValidMinSpanAboveHalfSecond() {
        assertFalse(AbLoopState().isActive)
        assertFalse(AbLoopState(pointAMs = 10_000L, pointBMs = null).isActive)
        assertFalse(AbLoopState(pointAMs = 10_000L, pointBMs = 10_400L).isActive)
        assertFalse(AbLoopState(pointAMs = 10_000L, pointBMs = 8_000L).isActive)
        assertTrue(AbLoopState(pointAMs = 10_000L, pointBMs = 15_000L).isActive)
    }

    @Test
    fun audioSettingsClampsBassBoostAndSpatialWidth() {
        assertEquals(0f, AudioSettings.clampBassBoost(-4f), 1e-5f)
        assertEquals(10f, AudioSettings.clampBassBoost(25f), 1e-5f)
        assertEquals(5.5f, AudioSettings.clampBassBoost(5.5f), 1e-5f)

        assertEquals(0f, AudioSettings.clampSpatialWidth(-0.3f), 1e-5f)
        assertEquals(1f, AudioSettings.clampSpatialWidth(1.8f), 1e-5f)
        assertEquals(0.45f, AudioSettings.clampSpatialWidth(0.45f), 1e-5f)
    }
}
