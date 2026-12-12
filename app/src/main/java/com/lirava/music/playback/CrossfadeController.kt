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
     * Constant-power dual-deck blend where `outgoingGain^2 + incomingGain^2 == 1` across [0..1],
     * paired with a smoothstep high-pass bass-swap sweep on the outgoing deck in AutoMix mode.
     */
    fun computeDualDeckMix(progress: Float, automixEnabled: Boolean): DualDeckMix {
        val p = progress.coerceIn(0f, 1f).toDouble()
        val angle = p * (PI / 2.0)
        val outGain = cos(angle).toFloat().coerceIn(0f, 1f)
        val inGain = sin(angle).toFloat().coerceIn(0f, 1f)
        val smooth = (p * p * (3.0 - 2.0 * p)).toFloat().coerceIn(0f, 1f)
        return DualDeckMix(
            outgoingGain = outGain,
            incomingGain = inGain,
            outgoingBassCut = if (automixEnabled) smooth else 0f,
        )
    }

    /**
     * Computes a subtle DJ tempo-match playback speed for the incoming track that glides back
     * to [baseSpeed] over [progress] in [0..1]. Only engages when the outgoing & incoming tempos
     * (including half/double-time equivalents) are within ±8%, and clamps pitch shift to ±6%.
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
        val blendedRatio = clampedRatio + (1.0 - clampedRatio) * p
        return (clampedBase.toDouble() * blendedRatio)
            .toFloat()
            .coerceIn(AudioSettings.MIN_PLAYBACK_SPEED, AudioSettings.MAX_PLAYBACK_SPEED)
    }
}

/**
 * Dual-deck equal-power Crossfade & AutoMix DJ transition driver for [ExoPlayer].
 *
 * When [tailPlayer] is provided, the outgoing track is pre-cued onto [tailPlayer] before
 * the mix point so both songs overlap simultaneously with equal-power gain curves,
 * high-pass bass-swap sweep on the outgoing deck, and zero buffering gaps on online streams.
 * Falls back cleanly to single-deck fade envelopes when a track cannot be dual-deck cued.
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
    private var cuedTargetPosMs: Long = -1L
    private var dualMixActive = false
    private var dualMixWaitingForIncoming = false
    private var dualMixAutomixMode = false
    private var dualMixWaitStartedAtMs = 0L
    private var dualMixRampStartedAtMs = 0L
    private var dualMixDurationMs = 6_000L
    private var dualMixOutgoingBpm: Int? = null
    private var dualMixOutgoingTitle: String? = null
    private var dualMixIncomingTitle: String? = null
    private var automixAdvancing = false
    private var lastAppliedTempoSpeed = 1.0f
    private var tempoSpeedOverridden = false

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
            equalizerProcessor?.setAutomixSweepAmount(0f)
            val s = settingsFlow.value
            val mixActive = (s.automixEnabled || (s.crossfadeEnabled && s.crossfadeSeconds > 0))
            fadeInActive = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && mixActive
            if (!fadeInActive) {
                applyScaledVolume(1f)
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
                equalizerProcessor?.setAutomixSweepAmount(0f)
                applyScaledVolume(1f)
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) {
                if (dualMixActive) {
                    abortDualDeckMix(restorePrimary = true)
                }
                equalizerProcessor?.setAutomixSweepAmount(0f)
                applyScaledVolume(1f)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying && !dualMixWaitingForIncoming && !player.playWhenReady) {
                abortDualDeckMix(restorePrimary = true)
                equalizerProcessor?.setAutomixSweepAmount(0f)
                applyScaledVolume(1f)
            }
        }
    }

    private val tailListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            if (dualMixActive) {
                abortDualDeckMix(restorePrimary = true)
            } else {
                resetTailDeckOnly()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (dualMixActive && playbackState == Player.STATE_ENDED) {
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

                if (dualMixActive) {
                    if (!player.playWhenReady || !isMixEnabled) {
                        abortDualDeckMix(restorePrimary = true)
                        delay(80L)
                        continue
                    }
                    stepActiveDualDeckMix(settings)
                    delay(30L)
                    continue
                }

                val running = isMixEnabled &&
                    player.isPlaying &&
                    player.repeatMode != Player.REPEAT_MODE_ONE &&
                    !isSleepTimerEndOfTrack()

                if (!running) {
                    equalizerProcessor?.setAutomixSweepAmount(0f)
                    fadeInActive = false
                    if (cuedForMediaId != null) {
                        resetTailDeckOnly()
                    }
                    applyScaledVolume(1f)
                    delay(180L)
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

                    // 1. Pre-warm incoming Track B stream ~10s before mix point
                    if (prefetchedForMediaId != currentKey && remainingMs <= targetWindowMs + PREFETCH_LEAD_MS) {
                        prefetchedForMediaId = currentKey
                        resolveNextMediaItem()?.let { nextItem ->
                            onPrefetchNextTrack?.invoke(nextItem)
                        }
                    }

                    // 2. Pre-cue outgoing Track A onto tailPlayer ~3.5s before mix point
                    if (cuedForMediaId != currentKey &&
                        remainingMs <= targetWindowMs + CUE_LEAD_MS &&
                        remainingMs > 1_200L
                    ) {
                        val cuePos = (dur - targetWindowMs).coerceAtLeast(pos + 900L).coerceAtMost(dur - 800L)
                        cueTailDeck(currentItem, currentKey, cuePos)
                    }

                    // 3. Trigger simultaneous dual-deck mix right at the mix window
                    if (remainingMs <= targetWindowMs && remainingMs >= 600L && cuedForMediaId == currentKey) {
                        val tail = tailPlayer
                        if (tail != null &&
                            (tail.playbackState == Player.STATE_READY || tail.playbackState == Player.STATE_BUFFERING)
                        ) {
                            startDualDeckMix(
                                currentItem = currentItem,
                                currentPosMs = pos,
                                currentDurMs = dur,
                                targetWindowMs = targetWindowMs,
                                automixMode = settings.automixEnabled,
                                outgoingBpm = metrics?.estimatedBpm,
                                baseSpeed = settings.playbackSpeed,
                            )
                            delay(30L)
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
                applyScaledVolume(env.volumeGain)
                delay(50L)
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
            if (metrics?.isLowEnergyOutro == true) {
                phraseMs.coerceAtLeast(9_000L).coerceAtMost(11_500L)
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
        cuedTargetPosMs = cuePosMs
        tailSweepProcessor?.setSweepAmount(0f)
        tail.volume = 0f
        tail.playWhenReady = false
        tail.setMediaItem(item, cuePosMs)
        tail.prepare()
    }

    private fun startDualDeckMix(
        currentItem: MediaItem,
        currentPosMs: Long,
        currentDurMs: Long,
        targetWindowMs: Long,
        automixMode: Boolean,
        outgoingBpm: Int?,
        baseSpeed: Float,
    ) {
        val tail = tailPlayer ?: return
        val nextItem = resolveNextMediaItem() ?: return

        val remainingMs = (currentDurMs - currentPosMs).coerceAtLeast(1_500L)
        val mixDurationMs = remainingMs.coerceIn(1_800L, targetWindowMs.coerceAtLeast(1_800L))
        val masterScale = externalVolumeScale().coerceIn(0f, 1f)

        // Sync outgoing deck position closely to primary deck before handover
        if (abs(tail.currentPosition - currentPosMs) > 160L) {
            tail.seekTo(currentPosMs)
        }
        tailSweepProcessor?.setSweepAmount(0f)
        tail.volume = masterScale
        tail.playbackParameters = PlaybackParameters(baseSpeed, 1.0f)
        tail.playWhenReady = true
        tail.play()

        dualMixActive = true
        dualMixWaitingForIncoming = true
        dualMixAutomixMode = automixMode
        dualMixWaitStartedAtMs = SystemClock.elapsedRealtime()
        dualMixRampStartedAtMs = 0L
        dualMixDurationMs = mixDurationMs
        dualMixOutgoingBpm = outgoingBpm
        dualMixOutgoingTitle = currentItem.mediaMetadata.title?.toString()
        dualMixIncomingTitle = nextItem.mediaMetadata.title?.toString()
        lastAppliedTempoSpeed = baseSpeed
        tempoSpeedOverridden = false
        clearCueAndPrefetchState()

        equalizerProcessor?.setAutomixSweepAmount(0f)
        player.volume = 0f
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

        emitLiveState(
            AutomixLiveState(
                isMixing = true,
                outgoingTitle = dualMixOutgoingTitle,
                incomingTitle = dualMixIncomingTitle,
                progress = 0f,
                detectedBpm = outgoingBpm,
                mixWindowMs = mixDurationMs,
            ),
        )
    }

    private fun stepActiveDualDeckMix(settings: AudioSettings) {
        val tail = tailPlayer ?: run {
            finishDualDeckMix()
            return
        }
        val now = SystemClock.elapsedRealtime()
        val masterScale = externalVolumeScale().coerceIn(0f, 1f)

        if (dualMixWaitingForIncoming) {
            val primaryReady = player.playbackState == Player.STATE_READY && player.isPlaying
            val waitedMs = now - dualMixWaitStartedAtMs
            if (!primaryReady && waitedMs < INCOMING_READY_TIMEOUT_MS) {
                // Keep Track A playing cleanly at full level while Track B buffers
                tail.volume = masterScale
                player.volume = 0f
                if (tail.playbackState == Player.STATE_ENDED) {
                    finishDualDeckMix()
                }
                return
            }
            dualMixWaitingForIncoming = false
            dualMixRampStartedAtMs = now
            // Clamp remaining ramp duration to what's actually left in Track A
            val tailDur = tail.duration
            if (tailDur > 0L) {
                val tailRemaining = (tailDur - tail.currentPosition).coerceAtLeast(800L)
                dualMixDurationMs = dualMixDurationMs.coerceAtMost(tailRemaining)
            }
        }

        val elapsed = (now - dualMixRampStartedAtMs).coerceAtLeast(0L)
        val progress = (elapsed.toFloat() / dualMixDurationMs.coerceAtLeast(500L).toFloat()).coerceIn(0f, 1f)
        val useAutomixDsp = dualMixAutomixMode && settings.automixEnabled && !settings.pureDirectEnabled
        val mix = CrossfadeMath.computeDualDeckMix(progress, useAutomixDsp)

        tail.volume = (mix.outgoingGain * masterScale).coerceIn(0f, 1f)
        player.volume = (mix.incomingGain * masterScale).coerceIn(0f, 1f)
        tailSweepProcessor?.setSweepAmount(mix.outgoingBassCut)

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

        if (progress >= 1f || tail.playbackState == Player.STATE_ENDED) {
            finishDualDeckMix()
        }
    }

    private fun finishDualDeckMix() {
        abortDualDeckMix(restorePrimary = true)
    }

    private fun abortDualDeckMix(restorePrimary: Boolean) {
        val wasActive = dualMixActive
        dualMixActive = false
        dualMixWaitingForIncoming = false
        automixAdvancing = false
        resetTailDeckOnly()
        if (tempoSpeedOverridden) {
            tempoSpeedOverridden = false
            val baseSpeed = settingsFlow.value.playbackSpeed
            lastAppliedTempoSpeed = baseSpeed
            player.setPlaybackParameters(PlaybackParameters(baseSpeed, 1.0f))
        }
        if (restorePrimary) {
            applyScaledVolume(1f)
        }
        if (wasActive || automixStateFlow?.value?.isMixing == true) {
            emitLiveState(AutomixLiveState())
        }
    }

    private fun resetTailDeckOnly() {
        cuedForMediaId = null
        cuedTargetPosMs = -1L
        tailSweepProcessor?.setSweepAmount(0f)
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
        cuedTargetPosMs = -1L
    }

    private fun emitLiveState(state: AutomixLiveState) {
        automixStateFlow?.value = state
    }

    private fun applyScaledVolume(mixGain: Float) {
        val target = (mixGain * externalVolumeScale()).coerceIn(0f, 1f)
        if (player.volume != target) {
            player.volume = target
        }
    }

    fun release() {
        tickJob?.cancel()
        tickJob = null
        player.removeListener(primaryListener)
        tailPlayer?.removeListener(tailListener)
        abortDualDeckMix(restorePrimary = false)
        equalizerProcessor?.setAutomixSweepAmount(0f)
        player.volume = 1f
        scope.cancel()
    }

    companion object {
        private const val MIN_DUAL_DECK_DURATION_MS = 20_000L
        private const val PREFETCH_LEAD_MS = 10_000L
        private const val CUE_LEAD_MS = 3_500L
        private const val INCOMING_READY_TIMEOUT_MS = 4_500L
    }
}
