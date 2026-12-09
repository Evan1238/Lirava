package com.lirava.music.playback.dsp

import androidx.compose.runtime.Immutable
import kotlin.math.roundToInt
import kotlin.math.sqrt

@Immutable
data class AutomixMetrics(
    val estimatedBpm: Int? = null,
    val currentRms: Float = 0f,
    val isLowEnergyOutro: Boolean = false,
)

/**
 * Lightweight zero-allocation real-time PCM energy & onset BPM analyzer
 * backing Lirava's Automix DJ phrase-matching engine.
 */
class AutomixAnalyzer {
    private val onsetIntervalsMs = LongArray(24)
    private var onsetCount = 0
    private var onsetWriteIdx = 0

    private var windowSumSq = 0.0
    private var windowCount = 0
    private var elapsedSamples = 0L

    private var localAvgRms = 0.0
    private var trackAvgRms = 0.0
    private var shortTermRms = 0.0
    private var windowsSeen = 0
    private var lastOnsetMs = -10_000L

    @Volatile
    private var snapshot = AutomixMetrics()

    fun onSample(monoSample: Double, sampleRateHz: Int) {
        if (sampleRateHz <= 0) return
        val s = if (monoSample.isFinite()) monoSample else 0.0
        windowSumSq += s * s
        windowCount++
        elapsedSamples++

        val windowSize = (sampleRateHz / 43).coerceAtLeast(256)
        if (windowCount >= windowSize) {
            val windowRms = sqrt((windowSumSq / windowCount.toDouble()).coerceAtLeast(0.0))
            windowSumSq = 0.0
            windowCount = 0
            windowsSeen++

            localAvgRms = if (windowsSeen == 1) windowRms else localAvgRms * 0.86 + windowRms * 0.14
            trackAvgRms = if (windowsSeen == 1) windowRms else trackAvgRms * 0.992 + windowRms * 0.008
            shortTermRms = if (windowsSeen == 1) windowRms else shortTermRms * 0.92 + windowRms * 0.08

            val timeMs = (elapsedSamples * 1000L) / sampleRateHz.toLong()
            if (windowsSeen > 6 && windowRms > localAvgRms * 1.45 && windowRms > 0.03) {
                val deltaMs = timeMs - lastOnsetMs
                if (deltaMs >= 280L) {
                    if (lastOnsetMs >= 0L && deltaMs in 280L..2_400L) {
                        onsetIntervalsMs[onsetWriteIdx] = deltaMs
                        onsetWriteIdx = (onsetWriteIdx + 1) % onsetIntervalsMs.size
                        if (onsetCount < onsetIntervalsMs.size) onsetCount++
                    }
                    lastOnsetMs = timeMs
                }
            }

            if (windowsSeen % 4 == 0) {
                val bpm = estimateBpmOrNull()
                val lowEnergy = windowsSeen > 120 &&
                    trackAvgRms > 0.04 &&
                    shortTermRms < trackAvgRms * 0.48
                snapshot = AutomixMetrics(
                    estimatedBpm = bpm,
                    currentRms = shortTermRms.toFloat(),
                    isLowEnergyOutro = lowEnergy,
                )
            }
        }
    }

    fun metrics(): AutomixMetrics = snapshot

    fun reset() {
        onsetIntervalsMs.fill(0L)
        onsetCount = 0
        onsetWriteIdx = 0
        windowSumSq = 0.0
        windowCount = 0
        elapsedSamples = 0L
        localAvgRms = 0.0
        trackAvgRms = 0.0
        shortTermRms = 0.0
        windowsSeen = 0
        lastOnsetMs = -10_000L
        snapshot = AutomixMetrics()
    }

    private fun estimateBpmOrNull(): Int? {
        if (onsetCount < 4) return null
        val sorted = LongArray(onsetCount) { idx -> onsetIntervalsMs[idx] }
        sorted.sort()
        val medianMs = sorted[onsetCount / 2].coerceAtLeast(1L)
        var bpm = 60_000.0 / medianMs.toDouble()
        while (bpm < 70.0) bpm *= 2.0
        while (bpm > 175.0) bpm *= 0.5
        return bpm.roundToInt().coerceIn(70, 175)
    }

    companion object {
        /**
         * Returns an 8-beat phrase transition window in milliseconds based on detected BPM.
         */
        fun computePhraseCrossfadeMs(bpm: Int?): Long =
            if (bpm != null && bpm in 60..200) {
                (8L * 60_000L / bpm.toLong()).coerceIn(3_500L, 9_500L)
            } else {
                6_000L
            }
    }
}
