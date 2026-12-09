package com.lirava.music

import com.lirava.music.model.Track
import com.lirava.music.ui.library.LibrarySortOrder
import com.lirava.music.ui.library.sortLibraryTracks
import com.lirava.music.ui.poster.PosterVideoExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase17PosterExtractorAndQualityTest {

    @Test
    fun `isRecognizedAudioContainer accepts valid audio headers and rejects html hls json`() {
        // MP4 / M4A ftyp header
        val mp4Header = byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'M'.code.toByte(), '4'.code.toByte(), 'A'.code.toByte(), ' '.code.toByte())
        assertTrue(PosterVideoExporter.isRecognizedAudioContainer(mp4Header))

        // WebM EBML header
        val webmHeader = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x9F.toByte(), 0x42, 0x86.toByte(), 0x81.toByte(), 1, 0, 0, 0)
        assertTrue(PosterVideoExporter.isRecognizedAudioContainer(webmHeader))

        // FLAC, OGG, WAV, ID3, ADTS sync
        assertTrue(PosterVideoExporter.isRecognizedAudioContainer("fLaC\u0000\u0000\u0000\u0022\u0010\u0000\u0010\u0000".toByteArray()))
        assertTrue(PosterVideoExporter.isRecognizedAudioContainer("OggS\u0000\u0002\u0000\u0000\u0000\u0000\u0000\u0000".toByteArray()))
        assertTrue(PosterVideoExporter.isRecognizedAudioContainer("RIFF\u0024\u0000\u0000\u0000WAVE".toByteArray()))
        assertTrue(PosterVideoExporter.isRecognizedAudioContainer("ID3\u0004\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000".toByteArray()))
        val adtsHeader = ByteArray(16).also {
            it[0] = 0xFF.toByte()
            it[1] = 0xF1.toByte()
        }
        assertTrue(PosterVideoExporter.isRecognizedAudioContainer(adtsHeader))

        // Corrupt / non-audio payloads that trigger MediaExtractor failure
        assertFalse(PosterVideoExporter.isRecognizedAudioContainer("<html><body>403 Forbidden</body></html>".toByteArray()))
        assertFalse(PosterVideoExporter.isRecognizedAudioContainer("<!DOCTYPE html><html></html>".toByteArray()))
        assertFalse(PosterVideoExporter.isRecognizedAudioContainer("#EXTM3U\n#EXT-X-VERSION:3".toByteArray()))
        assertFalse(PosterVideoExporter.isRecognizedAudioContainer("{\"error\":\"expired_url\"}".toByteArray()))
        assertFalse(PosterVideoExporter.isRecognizedAudioContainer(ByteArray(6)))
    }

    @Test
    fun `nextMonotonicPtsUs enforces strictly non-decreasing timestamps`() {
        assertEquals(0L, PosterVideoExporter.nextMonotonicPtsUs(-500L, -1L))
        assertEquals(42_000L, PosterVideoExporter.nextMonotonicPtsUs(42_000L, -1L))
        assertEquals(42_001L, PosterVideoExporter.nextMonotonicPtsUs(42_000L, 42_000L))
        assertEquals(42_001L, PosterVideoExporter.nextMonotonicPtsUs(10_000L, 42_000L))
        assertEquals(50_000L, PosterVideoExporter.nextMonotonicPtsUs(50_000L, 42_001L))
    }

    @Test
    fun `sortLibraryTracks orders correctly across title artist and duration`() {
        val t1 = Track(id = "1", title = "Zeta", artist = "Beta", album = "A", durationMs = 120_000L, contentUri = "file:///1.flac")
        val t2 = Track(id = "2", title = "Alpha", artist = "Gamma", album = "B", durationMs = 300_000L, contentUri = "file:///2.flac")
        val t3 = Track(id = "3", title = "Mid", artist = "Alpha", album = "C", durationMs = 200_000L, contentUri = "file:///3.flac")
        val items = listOf(t1, t2, t3)

        assertEquals(listOf("2", "3", "1"), sortLibraryTracks(items, LibrarySortOrder.TITLE).map { it.id })
        assertEquals(listOf("3", "1", "2"), sortLibraryTracks(items, LibrarySortOrder.ARTIST).map { it.id })
        assertEquals(listOf("2", "3", "1"), sortLibraryTracks(items, LibrarySortOrder.DURATION).map { it.id })
    }
}
