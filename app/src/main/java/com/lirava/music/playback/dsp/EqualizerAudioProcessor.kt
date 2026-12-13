package com.lirava.music.playback.dsp

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Media3 [AudioProcessor] supporting native `16-bit`, `24-bit`, `32-bit` int PCM and
 * `32-bit float` PCM pipelines:
 * - True byte-for-byte **Pure Direct** pass-through with zero DSP mutation
 * - Real-time lock-free [RealtimeAudioAnalyzer] feeding ultrasonic & DR proof metrics
 * - 10-band biquad EQ, Sub-Bass Shelf, Spatial Width, Bass-preserving Vocal Focus,
 *   Sound Check leveling, and Automix DJ sweep
 */
@OptIn(UnstableApi::class)
class EqualizerAudioProcessor : BaseAudioProcessor() {

    private data class DspConfig(
        val pureDirectEnabled: Boolean = false,
        val eqEnabled: Boolean = false,
        val bandGainsDb: List<Float> = EqPreset.FLAT.gainsDb,
        val soundCheckEnabled: Boolean = false,
        val channelBalance: Float = 0f,
        val automixEnabled: Boolean = false,
        val bassBoostDb: Float = 0f,
        val spatialWidth: Float = 0f,
        val vocalFocus: Float = 0f,
        val monoAudio: Boolean = false,
        val visualizerEnabled: Boolean = false,
    )

    private val desiredConfig = AtomicReference(DspConfig())
    private val bands = Array(EqualizerPresets.BAND_COUNT) { PeakingBiquadFilter() }
    private val bassShelf = LowShelfBiquadFilter()
    val automixAnalyzer = AutomixAnalyzer()
    val spectrumAnalyzer = SpectrumAnalyzer()
    val realtimeAnalyzer = RealtimeAudioAnalyzer()

    @Volatile
    private var configDirty = true
    @Volatile
    private var automixSweepAmount = 0f
    @Volatile
    private var automixIncomingBassDuck = 0f
    @Volatile
    private var automixDeckGain = 1f

    private var smoothedDeckGain = 1.0
    private var smoothedIncomingDuck = 0.0
    private val inHpPrevIn = DoubleArray(8)
    private val inHpPrevOut = DoubleArray(8)

    private var activePureDirect = false
    private var activeEqEnabled = false
    private var activeSoundCheck = false
    private var activeBalance = 0f
    private var activeAutomix = false
    private var activeBassBoostDb = 0f
    private var activeSpatialWidth = 0f
    private var activeVocalFocus = 0f
    private var activeMono = false
    private var activeVisualizer = false
    private var preampLinear = 1.0

    // 1-pole high-pass DJ sweep state (per-channel up to 8 channels)
    private val hpPrevIn = DoubleArray(8)
    private val hpPrevOut = DoubleArray(8)
    private val frameScratch = DoubleArray(8)

    // Cascaded 2-pole LPF for Bass-Preserving Vocal Focus (160 Hz crossover keeps kick & sub-bass intact)
    private var vocalMidLow1 = 0.0
    private var vocalMidLow2 = 0.0
    private var vocalBassAlpha = 0.02

    // Smooth RMS loudness tracker for Sound Check (ReplayGain-style real-time leveling)
    private var rmsEnvelope = 0.16
    private var scCurrentGain = 1.0

    fun updateSettings(
        eqEnabled: Boolean,
        bandGainsDb: List<Float>,
        soundCheckEnabled: Boolean,
        channelBalance: Float = 0f,
        automixEnabled: Boolean = false,
        bassBoostDb: Float = 0f,
        spatialWidth: Float = 0f,
        monoAudio: Boolean = false,
        visualizerEnabled: Boolean = false,
        pureDirectEnabled: Boolean = false,
        vocalFocus: Float = 0f,
    ) {
        desiredConfig.set(
            DspConfig(
                pureDirectEnabled = pureDirectEnabled,
                eqEnabled = eqEnabled,
                bandGainsDb = EqualizerPresets.normalizeBands(bandGainsDb),
                soundCheckEnabled = soundCheckEnabled,
                channelBalance = channelBalance.coerceIn(-1f, 1f),
                automixEnabled = automixEnabled,
                bassBoostDb = bassBoostDb.coerceIn(0f, 10f),
                spatialWidth = spatialWidth.coerceIn(0f, 1f),
                vocalFocus = vocalFocus.coerceIn(-1f, 1f),
                monoAudio = monoAudio,
                visualizerEnabled = visualizerEnabled,
            ),
        )
        configDirty = true
    }

    fun setAutomixSweepAmount(amount: Float) {
        automixSweepAmount = amount.coerceIn(0f, 1f)
    }

