package com.lirava.music

import com.lirava.music.data.lyrics.LyricLine
import com.lirava.music.data.lyrics.LyricsDocument
import com.lirava.music.data.lyrics.LyricsSyncKind
import com.lirava.music.model.Track
import com.lirava.music.ui.poster.BestPartDetector
import com.lirava.music.ui.poster.BestPartSource
import com.lirava.music.ui.poster.HeatmapMarker
import com.lirava.music.ui.poster.PosterCardSlot
import com.lirava.music.ui.poster.PosterCardStyle
import com.lirava.music.ui.poster.PosterConfig
import com.lirava.music.ui.poster.PosterRenderer
import com.lirava.music.ui.poster.PosterVideoExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase19BitChordBestPartAndFastExportTest {

    private fun track(id: String, title: String, durMs: Long = 210_000L) = Track(
        id = id,
        title = title,
        artist = "Artist $id",
        album = "Album",
        durationMs = durMs,
        contentUri = "ytmusic://$id",
    )

    @Test
    fun multiSongPosterConfigSelectsAndFallsBackAudioTrackCleanly() {
        val t1 = track("vidOne111", "Opening Song")
        val t2 = track("vidTwo222", "Selected Poster Track")
        val t3 = track("vidThree3", "Third Card")

        val initial = PosterConfig.createInitial(listOf(t1, t2, t3))
        assertEquals(t1.id, initial.resolveAudioTrack()?.id)

        val chosen = initial.copy(audioTrackId = t2.id, audioStartMs = 45_000L)
        assertEquals(t2.id, chosen.resolveAudioTrack()?.id)

        // Removing the chosen audio track resets gracefully to the first remaining card
        val afterRemove = chosen.withRemovedTrack(t2.id)
        assertEquals(t1.id, afterRemove.resolveAudioTrack()?.id)
        assertEquals(0L, afterRemove.audioStartMs)
    }

    @Test
    fun clipWindowSupportsUpTo2MinutesAndClampsAbove120s() {
        assertEquals(30_000L to 90_000L, PosterVideoExporter.computeAudioClipWindow(220_000L, 30_000L, 90))
        assertEquals(60_000L to 120_000L, PosterVideoExporter.computeAudioClipWindow(220_000L, 60_000L, 120))
        assertEquals(100_000L to 120_000L, PosterVideoExporter.computeAudioClipWindow(220_000L, 150_000L, 180))
    }

    @Test
    fun heatmapParserHandlesClassicAndModernYouTubeSchemas() {
        val classicJson = """
            {
              "playerOverlays": {
                "playerOverlayRenderer": {
                  "decoratedPlayerBarRenderer": {
                    "decoratedPlayerBarRenderer": {
                      "playerBar": {
                        "multiMarkersPlayerBarRenderer": {
                          "markersMap": [{
                            "key": "HEATSEEKER",
                            "value": {
                              "heatmapRenderer": {
                                "heatMarkers": [
                                  {"heatMarkerRenderer": {"timeRangeStartMillis": 0, "markerDurationMillis": 2500, "heatMarkerIntensityScoreNormalized": 1.0}},
                                  {"heatMarkerRenderer": {"timeRangeStartMillis": 58000, "markerDurationMillis": 2500, "heatMarkerIntensityScoreNormalized": 0.94}}
                                ]
                              }
                            }
                          }]
                        }
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent()
        val classicParsed = BestPartDetector.parseYouTubeHeatmapMarkers(classicJson)
        assertEquals(2, classicParsed.size)
        assertEquals(58_000L, classicParsed[1].startMs)
        assertEquals(0.94f, classicParsed[1].intensity, 1e-4f)

        val modernJson = """
            {
              "frameworkUpdates": {
                "entityBatchUpdate": {
                  "mutations": [{
                    "payload": {
                      "macroMarkersListEntity": {
                        "markersList": {
                          "markerType": "MARKER_TYPE_HEATMAP",
                          "markers": [
                            {"startMillis": "0", "durationMillis": "3000", "intensityScoreNormalized": 0.99},
                            {"startMillis": "64000", "durationMillis": "3000", "intensityScoreNormalized": 0.91}
                          ]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()
        val modernParsed = BestPartDetector.parseYouTubeHeatmapMarkers(modernJson)
        assertEquals(2, modernParsed.size)
        assertEquals(64_000L, modernParsed[1].startMs)
        assertEquals(0.91f, modernParsed[1].intensity, 1e-4f)
    }

    @Test
    fun heatmapBestPartSkipsZeroArtifactPicksChorusAndSnapsToLyrics() {
        // Synthetic 0:00 spike (intensity 1.0) must be ignored in favor of the real 62s chorus peak
        val markers = listOf(
            HeatmapMarker(0L, 4_000L, 1.0f),
            HeatmapMarker(18_000L, 4_000L, 0.25f),
            HeatmapMarker(36_000L, 4_000L, 0.30f),
            HeatmapMarker(62_000L, 4_000L, 0.95f),
            HeatmapMarker(68_000L, 4_000L, 0.88f),
            HeatmapMarker(110_000L, 4_000L, 0.42f),
        )
        val peak = BestPartDetector.findBestPartFromHeatmap(markers, clipDurationSec = 20, trackDurationMs = 190_000L)
        assertNotNull(peak)
        assertEquals(BestPartSource.MOST_REPLAYED, peak!!.source)
        assertTrue("Expected Best Part near 60s-64s, got ${peak.startMs}ms", peak.startMs in 58_000L..64_000L)

        val lyrics = LyricsDocument(
            providerName = "LRCLIB",
            syncKind = LyricsSyncKind.LINE_SYNCED,
            lines = listOf(
                LyricLine(20_000L, 25_000L, "First verse line"),
                LyricLine(59_200L, 65_000L, "Here comes the iconic chorus"),
                LyricLine(112_000L, 118_000L, "Outro line"),
            ),
        )
        val snapped = BestPartDetector.snapBestPartWithLyrics(peak, lyrics, trackDurationMs = 190_000L)
        assertEquals(BestPartSource.MOST_REPLAYED_CHORUS, snapped.source)
        assertEquals(59_200L, snapped.startMs)
        assertEquals("Here comes the iconic chorus", snapped.previewLine)
    }

    @Test
    fun cardLayerBoundsComputeTightAlignedRegionsWithinCanvas() {
        val slots = listOf(
            PosterCardSlot(track("a", "One"), xFrac = 0.25f, yFrac = 0.34f, scale = 1.0f, behindSubject = true),
            PosterCardSlot(track("b", "Two"), xFrac = 0.76f, yFrac = 0.70f, scale = 0.9f, behindSubject = false),
        )
        val behind = PosterRenderer.computeCardLayerBounds(1080, 1920, slots, PosterCardStyle.AUVALYS_GLASS, behindSubjectFilter = true)
        val front = PosterRenderer.computeCardLayerBounds(1080, 1920, slots, PosterCardStyle.AUVALYS_GLASS, behindSubjectFilter = false)
        assertNotNull(behind)
        assertNotNull(front)
        behind!!
        front!!
        assertEquals(0, behind[0] % 4)
        assertEquals(0, behind[1] % 4)
        assertEquals(0, behind[2] % 4)
        assertEquals(0, behind[3] % 4)
        assertTrue(behind[0] >= 0 && behind[1] >= 0 && behind[2] <= 1080 && behind[3] <= 1920)
        assertTrue(front[0] > behind[0]) // Right-side front card sits rightward of left-side behind card

        val noneFront = PosterRenderer.computeCardLayerBounds(
            1080,
            1920,
            listOf(slots.first()),
            PosterCardStyle.AUVALYS_GLASS,
            behindSubjectFilter = false,
        )
        assertNull(noneFront)
    }
}
