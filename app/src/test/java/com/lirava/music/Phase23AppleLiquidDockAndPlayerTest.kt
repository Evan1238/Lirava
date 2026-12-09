package com.lirava.music

import com.lirava.music.model.LiravaChangelog
import com.lirava.music.ui.components.AppleDockScrollController
import com.lirava.music.ui.player.computeLyricBlurRadiusPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase23AppleLiquidDockAndPlayerTest {

    @Test
    fun dockScrollControllerCollapsesWhenScrollingUpWithActiveTrackAndExpandsOnReturn() {
        val controller = AppleDockScrollController(collapseThresholdPx = 80f, expandThresholdPx = 60f)
        assertFalse(controller.isCollapsed)

        // Small upward jitter shouldn't collapse immediately
        assertFalse(controller.onScrollDeltaY(deltaY = -30f, hasTrack = true))
        // Crossing threshold collapses mini player into navbar
        assertTrue(controller.onScrollDeltaY(deltaY = -55f, hasTrack = true))

        // Small downward jitter shouldn't prematurely expand
        assertTrue(controller.onScrollDeltaY(deltaY = 20f, hasTrack = true))
        // Crossing expand threshold restores full navbar + floating mini player
        assertFalse(controller.onScrollDeltaY(deltaY = 45f, hasTrack = true))
    }

    @Test
    fun dockScrollControllerStaysExpandedWithoutTrackOrAtListTop() {
        val controller = AppleDockScrollController(collapseThresholdPx = 40f, expandThresholdPx = 40f)

        // Never collapses when no track is playing
        assertFalse(controller.onScrollDeltaY(deltaY = -200f, hasTrack = false))

        // Collapses with track, then resets immediately when list reaches top or expand() is called
        assertTrue(controller.onScrollDeltaY(deltaY = -60f, hasTrack = true))
        assertFalse(controller.onScrollDeltaY(deltaY = -20f, hasTrack = true, atTop = true))

        assertTrue(controller.onScrollDeltaY(deltaY = -60f, hasTrack = true))
        controller.expand()
        assertFalse(controller.isCollapsed)
    }

    @Test
    fun lyricBlurRadiusScalesWithDistanceAndClearsWhenBrowsingOrSelecting() {
        // Active line has 0 blur
        assertEquals(
            0f,
            computeLyricBlurRadiusPx(
                distanceFromActive = 0,
                isTimed = true,
                isActive = true,
                selectionMode = false,
                isUserBrowsing = false,
                reduceAnimations = false,
            ),
            0.001f,
        )

        // Distant inactive lines receive progressive depth-of-field blur
        val d1 = computeLyricBlurRadiusPx(1, isTimed = true, isActive = false, selectionMode = false, isUserBrowsing = false, reduceAnimations = false)
        val d2 = computeLyricBlurRadiusPx(2, isTimed = true, isActive = false, selectionMode = false, isUserBrowsing = false, reduceAnimations = false)
        val d3 = computeLyricBlurRadiusPx(3, isTimed = true, isActive = false, selectionMode = false, isUserBrowsing = false, reduceAnimations = false)
        assertTrue(d1 > 0f && d2 > d1 && d3 > d2)

        // Clears immediately when browsing, selecting, untimed, or reduceAnimations
        assertEquals(0f, computeLyricBlurRadiusPx(2, isTimed = true, isActive = false, selectionMode = false, isUserBrowsing = true, reduceAnimations = false), 0.001f)
        assertEquals(0f, computeLyricBlurRadiusPx(2, isTimed = true, isActive = false, selectionMode = true, isUserBrowsing = false, reduceAnimations = false), 0.001f)
        assertEquals(0f, computeLyricBlurRadiusPx(2, isTimed = true, isActive = false, selectionMode = false, isUserBrowsing = false, reduceAnimations = true), 0.001f)
        assertEquals(0f, computeLyricBlurRadiusPx(2, isTimed = false, isActive = false, selectionMode = false, isUserBrowsing = false, reduceAnimations = false), 0.001f)
    }

    @Test
    fun changelogIncludesV180Release() {
        val v180 = LiravaChangelog.releases.firstOrNull { it.version == "v1.8.0" }
        assertTrue(v180 != null && v180.headline.isNotBlank() && v180.highlights.isNotEmpty())
    }
}
