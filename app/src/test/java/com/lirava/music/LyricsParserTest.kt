package com.lirava.music

import com.lirava.music.data.lyrics.LyricLine
import com.lirava.music.data.lyrics.LyricsParser
import com.lirava.music.data.lyrics.LyricsTranslator
import com.lirava.music.ui.player.findActiveLineIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsParserTest {

    @Test
    fun `cleans YouTube Music title and artist noise`() {
        assertEquals(
            "Instant Crush",
            LyricsParser.cleanTrackTitle("Instant Crush (Official Video) [4K] | Daft Punk"),
        )
        assertEquals(
            "Daft Punk",
            LyricsParser.cleanArtistName("Daft Punk - Topic"),
        )
        assertEquals(
            "NIKI",
            LyricsParser.cleanArtistName("NIKI feat. 88rising"),
        )
    }

    @Test
    fun `parses standard LRC and Enhanced LRC word timing`() {
        val lrc = """
            [00:12.50]<00:12.50>Hello <00:13.10>world <00:13.80>today
            [00:16.00]Second line here
        """.trimIndent()

        val lines = LyricsParser.parseLrc(lrc)
        assertEquals(2, lines.size)

        assertEquals(12_500L, lines[0].startMs)
        assertEquals("Hello world today", lines[0].text)
        assertEquals(3, lines[0].words.size)
        assertEquals("world", lines[0].words[1].text)
        assertEquals(13_100L, lines[0].words[1].startMs)
        assertEquals(13_800L, lines[0].words[1].endMs)

        assertEquals(16_000L, lines[1].startMs)
        assertEquals("Second line here", lines[1].text)
        assertTrue(lines[1].words.isEmpty())
    }

    @Test
    fun `parses Apple Music TTML word timing and duet alignment`() {
        val ttml = """
            <tt><body><div>
              <p begin="00:10.000" end="00:12.500" ttm:agent="v1">
                <span begin="00:10.000" end="00:10.800">Shine</span>
                <span begin="00:11.000" end="00:12.200">bright</span>
              </p>
              <p begin="00:22.000" end="00:25.000" ttm:agent="v2">
                <span begin="00:22.000" end="00:23.000">Answer</span>
                <span begin="00:23.100" end="00:24.800">back</span>
              </p>
            </div></body></tt>
        """.trimIndent()

        val lines = LyricsParser.parseTtml(ttml)
        // Gap between 12.5s and 22.0s is 9.5s (> 7.5s) -> inserts 1 instrumental interlude
        assertEquals(3, lines.size)
        assertFalse(lines[0].isRightAligned)
        assertEquals("Shine bright", lines[0].text)
        assertEquals(2, lines[0].words.size)

        assertTrue(lines[1].isInstrumental)

        assertTrue(lines[2].isRightAligned)
        assertEquals("Answer back", lines[2].text)
    }

    @Test
    fun `parses LyricsPlus v2 JSON merging syllables into words`() {
        val payload = """
        {
          "lyrics": [
            {
              "time": 5000,
              "duration": 2200,
              "element": { "singer": "v2" },
              "syllabus": [
                { "time": 5000, "duration": 400, "text": "to", "isPart": true },
                { "time": 5400, "duration": 500, "text": "day ", "isPart": false },
                { "time": 6000, "duration": 900, "text": "glow", "isPart": false }
              ]
            }
          ]
        }
        """.trimIndent()

        val lines = LyricsParser.parseLyricsPlusJson(payload)
        assertEquals(1, lines.size)
        assertTrue(lines[0].isRightAligned)
        assertEquals("today glow", lines[0].text)
        assertEquals(2, lines[0].words.size)
        assertEquals("today", lines[0].words[0].text)
        assertEquals(5000L, lines[0].words[0].startMs)
        assertEquals(5900L, lines[0].words[0].endMs)
        assertEquals("glow", lines[0].words[1].text)
    }

    @Test
    fun `maps translation display languages to ISO codes`() {
        assertEquals("id", LyricsTranslator.languageCodeFor("Indonesian"))
        assertEquals("ja", LyricsTranslator.languageCodeFor("Japanese"))
        assertEquals("ko", LyricsTranslator.languageCodeFor("Korean"))
        assertEquals("en", LyricsTranslator.languageCodeFor("English"))
    }

    @Test
    fun `tracks active lyric line index across timestamps and instrumental gaps`() {
        val lines = listOf(
            LyricLine(startMs = 5_000L, endMs = 9_000L, text = "Line 1"),
            LyricLine(startMs = 9_000L, endMs = 18_000L, text = "• • •", isInstrumental = true),
            LyricLine(startMs = 18_000L, endMs = 23_000L, text = "Line 2"),
        )

        assertEquals(-1, findActiveLineIndex(lines, 1_000L))
        assertEquals(0, findActiveLineIndex(lines, 5_000L))
        assertEquals(0, findActiveLineIndex(lines, 7_500L))
        assertEquals(1, findActiveLineIndex(lines, 12_000L))
        assertEquals(2, findActiveLineIndex(lines, 18_000L))
        assertEquals(2, findActiveLineIndex(lines, 30_000L))
    }
}
