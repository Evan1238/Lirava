package com.lirava.music

import com.lirava.music.data.lyrics.LyricLine
import com.lirava.music.designsystem.theme.resolveIsIndonesian
import com.lirava.music.designsystem.theme.trText
import com.lirava.music.model.AppLanguage
import com.lirava.music.ui.player.findActiveLineIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class AppLocalizationAndLyricsTest {

    @Test
    fun resolveIsIndonesianHandlesExplicitAndSystemLocales() {
        assertFalse(resolveIsIndonesian(AppLanguage.ENGLISH, Locale.forLanguageTag("id-ID")))
        assertTrue(resolveIsIndonesian(AppLanguage.INDONESIAN, Locale.US))
        assertTrue(resolveIsIndonesian(AppLanguage.SYSTEM, Locale.forLanguageTag("id-ID")))
        assertTrue(resolveIsIndonesian(AppLanguage.SYSTEM, Locale.forLanguageTag("in-ID")))
        assertFalse(resolveIsIndonesian(AppLanguage.SYSTEM, Locale.US))

        assertEquals("Pengaturan", trText(true, "Settings", "Pengaturan"))
        assertEquals("Settings", trText(false, "Settings", "Pengaturan"))
    }

    @Test
    fun binarySearchFindActiveLineIndexMatchesExactBoundaries() {
        val lines = listOf(
            LyricLine(startMs = 1_000L, endMs = 4_000L, text = "Line 1"),
            LyricLine(startMs = 4_000L, endMs = 9_500L, text = "Line 2"),
            LyricLine(startMs = 9_500L, endMs = 15_000L, text = "Line 3"),
            LyricLine(startMs = 15_000L, endMs = 20_000L, text = "Line 4"),
        )
        assertEquals(-1, findActiveLineIndex(lines, 500L))
        assertEquals(0, findActiveLineIndex(lines, 1_000L))
        assertEquals(0, findActiveLineIndex(lines, 3_999L))
        assertEquals(1, findActiveLineIndex(lines, 4_000L))
        assertEquals(2, findActiveLineIndex(lines, 14_999L))
        assertEquals(3, findActiveLineIndex(lines, 20_000L))
        assertEquals(-1, findActiveLineIndex(emptyList(), 2_000L))
    }
}