    /**
     * Smoothly ducks sub-bass (< 220 Hz) on the incoming AutoMix track while the outgoing
     * track still holds the low end, creating a clean DJ bass-swap transition.
     */
    fun setAutomixIncomingBassDuck(amount: Float) {
        automixIncomingBassDuck = amount.coerceIn(0f, 1f)
    }

    /**
     * Sample-smoothed deck gain multiplier (`0f..1f`) eliminating AudioTrack zipper noise
     * during dual-deck AutoMix handovers and fades.
     */
    fun setAutomixDeckGain(gain: Float) {
        automixDeckGain = gain.coerceIn(0f, 1f)
    }

    fun resetAutomixMixDsp() {
        automixSweepAmount = 0f
        automixIncomingBassDuck = 0f
        automixDeckGain = 1f
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val (bitDepth, isFloat) = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> 16 to false
            C.ENCODING_PCM_24BIT -> 24 to false
            C.ENCODING_PCM_32BIT -> 32 to false
            C.ENCODING_PCM_FLOAT -> 32 to true
            else -> return AudioProcessor.AudioFormat.NOT_SET
        }
        val sr = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        val dt = 1.0 / sr.toDouble()
        val rc = 1.0 / (2.0 * PI * 160.0)
        vocalBassAlpha = dt / (rc + dt)
        realtimeAnalyzer.onFormatConfigured(
            sampleRateHz = sr,
            bitDepth = bitDepth,
            isFloatPcm = isFloat,
            channelCount = inputAudioFormat.channelCount,
        )
        configDirty = true
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        syncCoefficientsIfNeeded()

        val channels = inputAudioFormat.channelCount.coerceIn(1, frameScratch.size)
        val sr = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        val encoding = inputAudioFormat.encoding
        val sweep = automixSweepAmount
        val targetDuck = automixIncomingBassDuck.toDouble()
        val targetMixGain = automixDeckGain.toDouble()

        val applyBalance = abs(activeBalance) > 0.01f
        val applySweep = activeAutomix && sweep > 0.005f
        val applyIncomingDuck = activeAutomix && (targetDuck > 0.005 || smoothedIncomingDuck > 0.005)
        val applyMixGain = abs(targetMixGain - 1.0) > 0.0005 || abs(smoothedDeckGain - 1.0) > 0.0005
        val applyBass = activeBassBoostDb > 0.1f
        val applySpatial = activeSpatialWidth > 0.02f && !activeMono
        val applyVocalFocus = abs(activeVocalFocus) > 0.02f && !activeMono && channels >= 2

        val isBypassed = activePureDirect || (
            !activeEqEnabled &&
                !activeSoundCheck &&
                !applyBalance &&
                !applySweep &&
                !applyIncomingDuck &&
                !applyMixGain &&
                !applyBass &&
                !applySpatial &&
                !applyVocalFocus &&
                !activeMono
            )

        realtimeAnalyzer.setBitTransparent(isBypassed)

