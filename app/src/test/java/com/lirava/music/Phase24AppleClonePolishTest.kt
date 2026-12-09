package com.lirava.music

import androidx.compose.ui.unit.dp
import com.lirava.music.designsystem.components.resolveAppleGlassSpec
import com.lirava.music.designsystem.icons.AppleSfIcons
import com.lirava.music.model.LiquidGlassMode
import com.lirava.music.model.LiravaChangelog
import com.lirava.music.model.Track
import com.lirava.music.ui.detail.formatCollectionDurationSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase24AppleClonePolishTest {

    @Test
    fun resolveAppleGlassSpecSynchronizesMaterialAcrossModesAndThemes() {
        val fullDark = resolveAppleGlassSpec(LiquidGlassMode.FULL, isDark = true, onDarkBackdrop = false)
        assertTrue(fullDark.showSpecularSheen)
        assertTrue(fullDark.fillAlpha < 0.9f)
        assertEquals(0.85f, fullDark.borderWidthDp, 0.001f)

        val frostLight = resolveAppleGlassSpec(LiquidGlassMode.FROST_LITE, isDark = false, onDarkBackdrop = false)
        assertFalse(frostLight.showSpecularSheen)
        assertTrue(frostLight.fillAlpha in 0.85f..0.95f)

        val solidDark = resolveAppleGlassSpec(LiquidGlassMode.OFF, isDark = true, onDarkBackdrop = false)
        assertFalse(solidDark.showSpecularSheen)
        assertEquals(1.0f, solidDark.fillAlpha, 0.001f)

        val darkBackdropFull = resolveAppleGlassSpec(LiquidGlassMode.FULL, isDark = false, onDarkBackdrop = true)
        assertTrue(darkBackdropFull.showSpecularSheen)
        assertTrue(darkBackdropFull.fillAlpha < 0.5f)
    }

    @Test
    fun appleSfIconsAllBuildCleanlyWithConsistentViewport() {
        val icons = AppleSfIcons.allVectors
        assertEquals(17, icons.size)
        icons.forEach { vec ->
            assertEquals("Expected 24.dp width for ${vec.name}", 24.dp, vec.defaultWidth)
            assertEquals("Expected 24.dp height for ${vec.name}", 24.dp, vec.defaultHeight)
        }
    }

    @Test
    fun formatCollectionDurationSummaryFormatsCountsAndDurations() {
        assertEquals("0 songs", formatCollectionDurationSummary(emptyList()))

        val oneSong = listOf(
            Track(id = "1", title = "One", artist = "A", album = "Album", durationMs = 185_000L, contentUri = "content://1"),
        )
        assertEquals("1 song, 3 minutes", formatCollectionDurationSummary(oneSong))

        val fiveSongs = List(5) { idx ->
            Track(id = "$idx", title = "T$idx", artist = "A", album = "Album", durationMs = 192_000L, contentUri = "content://$idx")
        }
        assertEquals("5 songs, 16 minutes", formatCollectionDurationSummary(fiveSongs))

        val longPlaylist = List(20) { idx ->
            Track(id = "L$idx", title = "L$idx", artist = "A", album = "Album", durationMs = 210_000L, contentUri = "content://l$idx")
        }
        assertEquals("20 songs, 1 hour 10 min", formatCollectionDurationSummary(longPlaylist))
    }

    @Test
    fun changelogIncludesV190Release() {
        val v190 = LiravaChangelog.releases.firstOrNull { it.version == "v1.9.0" }
        assertTrue(v190 != null && v190.headline.isNotBlank() && v190.highlights.isNotEmpty())
    }
}
