package com.lirava.music

import com.lirava.music.data.download.computeNextChunkRange
import com.lirava.music.data.download.isTrackDownloadable
import com.lirava.music.data.download.parseContentRangeTotal
import com.lirava.music.data.download.shouldInvalidateStreamOnHttpCode
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.playback.CrossfadeMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomixAndDownloadResilienceTest {

    @Test
    fun dualDeckMixPreservesConstantPowerAndAppliesBassCutOnlyInAutomix() {
        val samples = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        var prevOut = 2f
        var prevIn = -1f
        for (p in samples) {
            val djMix = CrossfadeMath.computeDualDeckMix(p, automixEnabled = true)
            val power = djMix.outgoingGain * djMix.outgoingGain + djMix.incomingGain * djMix.incomingGain
            assertEquals(1f, power, 0.002f)
            assertTrue(djMix.outgoingGain <= prevOut)
            assertTrue(djMix.incomingGain >= prevIn)
            prevOut = djMix.outgoingGain
            prevIn = djMix.incomingGain

            val plainMix = CrossfadeMath.computeDualDeckMix(p, automixEnabled = false)
            assertEquals(0f, plainMix.outgoingBassCut, 0.0001f)
            assertEquals(0f, plainMix.incomingBassDuck, 0.0001f)
        }
        val startDj = CrossfadeMath.computeDualDeckMix(0.05f, automixEnabled = true)
        val midDj = CrossfadeMath.computeDualDeckMix(0.5f, automixEnabled = true)
        val endDj = CrossfadeMath.computeDualDeckMix(0.95f, automixEnabled = true)
        assertEquals(0.5f, midDj.outgoingBassCut, 0.001f)
        assertTrue(startDj.incomingBassDuck > midDj.incomingBassDuck)
        assertEquals(0f, endDj.incomingBassDuck, 0.001f)
    }

    @Test
    fun tempoGlideMatchesNearbyAndHalfDoubleBpmsAndReturnsToBaseSpeed() {
        // 124 BPM outgoing -> 120 BPM incoming (+3.33% shift) glides back to 1.0x
        val startSpeed = CrossfadeMath.computeTempoGlideSpeed(124, 120, progress = 0f, baseSpeed = 1.0f)
        val midSpeed = CrossfadeMath.computeTempoGlideSpeed(124, 120, progress = 0.5f, baseSpeed = 1.0f)
        val endSpeed = CrossfadeMath.computeTempoGlideSpeed(124, 120, progress = 1f, baseSpeed = 1.0f)
        assertTrue(startSpeed > 1.02f && startSpeed <= 1.06f)
        assertTrue(midSpeed in 1.01f..startSpeed)
        assertEquals(1.0f, endSpeed, 0.001f)

        // Half/double-time match (140 BPM -> 72 BPM -> 140/144 ≈ 0.972)
        val doubleTimeStart = CrossfadeMath.computeTempoGlideSpeed(140, 72, progress = 0f, baseSpeed = 1.0f)
        assertTrue(doubleTimeStart in 0.94f..0.99f)

        // Too far apart (90 BPM -> 130 BPM) leaves base speed untouched
        assertEquals(1.0f, CrossfadeMath.computeTempoGlideSpeed(90, 130, progress = 0f, baseSpeed = 1.0f), 0.001f)
        assertEquals(1.25f, CrossfadeMath.computeTempoGlideSpeed(null, 120, progress = 0f, baseSpeed = 1.25f), 0.001f)
    }

    @Test
    fun downloadRangeAndContentRangeHelpersWorkCorrectly() {
        assertEquals(4_194_304L, parseContentRangeTotal("bytes 0-524287/4194304"))
        assertEquals(-1L, parseContentRangeTotal("bytes 0-524287/*"))
        assertEquals(-1L, parseContentRangeTotal(null))

        assertEquals(0L to 524_287L, computeNextChunkRange(0L, -1L, 524_288L))
        assertEquals(524_288L to 999_999L, computeNextChunkRange(524_288L, 1_000_000L, 524_288L))

        assertTrue(shouldInvalidateStreamOnHttpCode(403))
        assertTrue(shouldInvalidateStreamOnHttpCode(410))
        assertTrue(shouldInvalidateStreamOnHttpCode(429))
        assertTrue(shouldInvalidateStreamOnHttpCode(503))
        assertFalse(shouldInvalidateStreamOnHttpCode(206))
    }

    @Test
    fun isTrackDownloadableAllowsYtAndOnlineAudioAndRejectsLocalAndRadio() {
        val yt = Track("yt:abc", "Song", "Artist", "Album", durationMs = 200_000L, contentUri = "ytmusic://abc", source = TrackSource.YOUTUBE_MUSIC)
        val online = Track("jio:1", "Song", "Artist", "Album", durationMs = 200_000L, contentUri = "https://cdn.example.com/a.m4a", source = TrackSource.HIRES_ONLINE)
        val radio = Track("radio:rp", "Radio", "RP", "Live", durationMs = 0L, contentUri = "https://stream.radioparadise.com/flac", source = TrackSource.HIRES_ONLINE)
        val local = Track("loc:1", "Local", "Artist", "Album", durationMs = 180_000L, contentUri = "content://media/external/audio/1", source = TrackSource.LOCAL)

        assertTrue(isTrackDownloadable(yt))
        assertTrue(isTrackDownloadable(online))
        assertFalse(isTrackDownloadable(radio))
        assertFalse(isTrackDownloadable(local))
    }
}