        val outputBuffer = replaceOutputBuffer(remaining)
        if (isBypassed) {
            val tap = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            tapBufferToAnalyzers(tap, channels, encoding, activeAutomix, activeVisualizer)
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

        val applyEq = activeEqEnabled
        val applySc = activeSoundCheck
        val analyzeAutomix = activeAutomix
        val analyzeSpectrum = activeVisualizer
        val preamp = preampLinear

        val leftBalGain = if (applyBalance && channels >= 2 && activeBalance > 0f) {
            (1f - activeBalance).toDouble()
        } else {
            1.0
        }
        val rightBalGain = if (applyBalance && channels >= 2 && activeBalance < 0f) {
            (1f + activeBalance).toDouble()
        } else {
            1.0
        }
        val sideGain = if (applySpatial) 1.0 + activeSpatialWidth.toDouble() * 0.65 else 1.0

        val hpAlpha = if (applySweep) {
            val cutoffHz = 35.0 + sweep.toDouble() * 620.0
            val rc = 1.0 / (2.0 * PI * cutoffHz)
            val dt = 1.0 / sr.toDouble()
            rc / (rc + dt)
        } else {
            0.0
        }

        val bytesPerSample = bytesPerSampleForEncoding(encoding)
        val frames = (remaining / bytesPerSample) / channels
        val mixSmoothCoeff = 1.0 - kotlin.math.exp(-1.0 / (sr.toDouble() * 0.008))
        val inHpAlpha = run {
            val rc = 1.0 / (2.0 * PI * 210.0)
            val dt = 1.0 / sr.toDouble()
            rc / (rc + dt)
        }
        var curMixGain = smoothedDeckGain
        var curDuck = smoothedIncomingDuck

        for (frame in 0 until frames) {
            if (applyMixGain) {
                curMixGain += (targetMixGain - curMixGain) * mixSmoothCoeff
            }
            if (applyIncomingDuck) {
                curDuck += (targetDuck - curDuck) * mixSmoothCoeff
            }
            var monoSum = 0.0
            var peakInFrame = 0.0
            for (ch in 0 until channels) {
                var sample = readSampleNormalized(inputBuffer, encoding)
                val absS = abs(sample)
                if (absS > peakInFrame) peakInFrame = absS

                if (applyBass) {
                    sample = bassShelf.processSample(ch, sample)
                }
                if (applyEq) {
                    sample *= preamp
                    for (b in bands.indices) {
                        sample = bands[b].processSample(ch, sample)
                    }
                } else if (applyBass && activeBassBoostDb > 1.0f) {
                    sample *= 10.0.pow(-(activeBassBoostDb * 0.25) / 20.0)
                }
                if (applySweep) {
                    val y = hpAlpha * (hpPrevOut[ch] + sample - hpPrevIn[ch])
                    hpPrevIn[ch] = sample
                    hpPrevOut[ch] = if (y.isFinite()) y else 0.0
                    sample = hpPrevOut[ch]
                }
                if (applyIncomingDuck && curDuck > 0.004) {
                    val yIn = inHpAlpha * (inHpPrevOut[ch] + sample - inHpPrevIn[ch])
                    inHpPrevIn[ch] = sample
                    inHpPrevOut[ch] = if (yIn.isFinite()) yIn else 0.0
                    sample = sample * (1.0 - curDuck) + inHpPrevOut[ch] * curDuck
                } else {
                    inHpPrevIn[ch] = sample
                    inHpPrevOut[ch] = sample
                }
                frameScratch[ch] = sample
                monoSum += sample
            }

            if (channels >= 2) {
                if (activeMono) {
                    val mono = (frameScratch[0] + frameScratch[1]) * 0.5
                    frameScratch[0] = mono
                    frameScratch[1] = mono
                } else {
                    if (applyVocalFocus) {
                        val mid = (frameScratch[0] + frameScratch[1]) * 0.5
                        var side = (frameScratch[0] - frameScratch[1]) * 0.5
                        vocalMidLow1 += vocalBassAlpha * (mid - vocalMidLow1)
                        vocalMidLow2 += vocalBassAlpha * (vocalMidLow1 - vocalMidLow2)
                        var midHigh = mid - vocalMidLow2
                        val vf = activeVocalFocus.toDouble()
                        if (vf < 0.0) {
                            // Karaoke / Instrumental: suppress center vocals while keeping <160 Hz punch
                            midHigh *= (1.0 - abs(vf) * 0.94)
                            side *= (1.0 + abs(vf) * 0.12)
                        } else {
                            // Vocal Spotlight: lift center vocals and pull back sides
                            midHigh *= (1.0 + vf * 0.95)
                            side *= (1.0 - vf * 0.35)
                        }
                        frameScratch[0] = vocalMidLow2 + midHigh + side
                        frameScratch[1] = vocalMidLow2 + midHigh - side
                    }
                    if (applySpatial) {
                        val mid = (frameScratch[0] + frameScratch[1]) * 0.5
                        val side = (frameScratch[0] - frameScratch[1]) * 0.5 * sideGain
                        frameScratch[0] = mid + side
                        frameScratch[1] = mid - side
                    }
                }
                if (applyBalance) {
                    frameScratch[0] *= leftBalGain
                    frameScratch[1] *= rightBalGain
                }
            }

            var frameEnergy = 0.0
            for (ch in 0 until channels) {
                var outS = frameScratch[ch]
                frameEnergy += outS * outS
                if (applySc) outS *= scCurrentGain
                if (applyMixGain) outS *= curMixGain
                val limited = softLimit(outS)
                writeSampleNormalized(outputBuffer, encoding, limited)
            }
            val monoFrame = monoSum / channels
            realtimeAnalyzer.onSample(monoFrame, peakInFrame)
            if (analyzeAutomix) automixAnalyzer.onSample(monoFrame, sr)
            if (analyzeSpectrum) spectrumAnalyzer.onSample(monoFrame, sr)
            if (applySc) updateSoundCheckEnvelope(frameEnergy / channels)
        }
        smoothedDeckGain = curMixGain
        smoothedIncomingDuck = curDuck
        while (inputBuffer.hasRemaining()) {
            outputBuffer.put(inputBuffer.get())
        }

        outputBuffer.flip()
    }

