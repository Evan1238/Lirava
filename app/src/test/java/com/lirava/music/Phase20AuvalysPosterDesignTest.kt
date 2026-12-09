package com.lirava.music

import com.lirava.music.model.Track
import com.lirava.music.ui.poster.PosterArrangePreset
import com.lirava.music.ui.poster.PosterAspectRatio
import com.lirava.music.ui.poster.PosterBackgroundStyle
import com.lirava.music.ui.poster.PosterCardTheme
import com.lirava.music.ui.poster.PosterConfig
import com.lirava.music.ui.poster.PosterGlassPreset
import com.lirava.music.ui.poster.PosterLookPreset
import com.lirava.music.ui.poster.PosterRenderer
import com.lirava.music.ui.poster.PosterStickerItem
import com.lirava.music.ui.poster.PosterStickerKind
import com.lirava.music.ui.poster.PosterTextItem
import com.lirava.music.ui.poster.PosterTextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase20AuvalysPosterDesignTest {

    private fun track(id: String, title: String) = Track(
        id = id,
        title = title,
        artist = "Artist $id",
        album = "Album",
        durationMs = 200_000L,
        contentUri = "ytmusic://$id",
    )

    @Test
    fun allSixAuvalysAspectRatiosProduceExpectedQhdDimensions() {
        assertEquals(6, PosterAspectRatio.entries.size)
        assertEquals(1440 to 2560, PosterRenderer.photoExportDimensions(PosterAspectRatio.STORY_9_16))
        assertEquals(1440 to 1800, PosterRenderer.photoExportDimensions(PosterAspectRatio.FEED_4_5))
        assertEquals(1440 to 1440, PosterRenderer.photoExportDimensions(PosterAspectRatio.SQUARE_1_1))
        assertEquals(1440 to 1920, PosterRenderer.photoExportDimensions(PosterAspectRatio.PORTRAIT_3_4))
        assertEquals(1440 to 2160, PosterRenderer.photoExportDimensions(PosterAspectRatio.PHOTO_2_3))
        assertEquals(2560 to 1440, PosterRenderer.photoExportDimensions(PosterAspectRatio.YOUTUBE_16_9))
    }

    @Test
    fun allSixAuvalysArrangePresetsLayOutUpToFiveTracksBounded() {
        val tracks = (1..5).map { idx -> track("t$idx", "Track $idx") }
        assertEquals(6, PosterArrangePreset.entries.size)

        PosterArrangePreset.entries.forEach { preset ->
            val slots = PosterConfig.buildSlotsForPreset(tracks, preset)
            assertEquals("Expected 5 slots for $preset", 5, slots.size)
            slots.forEach { slot ->
                assertTrue("xFrac out of bounds for $preset: ${slot.xFrac}", slot.xFrac in 0.05f..0.95f)
                assertTrue("yFrac out of bounds for $preset: ${slot.yFrac}", slot.yFrac in 0.05f..0.95f)
                assertTrue("scale out of bounds for $preset: ${slot.scale}", slot.scale in 0.45f..1.65f)
            }
        }
    }

    @Test
    fun glassPresetsAndLookPresetsMapCleanly() {
        val base = PosterConfig.createInitial(listOf(track("a1", "One")))

        val milk = base.withGlassPreset(PosterGlassPreset.MILK)
        assertEquals(PosterGlassPreset.MILK, milk.glass.preset)
        assertEquals(PosterCardTheme.FROST_LIGHT, milk.cardTheme)

        val smoked = base.withGlassPreset(PosterGlassPreset.SMOKED)
        assertEquals(PosterCardTheme.DARK_GLASS, smoked.cardTheme)

        val dark = base.withGlassPreset(PosterGlassPreset.DARK)
        assertEquals(PosterCardTheme.SOLID_GRAPHITE, dark.cardTheme)

        PosterLookPreset.entries.forEach { lookPreset ->
            val updated = base.withLookPreset(lookPreset)
            assertEquals(lookPreset.toLook().keyLight, updated.look.keyLight, 0.001f)
            assertNotNull(updated.look.grade)
        }
    }

    @Test
    fun shuffleDesignPreservesTracksAndAudioTrackSelection() {
        val tracks = listOf(track("s1", "First"), track("s2", "Second"), track("s3", "Third"))
        val initial = PosterConfig.createInitial(tracks).copy(audioTrackId = "s2")
        val shuffled = initial.withShuffledDesign(seed = 42L)

        assertEquals(3, shuffled.tracks.size)
        assertEquals(3, shuffled.slots.size)
        assertEquals("s2", shuffled.audioTrackId)
        assertEquals("s2", shuffled.resolveAudioTrack()?.id)
        assertTrue(shuffled.arrangePreset != initial.arrangePreset)
    }

    @Test
    fun textAndStickerOverlaysRespectCapsAndClamping() {
        var cfg = PosterConfig.createInitial(listOf(track("x1", "Song")))

        repeat(10) { i ->
            cfg = cfg.withAddedText(
                PosterTextItem(
                    uid = "txt_$i",
                    text = "Note $i",
                    style = PosterTextStyle.HIGHLIGHT,
                    xFrac = 1.5f,
                    yFrac = -0.2f,
                    size = 4.0f,
                ),
            )
        }
        assertEquals(PosterTextItem.MAX_TEXTS, cfg.texts.size)
        assertTrue(cfg.texts.first().xFrac <= 0.96f)
        assertTrue(cfg.texts.first().yFrac >= 0.04f)
        assertTrue(cfg.texts.first().size <= 2.2f)

        cfg = cfg.withUpdatedText("txt_0") { it.copy(text = "Edited") }
        assertEquals("Edited", cfg.texts.first { it.uid == "txt_0" }.text)
        cfg = cfg.withRemovedText("txt_0")
        assertEquals(PosterTextItem.MAX_TEXTS - 1, cfg.texts.size)

        repeat(35) { i ->
            cfg = cfg.withAddedSticker(
                PosterStickerItem(
                    uid = "stk_$i",
                    kind = PosterStickerKind.SPARKLE,
                    size = 5.0f,
                ),
            )
        }
        assertEquals(PosterStickerItem.MAX_STICKERS, cfg.stickers.size)
        assertTrue(cfg.stickers.first().size <= 2.4f)
        cfg = cfg.withRemovedSticker("stk_0")
        assertEquals(PosterStickerItem.MAX_STICKERS - 1, cfg.stickers.size)

        // Background styles all exist
        assertEquals(4, PosterBackgroundStyle.entries.size)
    }
}
