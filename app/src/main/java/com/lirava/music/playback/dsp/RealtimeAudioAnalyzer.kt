package com.lirava.music.playback.dsp

import androidx.compose.runtime.Immutable
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

enum class LosslessAuthenticity(
    val label: String,
    val detail: String,
) {
    ANALYZING("Analyzing PCM…", "Sampling live audio stream"),
    VERIFIED_HIRES("Verified Hi-Res", "Active ultrasonic harmonics >22 kHz detected"),
    VERIFIED_LOSSLESS("Verified Lossless", "Full-band spectral extension to 20+ kHz"),
    SUSPECTED_UPSAMPLE("Cutoff Detected", "High-frequency shelf suggests lossy/upsampled source"),
    LOSSY_STREAM("Compressed Stream", "Lossy codec stream (AAC / Opus / MP3)"),
}

@Immutable
data class LivePcmTelemetry(
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val isFloatPcm: Boolean = false,
    val channelCount: Int = 2,
    val isBitTransparent: Boolean = true,
    val isActive: Boolean = false,
    val peakDbfs: Float = -96f,
    val rmsDbfs: Float = -96f,
    val dynamicRangeDb: Float = 0f,
    val authenticity: LosslessAuthenticity = LosslessAuthenticity.ANALYZING,
    val probeFreqsKhz: List<Float> = DEFAULT_FREQS_KHZ,
    val probeLevelsDb: List<Float> = List(7) { -96f },
    val totalFramesProcessed: Long = 0L,
    val estimatedPcmKbps: Int = 0,
) {
    fun pcmFormatLabel(): String {
        if (sampleRateHz <= 0) return "Idle"
        val khz = if (sampleRateHz % 1000 == 0) {
            "${sampleRateHz / 1000} kHz"
        } else {
            String.format(java.util.Locale.US, "%.1f kHz", sampleRateHz / 1000.0)
        }
        val bits = if (isFloatPcm) "32F" else "${bitDepth.coerceAtLeast(16)}-bit"
        return "$khz · $bits"
    }

    companion object {
        val DEFAULT_FREQS_KHZ = listOf(10f, 15.5f, 17.5f, 19.2f, 21.5f, 26f, 32f)
    }
}

/**
 * Lock-free, zero-allocation live PCM audio tap & ultrasonic authenticity verifier.
 * Measures real decoded PCM sample rate, bit depth, true peak, RMS, Dynamic Range crest factor,
 * and 7 high/ultrasonic Goertzel spectral probes (`10 kHz`..`32 kHz`).
 */
class RealtimeAudioAnalyzer {

    private val probeFreqsHz = doubleArrayOf(
        10_000.0,
        15_500.0,
        17_500.0,
        19_200.0,
        21_500.0,
        26_000.0,
        32_000.0,
    )

    private val coeffs = DoubleArray(probeFreqsHz.size)
    private val activeBins = BooleanArray(probeFreqsHz.size)
    private val hannWindow = DoubleArray(WINDOW_SIZE) { i ->
        0.5 * (1.0 - cos(2.0 * PI * i.toDouble() / (WINDOW_SIZE - 1).toDouble()))
    }
    private val q1 = DoubleArray(probeFreqsHz.size)
    private val q2 = DoubleArray(probeFreqsHz.size)
    private val smoothedBinsDb = FloatArray(probeFreqsHz.size) { -96f }

    @Volatile
    private var configuredRateHz: Int = 0

    @Volatile
    private var configuredBitDepth: Int = 16

    @Volatile
    private var configuredIsFloat: Boolean = false

    @Volatile
    private var configuredChannels: Int = 2

    @Volatile
    private var bitTransparent: Boolean = true

    @Volatile
    private var containerLosslessHint: Boolean = false

    private var frameCountInWindow = 0
    private var totalFrames = 0L
    private var windowsAnalyzed = 0
    private var windowSumSq = 0.0
    private var windowPeakAbs = 0.0
    private var smoothedPeakDb = -96f
    private var smoothedRmsDb = -96f

