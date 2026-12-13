package com.lirava.music.playback

import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.lirava.music.model.AudioSettings
import com.lirava.music.playback.dsp.AutomixAnalyzer
import com.lirava.music.playback.dsp.AutomixOutgoingAudioProcessor
import com.lirava.music.playback.dsp.EqualizerAudioProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Immutable
data class AutomixLiveState(
    val isMixing: Boolean = false,
    val outgoingTitle: String? = null,
    val incomingTitle: String? = null,
    val progress: Float = 0f,
    val detectedBpm: Int? = null,
    val mixWindowMs: Long = 0L,
)

object CrossfadeMath {
    data class MixEnvelope(
        val volumeGain: Float,
        val outgoingSweepAmount: Float,
    )

    data class DualDeckMix(
        val outgoingGain: Float,
        val incomingGain: Float,
        val outgoingBassCut: Float,
        val incomingBassDuck: Float = 0f,
    )

    /**
     * Computes equal-power fade-in / fade-out scalar gain in [0.04f..1f].
     */
    fun computeGain(
        positionMs: Long,
        durationMs: Long,
        crossfadeSeconds: Int,
        fadeInActive: Boolean,
        canFadeOut: Boolean = true,
    ): Float = computeEnvelope(
        positionMs = positionMs,
        durationMs = durationMs,
        crossfadeMs = (crossfadeSeconds * 1000L).coerceAtLeast(0L),
        fadeInActive = fadeInActive,
        canFadeOut = canFadeOut,
    ).volumeGain

    fun computeEnvelope(
        positionMs: Long,
        durationMs: Long,
        crossfadeMs: Long,
        fadeInActive: Boolean,
        canFadeOut: Boolean = true,
    ): MixEnvelope {
        if (crossfadeMs <= 0L || durationMs <= 0L) return MixEnvelope(1f, 0f)
        val maxCrossfade = (durationMs / 3L).coerceAtLeast(0L)
        val windowMs = crossfadeMs.coerceAtMost(maxCrossfade)
        if (windowMs < 300L) return MixEnvelope(1f, 0f)

        val remainingMs = (durationMs - positionMs).coerceAtLeast(0L)
        if (canFadeOut && remainingMs <= windowMs) {
            val t = (remainingMs.toDouble() / windowMs.toDouble()).coerceIn(0.0, 1.0)
            val gain = sin(t * (PI / 2.0)).toFloat().coerceIn(0.04f, 1f)
            val sweep = (1.0 - t).toFloat().coerceIn(0f, 1f)
            return MixEnvelope(volumeGain = gain, outgoingSweepAmount = sweep)
        }

        if (fadeInActive) {
            val fadeInMs = (windowMs * 0.65).toLong().coerceIn(500L, 4_000L)
            if (positionMs < fadeInMs) {
                val t = (positionMs.coerceAtLeast(0L).toDouble() / fadeInMs.toDouble()).coerceIn(0.0, 1.0)
                val gain = sin(t * (PI / 2.0)).toFloat().coerceIn(0.08f, 1f)
                return MixEnvelope(volumeGain = gain, outgoingSweepAmount = 0f)
            }
        }

        return MixEnvelope(1f, 0f)
    }

