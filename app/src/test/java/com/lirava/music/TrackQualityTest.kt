package com.lirava.music

import com.lirava.music.model.AudioQualityTier
import com.lirava.music.model.Track
import com.lirava.music.model.formatDurationMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackQualityTest {

    @Test
    fun `classifies hi-res lossless FLAC above 48kHz`() {
        val track = Track(
            id = "1",
            title = "Moonlight",
            artist = "Lumen",
            album = "Nocturne",
            durationMs = 245_000L,
            contentUri = "content://media/external/audio/media/1",
            mimeType = "audio/flac",
            sampleRateHz = 96_000,
            bitDepth = 24,
        )

        assertEquals("FLAC", track.codecLabel)
        assertTrue(track.isLosslessCodec)
        assertEquals(AudioQualityTier.HI_RES_LOSSLESS, track.qualityTier)
        assertEquals("FLAC · 24-bit · 96 kHz", track.audioSpecSummary())
    }

    @Test
    fun `classifies CD quality lossless FLAC at 44_1 kHz`() {
        val track = Track(
            id = "2",
            title = "Rain",
            artist = "Echo",
            album = "Glass",
            durationMs = 180_000L,
            contentUri = "file:///music/rain.flac",
            mimeType = "audio/flac",
            sampleRateHz = 44_100,
            bitDepth = 16,
        )

        assertEquals(AudioQualityTier.LOSSLESS, track.qualityTier)
        assertEquals("FLAC · 16-bit · 44.1 kHz", track.audioSpecSummary())
    }

    @Test
    fun `classifies high-bitrate lossy vs standard lossy`() {
        val high = Track(
            id = "3",
            title = "Pulse",
            artist = "Synth",
            album = "Neon",
            durationMs = 200_000L,
            contentUri = "file:///music/pulse.m4a",
            mimeType = "audio/mp4a-latm",
            bitrateKbps = 256,
        )
        val standard = high.copy(id = "4", mimeType = "audio/mpeg", bitrateKbps = 128)

        assertFalse(high.isLosslessCodec)
        assertEquals("AAC", high.codecLabel)
        assertEquals(AudioQualityTier.HIGH, high.qualityTier)
        assertEquals("AAC · 256 kbps", high.audioSpecSummary())

        assertEquals("MP3", standard.codecLabel)
        assertEquals(AudioQualityTier.STANDARD, standard.qualityTier)
        assertEquals("MP3 · 128 kbps", standard.audioSpecSummary())
    }

    @Test
    fun `formats durations accurately for minutes and hours`() {
        assertEquals("0:00", formatDurationMs(-500L))
        assertEquals("3:05", formatDurationMs(185_000L))
        assertEquals("1:02:09", formatDurationMs(3_729_000L))
    }
}
