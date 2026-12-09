package com.lirava.music

import com.lirava.music.designsystem.theme.buildLiravaTypography
import com.lirava.music.playback.SleepTimerPreset
import com.lirava.music.playback.SleepTimerState
import com.lirava.music.ui.poster.CardDrawScratch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase21UiTypographyAndBugfixTest {

    @Test
    fun typographyDisablesLegacyFontPaddingAndKeepsTightLineHeightRatio() {
        val defaultTypo = buildLiravaTypography(disableEmojiCompat = false)
        val iosEmojiTypo = buildLiravaTypography(disableEmojiCompat = true)

        listOf(defaultTypo, iosEmojiTypo).forEach { typo ->
            val styles = listOf(
                typo.bodyLarge,
                typo.bodyMedium,
                typo.bodySmall,
                typo.labelMedium,
                typo.labelSmall,
            )
            styles.forEach { style ->
                val pStyle = style.platformStyle
                assertNotNull("Expected PlatformTextStyle to be explicitly set", pStyle)
                @Suppress("DEPRECATION")
                val includePad = pStyle?.paragraphStyle?.includeFontPadding ?: true
                assertFalse("includeFontPadding must be false to prevent wide wrapped line gaps", includePad)
                val ratio = style.lineHeight.value / style.fontSize.value
                assertTrue("lineHeight/fontSize ratio too large ($ratio) for ${style.fontSize}", ratio in 1.15f..1.40f)
            }
        }
    }

    @Test
    fun sleepTimerStatePreservesSelectedPreset() {
        val off = SleepTimerState()
        assertEquals(SleepTimerPreset.OFF, off.preset)
        assertEquals("Off", off.formattedRemaining())

        val timed = SleepTimerState(
            active = true,
            endOfTrack = false,
            remainingMs = 15 * 60_000L,
            preset = SleepTimerPreset.MIN_15,
        )
        assertEquals(SleepTimerPreset.MIN_15, timed.preset)
        assertEquals("15:00", timed.formattedRemaining())

        val eot = SleepTimerState(
            active = true,
            endOfTrack = true,
            preset = SleepTimerPreset.END_OF_TRACK,
        )
        assertEquals(SleepTimerPreset.END_OF_TRACK, eot.preset)
        assertEquals("End of track", eot.formattedRemaining())
    }

    @Test
    fun cardDrawScratchHandlesBoundarySlotIndicesSafely() {
        val scratch = CardDrawScratch()
        val (el0, rem0) = scratch.getTimestamps(idx = -1, durationMs = 180_000L, progress = 0.5f)
        val (el0Repeat, rem0Repeat) = scratch.getTimestamps(idx = 0, durationMs = 180_000L, progress = 0.5f)
        assertEquals(el0, el0Repeat)
        assertEquals(rem0, rem0Repeat)

        val (elHigh, remHigh) = scratch.getTimestamps(idx = 99, durationMs = 200_000L, progress = 0.25f)
        assertTrue(elHigh.contains(":"))
        assertTrue(remHigh.startsWith("-"))
    }
}