    /**
     * Perceptual 5th-order smootherstep constant-power dual-deck blend where
     * `outgoingGain^2 + incomingGain^2 == 1` across [0..1] with zero-slope entry/exit,
     * paired with complementary DJ bass-swap curves (outgoing HPF rises as incoming sub-bass opens).
     */
    fun computeDualDeckMix(progress: Float, automixEnabled: Boolean): DualDeckMix {
        val p = progress.coerceIn(0f, 1f).toDouble()
        // 5th-order Perlin smootherstep gives zero first & second derivatives at p=0 and p=1
        val s = p * p * p * (p * (6.0 * p - 15.0) + 10.0)
        val angle = s * (PI / 2.0)
        val outGain = cos(angle).toFloat().coerceIn(0f, 1f)
        val inGain = sin(angle).toFloat().coerceIn(0f, 1f)
        // Complementary DJ bass swap: outgoing bass clears across p=0.10..0.85,
        // incoming sub-bass ducks softly at p=0..0.35 and opens fully by p=0.72
        val outCut = if (automixEnabled) s.toFloat().coerceIn(0f, 1f) else 0f
        val inDuck = if (automixEnabled) {
            val openT = ((p - 0.15) / 0.58).coerceIn(0.0, 1.0)
            val openSmooth = openT * openT * (3.0 - 2.0 * openT)
            ((1.0 - openSmooth) * 0.72).toFloat().coerceIn(0f, 0.75f)
        } else {
            0f
        }
        return DualDeckMix(
            outgoingGain = outGain,
            incomingGain = inGain,
            outgoingBassCut = outCut,
            incomingBassDuck = inDuck,
        )
    }

    /**
     * Computes a subtle DJ tempo-match playback speed for the incoming track that glides back
     * to [baseSpeed] along a smooth S-curve over [progress] in [0..1]. Only engages when the
     * outgoing & incoming tempos (including half/double-time equivalents) are within ±8%, and
     * clamps pitch shift to ±6%.
     */
    fun computeTempoGlideSpeed(
        outgoingBpm: Int?,
        incomingBpm: Int?,
        progress: Float,
        baseSpeed: Float = 1.0f,
    ): Float {
        val clampedBase = baseSpeed.coerceIn(AudioSettings.MIN_PLAYBACK_SPEED, AudioSettings.MAX_PLAYBACK_SPEED)
        if (outgoingBpm == null || incomingBpm == null || outgoingBpm !in 55..210 || incomingBpm !in 55..210) {
            return clampedBase
        }
        var ratio = outgoingBpm.toDouble() / incomingBpm.toDouble()
        if (ratio > 1.75) ratio *= 0.5
        if (ratio < 0.60) ratio *= 2.0
        if (abs(ratio - 1.0) > 0.08) return clampedBase

        val clampedRatio = ratio.coerceIn(0.94, 1.06)
        val p = progress.coerceIn(0f, 1f).toDouble()
        val smoothP = p * p * (3.0 - 2.0 * p)
        val blendedRatio = clampedRatio + (1.0 - clampedRatio) * smoothP
        return (clampedBase.toDouble() * blendedRatio)
            .toFloat()
            .coerceIn(AudioSettings.MIN_PLAYBACK_SPEED, AudioSettings.MAX_PLAYBACK_SPEED)
    }
}

private enum class DualMixPhase {
    IDLE,
    HANDING_OVER,
    WAITING_INCOMING,
    BLENDING,
}

/**
 * Silky 60 Hz Dual-Deck Crossfade & AutoMix DJ transition driver for [ExoPlayer].
 *
 * Uses a zero-click 140ms pre-rolled handover onto [tailPlayer], sample-smoothed DSP gains,
 * 5th-order smootherstep constant-power curves, complementary 12 dB/oct DJ bass-swap filtering,
 * and automatic next-track prefetching so online and offline transitions sound seamless.
 */
