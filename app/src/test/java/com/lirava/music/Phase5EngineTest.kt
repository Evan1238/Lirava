package com.lirava.music

import com.lirava.music.model.AudioSettings
import com.lirava.music.playback.SleepTimerFormat
import com.lirava.music.playback.dsp.AutomixAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase5EngineTest {

    @Test
    fun `automix analyzer detects 120 BPM from synthetic beat train and outro energy drop`() {
        val analyzer = AutomixAnalyzer()
        val sr = 48_000
        val beatIntervalSamples = sr / 2 // 0.5s = 120 BPM
        val impulseLen = sr / 20 // 50ms drum burst per beat

        // Feed 6 seconds of 120 BPM rhythmic pulses
        val totalMainSamples = sr * 6
        for (i in 0 until totalMainSamples) {
            val posInBeat = i % beatIntervalSamples
            val sample = if (posInBeat < impulseLen) 0.7 else 0.015
            analyzer.onSample(sample, sr)
        }

        val midMetrics = analyzer.metrics()
        val bpm = midMetrics.estimatedBpm
        assertNotNull("Expected BPM estimate from synthetic beats", bpm)
        assertTrue("Expected BPM near 120, got $bpm", bpm!! in 110..130)

        val phraseMs = AutomixAnalyzer.computePhraseCrossfadeMs(bpm)
        assertTrue("Phrase crossfade $phraseMs should stay in 3500..9500", phraseMs in 3_500L..9_500L)

        // Feed 3 seconds of quiet outro tail
        for (i in 0 until sr * 3) {
            analyzer.onSample(0.004, sr)
        }
        val outroMetrics = analyzer.metrics()
        assertTrue("Expected low-energy outro detection", outroMetrics.isLowEnergyOutro)
    }

    @Test
    fun `sleep timer formatting and audio settings clamps stay within bounds`() {
        assertEquals("05:00", SleepTimerFormat.formatRemaining(300_000L))
        assertEquals("00:42", SleepTimerFormat.formatRemaining(42_000L))
        assertEquals("1:05:09", SleepTimerFormat.formatRemaining((3600 + 300 + 9) * 1000L))

        assertEquals(0.5f, AudioSettings.clampPlaybackSpeed(0.1f), 0.001f)
        assertEquals(1.25f, AudioSettings.clampPlaybackSpeed(1.25f), 0.001f)
        assertEquals(2.0f, AudioSettings.clampPlaybackSpeed(3.5f), 0.001f)

        assertEquals(-1f, AudioSettings.clampChannelBalance(-2.5f), 0.001f)
        assertEquals(0.35f, AudioSettings.clampChannelBalance(0.35f), 0.001f)
        assertEquals(1f, AudioSettings.clampChannelBalance(2.0f), 0.001f)
    }
}
