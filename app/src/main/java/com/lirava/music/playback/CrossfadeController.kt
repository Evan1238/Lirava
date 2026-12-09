package com.lirava.music.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.lirava.music.model.AudioSettings
import com.lirava.music.playback.dsp.AutomixAnalyzer
import com.lirava.music.playback.dsp.EqualizerAudioProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

object CrossfadeMath {
    data class MixEnvelope(
        val volumeGain: Float,
        val outgoingSweepAmount: Float,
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
}

/**
 * Smooth equal-power crossfade and Automix DJ phrase/bass-sweep envelope driver for [ExoPlayer].
 */
class CrossfadeController(
    private val player: ExoPlayer,
    private val settingsFlow: StateFlow<AudioSettings>,
    private val equalizerProcessor: EqualizerAudioProcessor? = null,
    private val externalVolumeScale: () -> Float = { 1f },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var fadeInActive = false
    private var activeFadeWindowMs = 6_000L
    private var tickJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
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
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                fadeInActive = false
                equalizerProcessor?.setAutomixSweepAmount(0f)
                applyScaledVolume(1f)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) {
                equalizerProcessor?.setAutomixSweepAmount(0f)
                applyScaledVolume(1f)
            }
        }
    }

    init {
        player.addListener(listener)
        tickJob = scope.launch {
            while (true) {
                val settings = settingsFlow.value
                val isMixEnabled = settings.automixEnabled ||
                    (settings.crossfadeEnabled && settings.crossfadeSeconds > 0)
                val running = isMixEnabled &&
                    player.isPlaying &&
                    player.repeatMode != Player.REPEAT_MODE_ONE

                if (!running) {
                    equalizerProcessor?.setAutomixSweepAmount(0f)
                    fadeInActive = false
                    applyScaledVolume(1f)
                    delay(180L)
                } else {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val dur = player.duration
                    val canFadeOut = player.hasNextMediaItem() || player.repeatMode == Player.REPEAT_MODE_ALL

                    val targetWindowMs = if (settings.automixEnabled) {
                        val metrics = equalizerProcessor?.automixAnalyzer?.metrics()
                        val phraseMs = AutomixAnalyzer.computePhraseCrossfadeMs(metrics?.estimatedBpm)
                        if (metrics?.isLowEnergyOutro == true) {
                            phraseMs.coerceAtLeast(10_500L).coerceAtMost(14_000L)
                        } else {
                            phraseMs
                        }
                    } else {
                        (settings.crossfadeSeconds * 1000L)
                    }
                    activeFadeWindowMs = targetWindowMs

                    val env = CrossfadeMath.computeEnvelope(
                        positionMs = pos,
                        durationMs = dur,
                        crossfadeMs = targetWindowMs,
                        fadeInActive = fadeInActive,
                        canFadeOut = canFadeOut,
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
        player.removeListener(listener)
        equalizerProcessor?.setAutomixSweepAmount(0f)
        player.volume = 1f
        scope.cancel()
    }
}
