package com.lirava.music.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.lirava.music.LiravaApplication
import com.lirava.music.MainActivity
import com.lirava.music.playback.dsp.AutomixOutgoingAudioProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground Media3 [MediaLibraryService] supporting both local storage URIs
 * and live-resolved `ytmusic://<videoId>` audio streams.
 */
@OptIn(UnstableApi::class)
class LiravaPlaybackService : MediaLibraryService() {

    private var mediaLibrarySession: MediaLibrarySession? = null
    private var exoPlayer: ExoPlayer? = null
    private var automixTailPlayer: ExoPlayer? = null
    private var crossfadeController: CrossfadeController? = null
    private val serviceIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()

        val container = (application as LiravaApplication).container
        val okHttpFactory = OkHttpDataSource.Factory(container.ytMusicClient.okHttpClient)
        val defaultFactory = DefaultDataSource.Factory(this, okHttpFactory)
        val resolvingFactory = ResolvingDataSource.Factory(defaultFactory) { dataSpec ->
            val uri = dataSpec.uri
            val trackHint = container.playerController.findTrackByUri(uri.toString())
            val resolved = container.streamQualityRouter.resolveForPlaybackBlocking(uri, trackHint)
            if (resolved.uri == uri && resolved.headers.isEmpty()) {
                dataSpec
            } else {
                dataSpec.buildUpon()
                    .setUri(resolved.uri)
                    .setHttpRequestHeaders(resolved.headers)
                    .build()
            }
        }

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(true)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(container.equalizerProcessor))
                .build()
        }.apply {
            setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
        }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_AUTO)
            .build()

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(25_000, 90_000, 1_500, 3_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolvingFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        exoPlayer = player

        val tailSweepProcessor = AutomixOutgoingAudioProcessor()
        val tailRenderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(true)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(tailSweepProcessor))
                .build()
        }.apply {
            setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
        }
        val tailLoadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(8_000, 22_000, 800, 1_500)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val tailPlayer = ExoPlayer.Builder(this, tailRenderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolvingFactory))
            .setLoadControl(tailLoadControl)
            .setAudioAttributes(audioAttributes, false)
            .build()
        automixTailPlayer = tailPlayer

        crossfadeController = CrossfadeController(
            player = player,
            settingsFlow = container.settingsRepository.settings,
            equalizerProcessor = container.equalizerProcessor,
            externalVolumeScale = { container.sleepTimerController.volumeMultiplier },
            tailPlayer = tailPlayer,
            tailSweepProcessor = tailSweepProcessor,
            automixStateFlow = container.automixState,
            isSleepTimerEndOfTrack = { container.sleepTimerController.state.value.endOfTrack },
            onPrefetchNextTrack = { nextItem ->
                val uriStr = nextItem.localConfiguration?.uri?.toString().orEmpty()
                val nextTrack = container.playerController.findTrackByUri(uriStr)
                if (nextTrack != null) {
                    serviceIoScope.launch {
                        runCatching { container.streamQualityRouter.prefetchTrack(nextTrack) }
                    }
                }
            },
        )

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        mediaLibrarySession = MediaLibrarySession.Builder(
            this,
            player,
            object : MediaLibrarySession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): MediaSession.ConnectionResult {
                    val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                        .buildUpon()
                        .add(SessionCommand(CMD_SET_SKIP_SILENCE, Bundle.EMPTY))
                        .add(SessionCommand(CMD_SET_PLAYBACK_SPEED, Bundle.EMPTY))
                        .build()
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(sessionCommands)
                        .build()
                }

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle,
                ): ListenableFuture<SessionResult> {
                    when (customCommand.customAction) {
                        CMD_SET_SKIP_SILENCE -> {
                            val enabled = args.getBoolean(ARG_ENABLED, false)
                            exoPlayer?.skipSilenceEnabled = enabled
                            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                        CMD_SET_PLAYBACK_SPEED -> {
                            val speed = args.getFloat(ARG_SPEED, 1.0f).coerceIn(0.5f, 2.0f)
                            exoPlayer?.setPlaybackParameters(PlaybackParameters(speed, 1.0f))
                            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                    }
                    return super.onCustomCommand(session, controller, customCommand, args)
                }
            },
        )
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaLibrarySession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        crossfadeController?.release()
        crossfadeController = null
        automixTailPlayer?.release()
        automixTailPlayer = null
        serviceIoScope.cancel()
        mediaLibrarySession?.run {
            player.release()
            release()
        }
        mediaLibrarySession = null
        exoPlayer = null
        super.onDestroy()
    }

    companion object {
        const val CMD_SET_SKIP_SILENCE = "com.lirava.music.CMD_SET_SKIP_SILENCE"
        const val ARG_ENABLED = "enabled"
        const val CMD_SET_PLAYBACK_SPEED = "com.lirava.music.CMD_SET_PLAYBACK_SPEED"
        const val ARG_SPEED = "speed"
    }
}