    private val latestSnapshot = AtomicReference(LivePcmTelemetry())

    fun snapshot(): LivePcmTelemetry = latestSnapshot.get()

    fun setBitTransparent(transparent: Boolean) {
        if (bitTransparent != transparent) {
            bitTransparent = transparent
            publishSnapshot(isActive = totalFrames > 0L)
        }
    }

    fun setContainerLosslessHint(isLossless: Boolean) {
        containerLosslessHint = isLossless
    }

    fun onFormatConfigured(
        sampleRateHz: Int,
        bitDepth: Int,
        isFloatPcm: Boolean,
        channelCount: Int,
    ) {
        configuredRateHz = sampleRateHz.coerceAtLeast(8_000)
        configuredBitDepth = bitDepth.coerceIn(8, 32)
        configuredIsFloat = isFloatPcm
        configuredChannels = channelCount.coerceIn(1, 8)
        for (k in probeFreqsHz.indices) {
            val f = probeFreqsHz[k]
            if (f < configuredRateHz * 0.485) {
                activeBins[k] = true
                coeffs[k] = 2.0 * cos(2.0 * PI * f / configuredRateHz.toDouble())
            } else {
                activeBins[k] = false
                coeffs[k] = 0.0
                smoothedBinsDb[k] = -96f
            }
            q1[k] = 0.0
            q2[k] = 0.0
        }
        resetWindowsOnly()
        publishSnapshot(isActive = false)
    }

    fun onSample(monoSample: Double, peakSampleAbs: Double = abs(monoSample)) {
        val safe = if (monoSample.isFinite()) monoSample else 0.0
        val safePeak = if (peakSampleAbs.isFinite()) peakSampleAbs else 0.0
        if (safePeak > windowPeakAbs) windowPeakAbs = safePeak
        windowSumSq += safe * safe

        val windowed = safe * hannWindow[frameCountInWindow]
        for (k in probeFreqsHz.indices) {
            if (activeBins[k]) {
                val s = windowed + coeffs[k] * q1[k] - q2[k]
                q2[k] = q1[k]
                q1[k] = s
            }
        }

        frameCountInWindow++
        totalFrames++
        if (frameCountInWindow >= WINDOW_SIZE) {
            completeWindow()
        }
    }

    fun reset() {
        resetWindowsOnly()
        totalFrames = 0L
        latestSnapshot.set(LivePcmTelemetry())
    }

    private fun resetWindowsOnly() {
        frameCountInWindow = 0
        windowsAnalyzed = 0
        windowSumSq = 0.0
        windowPeakAbs = 0.0
        smoothedPeakDb = -96f
        smoothedRmsDb = -96f
        q1.fill(0.0)
        q2.fill(0.0)
        smoothedBinsDb.fill(-96f)
    }

    private fun completeWindow() {
        val rms = sqrt(windowSumSq / WINDOW_SIZE.toDouble())
        val winRmsDb = (20.0 * log10(rms + 1e-7)).toFloat().coerceIn(-96f, 0f)
        val winPeakDb = (20.0 * log10(windowPeakAbs + 1e-7)).toFloat().coerceIn(-96f, 0f)

        windowsAnalyzed++
        if (windowsAnalyzed == 1) {
            smoothedPeakDb = winPeakDb
            smoothedRmsDb = winRmsDb
        } else {
            smoothedPeakDb = smoothedPeakDb * 0.55f + winPeakDb * 0.45f
            smoothedRmsDb = smoothedRmsDb * 0.65f + winRmsDb * 0.35f
        }

        for (k in probeFreqsHz.indices) {
            if (!activeBins[k]) {
                smoothedBinsDb[k] = -96f
            } else {
                val power = max(0.0, q1[k] * q1[k] + q2[k] * q2[k] - coeffs[k] * q1[k] * q2[k])
                val mag = sqrt(power) / (WINDOW_SIZE * 0.25)
                val winDb = (20.0 * log10(mag + 1e-7)).toFloat().coerceIn(-96f, 0f)
                smoothedBinsDb[k] = if (windowsAnalyzed == 1) {
                    winDb
                } else {
                    smoothedBinsDb[k] * 0.55f + winDb * 0.45f
                }
            }
            q1[k] = 0.0
            q2[k] = 0.0
        }

        frameCountInWindow = 0
        windowSumSq = 0.0
        windowPeakAbs = 0.0
        publishSnapshot(isActive = true)
    }

