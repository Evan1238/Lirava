package com.lirava.music

import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.playback.UpNextQueueBuilder
import com.lirava.music.ui.poster.PosterAspectRatio
import com.lirava.music.ui.poster.PosterRenderer
import com.lirava.music.ui.poster.PosterVideoExporter
import com.lirava.music.ui.poster.SubjectCutoutEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase15BugfixTest {

    @Test
    fun posterCardTimestampsNeverCrashOnShortOrZeroDurationTracks() {
        assertEquals("1:07" to "-2:38", PosterRenderer.computeCardTimestamps(0L, 0.30f))
        assertEquals("0:02" to "-0:03", PosterRenderer.computeCardTimestamps(5_000L, 0.50f))
        assertEquals("0:05" to "-0:10", PosterRenderer.computeCardTimestamps(15_000L, 0.36f))
        assertEquals("1:45" to "-1:55", PosterRenderer.computeCardTimestamps(220_000L, 0.48f))
    }

    @Test
    fun videoOutputSpecAlignsAllAspectRatiosTo16Pixels() {
        PosterAspectRatio.entries.forEach { ratio ->
            val fhd = PosterVideoExporter.computeVideoOutputSpec(ratio, maxWidthPx = 1080)
            assertEquals(0, fhd.widthPx % 16)
            assertEquals(0, fhd.heightPx % 16)
            assertTrue(fhd.widthPx >= 1072)
            assertEquals(10_000_000, fhd.bitrateBps)

            val hd = PosterVideoExporter.computeVideoOutputSpec(ratio, maxWidthPx = 720)
            assertEquals(0, hd.widthPx % 16)
            assertEquals(0, hd.heightPx % 16)
            assertEquals(6_000_000, hd.bitrateBps)
        }
    }

    @Test
    fun clampAacEncoderConfigDownsamplesHiResRatesSafely() {
        val c44 = PosterVideoExporter.clampAacEncoderConfig(44_100, 2)
        assertEquals(44_100, c44.sampleRateHz)
        assertEquals(2, c44.channelCount)
        assertEquals(1, c44.downsampleFactor)

        val c48 = PosterVideoExporter.clampAacEncoderConfig(48_000, 1)
        assertEquals(48_000, c48.sampleRateHz)
        assertEquals(1, c48.channelCount)
        assertEquals(1, c48.downsampleFactor)

        val c96 = PosterVideoExporter.clampAacEncoderConfig(96_000, 6)
        assertEquals(48_000, c96.sampleRateHz)
        assertEquals(2, c96.channelCount)
        assertEquals(2, c96.downsampleFactor)

        val c192 = PosterVideoExporter.clampAacEncoderConfig(192_000, 2)
        assertEquals(48_000, c192.sampleRateHz)
        assertEquals(2, c192.channelCount)
        assertEquals(4, c192.downsampleFactor)
    }

    @Test
    fun computeUserQueueInsertIndexPlacesUserTracksBeforeUpcomingAutoplay() {
        val t0 = sampleTrack("t0")
        val u1 = sampleTrack("u1")
        val a1 = sampleTrack("a1")
        val a2 = sampleTrack("a2")

        // Past autoplay track before currentIndex must be ignored; inserts right before upcoming a2
        assertEquals(
            3,
            UpNextQueueBuilder.computeUserQueueInsertIndex(
                queue = listOf(a1, t0, u1, a2),
                currentIndex = 1,
                autoplayTrackIds = setOf("a1", "a2"),
            ),
        )
        // Appends at end when no upcoming autoplay tracks exist
        assertEquals(
            2,
            UpNextQueueBuilder.computeUserQueueInsertIndex(
                queue = listOf(t0, u1),
                currentIndex = 0,
                autoplayTrackIds = setOf("a1"),
            ),
        )
    }

    @Test
    fun highResArtworkUpgradeTransformsYtAndJioSaavnThumbnails() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc123=w1200-h1200-l90-rj",
            SubjectCutoutEngine.upgradeArtworkUrlForHighRes(
                "https://lh3.googleusercontent.com/abc123=w544-h544-l90-rj",
            ),
        )
        assertEquals(
            "https://c.saavncdn.com/999/cover-500x500.jpg",
            SubjectCutoutEngine.upgradeArtworkUrlForHighRes(
                "https://c.saavncdn.com/999/cover-150x150.jpg",
            ),
        )
    }

    private fun sampleTrack(id: String) = Track(
        id = id,
        title = "Song $id",
        artist = "Artist $id",
        album = "Album",
        durationMs = 180_000L,
        contentUri = "ytmusic://$id",
        source = TrackSource.YOUTUBE_MUSIC,
    )
}
