package com.lirava.music.playback.dsp

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.tanh

/**
 * Zero-allocation high-pass bass-swap [AudioProcessor] attached exclusively to the
 * outgoing AutoMix transition deck so outgoing kick/sub-bass clears cleanly as the
 * incoming track fades in on the primary deck.
 */
@OptIn(UnstableApi::class)
class AutomixOutgoingAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var sweepAmount = 0f

    private val hpPrevIn = DoubleArray(8)
    private val hpPrevOut = DoubleArray(8)

    fun setSweepAmount(amount: Float) {
        sweepAmount = amount.coerceIn(0f, 1f)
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

        val sweep = sweepAmount
        val outputBuffer = replaceOutputBuffer(remaining)
        if (sweep <= 0.005f) {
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

        val channels = inputAudioFormat.channelCount.coerceIn(1, hpPrevIn.size)
        val sr = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        val encoding = inputAudioFormat.encoding
        val bytesPerSample = when (encoding) {
            C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_32BIT -> 4
            C.ENCODING_PCM_24BIT -> 3
            else -> 2
        }

        // Smooth DJ high-pass sweep from 40 Hz -> 480 Hz to clear low-end mud during transitions
        val cutoffHz = 40.0 + sweep.toDouble() * 440.0
        val rc = 1.0 / (2.0 * PI * cutoffHz)
        val dt = 1.0 / sr.toDouble()
        val hpAlpha = rc / (rc + dt)

        val frames = (remaining / bytesPerSample) / channels
        for (frame in 0 until frames) {
            for (ch in 0 until channels) {
                val sample = readSampleNormalized(inputBuffer, encoding)
                val y = hpAlpha * (hpPrevOut[ch] + sample - hpPrevIn[ch])
                hpPrevIn[ch] = sample
                hpPrevOut[ch] = if (y.isFinite()) y else 0.0
                val limited = if (hpPrevOut[ch] > 0.98 || hpPrevOut[ch] < -0.98) {
                    tanh(hpPrevOut[ch])
                } else {
                    hpPrevOut[ch]
                }
                writeSampleNormalized(outputBuffer, encoding, limited)
            }
        }
        while (inputBuffer.hasRemaining()) {
            outputBuffer.put(inputBuffer.get())
        }
        outputBuffer.flip()
    }

    override fun onFlush() {
        hpPrevIn.fill(0.0)
        hpPrevOut.fill(0.0)
    }

    override fun onReset() {
        hpPrevIn.fill(0.0)
        hpPrevOut.fill(0.0)
        sweepAmount = 0f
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