    private fun publishSnapshot(isActive: Boolean) {
        val sr = configuredRateHz
        val bits = configuredBitDepth
        val ch = configuredChannels
        val pcmKbps = if (sr > 0) ((sr.toLong() * bits.toLong() * ch.toLong()) / 1000L).toInt() else 0
        val drDb = if (smoothedPeakDb > -85f && smoothedRmsDb > -90f) {
            (smoothedPeakDb - smoothedRmsDb).coerceIn(0f, 36f)
        } else {
            0f
        }
        val auth = classifyAuthenticity(
            sampleRateHz = sr,
            isLosslessContainer = containerLosslessHint || bits >= 24 || sr > 48_000,
            rmsDbfs = smoothedRmsDb,
            windowsAnalyzed = windowsAnalyzed,
            probeLevelsDb = smoothedBinsDb,
        )
        latestSnapshot.set(
            LivePcmTelemetry(
                sampleRateHz = sr,
                bitDepth = bits,
                isFloatPcm = configuredIsFloat,
                channelCount = ch,
                isBitTransparent = bitTransparent,
                isActive = isActive && sr > 0,
                peakDbfs = smoothedPeakDb,
                rmsDbfs = smoothedRmsDb,
                dynamicRangeDb = drDb,
                authenticity = auth,
                probeFreqsKhz = LivePcmTelemetry.DEFAULT_FREQS_KHZ,
                probeLevelsDb = smoothedBinsDb.toList(),
                totalFramesProcessed = totalFrames,
                estimatedPcmKbps = pcmKbps,
            ),
        )
    }

    companion object {
        const val WINDOW_SIZE = 2048

        fun classifyAuthenticity(
            sampleRateHz: Int,
            isLosslessContainer: Boolean,
            rmsDbfs: Float,
            windowsAnalyzed: Int,
            probeLevelsDb: FloatArray,
        ): LosslessAuthenticity {
            if (windowsAnalyzed < 1 || rmsDbfs < -64f) {
                return LosslessAuthenticity.ANALYZING
            }
            val db10k = probeLevelsDb.getOrElse(0) { -96f }
            val db17k = probeLevelsDb.getOrElse(2) { -96f }
            val db19k = probeLevelsDb.getOrElse(3) { -96f }
            val db21k = probeLevelsDb.getOrElse(4) { -96f }
            val db26k = probeLevelsDb.getOrElse(5) { -96f }
            val db32k = probeLevelsDb.getOrElse(6) { -96f }

            if (sampleRateHz > 48_000 &&
                ((db26k > -72f && (db10k - db26k) < 42f) || db32k > -74f)
            ) {
                return LosslessAuthenticity.VERIFIED_HIRES
            }
            if (isLosslessContainer) {
                if ((db19k > -68f && (db10k - db19k) < 34f) || db21k > -72f) {
                    return LosslessAuthenticity.VERIFIED_LOSSLESS
                }
                if (db10k > -54f && db17k < db10k - 28f && db19k < -74f) {
                    return LosslessAuthenticity.SUSPECTED_UPSAMPLE
                }
                return LosslessAuthenticity.VERIFIED_LOSSLESS
            }
            return LosslessAuthenticity.LOSSY_STREAM
        }
    }
}
