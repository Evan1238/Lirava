package com.lirava.music

import com.lirava.music.ui.poster.OnnxPosterAiEngine
import com.lirava.music.ui.poster.PosterCardSlot
import com.lirava.music.ui.poster.PosterConfig
import com.lirava.music.ui.poster.PosterCutQuality
import com.lirava.music.ui.poster.PosterEnhanceLevel
import com.lirava.music.ui.poster.PosterPhotoTransform
import com.lirava.music.ui.poster.SubjectCutoutEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PosterOnnxAndEditorTest {

    @Test
    fun modnetInputSizeIsDivisibleBy32AndBounded() {
        val cases = listOf(
            1080 to 1920,
            1920 to 1080,
            1440 to 1440,
            4000 to 1000,
            240 to 320,
        )
        for ((w, h) in cases) {
            for (q in PosterCutQuality.entries) {
                val (mw, mh) = OnnxPosterAiEngine.computeModnetInputSize(w, h, q.shortEdgePx)
                assertEquals("Width must be divisible by 32 for $w x $h", 0, mw % 32)
                assertEquals("Height must be divisible by 32 for $w x $h", 0, mh % 32)
                assertTrue("Width $mw out of range", mw in 256..768)
                assertTrue("Height $mh out of range", mh in 256..768)
            }
        }
    }

    @Test
    fun modnetTensorNormalizesRgbToMinusOneToOne() {
        val black = (0xFF shl 24) or 0x000000
        val white = (0xFF shl 24) or 0xFFFFFF
        val red = (0xFF shl 24) or 0xFF0000
        val blue = (0xFF shl 24) or 0x0000FF
        val pixels = intArrayOf(black, white, red, blue)
        val nchw = OnnxPosterAiEngine.rgbPixelsToModnetNchw(pixels, 2, 2)
        assertEquals(12, nchw.size)
        // Red plane [0..3]
        assertEquals(-1f, nchw[0], 0.01f)
        assertEquals(1f, nchw[1], 0.01f)
        assertEquals(1f, nchw[2], 0.01f)
        assertEquals(-1f, nchw[3], 0.01f)
        // Blue plane [8..11]
        assertEquals(-1f, nchw[8], 0.01f)
        assertEquals(1f, nchw[9], 0.01f)
        assertEquals(-1f, nchw[10], 0.01f)
        assertEquals(1f, nchw[11], 0.01f)
    }

    @Test
    fun esrganTensorRoundTripsRgbExactly() {
        val pixels = intArrayOf(
            (0xFF shl 24) or 0x123456,
            (0xFF shl 24) or 0xABCDEF,
            (0xFF shl 24) or 0x00FF80,
            (0xFF shl 24) or 0xFF8000,
        )
        val nchw = OnnxPosterAiEngine.rgbPixelsToEsrganNchw(pixels, 2, 2)
        val decoded = OnnxPosterAiEngine.esrganNchwToArgbPixels(nchw, 2, 2)
        assertEquals(pixels.toList(), decoded.toList())
    }

    @Test
    fun superResTilePlanCoversEveryPixelWithoutGapsOrOverlapDuplicates() {
        val w = 413
        val h = 527
        val tiles = OnnxPosterAiEngine.planSuperResTiles(w, h, tileSize = 160, pad = 12)
        assertTrue(tiles.size >= 9)
        val coverage = IntArray(w * h)
        for (tile in tiles) {
            assertTrue(tile.srcX >= 0 && tile.srcY >= 0)
            assertTrue(tile.srcX + tile.srcW <= w)
            assertTrue(tile.srcY + tile.srcH <= h)
            for (dy in 0 until tile.validSrcH) {
                for (dx in 0 until tile.validSrcW) {
                    val px = tile.dstX + dx
                    val py = tile.dstY + dy
                    coverage[py * w + px]++
                }
            }
        }
        assertTrue("Every pixel must be written exactly once", coverage.all { it == 1 })
    }

    @Test
    fun continuousMatteCurvePreservesWispyStrandsAndLocksExtremes() {
        assertEquals(0, SubjectCutoutEngine.refineContinuousMatteCurve(0.02f))
        assertEquals(255, SubjectCutoutEngine.refineContinuousMatteCurve(0.96f))
        val mid = SubjectCutoutEngine.refineContinuousMatteCurve(0.50f)
        assertTrue("Mid alpha should stay semi-transparent for hair ($mid)", mid in 110..150)
        assertTrue(
            SubjectCutoutEngine.refineContinuousMatteCurve(0.30f) <
                SubjectCutoutEngine.refineContinuousMatteCurve(0.70f),
        )
    }

    @Test
    fun mirroredAndRotatedLocalPanMapsBackToCanvasSpace() {
        val (dxMirror, dyMirror) = PosterCardSlot.localPanToCanvasDelta(
            panX = 10f,
            panY = 4f,
            rotationDeg = 0f,
            scale = 1f,
            mirrored = true,
        )
        assertEquals(-10f, dxMirror, 0.01f)
        assertEquals(4f, dyMirror, 0.01f)

        val (dxRot, dyRot) = PosterCardSlot.localPanToCanvasDelta(
            panX = 10f,
            panY = 0f,
            rotationDeg = 90f,
            scale = 1f,
            mirrored = false,
        )
        assertEquals(0f, dxRot, 0.01f)
        assertEquals(10f, dyRot, 0.01f)
    }

    @Test
    fun photoZoomClampMatchesSliderRangeAndDefaultsAreSafe() {
        val zoomedOut = PosterPhotoTransform(zoom = 0.70f).clamped()
        assertEquals(0.70f, zoomedOut.zoom, 0.001f)

        val cfg = PosterConfig()
        assertEquals(PosterEnhanceLevel.OFF, cfg.enhanceLevel)
        assertEquals(PosterCutQuality.PRECISE, cfg.cutQuality)
    }
}
