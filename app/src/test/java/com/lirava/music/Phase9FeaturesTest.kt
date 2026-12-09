package com.lirava.music

import com.lirava.music.model.AutoPlayMode
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.playback.SmartQueueEngine
import com.lirava.music.ui.poster.PosterArrangePreset
import com.lirava.music.ui.poster.PosterCardSlot
import com.lirava.music.ui.poster.PosterCardStyle
import com.lirava.music.ui.poster.PosterConfig
import com.lirava.music.ui.poster.PosterPhotoLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase9FeaturesTest {

    private fun track(
        id: String,
        title: String = "Track $id",
        artist: String = "Artist $id",
        genre: String? = null,
        mime: String? = "audio/mpeg",
        sampleRate: Int? = 44_100,
        bitDepth: Int? = null,
        source: TrackSource = TrackSource.LOCAL,
        durationMs: Long = 200_000L,
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        album = "Album",
        durationMs = durationMs,
        contentUri = "file:///$id",
        mimeType = mime,
        sampleRateHz = sampleRate,
        bitDepth = bitDepth,
        source = source,
        genre = genre,
    )

    @Test
    fun smartQueueRanksSameGenreAndHiResFirstCorrectly() {
        val seed = track(id = "seed", artist = "Tulus", genre = "Indonesian Pop")
        val candIndo = track(id = "indo", artist = "Nadin", genre = "Indonesian Pop")
        val candRock = track(id = "rock", artist = "Metallica", genre = "Metal")
        val candHiRes = track(
            id = "hires",
            artist = "Miles",
            genre = "Jazz",
            mime = "audio/flac",
            sampleRate = 192_000,
            bitDepth = 24,
        )

        val genreRanked = SmartQueueEngine.rankCandidates(
            seed = seed,
            candidates = listOf(candRock, candIndo, candHiRes),
            recentIds = emptySet(),
            existingQueueIds = emptySet(),
            mode = AutoPlayMode.SAME_GENRE,
        )
        assertEquals("indo", genreRanked.first().id)

        val hiResRanked = SmartQueueEngine.rankCandidates(
            seed = seed,
            candidates = listOf(candRock, candIndo, candHiRes),
            recentIds = emptySet(),
            existingQueueIds = emptySet(),
            mode = AutoPlayMode.HI_RES_FIRST,
        )
        assertEquals("hires", hiResRanked.first().id)
        assertTrue(
            SmartQueueEngine.rankCandidates(
                seed = seed,
                candidates = listOf(candRock, candIndo),
                recentIds = emptySet(),
                existingQueueIds = emptySet(),
                mode = AutoPlayMode.OFF,
            ).isEmpty(),
        )
    }

    @Test
    fun discoveryModeAvoidsRecentlyPlayedTracks() {
        val seed = track(id = "seed", artist = "Seed Artist", genre = "Pop")
        val recent = track(id = "recent", artist = "Seed Artist", genre = "Pop")
        val fresh = track(id = "fresh", artist = "Fresh Artist", genre = "Pop")

        val ranked = SmartQueueEngine.rankCandidates(
            seed = seed,
            candidates = listOf(recent, fresh),
            recentIds = setOf("recent"),
            existingQueueIds = emptySet(),
            mode = AutoPlayMode.DISCOVERY,
        )
        assertEquals("fresh", ranked.first().id)
    }

    @Test
    fun posterConfigClampsSlotsSupportsAutoArrangeAndPhotoLooks() {
        val t1 = track("1")
        val t2 = track("2")
        val t3 = track("3")
        var cfg = PosterConfig.createInitial(listOf(t1, t2, t3), PosterArrangePreset.DEPTH_WINGS)
        assertEquals(3, cfg.slots.size)

        cfg = cfg.withUpdatedSlot("1") { slot ->
            slot.copy(xFrac = 5f, yFrac = -2f, scale = 9f, rotationDeg = 90f, behindSubject = false)
        }
        val edited = cfg.slots.first { it.track.id == "1" }
        assertEquals(0.90f, edited.xFrac, 1e-4f)
        assertEquals(0.14f, edited.yFrac, 1e-4f)
        assertEquals(1.45f, edited.scale, 1e-4f)
        assertEquals(35f, edited.rotationDeg, 1e-4f)
        assertEquals(false, edited.behindSubject)

        val fan = cfg.withArrangePreset(PosterArrangePreset.FLOATING_FAN)
        assertNotEquals(edited.yFrac, fan.slots.first().yFrac)

        val mono = cfg.withPhotoLook(PosterPhotoLook.MONO_NOIR)
        assertEquals(0f, mono.adjustments.saturation, 1e-4f)
        assertEquals(PosterCardStyle.AUVALYS_GLASS, cfg.cardStyle)
        assertEquals(3, PosterCardStyle.entries.size)
    }

    @Test
    fun hiResLiveStreamFormatsAsLiveWhenDurationZero() {
        val live = track("live", source = TrackSource.HIRES_ONLINE, durationMs = 0L)
        assertEquals("LIVE", live.formattedDuration())
        val timed = track("timed", source = TrackSource.HIRES_ONLINE, durationMs = 185_000L)
        assertEquals("3:05", timed.formattedDuration())
    }
}
