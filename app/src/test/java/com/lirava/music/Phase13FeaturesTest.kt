package com.lirava.music

import com.lirava.music.data.hires.JioSaavnClient
import com.lirava.music.data.hires.OpenSubsonicClient
import com.lirava.music.data.lyrics.LyricLine
import com.lirava.music.data.lyrics.LyricsParser
import com.lirava.music.model.AudioQualityPreset
import com.lirava.music.model.AudioSettings
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.playback.NetworkQualityMonitor
import com.lirava.music.playback.NetworkTransportType
import com.lirava.music.playback.StreamQualityRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase13FeaturesTest {

    @Test
    fun networkQualityMonitorAppliesWifiVsCellularPresets() {
        assertEquals(
            AudioQualityPreset.HI_RES_LOSSLESS,
            NetworkQualityMonitor.selectPresetForTransport(
                transport = NetworkTransportType.WIFI,
                wifiQuality = AudioQualityPreset.HI_RES_LOSSLESS,
                cellularQuality = AudioQualityPreset.HIGH_EFFICIENCY,
            ),
        )
        assertEquals(
            AudioQualityPreset.HIGH_EFFICIENCY,
            NetworkQualityMonitor.selectPresetForTransport(
                transport = NetworkTransportType.CELLULAR,
                wifiQuality = AudioQualityPreset.HI_RES_LOSSLESS,
                cellularQuality = AudioQualityPreset.HIGH_EFFICIENCY,
            ),
        )
    }

    @Test
    fun jioSaavnAndOpenSubsonicUrlsAdaptByQualityPreset() {
        val rawSaavn = "https://aac.saavncdn.com/123/abc_320.mp4"
        assertEquals(
            "https://aac.saavncdn.com/123/abc_96.mp4",
            JioSaavnClient.adaptStreamUrlForQuality(rawSaavn, AudioQualityPreset.HIGH_EFFICIENCY),
        )
        assertEquals(
            "https://aac.saavncdn.com/123/abc_320.mp4",
            JioSaavnClient.adaptStreamUrlForQuality("https://aac.saavncdn.com/123/abc_96.mp4", AudioQualityPreset.LOSSLESS),
        )

        val rawSub = "https://music.example.com/rest/stream.view?u=a&t=b&s=c&v=1.16.1&c=Lirava&f=json&id=99&format=raw"
        val lowSub = OpenSubsonicClient.adaptStreamUrlForQuality(rawSub, AudioQualityPreset.HIGH_EFFICIENCY)
        assertTrue(lowSub.contains("maxBitRate=128"))
        assertTrue(lowSub.contains("format=mp3"))

        val highSub = OpenSubsonicClient.adaptStreamUrlForQuality(rawSub, AudioQualityPreset.HIGH_QUALITY)
        assertTrue(highSub.contains("maxBitRate=320"))
        assertTrue(highSub.contains("format=mp3"))

        val losslessSub = OpenSubsonicClient.adaptStreamUrlForQuality(lowSub, AudioQualityPreset.HI_RES_LOSSLESS)
        assertTrue(losslessSub.contains("format=raw"))
        assertFalse(losslessSub.contains("maxBitRate"))
    }

    @Test
    fun strictTrackMatchRejectsNightcoreCoverAndDurationMismatch() {
        val exact = Track(
            id = "jiosaavn:1",
            title = "Blinding Lights",
            artist = "The Weeknd",
            album = "After Hours",
            durationMs = 200_000L,
            contentUri = "https://aac.saavncdn.com/1_320.mp4",
            source = TrackSource.HIRES_ONLINE,
        )
        assertTrue(StreamQualityRouter.isStrictTrackMatch("Blinding Lights", "The Weeknd", 202_000L, exact))

        val nightcore = exact.copy(id = "jiosaavn:2", title = "Blinding Lights (Nightcore)", artist = "Novacore")
        assertFalse(StreamQualityRouter.isStrictTrackMatch("Blinding Lights", "The Weeknd", 202_000L, nightcore))

        val wrongArtist = exact.copy(id = "jiosaavn:3", artist = "Tribute Band")
        assertFalse(StreamQualityRouter.isStrictTrackMatch("Blinding Lights", "The Weeknd", 202_000L, wrongArtist))

        val wrongDuration = exact.copy(id = "jiosaavn:4", durationMs = 120_000L)
        assertFalse(StreamQualityRouter.isStrictTrackMatch("Blinding Lights", "The Weeknd", 202_000L, wrongDuration))
    }

    @Test
    fun estimateWordTimingsGeneratesMonotonicSpansAndDefaultsIosEmojiOn() {
        val line = LyricLine(
            startMs = 10_000L,
            endMs = 13_200L,
            text = "Ooh I'm blinded by the lights",
        )
        val words = LyricsParser.estimateWordTimings(line, nextLineStartMs = 13_000L)
        assertEquals(6, words.size)
        assertEquals(10_000L, words.first().startMs)
        assertEquals(13_000L, words.last().endMs)
        for (i in 0 until words.lastIndex) {
            assertTrue(words[i].endMs <= words[i + 1].startMs)
            assertTrue(words[i].startMs < words[i].endMs)
        }
        assertTrue(AudioSettings().useIosEmoji)
    }
}
