package com.lirava.music

import com.lirava.music.data.download.computePlaylistDownloadState
import com.lirava.music.designsystem.icons.AppleSfIcons
import com.lirava.music.model.LiravaChangelog
import com.lirava.music.model.Track
import com.lirava.music.ui.player.mapSingSliderToVocalFocus
import com.lirava.music.ui.player.mapVocalFocusToSingSlider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase25AppleV2LaunchLyricsDownloadTest {

    private fun ytTrack(id: String) = Track(
        id = id,
        title = "Song $id",
        artist = "Artist $id",
        album = "Album",
        durationMs = 200_000L,
        contentUri = "ytmusic://$id",
    )

    private fun localTrack(id: String) = Track(
        id = id,
        title = "Local $id",
        artist = "Local Artist",
        album = "Local Album",
        durationMs = 180_000L,
        contentUri = "content://media/external/audio/$id",
    )

    @Test
    fun computePlaylistDownloadStateTracksProgressAndCompletion() {
        val t1 = ytTrack("yt_1")
        val t2 = ytTrack("yt_2")
        val t3 = localTrack("loc_1")
        val tracks = listOf(t1, t2, t1, t3) // duplicate yt_1 + non-downloadable local track

        val idle = computePlaylistDownloadState(
            tracks = tracks,
            downloadedIds = emptySet(),
            downloadProgress = emptyMap(),
        )
        assertEquals(2, idle.totalDownloadable)
        assertEquals(0, idle.downloadedCount)
        assertEquals(0, idle.activeCount)
        assertFalse(idle.isDownloading)
        assertFalse(idle.isAllDownloaded)
        assertTrue(idle.hasDownloadableTracks)
        assertEquals(0f, idle.aggregateProgress, 0.001f)

        val partial = computePlaylistDownloadState(
            tracks = tracks,
            downloadedIds = setOf("yt_1"),
            downloadProgress = mapOf("yt_2" to 0.5f),
        )
        assertEquals(2, partial.totalDownloadable)
        assertEquals(1, partial.downloadedCount)
        assertEquals(1, partial.activeCount)
        assertTrue(partial.isDownloading)
        assertFalse(partial.isAllDownloaded)
        assertEquals(0.75f, partial.aggregateProgress, 0.001f)

        val done = computePlaylistDownloadState(
            tracks = tracks,
            downloadedIds = setOf("yt_1", "yt_2"),
            downloadProgress = emptyMap(),
        )
        assertEquals(2, done.totalDownloadable)
        assertEquals(2, done.downloadedCount)
        assertFalse(done.isDownloading)
        assertTrue(done.isAllDownloaded)
        assertEquals(1f, done.aggregateProgress, 0.001f)
    }

    @Test
    fun computePlaylistDownloadStateHandlesLocalOnlyCollections() {
        val state = computePlaylistDownloadState(
            tracks = listOf(localTrack("a"), localTrack("b")),
            downloadedIds = emptySet(),
            downloadProgress = emptyMap(),
        )
        assertEquals(0, state.totalDownloadable)
        assertFalse(state.hasDownloadableTracks)
        assertFalse(state.isAllDownloaded)
        assertFalse(state.isDownloading)
    }

    @Test
    fun singVocalSliderRoundTripsDspAttenuationRange() {
        assertEquals(-1f, mapSingSliderToVocalFocus(0f), 0.001f)
        assertEquals(-0.5f, mapSingSliderToVocalFocus(0.5f), 0.001f)
        assertEquals(0f, mapSingSliderToVocalFocus(1f), 0.001f)

        assertEquals(0f, mapVocalFocusToSingSlider(-1f), 0.001f)
        assertEquals(0.5f, mapVocalFocusToSingSlider(-0.5f), 0.001f)
        assertEquals(1f, mapVocalFocusToSingSlider(0f), 0.001f)
    }

    @Test
    fun changelogLatestReleaseIsV240AndIconsCountIs17() {
        val latest = LiravaChangelog.releases.first()
        assertEquals("v2.5.0", latest.version)
        assertTrue(latest.headline.isNotBlank())
        assertTrue(latest.highlights.size >= 4)
        assertTrue(LiravaChangelog.releases.any { it.version == "v2.3.0" })
        assertTrue(LiravaChangelog.releases.any { it.version == "v2.2.0" })
        assertTrue(LiravaChangelog.releases.any { it.version == "v2.1.0" })
        assertTrue(LiravaChangelog.releases.any { it.version == "v2.0.1" })
        assertTrue(LiravaChangelog.releases.any { it.version == "v2.0.0" })
        assertEquals(17, AppleSfIcons.allVectors.size)
    }
}