    private fun tapBufferToAnalyzers(
        tap: ByteBuffer,
        channels: Int,
        encoding: Int,
        analyzeAutomix: Boolean,
        analyzeSpectrum: Boolean,
    ) {
        val bytesPerSample = bytesPerSampleForEncoding(encoding)
        val frames = (tap.remaining() / bytesPerSample) / channels
        val sr = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        for (frame in 0 until frames) {
            var monoSum = 0.0
            var peakInFrame = 0.0
            for (ch in 0 until channels) {
                val s = readSampleNormalized(tap, encoding)
                val a = abs(s)
                if (a > peakInFrame) peakInFrame = a
                monoSum += s
            }
            val mono = monoSum / channels
            realtimeAnalyzer.onSample(mono, peakInFrame)
            if (analyzeAutomix) automixAnalyzer.onSample(mono, sr)
            if (analyzeSpectrum) spectrumAnalyzer.onSample(mono, sr)
        }
    }

    private fun bytesPerSampleForEncoding(encoding: Int): Int = when (encoding) {
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT -> 3
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
        else -> 2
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

    override fun onFlush() {
        for (band in bands) band.resetState()
        bassShelf.resetState()
        hpPrevIn.fill(0.0)
        hpPrevOut.fill(0.0)
        inHpPrevIn.fill(0.0)
        inHpPrevOut.fill(0.0)
        vocalMidLow1 = 0.0
        vocalMidLow2 = 0.0
        automixAnalyzer.reset()
        spectrumAnalyzer.reset()
        rmsEnvelope = 0.16
        scCurrentGain = 1.0
        configDirty = true
    }

    override fun onReset() {
        for (band in bands) band.resetState()
        bassShelf.resetState()
        hpPrevIn.fill(0.0)
        hpPrevOut.fill(0.0)
        inHpPrevIn.fill(0.0)
        inHpPrevOut.fill(0.0)
        automixSweepAmount = 0f
        automixIncomingBassDuck = 0f
        automixDeckGain = 1f
        smoothedDeckGain = 1.0
        smoothedIncomingDuck = 0.0
        vocalMidLow1 = 0.0
        vocalMidLow2 = 0.0
        automixAnalyzer.reset()
        spectrumAnalyzer.reset()
        realtimeAnalyzer.reset()
        rmsEnvelope = 0.16
        scCurrentGain = 1.0
        configDirty = true
    }

    private fun syncCoefficientsIfNeeded() {
        if (!configDirty) return
        configDirty = false

        val cfg = desiredConfig.get()
        activePureDirect = cfg.pureDirectEnabled
        activeEqEnabled = cfg.eqEnabled
        activeSoundCheck = cfg.soundCheckEnabled
        activeBalance = cfg.channelBalance
        activeAutomix = cfg.automixEnabled
        activeBassBoostDb = cfg.bassBoostDb
        activeSpatialWidth = cfg.spatialWidth
        activeVocalFocus = cfg.vocalFocus
        activeMono = cfg.monoAudio
        activeVisualizer = cfg.visualizerEnabled

        val sr = inputAudioFormat.sampleRate.takeIf { it > 0 } ?: return
        bassShelf.configure(sampleRateHz = sr, cutoffFreqHz = 80.0, slope = 0.75, gainDb = cfg.bassBoostDb.toDouble())
        var maxPositiveDb = cfg.bassBoostDb.toDouble()
        for (i in EqualizerPresets.BAND_FREQUENCIES_HZ.indices) {
            val gainDb = if (cfg.eqEnabled) cfg.bandGainsDb.getOrElse(i) { 0f }.toDouble() else 0.0
            maxPositiveDb = max(maxPositiveDb, gainDb)
            bands[i].configure(
                sampleRateHz = sr,
                centerFreqHz = EqualizerPresets.BAND_FREQUENCIES_HZ[i].toDouble(),
                q = 1.41,
                gainDb = gainDb,
            )
        }
        preampLinear = if ((cfg.eqEnabled || cfg.bassBoostDb > 0.5f) && maxPositiveDb > 0.5) {
            10.0.pow(-(maxPositiveDb * 0.45) / 20.0)
        } else {
            1.0
        }
    }

    private fun updateSoundCheckEnvelope(meanSquare: Double) {
        val sampleRms = sqrt(meanSquare.coerceAtLeast(1e-8))
        val coeff = if (sampleRms > rmsEnvelope) 0.002 else 0.00025
        rmsEnvelope += coeff * (sampleRms - rmsEnvelope)

        val targetGain = if (rmsEnvelope > 0.006) {
            (0.18 / rmsEnvelope).coerceIn(0.50, 2.0)
        } else {
            1.0
        }
        scCurrentGain += 0.0012 * (targetGain - scCurrentGain)
    }

    private fun softLimit(x: Double): Double {
        if (!x.isFinite()) return 0.0
        val ax = abs(x)
        if (ax <= 0.94) return x
        val sign = if (x >= 0.0) 1.0 else -1.0
        val excess = (ax - 0.94) / 0.06
        return sign * (0.94 + 0.06 * tanh(excess))
    }
}
