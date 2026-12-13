package com.lirava.music.playback.dsp

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.tanh

/**
 * Sample-accurate dual-stage (12 dB/oct) high-pass bass-swap and smooth gain [AudioProcessor]
 * attached exclusively to the outgoing AutoMix transition deck (`automixTailPlayer`).
 *
 * Uses per-sample exponential smoothing on both gain and sweep cutoff so deck handovers
 * and fades are 100% click-free and free of AudioTrack zipper noise.
 */
@OptIn(UnstableApi::class)
class AutomixOutgoingAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var targetSweepAmount = 0f

    @Volatile
    private var targetDeckGain = 1f

    private var smoothedSweep = 0.0
    private var smoothedGain = 1.0

    // Two cascaded 1-pole high-pass stages (12 dB/oct) per channel (up to 8 channels)
    private val hp1PrevIn = DoubleArray(8)
    private val hp1PrevOut = DoubleArray(8)
    private val hp2PrevIn = DoubleArray(8)
    private val hp2PrevOut = DoubleArray(8)

    fun setSweepAmount(amount: Float) {
        targetSweepAmount = amount.coerceIn(0f, 1f)
    }

    fun setDeckGain(gain: Float) {
        targetDeckGain = gain.coerceIn(0f, 1f)
    }

    fun snapGainAndSweep(gain: Float, sweep: Float = 0f) {
        val g = gain.coerceIn(0f, 1f)
        val s = sweep.coerceIn(0f, 1f)
        targetDeckGain = g
        targetSweepAmount = s
        smoothedGain = g.toDouble()
        smoothedSweep = s.toDouble()
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val goalSweep = targetSweepAmount.toDouble()
        val goalGain = targetDeckGain.toDouble()
        val outputBuffer = replaceOutputBuffer(remaining)

        val bypassGain = abs(goalGain - 1.0) < 0.0005 && abs(smoothedGain - 1.0) < 0.0005
        val bypassSweep = goalSweep <= 0.004 && smoothedSweep <= 0.004
        if (bypassGain && bypassSweep) {
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        if (inputBuffer.order() != ByteOrder.LITTLE_ENDIAN) {
            inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
        }
        if (outputBuffer.order() != ByteOrder.LITTLE_ENDIAN) {
            outputBuffer.order(ByteOrder.LITTLE_ENDIAN)
        }

        val channels = inputAudioFormat.channelCount.coerceIn(1, hp1PrevIn.size)
        val sr = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        val encoding = inputAudioFormat.encoding
        val bytesPerSample = when (encoding) {
            C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_32BIT -> 4
            C.ENCODING_PCM_24BIT -> 3
            else -> 2
        }

        // ~8ms smoothing constant for zipper-free gain & filter glide
        val smoothCoeff = 1.0 - kotlin.math.exp(-1.0 / (sr.toDouble() * 0.008))
        val dt = 1.0 / sr.toDouble()
        val frames = (remaining / bytesPerSample) / channels

        var currentGain = smoothedGain
        var currentSweep = smoothedSweep

        for (frame in 0 until frames) {
            currentGain += (goalGain - currentGain) * smoothCoeff
            currentSweep += (goalSweep - currentSweep) * smoothCoeff

            val applyFilter = currentSweep > 0.004
            val hpAlpha = if (applyFilter) {
                // Exponential perceptual sweep from 38 Hz -> 520 Hz
                val cutoffHz = 38.0 * Math.pow(13.68, currentSweep)
                val rc = 1.0 / (2.0 * PI * cutoffHz)
                rc / (rc + dt)
            } else {
                0.0
            }

            for (ch in 0 until channels) {
                var sample = readSampleNormalized(inputBuffer, encoding)
                if (applyFilter) {
                    val y1 = hpAlpha * (hp1PrevOut[ch] + sample - hp1PrevIn[ch])
                    hp1PrevIn[ch] = sample
                    hp1PrevOut[ch] = if (y1.isFinite()) y1 else 0.0

                    val y2 = hpAlpha * (hp2PrevOut[ch] + hp1PrevOut[ch] - hp2PrevIn[ch])
                    hp2PrevIn[ch] = hp1PrevOut[ch]
                    hp2PrevOut[ch] = if (y2.isFinite()) y2 else 0.0

                    // Cross-blend dry/filtered smoothly for the very first 12% of sweep so onset is invisible
                    val wetMix = (currentSweep / 0.12).coerceIn(0.0, 1.0)
                    sample = sample * (1.0 - wetMix) + hp2PrevOut[ch] * wetMix
                } else {
                    hp1PrevIn[ch] = sample
                    hp1PrevOut[ch] = sample
                    hp2PrevIn[ch] = sample
                    hp2PrevOut[ch] = sample
                }
                sample *= currentGain
                val limited = if (sample > 0.98 || sample < -0.98) tanh(sample) else sample
                writeSampleNormalized(outputBuffer, encoding, limited)
            }
        }
        smoothedGain = currentGain
        smoothedSweep = currentSweep

        while (inputBuffer.hasRemaining()) {
            outputBuffer.put(inputBuffer.get())
        }
        outputBuffer.flip()
    }

    override fun onFlush() {
        hp1PrevIn.fill(0.0)
        hp1PrevOut.fill(0.0)
        hp2PrevIn.fill(0.0)
        hp2PrevOut.fill(0.0)
    }

    override fun onReset() {
        hp1PrevIn.fill(0.0)
        hp1PrevOut.fill(0.0)
        hp2PrevIn.fill(0.0)
        hp2PrevOut.fill(0.0)
        targetSweepAmount = 0f
        targetDeckGain = 1f
        smoothedSweep = 0.0
        smoothedGain = 1.0
    }

    private fun readSampleNormalized(buf: ByteBuffer, encoding: Int): Double = when (encoding) {
        C.ENCODING_PCM_FLOAT -> buf.getFloat().toDouble()
        C.ENCODING_PCM_32BIT -> buf.getInt().toDouble() / 2147483648.0
        C.ENCODING_PCM_24BIT -> {
            val b0 = buf.get().toInt() and 0xFF
            val b1 = buf.get().toInt() and 0xFF
            val b2 = buf.get().toInt()
            val signed24 = (b2 shl 16) or (b1 shl 8) or b0
            signed24.toDouble() / 8388608.0
        }
        else -> buf.getShort().toDouble() / 32768.0
    }

    private fun writeSampleNormalized(buf: ByteBuffer, encoding: Int, sample: Double) {
        when (encoding) {
            C.ENCODING_PCM_FLOAT -> buf.putFloat(sample.toFloat())
            C.ENCODING_PCM_32BIT -> {
                val v = (sample * 2147483647.0).toLong().coerceIn(-2147483648L, 2147483647L).toInt()
                buf.putInt(v)
            }
            C.ENCODING_PCM_24BIT -> {
                val v = (sample * 8388607.0).toInt().coerceIn(-8388608, 8388607)
                buf.put((v and 0xFF).toByte())
                buf.put(((v ushr 8) and 0xFF).toByte())
                buf.put(((v ushr 16) and 0xFF).toByte())
            }
            else -> {
                val v = (sample * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                buf.putShort(v)
            }
        }
    }
}
