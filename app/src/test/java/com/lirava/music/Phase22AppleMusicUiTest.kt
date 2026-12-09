package com.lirava.music

import androidx.compose.ui.graphics.Color
import com.lirava.music.model.LiravaChangelog
import com.lirava.music.ui.components.LiravaTab
import com.lirava.music.ui.detail.deriveApplePageAccentColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase22AppleMusicUiTest {

    private fun relativeLuminance(color: Color): Float =
        0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue

    @Test
    fun deriveApplePageAccentColorsReturnsSlateFallbackWhenSeedNull() {
        val (top, bottom) = deriveApplePageAccentColors(null)
        assertEquals(Color(0xFF282C38), top)
        assertEquals(Color(0xFF111319), bottom)
        assertTrue(relativeLuminance(bottom) < relativeLuminance(top))
    }

    @Test
    fun deriveApplePageAccentColorsClampsBrightSeedsForHighWhiteTextContrast() {
        val brightSeeds = listOf(
            0xFFFFFFFF.toInt(), // pure white
            0xFFFFFF00.toInt(), // bright yellow
            0xFF80FFEA.toInt(), // bright cyan
            0xFFFF99CC.toInt(), // light pink
        )
        brightSeeds.forEach { seed ->
            val (top, bottom) = deriveApplePageAccentColors(seed)
            val topLum = relativeLuminance(top)
            val bottomLum = relativeLuminance(bottom)
            assertTrue(
                "Top luminance ($topLum) must stay <= 0.09 for WCAG white-text legibility (seed=0x${Integer.toHexString(seed)})",
                topLum <= 0.09f,
            )
            assertTrue(
                "Bottom luminance ($bottomLum) must be darker than or equal to top ($topLum)",
                bottomLum <= topLum + 0.001f,
            )
        }
    }

    @Test
    fun deriveApplePageAccentColorsProducesDeepGradientFromRichSeed() {
        val (top, bottom) = deriveApplePageAccentColors(0xFFB71C1C.toInt())
        val topLum = relativeLuminance(top)
        val bottomLum = relativeLuminance(bottom)
        assertTrue(topLum <= 0.09f)
        assertTrue(bottomLum < topLum)
        assertTrue("Expected warm red dominance in crimson accent", top.red > top.blue)
    }

    @Test
    fun liravaTabEntriesMatchAppleMusicNavigationLabels() {
        assertEquals(
            listOf("Home", "New", "Library", "Search"),
            LiravaTab.entries.map { it.label },
        )
    }

    @Test
    fun changelogIncludesV170Release() {
        val v170 = LiravaChangelog.releases.firstOrNull { it.version == "v1.7.0" }
        assertTrue("v1.7.0 release should remain in changelog", v170 != null && v170.highlights.isNotEmpty())
    }
}
