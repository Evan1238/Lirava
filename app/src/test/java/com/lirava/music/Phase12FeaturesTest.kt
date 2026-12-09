package com.lirava.music

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.lirava.music.data.settings.DeviceAudioProfile
import com.lirava.music.data.settings.DeviceAudioProfileStore
import com.lirava.music.model.AudioSettings
import com.lirava.music.playback.dsp.EqPreset
import com.lirava.music.playback.dsp.EqualizerAudioProcessor
import com.lirava.music.playback.dsp.LosslessAuthenticity
import com.lirava.music.playback.dsp.RealtimeAudioAnalyzer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class Phase12FeaturesTest {

    @Test
    fun realtimeAnalyzerDistinguishesTrueHiResLosslessAndFakeUpsamples() {
        // 1. Genuine 96 kHz Hi-Res with active 26 kHz ultrasonic harmonics
        val hiResAnalyzer = RealtimeAudioAnalyzer()
        hiResAnalyzer.setContainerLosslessHint(true)
        hiResAnalyzer.onFormatConfigured(sampleRateHz = 96_000, bitDepth = 24, isFloatPcm = false, channelCount = 2)
        repeat(4096) { n ->
            val s = 0.35 * sin(2.0 * PI * 10_000.0 * n / 96_000.0) +
                0.12 * sin(2.0 * PI * 26_000.0 * n / 96_000.0)
            hiResAnalyzer.onSample(s)
        }
        val hiResSnap = hiResAnalyzer.snapshot()
        assertTrue(hiResSnap.isActive)
        assertEquals(96_000, hiResSnap.sampleRateHz)
        assertEquals(24, hiResSnap.bitDepth)
        assertEquals(LosslessAuthenticity.VERIFIED_HIRES, hiResSnap.authenticity)
        assertTrue(hiResSnap.probeLevelsDb[5] > -30f)
        assertTrue(hiResSnap.peakDbfs > -15f)

        // 2. Genuine 48 kHz CD/Studio Lossless with strong 19.2 kHz content
        val losslessAnalyzer = RealtimeAudioAnalyzer()
        losslessAnalyzer.setContainerLosslessHint(true)
        losslessAnalyzer.onFormatConfigured(sampleRateHz = 48_000, bitDepth = 16, isFloatPcm = false, channelCount = 2)
        repeat(4096) { n ->
            val s = 0.35 * sin(2.0 * PI * 10_000.0 * n / 48_000.0) +
                0.10 * sin(2.0 * PI * 19_200.0 * n / 48_000.0)
            losslessAnalyzer.onSample(s)
        }
        assertEquals(LosslessAuthenticity.VERIFIED_LOSSLESS, losslessAnalyzer.snapshot().authenticity)

        // 3. Suspected upsampled fake FLAC at 48 kHz with hard shelf cutoff above 16 kHz (only 10 kHz tone)
        val fakeAnalyzer = RealtimeAudioAnalyzer()
        fakeAnalyzer.setContainerLosslessHint(true)
        fakeAnalyzer.onFormatConfigured(sampleRateHz = 48_000, bitDepth = 24, isFloatPcm = false, channelCount = 2)
        repeat(4096) { n ->
            val s = 0.45 * sin(2.0 * PI * 10_000.0 * n / 48_000.0)
            fakeAnalyzer.onSample(s)
        }
        assertEquals(LosslessAuthenticity.SUSPECTED_UPSAMPLE, fakeAnalyzer.snapshot().authenticity)
    }

    @Test
    fun pureDirectPasses24BitPcmByteIdenticalAndVocalFocusPreservesBass() {
        // 1. Byte-for-byte 24-bit Pure Direct pass-through test
        val processor = EqualizerAudioProcessor()
        processor.updateSettings(
            eqEnabled = true, // even with EQ flag true, Pure Direct overrides to bit-transparent bypass
            bandGainsDb = listOf(8f, 6f, 4f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            soundCheckEnabled = true,
            pureDirectEnabled = true,
            vocalFocus = -0.8f,
        )
        val fmt24 = AudioProcessor.AudioFormat(96_000, 2, C.ENCODING_PCM_24BIT)
        processor.configure(fmt24)
        processor.flush()

        val rawInput = ByteArray(256 * 2 * 3) { idx -> ((idx * 37 + 19) and 0xFF).toByte() }
        val inBuf = ByteBuffer.wrap(rawInput.copyOf()).order(ByteOrder.LITTLE_ENDIAN)
        processor.queueInput(inBuf)
        val outBuf = processor.output
        val actualOut = ByteArray(outBuf.remaining())
        outBuf.get(actualOut)

        assertArrayEquals(rawInput, actualOut)
        assertTrue(processor.realtimeAnalyzer.snapshot().isBitTransparent)

        // 2. Vocal Focus Karaoke preserves 80 Hz centered bass while cutting centered 1 kHz vocal
        val karaokeProc = EqualizerAudioProcessor()
        karaokeProc.updateSettings(
            eqEnabled = false,
            bandGainsDb = EqPreset.FLAT.gainsDb,
            soundCheckEnabled = false,
            pureDirectEnabled = false,
            vocalFocus = -1.0f,
        )
        val fmt16 = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)
        karaokeProc.configure(fmt16)
        karaokeProc.flush()

        val frames = 4096
        val bassBuf = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        val vocalBuf = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (n in 0 until frames) {
            val bass = (0.4 * sin(2.0 * PI * 80.0 * n / 48_000.0) * 32767.0).toInt().toShort()
            bassBuf.putShort(bass).putShort(bass)
            val vocal = (0.4 * sin(2.0 * PI * 1000.0 * n / 48_000.0) * 32767.0).toInt().toShort()
            vocalBuf.putShort(vocal).putShort(vocal)
        }
        bassBuf.flip()
        vocalBuf.flip()

        karaokeProc.queueInput(bassBuf)
        val bassOut = karaokeProc.output
        var bassSq = 0.0
        repeat(frames * 2) {
            val s = bassOut.getShort().toDouble() / 32768.0
            bassSq += s * s
        }
        val bassOutRms = sqrt(bassSq / (frames * 2))

        karaokeProc.flush()
        karaokeProc.queueInput(vocalBuf)
        val vocalOut = karaokeProc.output
        var vocalSq = 0.0
        repeat(frames * 2) {
            val s = vocalOut.getShort().toDouble() / 32768.0
            vocalSq += s * s
        }
        val vocalOutRms = sqrt(vocalSq / (frames * 2))

        assertTrue("80 Hz bass punch should stay strong in Karaoke mode (rms=$bassOutRms)", bassOutRms > 0.20)
        assertTrue("Centered 1 kHz vocal should be strongly attenuated (rms=$vocalOutRms)", vocalOutRms < 0.04)
    }

    @Test
    fun deviceAudioProfilesRoundTripAndVocalFocusClamps() {
        assertEquals(-1f, AudioSettings.clampVocalFocus(-3f), 1e-4f)
        assertEquals(1f, AudioSettings.clampVocalFocus(4f), 1e-4f)
        assertEquals(0.45f, AudioSettings.clampVocalFocus(0.45f), 1e-4f)

        val profiles = mapOf(
            "usb:FiiO KA13" to DeviceAudioProfile(
                deviceKey = "usb:FiiO KA13",
                deviceName = "FiiO KA13",
                pureDirect = true,
                eqEnabled = false,
                eqPreset = EqPreset.HARMAN_IEM,
                bassBoostDb = 2.0f,
                spatialWidth = 0.35f,
                vocalFocus = -0.25f,
                soundCheck = true,
            ),
        )
        val encoded = DeviceAudioProfileStore.encodeProfiles(profiles)
        val decoded = DeviceAudioProfileStore.decodeProfiles(encoded)
        assertEquals(1, decoded.size)
        val restored = decoded["usb:FiiO KA13"]!!
        assertEquals(true, restored.pureDirect)
        assertEquals(EqPreset.HARMAN_IEM, restored.eqPreset)
        assertEquals(-0.25f, restored.vocalFocus, 1e-4f)
    }
}
