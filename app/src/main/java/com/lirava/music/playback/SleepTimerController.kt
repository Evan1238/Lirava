package com.lirava.music.playback

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

enum class SleepTimerPreset(
    val label: String,
    val minutes: Int?,
) {
    OFF("Off", null),
    MIN_5("5 min", 5),
    MIN_10("10 min", 10),
    MIN_15("15 min", 15),
    MIN_30("30 min", 30),
    MIN_45("45 min", 45),
    MIN_60("60 min", 60),
    END_OF_TRACK("End of track", -1),
}

object SleepTimerFormat {
    fun formatRemaining(remainingMs: Long): String {
        val totalSec = (remainingMs.coerceAtLeast(0L) / 1000L).toInt()
        val hours = totalSec / 3600
        val mins = (totalSec % 3600) / 60
        val secs = totalSec % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }
}

@Immutable
data class SleepTimerState(
    val active: Boolean = false,
    val endOfTrack: Boolean = false,
    val remainingMs: Long = 0L,
    val preset: SleepTimerPreset = SleepTimerPreset.OFF,
) {
    fun formattedRemaining(): String = when {
        !active -> "Off"
        endOfTrack -> "End of track"
        else -> SleepTimerFormat.formatRemaining(remainingMs)
    }
}

/**
 * Sleep timer controller with gentle 5-second fade-out volume envelope before pausing playback.
 */
class SleepTimerController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(SleepTimerState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    @Volatile
    var volumeMultiplier: Float = 1f
        private set

    private var timerJob: Job? = null

    fun startPreset(preset: SleepTimerPreset, onExpire: () -> Unit) {
        cancel()
        when (preset) {
            SleepTimerPreset.OFF -> return
            SleepTimerPreset.END_OF_TRACK -> {
                _state.value = SleepTimerState(
                    active = true,
                    endOfTrack = true,
                    remainingMs = 0L,
                    preset = SleepTimerPreset.END_OF_TRACK,
                )
                return
            }
            else -> {
                val durationMs = (preset.minutes ?: return) * 60_000L
                val endAtMs = System.currentTimeMillis() + durationMs
                _state.value = SleepTimerState(
                    active = true,
                    endOfTrack = false,
                    remainingMs = durationMs,
                    preset = preset,
                )

                timerJob = scope.launch {
                    while (true) {
                        val rem = (endAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
                        if (rem == 0L) {
                            volumeMultiplier = 1f
                            _state.value = SleepTimerState()
                            onExpire()
                            break
                        }
                        volumeMultiplier = if (rem <= FADE_OUT_MS) {
                            (rem.toFloat() / FADE_OUT_MS.toFloat()).coerceIn(0.05f, 1f)
                        } else {
                            1f
                        }
                        _state.value = SleepTimerState(
                            active = true,
                            endOfTrack = false,
                            remainingMs = rem,
                            preset = preset,
                        )
                        delay(250L)
                    }
                }
            }
        }
    }

    fun onTrackBoundary(onPause: () -> Unit) {
        val current = _state.value
        if (current.active && current.endOfTrack) {
            cancel()
            onPause()
        }
    }

    fun cancel() {
        timerJob?.cancel()
        timerJob = null
        volumeMultiplier = 1f
        _state.value = SleepTimerState()
    }

    companion object {
        private const val FADE_OUT_MS = 5_000L
    }
}
