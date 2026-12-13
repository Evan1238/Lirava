package com.lirava.music

import com.lirava.music.ui.poster.SubjectCutoutEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PosterCutoutMattingTest {

    @Test
    fun cleanProbabilityMaskSuppressesSpecklesAndClosesPinholes() {
        val w = 7
        val h = 7
        val mask = FloatArray(w * h) { 0f }
        // Isolated speckle at (1, 1)
        mask[1 * w + 1] = 0.55f
        // Solid 3x3 foreground block centered at (4, 4) with a single pinhole at (4, 4)
        for (y in 3..5) {
            for (x in 3..5) {
                mask[y * w + x] = 0.90f
            }
        }
        mask[4 * w + 4] = 0.30f

        val cleaned = SubjectCutoutEngine.cleanProbabilityMask(mask, w, h)
        assertTrue("Isolated speckle should be strongly attenuated", cleaned[1 * w + 1] < 0.15f)
        assertTrue("Interior pinhole should be filled toward surrounding solid core", cleaned[4 * w + 4] > 0.75f)
    }

    @Test
    fun guidedFilterMatteSnapsRoughBoundaryToSharpImageEdge() {
        val w = 24
        val h = 24
        // Crisp step image: left half dark (0.1), right half bright (0.9) at x = 12
        val guide = FloatArray(w * h) { idx ->
            val x = idx % w
            if (x < 12) 0.10f else 0.90f
        }
        // Blurry rough mask straddling x = 10..14
        val rough = FloatArray(w * h) { idx ->
            val x = idx % w
            when {
                x < 10 -> 0f
                x > 14 -> 1f
                else -> (x - 10) / 4f
            }
        }

        val refined = SubjectCutoutEngine.applyGuidedFilterMatte(
            guideLuma = guide,
            roughAlpha = rough,
            width = w,
            height = h,
            radius = 3,
            eps = 0.002f,
        )
        // Left of edge (x = 11) should be pulled cleanly down; right of edge (x = 12) pulled cleanly up
        val leftEdge = refined[12 * w + 11]
        val rightEdge = refined[12 * w + 12]
        assertTrue("Guided filter should sharpen contrast across true edge (left=$leftEdge, right=$rightEdge)", rightEdge - leftEdge > 0.55f)
        assertEquals(0, SubjectCutoutEngine.refineAlphaCurve(0.10f))
        assertEquals(255, SubjectCutoutEngine.refineAlphaCurve(0.92f))
    }

    @Test
    fun decontaminateEdgeColorsRemovesWhiteBackgroundHaloWithoutTouchingCore() {
        val w = 9
        val h = 9
        val pixels = IntArray(w * h) { 0x00FFFFFF } // transparent white background
        // Solid deep red foreground interior (alpha 255, RGB 180, 20, 20)
        for (y in 2..6) {
            for (x in 2..6) {
                pixels[y * w + x] = (0xFF shl 24) or (180 shl 16) or (20 shl 8) or 20
            }
        }
        // Semi-transparent halo edge pixel at (4, 1) contaminated with bright white background (alpha 100, RGB 245, 245, 245)
        pixels[1 * w + 4] = (100 shl 24) or (245 shl 16) or (245 shl 8) or 245
        // Actually put edge at (4, 2) with alpha 100 so it is within radius 2..h-3 bounds
        pixels[2 * w + 4] = (100 shl 24) or (245 shl 16) or (245 shl 8) or 245

        SubjectCutoutEngine.decontaminateEdgeColors(pixels, w, h)

        val cleanedEdge = pixels[2 * w + 4]
        val edgeAlpha = (cleanedEdge ushr 24) and 0xFF
        val edgeGreen = (cleanedEdge ushr 8) and 0xFF
        assertEquals(100, edgeAlpha)
        assertTrue("Green channel halo should drop sharply toward foreground (was 245, now $edgeGreen)", edgeGreen < 120)

        // Opaque core pixel at (4, 4) remains completely unchanged
        val corePx = pixels[4 * w + 4]
        assertEquals((0xFF shl 24) or (180 shl 16) or (20 shl 8) or 20, corePx)
    }
}
