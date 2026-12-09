package com.lirava.music

import com.lirava.music.data.lyrics.LyricLine
import com.lirava.music.data.lyrics.LyricsDocument
import com.lirava.music.data.lyrics.LyricsSyncKind
import com.lirava.music.ui.poster.BestPartDetector
import com.lirava.music.ui.poster.BestPartResult
import com.lirava.music.ui.poster.BestPartSource
import com.lirava.music.ui.poster.PosterRenderer
import com.lirava.music.ui.poster.PosterVideoExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Phase18BestPartAndSmoothVideoTest {

    @Test
    fun extendedVideoClipDurationsSupport45sAnd60sWithSafeClamping() {
        assertEquals(45_000L to 45_000L, PosterVideoExporter.computeAudioClipWindow(210_000L, 45_000L, 45))
        assertEquals(150_000L to 60_000L, PosterVideoExporter.computeAudioClipWindow(210_000L, 180_000L, 60))
        // Track shorter than requested 60s clamps cleanly to track duration and starts at 0
        assertEquals(0L to 42_000L, PosterVideoExporter.computeAudioClipWindow(42_000L, 15_000L, 60))
        // 95s is supported directly under MAX_CLIP_DURATION_SEC (120s), while 180s clamps to 120s
        assertEquals(20_000L to 95_000L, PosterVideoExporter.computeAudioClipWindow(240_000L, 20_000L, 95))
        assertEquals(120_000L to 120_000L, PosterVideoExporter.computeAudioClipWindow(240_000L, 180_000L, 180))
    }

    @Test
    fun continuousCardMotionEliminatesLoopBoundarySnapBack() {
        for (idx in 0..3) {
            val atStart = PosterRenderer.computeContinuousCardMotion(0f, idx, animateMotion = true)
            val atWrap = PosterRenderer.computeContinuousCardMotion(1f, idx, animateMotion = true)
            assertTrue("floatY jumped at loop wrap for idx=$idx", abs(atStart.first - atWrap.first) < 1e-4f)
            assertTrue("floatTilt jumped at loop wrap for idx=$idx", abs(atStart.second - atWrap.second) < 1e-4f)

            val staticPose = PosterRenderer.computeContinuousCardMotion(0.5f, idx, animateMotion = false)
            assertEquals(0f, staticPose.first, 1e-6f)
            assertEquals(0f, staticPose.second, 1e-6f)
        }
    }

    @Test
    fun audioEnergyDetectorFindsChorusDropWindowOverQuietVerse() {
        val totalSec = 200
        val energy = FloatArray(totalSec) { sec ->
            when {
                sec in 64..92 -> 0.94f // High-energy chorus drop
                sec in 130..150 -> 0.80f // Second smaller chorus
                sec < 20 -> 0.12f
                else -> 0.30f
            }
        }
        val best = BestPartDetector.findBestPartWindowMs(
            energyPerSec = energy,
            clipDurationSec = 20,
            trackDurationMs = totalSec * 1000L,
        )
        assertEquals(BestPartSource.AUDIO_ENERGY_PEAK, best.source)
        assertTrue(
            "Expected Best Part near 62s-68s chorus drop, got ${best.startMs}ms",
            best.startMs in 60_000L..70_000L,
        )
    }

    @Test
    fun syncedLyricsChorusDetectorFindsRepeatedChorusAndSkipsPlainLyrics() {
        val lines = listOf(
            LyricLine(6_000L, 12_000L, "Walking down an empty avenue tonight"),
            LyricLine(14_000L, 20_000L, "Streetlights fading in the pouring rain"),
            LyricLine(48_000L, 54_000L, "Hold onto the light before it disappears"),
            LyricLine(55_000L, 62_000L, "We were dancing under silver skies"),
            LyricLine(85_000L, 92_000L, "Quiet bridge while everything slows down"),
            LyricLine(112_000L, 118_000L, "Hold onto the light before it disappears!"),
            LyricLine(119_000L, 126_000L, "We were dancing under silver skies"),
        )
        val syncedDoc = LyricsDocument(
            providerName = "LRCLIB",
            syncKind = LyricsSyncKind.LINE_SYNCED,
            lines = lines,
        )
        val plainDoc = syncedDoc.copy(syncKind = LyricsSyncKind.PLAIN)

        assertNull(BestPartDetector.detectChorusFromLyrics(plainDoc, 20, 180_000L))

        val res = BestPartDetector.detectChorusFromLyrics(syncedDoc, 20, 180_000L)
        assertEquals(48_000L, res?.startMs)
        assertEquals(BestPartSource.LYRICS_CHORUS, res?.source)
        assertEquals("Hold onto the light before it disappears", res?.previewLine)
    }

    @Test
    fun combineAudioAndLyricsSnapsToChorusWhenAlignedAndFallsBackCleanly() {
        val audioPeak = BestPartResult(52_000L, 20_000L, BestPartSource.AUDIO_ENERGY_PEAK, 0.88f)
        val lyricChorus = BestPartResult(48_000L, 20_000L, BestPartSource.LYRICS_CHORUS, 0.85f, "Chorus line")

        val combined = BestPartDetector.combineAudioAndLyricsBestPart(audioPeak, lyricChorus, 20, 180_000L)
        assertEquals(BestPartSource.AUDIO_CHORUS_SYNC, combined.source)
        assertEquals(48_000L, combined.startMs)
        assertEquals("Chorus line", combined.previewLine)

        val fallback = BestPartDetector.combineAudioAndLyricsBestPart(null, null, 30, 200_000L)
        assertEquals(BestPartSource.STRUCTURAL_FALLBACK, fallback.source)
        assertEquals(58_000L, fallback.startMs)
        assertEquals(30_000L, fallback.durationMs)
    }
}
