package com.lirava.music.playback.dsp

import kotlin.math.roundToInt

/**
 * Standard ISO octave-spaced center frequencies for Lirava's 10-band graphic equalizer.
 */
object EqualizerPresets {
    val BAND_FREQUENCIES_HZ: IntArray = intArrayOf(
        31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000,
    )

    val BAND_LABELS: List<String> = listOf(
        "31", "62", "125", "250", "500", "1K", "2K", "4K", "8K", "16K",
    )

    const val BAND_COUNT = 10
    const val MIN_GAIN_DB = -12f
    const val MAX_GAIN_DB = 12f

    fun clampGainDb(gainDb: Float): Float = gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)

    fun normalizeBands(raw: List<Float>): List<Float> =
        List(BAND_COUNT) { idx ->
            val v = raw.getOrElse(idx) { 0f }
            if (v.isFinite()) clampGainDb(v) else 0f
        }

    fun encodeBandGains(bands: List<Float>): String =
        normalizeBands(bands).joinToString(",") { g ->
            val rounded = (g * 10f).roundToInt() / 10f
            rounded.toString()
        }

    fun decodeBandGains(encoded: String?): List<Float> {
        if (encoded.isNullOrBlank()) return EqPreset.FLAT.gainsDb
        val parsed = encoded.split(",").mapNotNull { it.trim().toFloatOrNull() }
        return normalizeBands(parsed)
    }
}

enum class EqPreset(
    val label: String,
    val gainsDb: List<Float>,
) {
    FLAT(
        label = "Flat",
        gainsDb = listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
    ),
    ACOUSTIC(
        label = "Acoustic",
        gainsDb = listOf(2.5f, 2.0f, 1.0f, 0.5f, 1.0f, 1.5f, 2.0f, 2.5f, 2.0f, 1.5f),
    ),
    BASS_BOOST(
        label = "Bass Boost",
        gainsDb = listOf(5.5f, 4.5f, 3.0f, 1.5f, 0f, 0f, 0f, 0.5f, 1.0f, 1.0f),
    ),
    VOCAL(
        label = "Vocal",
        gainsDb = listOf(-1.5f, -1.0f, 0f, 1.5f, 3.0f, 3.5f, 2.5f, 1.0f, 0f, -0.5f),
    ),
    LATE_NIGHT(
        label = "Late Night",
        gainsDb = listOf(3.0f, 2.0f, 0.5f, -0.5f, -1.0f, 0f, 1.0f, 1.5f, 2.0f, 2.5f),
    ),
    STUDIO(
        label = "Studio",
        gainsDb = listOf(1.0f, 0.5f, 0f, -0.5f, 0f, 0.5f, 1.0f, 1.5f, 1.5f, 1.0f),
    ),
    TREBLE_BOOST(
        label = "Treble",
        gainsDb = listOf(0f, 0f, 0f, 0f, 0.5f, 1.0f, 2.5f, 3.5f, 4.5f, 5.0f),
    ),
    HARMAN_IEM(
        label = "Harman IEM",
        gainsDb = listOf(3.0f, 2.5f, 1.0f, -0.5f, 0f, 0.5f, 2.0f, 2.5f, 1.0f, 0.5f),
    ),
    WARM_TUBE(
        label = "Warm Analog",
        gainsDb = listOf(2.0f, 2.5f, 2.0f, 1.0f, 0.5f, 0f, -0.5f, -1.0f, -1.5f, -2.0f),
    ),
    CUSTOM(
        label = "Custom",
        gainsDb = listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
    ),
}
