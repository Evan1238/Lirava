package com.lirava.music.playback.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Stereo/multi-channel Robert Bristow-Johnson (RBJ) peaking biquad EQ filter
 * operating in 64-bit floating point precision to prevent low-frequency quantization noise.
 */
class PeakingBiquadFilter(maxChannels: Int = 8) {
    private val capacity = maxChannels.coerceAtLeast(2)
    private val x1 = DoubleArray(capacity)
    private val x2 = DoubleArray(capacity)
    private val y1 = DoubleArray(capacity)
    private val y2 = DoubleArray(capacity)

    @Volatile
    private var b0: Double = 1.0
    @Volatile
    private var b1: Double = 0.0
    @Volatile
    private var b2: Double = 0.0
    @Volatile
    private var a1: Double = 0.0
    @Volatile
    private var a2: Double = 0.0
    @Volatile
    var isBypass: Boolean = true
        private set

    fun configure(
        sampleRateHz: Int,
        centerFreqHz: Double,
        q: Double = 1.41,
        gainDb: Double,
    ) {
        if (sampleRateHz <= 0 || abs(gainDb) < 0.05 || centerFreqHz >= sampleRateHz * 0.48) {
            b0 = 1.0
            b1 = 0.0
            b2 = 0.0
            a1 = 0.0
            a2 = 0.0
            isBypass = true
            return
        }

        val a = 10.0.pow(gainDb / 40.0)
        val omega = 2.0 * PI * centerFreqHz / sampleRateHz.toDouble()
        val sinW = sin(omega)
        val cosW = cos(omega)
        val alpha = sinW / (2.0 * q.coerceAtLeast(0.25))

        val rawB0 = 1.0 + alpha * a
        val rawB1 = -2.0 * cosW
        val rawB2 = 1.0 - alpha * a
        val rawA0 = 1.0 + alpha / a
        val rawA1 = -2.0 * cosW
        val rawA2 = 1.0 - alpha / a

        val invA0 = 1.0 / rawA0
        b0 = rawB0 * invA0
        b1 = rawB1 * invA0
        b2 = rawB2 * invA0
        a1 = rawA1 * invA0
        a2 = rawA2 * invA0
        isBypass = false
    }

    fun processSample(channel: Int, x: Double): Double {
        if (isBypass || channel !in 0 until capacity) return x
        val y = b0 * x + b1 * x1[channel] + b2 * x2[channel] - a1 * y1[channel] - a2 * y2[channel]
        x2[channel] = x1[channel]
        x1[channel] = x
        y2[channel] = y1[channel]
        y1[channel] = if (y.isFinite()) y else 0.0
        return y1[channel]
    }

    fun resetState() {
        x1.fill(0.0)
        x2.fill(0.0)
        y1.fill(0.0)
        y2.fill(0.0)
    }
}

/**
 * Musical 64-bit RBJ Low-Shelf biquad filter at 80 Hz for Sub-Bass Boost without muddying mids.
 */
class LowShelfBiquadFilter(maxChannels: Int = 8) {
    private val capacity = maxChannels.coerceAtLeast(2)
    private val x1 = DoubleArray(capacity)
    private val x2 = DoubleArray(capacity)
    private val y1 = DoubleArray(capacity)
    private val y2 = DoubleArray(capacity)

    @Volatile
    private var b0: Double = 1.0
    @Volatile
    private var b1: Double = 0.0
    @Volatile
    private var b2: Double = 0.0
    @Volatile
    private var a1: Double = 0.0
    @Volatile
    private var a2: Double = 0.0
    @Volatile
    var isBypass: Boolean = true
        private set

    fun configure(
        sampleRateHz: Int,
        cutoffFreqHz: Double = 80.0,
        slope: Double = 0.75,
        gainDb: Double,
    ) {
        if (sampleRateHz <= 0 || abs(gainDb) < 0.05 || cutoffFreqHz >= sampleRateHz * 0.45) {
            b0 = 1.0
            b1 = 0.0
            b2 = 0.0
            a1 = 0.0
            a2 = 0.0
            isBypass = true
            return
        }

        val a = 10.0.pow(gainDb / 40.0)
        val omega = 2.0 * PI * cutoffFreqHz / sampleRateHz.toDouble()
        val sinW = sin(omega)
        val cosW = cos(omega)
        val alpha = sinW / 2.0 * sqrt((a + 1.0 / a) * (1.0 / slope.coerceIn(0.2, 1.5) - 1.0) + 2.0)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val rawB0 = a * ((a + 1.0) - (a - 1.0) * cosW + twoSqrtAAlpha)
        val rawB1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW)
        val rawB2 = a * ((a + 1.0) - (a - 1.0) * cosW - twoSqrtAAlpha)
        val rawA0 = (a + 1.0) + (a - 1.0) * cosW + twoSqrtAAlpha
        val rawA1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW)
        val rawA2 = (a + 1.0) + (a - 1.0) * cosW - twoSqrtAAlpha

        val invA0 = 1.0 / rawA0
        b0 = rawB0 * invA0
        b1 = rawB1 * invA0
        b2 = rawB2 * invA0
        a1 = rawA1 * invA0
        a2 = rawA2 * invA0
        isBypass = false
    }

    fun processSample(channel: Int, x: Double): Double {
        if (isBypass || channel !in 0 until capacity) return x
        val y = b0 * x + b1 * x1[channel] + b2 * x2[channel] - a1 * y1[channel] - a2 * y2[channel]
        x2[channel] = x1[channel]
        x1[channel] = x
        y2[channel] = y1[channel]
        y1[channel] = if (y.isFinite()) y else 0.0
        return y1[channel]
    }

    fun resetState() {
        x1.fill(0.0)
        x2.fill(0.0)
        y1.fill(0.0)
        y2.fill(0.0)
    }
}