class CrossfadeController(
    private val player: ExoPlayer,
    private val settingsFlow: StateFlow<AudioSettings>,
    private val equalizerProcessor: EqualizerAudioProcessor? = null,
    private val externalVolumeScale: () -> Float = { 1f },
    private val tailPlayer: ExoPlayer? = null,
    private val tailSweepProcessor: AutomixOutgoingAudioProcessor? = null,
    private val automixStateFlow: MutableStateFlow<AutomixLiveState>? = null,
    private val isSleepTimerEndOfTrack: () -> Boolean = { false },
    private val onPrefetchNextTrack: ((MediaItem) -> Unit)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Single-deck fallback state
    private var fadeInActive = false
    private var activeFadeWindowMs = 6_000L

    // Dual-deck transition state
    private var prefetchedForMediaId: String? = null
    private var cuedForMediaId: String? = null
    private var phase: DualMixPhase = DualMixPhase.IDLE
    private var dualMixAutomixMode = false
    private var phaseStartedAtMs = 0L
    private var dualMixDurationMs = 6_500L
    private var dualMixOutgoingBpm: Int? = null
    private var dualMixOutgoingTitle: String? = null
    private var dualMixIncomingTitle: String? = null
    private var automixAdvancing = false
    private var lastAppliedTempoSpeed = 1.0f
    private var tempoSpeedOverridden = false
    private var lastEmittedProgress = -1f

    private var tickJob: Job? = null

    private val primaryListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (automixAdvancing) {
                automixAdvancing = false
                dualMixIncomingTitle = mediaItem?.mediaMetadata?.title?.toString()
                return
            }
            abortDualDeckMix(restorePrimary = true)
            clearCueAndPrefetchState()
            equalizerProcessor?.resetAutomixMixDsp()
            val s = settingsFlow.value
            val mixActive = (s.automixEnabled || (s.crossfadeEnabled && s.crossfadeSeconds > 0))
            fadeInActive = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && mixActive
            if (!fadeInActive) {
                applyPrimaryGain(1f, s.pureDirectEnabled)
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && !automixAdvancing) {
                abortDualDeckMix(restorePrimary = true)
                clearCueAndPrefetchState()
                fadeInActive = false
                equalizerProcessor?.resetAutomixMixDsp()
                applyPrimaryGain(1f, settingsFlow.value.pureDirectEnabled)
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) {
                if (phase != DualMixPhase.IDLE) {
                    abortDualDeckMix(restorePrimary = true)
                }
                equalizerProcessor?.resetAutomixMixDsp()
                applyPrimaryGain(1f, settingsFlow.value.pureDirectEnabled)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying && phase != DualMixPhase.WAITING_INCOMING && !player.playWhenReady) {
                abortDualDeckMix(restorePrimary = true)
                equalizerProcessor?.resetAutomixMixDsp()
                applyPrimaryGain(1f, settingsFlow.value.pureDirectEnabled)
            }
        }
    }

    private val tailListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            if (phase != DualMixPhase.IDLE) {
                abortDualDeckMix(restorePrimary = true)
            } else {
                resetTailDeckOnly()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (phase != DualMixPhase.IDLE && playbackState == Player.STATE_ENDED) {
                finishDualDeckMix()
            }
        }
    }

    init {
        player.addListener(primaryListener)
        tailPlayer?.addListener(tailListener)
        tickJob = scope.launch {
            while (true) {
                val settings = settingsFlow.value
                val isMixEnabled = settings.automixEnabled ||
                    (settings.crossfadeEnabled && settings.crossfadeSeconds > 0)

                if (phase != DualMixPhase.IDLE) {
                    if (!player.playWhenReady || !isMixEnabled) {
                        abortDualDeckMix(restorePrimary = true)
                        delay(80L)
                        continue
                    }
                    stepActiveDualDeckMix(settings)
                    delay(16L)
                    continue
                }

                val running = isMixEnabled &&
                    player.isPlaying &&
                    player.repeatMode != Player.REPEAT_MODE_ONE &&
                    !isSleepTimerEndOfTrack()

                if (!running) {
                    equalizerProcessor?.resetAutomixMixDsp()
                    fadeInActive = false
                    if (cuedForMediaId != null) {
                        resetTailDeckOnly()
                    }
                    applyPrimaryGain(1f, settings.pureDirectEnabled)
                    delay(160L)
                    continue
                }

                val currentItem = player.currentMediaItem
                val currentKey = currentItem?.mediaId?.ifBlank { currentItem.localConfiguration?.uri?.toString() }
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration
                val canAdvance = hasNextTransitionTarget()

                val metrics = equalizerProcessor?.automixAnalyzer?.metrics()
                val targetWindowMs = computeTargetWindowMs(settings, metrics, dur)
                activeFadeWindowMs = targetWindowMs

                val canUseDualDeck = tailPlayer != null &&
                    canAdvance &&
                    currentItem != null &&
                    dur >= MIN_DUAL_DECK_DURATION_MS &&
                    targetWindowMs >= 1_500L

                if (canUseDualDeck && currentKey != null) {
                    val remainingMs = (dur - pos).coerceAtLeast(0L)

                    // 1. Pre-warm incoming Track B stream ~12s before mix point
                    if (prefetchedForMediaId != currentKey && remainingMs <= targetWindowMs + PREFETCH_LEAD_MS) {
                        prefetchedForMediaId = currentKey
                        resolveNextMediaItem()?.let { nextItem ->
                            onPrefetchNextTrack?.invoke(nextItem)
                        }
                    }

                    // 2. Pre-cue outgoing Track A onto tailPlayer ~4s before mix point
                    if (cuedForMediaId != currentKey &&
                        remainingMs <= targetWindowMs + CUE_LEAD_MS &&
                        remainingMs > 1_400L
                    ) {
                        val cuePos = (dur - targetWindowMs - HANDOVER_DURATION_MS)
                            .coerceAtLeast(pos + 700L)
                            .coerceAtMost(dur - 900L)
                        cueTailDeck(currentItem, currentKey, cuePos)
                    }

                    // 3. Begin zero-click 140ms micro-handover onto tailPlayer right before mix point
                    if (remainingMs <= targetWindowMs + HANDOVER_DURATION_MS &&
                        remainingMs >= 700L &&
                        cuedForMediaId == currentKey
                    ) {
                        val tail = tailPlayer
                        if (tail != null && tail.playbackState == Player.STATE_READY) {
                            beginZeroClickHandover(
                                currentItem = currentItem,
                                currentPosMs = pos,
                                currentDurMs = dur,
                                targetWindowMs = targetWindowMs,
                                automixMode = settings.automixEnabled,
                                outgoingBpm = metrics?.estimatedBpm,
                                baseSpeed = settings.playbackSpeed,
                                pureDirect = settings.pureDirectEnabled,
                            )
                            delay(16L)
                            continue
                        }
                    }
                }

                // Fallback single-deck equal-power envelope (short clips, live radio, or un-cued deck)
                val env = CrossfadeMath.computeEnvelope(
                    positionMs = pos,
                    durationMs = dur,
                    crossfadeMs = targetWindowMs,
                    fadeInActive = fadeInActive,
                    canFadeOut = canAdvance && (!canUseDualDeck || cuedForMediaId != currentKey),
                )
                if (fadeInActive && pos >= (activeFadeWindowMs * 0.65).toLong().coerceIn(500L, 4_000L)) {
                    fadeInActive = false
                }
                equalizerProcessor?.setAutomixSweepAmount(
                    if (settings.automixEnabled) env.outgoingSweepAmount else 0f,
                )
                equalizerProcessor?.setAutomixIncomingBassDuck(0f)
                applyPrimaryGain(env.volumeGain, settings.pureDirectEnabled)
                delay(40L)
            }
        }
    }

    private fun computeTargetWindowMs(
        settings: AudioSettings,
        metrics: com.lirava.music.playback.dsp.AutomixMetrics?,
        durationMs: Long,
    ): Long {
        val rawMs = if (settings.automixEnabled) {
            val phraseMs = AutomixAnalyzer.computePhraseCrossfadeMs(metrics?.estimatedBpm)
                .coerceIn(5_000L, 9_500L)
            if (metrics?.isLowEnergyOutro == true) {
                phraseMs.coerceAtLeast(8_500L).coerceAtMost(11_000L)
            } else {
                phraseMs
            }
        } else {
            (settings.crossfadeSeconds * 1000L)
        }
        if (durationMs <= 0L) return rawMs
        return rawMs.coerceAtMost((durationMs / 3L).coerceAtLeast(0L))
    }

    private fun hasNextTransitionTarget(): Boolean =
        player.hasNextMediaItem() || (player.repeatMode == Player.REPEAT_MODE_ALL && player.mediaItemCount > 1)

    private fun resolveNextMediaItem(): MediaItem? {
        val nextIdx = player.nextMediaItemIndex
        return if (nextIdx in 0 until player.mediaItemCount) {
            player.getMediaItemAt(nextIdx)
        } else if (player.repeatMode == Player.REPEAT_MODE_ALL && player.mediaItemCount > 1) {
            player.getMediaItemAt(0)
        } else {
            null
        }
    }

    private fun cueTailDeck(item: MediaItem, mediaKey: String, cuePosMs: Long) {
        val tail = tailPlayer ?: return
        cuedForMediaId = mediaKey
        tailSweepProcessor?.snapGainAndSweep(0f, 0f)
        tail.volume = externalVolumeScale().coerceIn(0f, 1f)
        tail.playWhenReady = false
        tail.setMediaItem(item, cuePosMs)
        tail.prepare()
    }

    private fun beginZeroClickHandover(
        currentItem: MediaItem,
        currentPosMs: Long,
        currentDurMs: Long,
        targetWindowMs: Long,
        automixMode: Boolean,
        outgoingBpm: Int?,
        baseSpeed: Float,
        pureDirect: Boolean,
    ) {
        val tail = tailPlayer ?: return
        val nextItem = resolveNextMediaItem() ?: return

        val remainingMs = (currentDurMs - currentPosMs - HANDOVER_DURATION_MS).coerceAtLeast(1_600L)
        val mixDurationMs = remainingMs.coerceIn(2_000L, targetWindowMs.coerceAtLeast(2_000L))
        val masterScale = externalVolumeScale().coerceIn(0f, 1f)

        // Start tailPlayer silently in sync with primary before ramping across over 140ms
        if (abs(tail.currentPosition - currentPosMs) > 90L) {
            tail.seekTo(currentPosMs)
        }
        tailSweepProcessor?.snapGainAndSweep(0f, 0f)
        tail.volume = masterScale
        tail.playbackParameters = PlaybackParameters(baseSpeed, 1.0f)
        tail.playWhenReady = true
        tail.play()

        phase = DualMixPhase.HANDING_OVER
        dualMixAutomixMode = automixMode
        phaseStartedAtMs = SystemClock.elapsedRealtime()
        dualMixDurationMs = mixDurationMs
        dualMixOutgoingBpm = outgoingBpm
        dualMixOutgoingTitle = currentItem.mediaMetadata.title?.toString()
        dualMixIncomingTitle = nextItem.mediaMetadata.title?.toString()
        lastAppliedTempoSpeed = baseSpeed
        tempoSpeedOverridden = false
        lastEmittedProgress = -1f
        clearCueAndPrefetchState()

        equalizerProcessor?.setAutomixSweepAmount(0f)
        equalizerProcessor?.setAutomixIncomingBassDuck(0f)
        applyPrimaryGain(1f, pureDirect)
    }

    private fun stepActiveDualDeckMix(settings: AudioSettings) {
        val tail = tailPlayer ?: run {
            finishDualDeckMix()
            return
        }
        val now = SystemClock.elapsedRealtime()
        val masterScale = externalVolumeScale().coerceIn(0f, 1f)
        val pureDirect = settings.pureDirectEnabled

        when (phase) {
            DualMixPhase.IDLE -> return

            DualMixPhase.HANDING_OVER -> {
                val elapsed = (now - phaseStartedAtMs).coerceAtLeast(0L)
                val t = (elapsed.toFloat() / HANDOVER_DURATION_MS.toFloat()).coerceIn(0f, 1f)
                val angle = t.toDouble() * (PI / 2.0)
                val primaryG = cos(angle).toFloat().coerceIn(0f, 1f)
                val tailG = sin(angle).toFloat().coerceIn(0f, 1f)

                tail.volume = masterScale
                tailSweepProcessor?.setDeckGain(tailG)
                tailSweepProcessor?.setSweepAmount(0f)
                applyPrimaryGain(primaryG, pureDirect)

                if (t >= 1f) {
                    // Handover complete: tailPlayer seamlessly holds Track A at 100%, advance primary to Track B
                    tailSweepProcessor?.setDeckGain(1f)
                    applyPrimaryGain(0f, pureDirect)
                    equalizerProcessor?.setAutomixIncomingBassDuck(
                        if (dualMixAutomixMode && !pureDirect) 0.72f else 0f,
                    )

                    automixAdvancing = true
                    if (player.hasNextMediaItem()) {
                        player.seekToNextMediaItem()
                    } else if (player.repeatMode == Player.REPEAT_MODE_ALL && player.mediaItemCount > 1) {
                        player.seekTo(0, 0L)
                    } else {
                        automixAdvancing = false
                        abortDualDeckMix(restorePrimary = true)
                        return
                    }
                    player.playWhenReady = true
                    phase = DualMixPhase.WAITING_INCOMING
                    phaseStartedAtMs = now

                    emitLiveState(
                        AutomixLiveState(
                            isMixing = true,
                            outgoingTitle = dualMixOutgoingTitle,
                            incomingTitle = dualMixIncomingTitle,
                            progress = 0f,
                            detectedBpm = dualMixOutgoingBpm,
                            mixWindowMs = dualMixDurationMs,
                        ),
                    )
                }
            }

            DualMixPhase.WAITING_INCOMING -> {
                val primaryReady = player.playbackState == Player.STATE_READY &&
                    player.isPlaying &&
                    player.currentPosition >= 40L
                val waitedMs = now - phaseStartedAtMs
                if (!primaryReady && waitedMs < INCOMING_READY_TIMEOUT_MS) {
                    tail.volume = masterScale
                    tailSweepProcessor?.setDeckGain(1f)
                    applyPrimaryGain(0f, pureDirect)
                    if (tail.playbackState == Player.STATE_ENDED) {
                        finishDualDeckMix()
                    }
                    return
                }
                phase = DualMixPhase.BLENDING
                phaseStartedAtMs = now
                val tailDur = tail.duration
                if (tailDur > 0L) {
                    val tailRemaining = (tailDur - tail.currentPosition).coerceAtLeast(900L)
                    dualMixDurationMs = dualMixDurationMs.coerceAtMost(tailRemaining)
                }
            }

            DualMixPhase.BLENDING -> {
                val elapsed = (now - phaseStartedAtMs).coerceAtLeast(0L)
                val progress = (elapsed.toFloat() / dualMixDurationMs.coerceAtLeast(600L).toFloat()).coerceIn(0f, 1f)
                val useAutomixDsp = dualMixAutomixMode && settings.automixEnabled && !pureDirect
                val mix = CrossfadeMath.computeDualDeckMix(progress, useAutomixDsp)

                tail.volume = masterScale
                tailSweepProcessor?.setDeckGain(mix.outgoingGain)
                tailSweepProcessor?.setSweepAmount(mix.outgoingBassCut)

                equalizerProcessor?.setAutomixIncomingBassDuck(mix.incomingBassDuck)
                applyPrimaryGain(mix.incomingGain, pureDirect)

                if (useAutomixDsp) {
                    val incomingBpm = equalizerProcessor?.automixAnalyzer?.metrics()?.estimatedBpm
                    val targetSpeed = CrossfadeMath.computeTempoGlideSpeed(
                        outgoingBpm = dualMixOutgoingBpm,
                        incomingBpm = incomingBpm,
                        progress = progress,
                        baseSpeed = settings.playbackSpeed,
                    )
                    if (abs(targetSpeed - lastAppliedTempoSpeed) > 0.004f) {
                        lastAppliedTempoSpeed = targetSpeed
                        tempoSpeedOverridden = true
                        player.setPlaybackParameters(PlaybackParameters(targetSpeed, 1.0f))
                    }
                }

                // Throttle UI state emission slightly (~20Hz) while audio DSP runs at 60Hz
                if (abs(progress - lastEmittedProgress) >= 0.025f || progress >= 1f) {
                    lastEmittedProgress = progress
                    emitLiveState(
                        AutomixLiveState(
                            isMixing = true,
                            outgoingTitle = dualMixOutgoingTitle,
                            incomingTitle = dualMixIncomingTitle,
                            progress = progress,
                            detectedBpm = dualMixOutgoingBpm ?: equalizerProcessor?.automixAnalyzer?.metrics()?.estimatedBpm,
                            mixWindowMs = dualMixDurationMs,
                        ),
                    )
                }

                if (progress >= 1f || tail.playbackState == Player.STATE_ENDED) {
                    finishDualDeckMix()
                }
            }
        }
    }

    private fun finishDualDeckMix() {
        abortDualDeckMix(restorePrimary = true)
    }

    private fun abortDualDeckMix(restorePrimary: Boolean) {
        val wasActive = phase != DualMixPhase.IDLE
        phase = DualMixPhase.IDLE
        automixAdvancing = false
        lastEmittedProgress = -1f
        resetTailDeckOnly()
        equalizerProcessor?.resetAutomixMixDsp()
        if (tempoSpeedOverridden) {
            tempoSpeedOverridden = false
            val baseSpeed = settingsFlow.value.playbackSpeed
            lastAppliedTempoSpeed = baseSpeed
            player.setPlaybackParameters(PlaybackParameters(baseSpeed, 1.0f))
        }
        if (restorePrimary) {
            applyPrimaryGain(1f, settingsFlow.value.pureDirectEnabled)
        }
        if (wasActive || automixStateFlow?.value?.isMixing == true) {
            emitLiveState(AutomixLiveState())
        }
    }

    private fun resetTailDeckOnly() {
        cuedForMediaId = null
        tailSweepProcessor?.snapGainAndSweep(0f, 0f)
        tailPlayer?.let { tail ->
            tail.volume = 0f
            tail.playWhenReady = false
            tail.stop()
            tail.clearMediaItems()
        }
    }

    private fun clearCueAndPrefetchState() {
        prefetchedForMediaId = null
        cuedForMediaId = null
    }

    private fun emitLiveState(state: AutomixLiveState) {
        automixStateFlow?.value = state
    }

    private fun applyPrimaryGain(mixGain: Float, pureDirect: Boolean) {
        val clampedMix = mixGain.coerceIn(0f, 1f)
        val master = externalVolumeScale().coerceIn(0f, 1f)
        if (!pureDirect && equalizerProcessor != null) {
            // Use sample-accurate smoothed DSP gain on primary deck to eliminate AudioTrack zipper steps
            equalizerProcessor.setAutomixDeckGain(clampedMix)
            if (player.volume != master) {
                player.volume = master
            }
        } else {
            equalizerProcessor?.setAutomixDeckGain(1f)
            val target = (clampedMix * master).coerceIn(0f, 1f)
            if (player.volume != target) {
                player.volume = target
            }
        }
    }

    fun release() {
        tickJob?.cancel()
        tickJob = null
        player.removeListener(primaryListener)
        tailPlayer?.removeListener(tailListener)
        abortDualDeckMix(restorePrimary = false)
        equalizerProcessor?.resetAutomixMixDsp()
        player.volume = 1f
        scope.cancel()
    }

    companion object {
        private const val MIN_DUAL_DECK_DURATION_MS = 20_000L
        private const val PREFETCH_LEAD_MS = 12_000L
        private const val CUE_LEAD_MS = 4_000L
        private const val HANDOVER_DURATION_MS = 140L
        private const val INCOMING_READY_TIMEOUT_MS = 4_500L
    }
}
