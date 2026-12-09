package com.lirava.music.playback.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Lightweight 16-band Goertzel-style sub-band PCM spectrum analyzer running lock-free inside
 * [EqualizerAudioProcessor] without requiring `RECORD_AUDIO` permission.
 */
class SpectrumAnalyzer {
    private val bandFreqsHz = doubleArrayOf(
        45.0, 75.0, 120.0, 180.0,
        260.0, 380.0, 560.0, 820.0,
        1200.0, 1750.0, 2500.0, 3600.0,
        5200.0, 7400.0, 10500.0, 14500.0,
    )
    private val coeffs = DoubleArray(BAND_COUNT)
    private val q1 = DoubleArray(BAND_COUNT)
    private val q2 = DoubleArray(BAND_COUNT)
    private val smoothed = FloatArray(BAND_COUNT)
    private var configuredRate = 0
    private var blockCounter = 0

    @Volatile
    private var snapshotBars = FloatArray(BAND_COUNT)

    fun onSample(monoSample: Double, sampleRateHz: Int) {
        if (sampleRateHz <= 0) return
        if (sampleRateHz != configuredRate) {
            configuredRate = sampleRateHz
            for (i in 0 until BAND_COUNT) {
                val omega = 2.0 * PI * bandFreqsHz[i].coerceAtMost(sampleRateHz * 0.45) / sampleRateHz.toDouble()
                coeffs[i] = 2.0 * cos(omega)
            }
            resetRegisters()
        }

        val s = if (monoSample.isFinite()) monoSample else 0.0
        for (i in 0 until BAND_COUNT) {
            val q0 = coeffs[i] * q1[i] - q2[i] + s
            q2[i] = q1[i]
            q1[i] = q0
        }

        blockCounter++
        val blockSize = (sampleRateHz / 45).coerceAtLeast(256)
        if (blockCounter >= blockSize) {
            val invN = 2.0 / blockSize.toDouble()
            val out = FloatArray(BAND_COUNT)
            for (i in 0 until BAND_COUNT) {
                val magSq = (q1[i] * q1[i] + q2[i] * q2[i] - coeffs[i] * q1[i] * q2[i]).coerceAtLeast(0.0)
                val rawMag = sqrt(magSq) * invN
                // Gentle perceptual tilt so highs & lows sit balanced together
                val tilt = 1.0 + i * 0.14
                val norm = (abs(rawMag) * tilt * 3.8).toFloat().coerceIn(0f, 1f)
                val prev = smoothed[i]
                smoothed[i] = if (norm >= prev) {
                    prev * 0.35f + norm * 0.65f
                } else {
                    prev * 0.78f + norm * 0.22f
                }
                out[i] = smoothed[i]
                q1[i] = 0.0
                q2[i] = 0.0
            }
            snapshotBars = out
            blockCounter = 0
        }
    }

    fun snapshot(): FloatArray = snapshotBars

    fun reset() {
        resetRegisters()
        smoothed.fill(0f)
        snapshotBars = FloatArray(BAND_COUNT)
    }

    private fun resetRegisters() {
        q1.fill(0.0)
        q2.fill(0.0)
        blockCounter = 0
    }

    companion object {
        const val BAND_COUNT = 16
    }
}
