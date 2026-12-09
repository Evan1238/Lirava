package com.lirava.music

import android.media.MediaCodec
import android.media.MediaExtractor
import com.lirava.music.ui.poster.PosterAspectRatio
import com.lirava.music.ui.poster.PosterCardSlot
import com.lirava.music.ui.poster.PosterRenderer
import com.lirava.music.ui.poster.PosterVideoExporter
import com.lirava.music.ui.poster.SubjectCutoutEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class Phase15PosterOptimizationTest {

    @Test
    fun photoExportDimensionsDeliverQhdCrispResolutions() {
        assertEquals(1440 to 2560, PosterRenderer.photoExportDimensions(PosterAspectRatio.STORY_9_16))
        assertEquals(1440 to 1800, PosterRenderer.photoExportDimensions(PosterAspectRatio.FEED_4_5))
        assertEquals(1440 to 1440, PosterRenderer.photoExportDimensions(PosterAspectRatio.SQUARE_1_1))
    }

    @Test
    fun videoExportDimensionsAreAvcAlignedForBoth1080pAnd720pFallback() {
        for (ratio in PosterAspectRatio.entries) {
            val (w1080, h1080) = PosterVideoExporter.resolveExportDimensions(ratio, preferFullHd = true)
            assertEquals(0, w1080 % 8)
            assertEquals(0, h1080 % 8)
            assertTrue(w1080 >= 1080)

            val (w720, h720) = PosterVideoExporter.resolveExportDimensions(ratio, preferFullHd = false)
            assertEquals(0, w720 % 8)
            assertEquals(0, h720 % 8)
            assertEquals(720, w720)
        }
        assertEquals(1080 to 1920, PosterVideoExporter.resolveExportDimensions(PosterAspectRatio.STORY_9_16, true))
        assertEquals(720 to 1280, PosterVideoExporter.resolveExportDimensions(PosterAspectRatio.STORY_9_16, false))
    }

    @Test
    fun sampleSizePreservesDetailWithoutUpscalingPortraitPhotos() {
        // 1080x1920 portrait photo for 2560 target -> sample 1 (no downsampling!)
        assertEquals(1, SubjectCutoutEngine.computeSampleSize(1080, 1920, 2560))
        // 2268x4032 12MP portrait photo for 1920 target -> sample 2 (gives 1134x2016, never upscaled!)
        assertEquals(2, SubjectCutoutEngine.computeSampleSize(2268, 4032, 1920))
        // 6000x8000 48MP photo for 2560 target -> sample 2 (gives 3000x4000 -> downscaled cleanly to 2560)
        assertEquals(2, SubjectCutoutEngine.computeSampleSize(6000, 8000, 2560))
        // Edge case: 0x0 or tiny target
        assertEquals(1, SubjectCutoutEngine.computeSampleSize(0, 0, 1080))
    }

    @Test
    fun artworkUrlUpgradePromotesThumbnailsToHighRes() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj",
            SubjectCutoutEngine.upgradeArtworkUrlForHighRes("https://lh3.googleusercontent.com/abc=w226-h226-l90-rj"),
        )
        assertEquals(
            "https://lh3.googleusercontent.com/xyz=s1200",
            SubjectCutoutEngine.upgradeArtworkUrlForHighRes("https://lh3.googleusercontent.com/xyz=s120"),
        )
        assertEquals(
            "https://c.saavncdn.com/123/art-500x500.jpg",
            SubjectCutoutEngine.upgradeArtworkUrlForHighRes("https://c.saavncdn.com/123/art-150x150.jpg"),
        )
        assertEquals(
            "https://example.com/custom.png",
            SubjectCutoutEngine.upgradeArtworkUrlForHighRes("https://example.com/custom.png"),
        )
        assertEquals("", SubjectCutoutEngine.upgradeArtworkUrlForHighRes("   "))
    }

    @Test
    fun localPanToCanvasDeltaMatchesRotatedAndScaledCardCoordinates() {
        // Identity (0 deg, 1.0x)
        val (dx0, dy0) = PosterCardSlot.localPanToCanvasDelta(10f, -20f, 0f, 1f)
        assertTrue(abs(dx0 - 10f) < 0.001f)
        assertTrue(abs(dy0 - (-20f)) < 0.001f)

        // Rotated +90 deg, scaled 0.5x: local +X axis points along canvas +Y at half length
        val (dx90, dy90) = PosterCardSlot.localPanToCanvasDelta(20f, 0f, 90f, 0.5f)
        assertTrue(abs(dx90) < 0.001f)
        assertTrue(abs(dy90 - 10f) < 0.001f)

        // Rotated -30 deg, scaled 1.4x: preserves exact magnitude (|v| * scale)
        val (dx30, dy30) = PosterCardSlot.localPanToCanvasDelta(15f, -8f, -30f, 1.4f)
        val inMag = kotlin.math.hypot(15.0, -8.0)
        val outMag = kotlin.math.hypot(dx30.toDouble(), dy30.toDouble())
        assertTrue(abs(outMag - inMag * 1.4) < 0.01)
    }

    @Test
    fun interleavedStreamSelectorOrdersPacketsMonotonically() {
        assertEquals(1, PosterVideoExporter.chooseNextInterleavedStream(true, 33_333L, true, 46_439L))
        assertEquals(1, PosterVideoExporter.chooseNextInterleavedStream(true, 40_000L, true, 40_000L))
        assertEquals(2, PosterVideoExporter.chooseNextInterleavedStream(true, 66_666L, true, 46_439L))
        assertEquals(1, PosterVideoExporter.chooseNextInterleavedStream(true, 99_999L, false, 0L))
        assertEquals(2, PosterVideoExporter.chooseNextInterleavedStream(false, 0L, true, 99_999L))
        assertEquals(0, PosterVideoExporter.chooseNextInterleavedStream(false, 0L, false, 0L))
    }

    @Test
    fun audioClipWindowHandlesNegativeAndExtremeEdgeCases() {
        assertEquals(0L to 5_000L, PosterVideoExporter.computeAudioClipWindow(120_000L, -10_000L, 2))
        assertEquals(0L to 90_000L, PosterVideoExporter.computeAudioClipWindow(0L, -500L, 90))
        assertEquals(0L to 120_000L, PosterVideoExporter.computeAudioClipWindow(0L, -500L, 180))
        assertEquals(0L to 1_000L, PosterVideoExporter.computeAudioClipWindow(500L, 1_000L, 15))
    }

    @Test
    fun proportionalBlurPreservesNonSquareAspectRatio() {
        // 9:16 QHD portrait must NEVER be squashed into 360x360 (1:1)!
        val (bw, bh) = PosterRenderer.computeProportionalBlurSize(1440, 2560, maxDim = 360)
        assertEquals(360, bh)
        assertEquals(203, bw)
        val srcRatio = 1440f / 2560f
        val dstRatio = bw.toFloat() / bh.toFloat()
        assertTrue("Aspect ratio drifted: $srcRatio vs $dstRatio", abs(srcRatio - dstRatio) < 0.01f)

        // 16:9 4K landscape with maxDim = 720 keeps crisp proportional bokeh
        val (lw, lh) = PosterRenderer.computeProportionalBlurSize(3840, 2160, maxDim = 720)
        assertEquals(720, lw)
        assertEquals(405, lh)
    }

    @Test
    fun centerCropDecodeBoundsPreserveVerticalDetailForLandscapeOnPortraitCanvas() {
        // 16:9 4K photo (3840x2160) on 9:16 QHD canvas (1440x2560):
        // Must preserve full 2160px vertical height (sample=1, bounds=3840x2160) instead of shrinking to 2944x1656!
        assertEquals(
            3840 to 2160,
            SubjectCutoutEngine.computeCenterCropTargetBounds(3840, 2160, 1440, 2560, maxLongSide = 3840),
        )
        assertEquals(
            1,
            SubjectCutoutEngine.computeSampleSizeForCanvas(3840, 2160, 1440, 2560, swapsAxes = false),
        )

        // 48MP portrait camera photo stored rotated 90 deg (8000x6000 -> oriented 6000x8000) on 1440x2560:
        // sample = 2 gives 3000x4000, cleanly covering 1920x2560 without OOM
        assertEquals(
            2,
            SubjectCutoutEngine.computeSampleSizeForCanvas(8000, 6000, 1440, 2560, swapsAxes = true),
        )
    }

    @Test
    fun videoBgFramePlanPreventsLruThrashingAndSlideshowFreeze() {
        // Non-looping 15s fallback plan: stream sequentially up to 24fps (360 buckets) with 1-frame RAM footprint
        val nonLoop = PosterVideoExporter.computeVideoBgFramePlan(clipDurMs = 15_000L, bgVideoDurMs = 15_000L, fps = 30)
        assertFalse(nonLoop.useCache)
        assertEquals(1, nonLoop.maxCachedFrames)
        assertEquals(360, nonLoop.uniqueBuckets)

        // Looping 4s video for 15s clip: cache holds ALL buckets (uniqueBuckets <= maxCachedFrames -> 0% thrash)
        val looping = PosterVideoExporter.computeVideoBgFramePlan(clipDurMs = 15_000L, bgVideoDurMs = 4_000L, fps = 30)
        assertTrue(looping.useCache)
        assertEquals(24, looping.maxCachedFrames)
        assertTrue(looping.uniqueBuckets in 8..looping.maxCachedFrames)
    }

    @Test
    fun extractorFlagsMapSafelyWithoutCollidingWithEosOrCodecConfig() {
        // SAMPLE_FLAG_SYNC (1) -> BUFFER_FLAG_KEY_FRAME (1)
        assertEquals(
            MediaCodec.BUFFER_FLAG_KEY_FRAME,
            PosterVideoExporter.mapExtractorFlagsToMuxerFlags(MediaExtractor.SAMPLE_FLAG_SYNC),
        )
        // SAMPLE_FLAG_PARTIAL_FRAME (4) must NOT leak as BUFFER_FLAG_END_OF_STREAM (4)!
        assertEquals(
            0,
            PosterVideoExporter.mapExtractorFlagsToMuxerFlags(MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME),
        )
        // Combined sync + partial + encrypted -> ONLY BUFFER_FLAG_KEY_FRAME
        val combined = MediaExtractor.SAMPLE_FLAG_SYNC or
            MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME or
            MediaExtractor.SAMPLE_FLAG_ENCRYPTED
        assertEquals(
            MediaCodec.BUFFER_FLAG_KEY_FRAME,
            PosterVideoExporter.mapExtractorFlagsToMuxerFlags(combined),
        )
    }

    @Test
    fun floatPcmConvertsAccuratelyAndClampsTo16BitSignedLe() {
        val inputs = floatArrayOf(0.0f, 1.0f, -1.0f, 1.5f, -2.0f, 0.5f)
        val raw = ByteBuffer.allocate(inputs.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        inputs.forEach { raw.putFloat(it) }
        raw.flip()

        val pcm16 = PosterVideoExporter.convertFloatPcmTo16BitLe(raw, 0, raw.remaining())
        assertEquals(inputs.size * 2, pcm16.remaining())
        assertEquals(0.toShort(), pcm16.short)
        assertEquals(32767.toShort(), pcm16.short)
        assertEquals((-32767).toShort(), pcm16.short)
        assertEquals(32767.toShort(), pcm16.short)
        assertEquals((-32767).toShort(), pcm16.short)
        assertEquals(16384.toShort(), pcm16.short)
    }
}
