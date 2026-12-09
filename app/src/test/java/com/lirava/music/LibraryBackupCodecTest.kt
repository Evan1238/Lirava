package com.lirava.music

import com.lirava.music.data.db.LibraryBackupCodec
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.model.UserPlaylist
import com.lirava.music.ui.library.LibrarySortOrder
import com.lirava.music.ui.library.sortLibraryTracks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryBackupCodecTest {

    private val sampleA = Track(
        id = "yt:abc123",
        title = "Midnight Reverie",
        artist = "Luna Echo",
        album = "Nocturne",
        albumId = 1L,
        durationMs = 215_000L,
        contentUri = "ytmusic://abc123",
        mimeType = "audio/webm",
        bitrateKbps = 160,
        source = TrackSource.YOUTUBE_MUSIC,
    )

    private val sampleB = Track(
        id = "local:42",
        title = "Amber Waves",
        artist = "Aria",
        album = "Acoustic Sessions",
        albumId = 2L,
        durationMs = 180_000L,
        contentUri = "content://media/external/audio/media/42",
        mimeType = "audio/flac",
        sampleRateHz = 96_000,
        bitDepth = 24,
        source = TrackSource.LOCAL,
    )

    @Test
    fun `backup encode and decode round-trips favorites and playlists cleanly`() {
        val playlists = listOf(
            UserPlaylist(
                id = "pl-1",
                name = "Late Night Mix",
                tracks = listOf(sampleA, sampleB),
                createdAtMs = 1_700_000_000L,
            ),
        )
        val json = LibraryBackupCodec.encode(
            favorites = listOf(sampleA),
            playlists = playlists,
            exportedAtMs = 1_700_000_123L,
        )
        val decoded = LibraryBackupCodec.decode(json)
        assertNotNull(decoded)
        assertEquals(listOf(sampleA), decoded!!.favorites)
        assertEquals(1, decoded.playlists.size)
        assertEquals("Late Night Mix", decoded.playlists[0].name)
        assertEquals(2, decoded.playlists[0].tracks.size)
        assertEquals("audio/flac", decoded.playlists[0].tracks[1].mimeType)

        assertNull(LibraryBackupCodec.decode("{\"unrelated\":true}"))
        assertNull(LibraryBackupCodec.decode("not json"))
    }

    @Test
    fun `library track sorting orders by title, artist, and duration accurately`() {
        val input = listOf(sampleA, sampleB)
        assertEquals(listOf(sampleA, sampleB), sortLibraryTracks(input, LibrarySortOrder.DEFAULT))
        assertEquals(listOf(sampleB, sampleA), sortLibraryTracks(input, LibrarySortOrder.TITLE))
        assertEquals(listOf(sampleB, sampleA), sortLibraryTracks(input, LibrarySortOrder.ARTIST))
        assertEquals(listOf(sampleA, sampleB), sortLibraryTracks(input, LibrarySortOrder.DURATION))
    }
}
