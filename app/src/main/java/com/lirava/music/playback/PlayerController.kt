package com.lirava.music.playback

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.core.os.bundleOf
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import com.lirava.music.data.addons.AddonManager
import com.lirava.music.data.db.LibraryStore
import com.lirava.music.data.download.DownloadStore
import com.lirava.music.data.local.LocalMusicRepository
import com.lirava.music.data.ytmusic.YtMusicClient
import com.lirava.music.data.ytmusic.YtSearchFilter
import com.lirava.music.data.ytmusic.YtStreamResolver
import com.lirava.music.model.AudioQualityTier
import com.lirava.music.model.AutoPlayMode
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.playback.dac.UsbDacController
import com.lirava.music.playback.dac.UsbDacStatus
import com.lirava.music.playback.dsp.EqualizerAudioProcessor
import com.lirava.music.playback.dsp.LivePcmTelemetry
import com.lirava.music.widget.LiravaMusicWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class RepeatModeState {
    OFF,
    ALL,
    ONE,
}

@Immutable
data class AbLoopState(
    val pointAMs: Long? = null,
    val pointBMs: Long? = null,
) {
    val isActive: Boolean
        get() = pointAMs != null && pointBMs != null && pointBMs > pointAMs + 500L
}

@Immutable
data class AudioSignalInfo(
    val sourceLabel: String = "Local File",
    val codec: String = "PCM",
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val bitrateKbps: Int? = null,
    val channelCount: Int = 2,
    val dspChain: String = "Direct Path",
    val outputTarget: String = "System Audio Mixer",
    val tier: AudioQualityTier = AudioQualityTier.STANDARD,
)

/**
 * Coarse playback state. Intentionally excludes [positionMs] so high-frequency
 * scrubber ticks never force the whole app tree to recompose.
 */
@Immutable
data class PlaybackUiState(
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatModeState = RepeatModeState.OFF,
    val favoriteIds: Set<String> = emptySet(),
    val autoplayTrackIds: Set<String> = emptySet(),
    val volumeFraction: Float = 0.7f,
    val activeSignalInfo: AudioSignalInfo = AudioSignalInfo(),
)

/**
 * Bridges Compose UI with [LiravaPlaybackService], [LibraryStore], and YouTube Music radio autoplay.
 */
@OptIn(UnstableApi::class)
class PlayerController(
    context: Context,
    private val localMusicRepository: LocalMusicRepository,
    private val libraryStore: LibraryStore,
    private val downloadStore: DownloadStore,
    private val ytMusicClient: YtMusicClient,
    private val ytStreamResolver: YtStreamResolver,
    private val sleepTimerController: SleepTimerController,
    private val equalizerProcessor: EqualizerAudioProcessor,
    private val addonManager: AddonManager,
    private val usbDacController: UsbDacController? = null,
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(
        PlaybackUiState(
            volumeFraction = readSystemVolumeFraction(),
            favoriteIds = libraryStore.favoriteIds.value,
        ),
    )
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _abLoop = MutableStateFlow(AbLoopState())
    val abLoop: StateFlow<AbLoopState> = _abLoop.asStateFlow()

    private val _livePcmTelemetry = MutableStateFlow(LivePcmTelemetry())
    val livePcmTelemetry: StateFlow<LivePcmTelemetry> = _livePcmTelemetry.asStateFlow()

    private var controller: MediaController? = null
    private var positionTickerJob: Job? = null
    private var probeJob: Job? = null
    private var radioJob: Job? = null
    private var prefetchJob: Job? = null
    private var streamPrefetcher: (suspend (Track) -> Unit)? = null
    private val autoplayIds = java.util.Collections.synchronizedSet(HashSet<String>())
    private val queueGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private var activeRadioSeedKey: Pair<Long, String>? = null
    private var pendingTracks: Pair<List<Track>, Int>? = null
    private var pendingSkipSilence: Boolean? = null
    private var pendingPlaybackSpeed: Float? = null
    private var isPreviewPlayback = false
    private val trackLookup = LinkedHashMap<String, Track>()
    @Volatile
    private var sponsorSkipSegments: List<LongRange> = emptyList()
    private var lastSkippedSegmentStartMs: Long = -1L

    @Volatile
    private var localCatalog: List<Track> = emptyList()

    @Volatile
    private var currentAutoPlayMode: AutoPlayMode = AutoPlayMode.SMART_MIX

    fun setLocalCatalog(tracks: List<Track>) {
        localCatalog = tracks
        tracks.forEach { trackLookup[it.id] = it }
    }

    fun setStreamPrefetcher(prefetcher: suspend (Track) -> Unit) {
        streamPrefetcher = prefetcher
    }

    fun setAutoPlayMode(mode: AutoPlayMode) {
        val previous = currentAutoPlayMode
        currentAutoPlayMode = mode
        if (mode == AutoPlayMode.OFF) {
            queueGeneration.incrementAndGet()
            radioJob?.cancel()
            radioJob = null
            activeRadioSeedKey = null
            removeAutoplayUpcomingTracks()
        } else if (previous == AutoPlayMode.OFF || synchronized(autoplayIds) { autoplayIds.isEmpty() }) {
            _state.value.currentTrack?.let { maybeAppendYtMusicAutoplay(it) }
        }
    }

    fun startRadioFromCurrent() {
        val current = _state.value.currentTrack ?: return
        currentAutoPlayMode = AutoPlayMode.SMART_MIX
        clearUpcomingQueue()
        maybeAppendYtMusicAutoplay(current, forceRefresh = true)
    }

    private fun removeAutoplayUpcomingTracks() {
        val apSnapshot = synchronized(autoplayIds) { autoplayIds.toSet() }
        if (apSnapshot.isEmpty()) return
        val cur = _state.value
        val curIdx = cur.currentIndex
        if (curIdx !in cur.queue.indices) return

        val remainingIds = cur.queue.drop(curIdx + 1).mapIndexedNotNull { offset, tr ->
            if (tr.id in apSnapshot) (curIdx + 1 + offset) else null
        }
        if (remainingIds.isEmpty()) {
            synchronized(autoplayIds) { autoplayIds.clear() }
            _state.update { it.copy(autoplayTrackIds = emptySet()) }
            return
        }
        if (isPreviewPlayback) {
            val filtered = cur.queue.filterIndexed { idx, tr -> idx <= curIdx || tr.id !in apSnapshot }
            synchronized(autoplayIds) { autoplayIds.clear() }
            _state.update { it.copy(queue = filtered, autoplayTrackIds = emptySet()) }
            return
        }
        val mc = controller ?: return
        for (idx in remainingIds.sortedDescending()) {
            if (idx in 0 until mc.mediaItemCount && idx != mc.currentMediaItemIndex) {
                mc.removeMediaItem(idx)
            }
        }
        synchronized(autoplayIds) { autoplayIds.clear() }
        syncFromController()
    }

    fun findTrackByVideoId(videoId: String): Track? =
        trackLookup["yt:$videoId"]
            ?: _state.value.currentTrack?.takeIf { it.contentUri.endsWith(videoId) }
            ?: _state.value.queue.firstOrNull { it.contentUri.endsWith(videoId) }

    fun findTrackByUri(uri: String): Track? {
        if (uri.startsWith("ytmusic://")) {
            val videoId = uri.removePrefix("ytmusic://").trimStart('/')
            return findTrackByVideoId(videoId)
        }
        return _state.value.currentTrack?.takeIf { it.contentUri == uri }
            ?: _state.value.queue.firstOrNull { it.contentUri == uri }
            ?: trackLookup.values.firstOrNull { it.contentUri == uri }
    }

    fun currentLocalCatalog(): List<Track> = localCatalog

    init {
        scope.launch {
            libraryStore.favoriteIds.collect { ids ->
                _state.update { it.copy(favoriteIds = ids) }
            }
        }
        scope.launch {
            _state
                .map { Triple(it.currentTrack?.id, it.currentTrack?.title, it.isPlaying) }
                .distinctUntilChanged()
                .collect {
                    val cur = _state.value
                    LiravaMusicWidgetProvider.updateAllWidgets(appContext, cur.currentTrack, cur.isPlaying)
                }
        }

        val token = SessionToken(
            appContext,
            ComponentName(appContext, LiravaPlaybackService::class.java),
        )
        val future = MediaController.Builder(appContext, token).buildAsync()
        future.addListener(
            {
                runCatching { future.get() }.onSuccess { mc ->
                    attachController(mc)
                }
            },
            MoreExecutors.directExecutor(),
        )
    }

    private fun attachController(mc: MediaController) {
        controller = mc
        mc.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPreviewPlayback) return
                syncFromController()
                if (isPlaying) startPositionTicker() else stopPositionTicker()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (isPreviewPlayback) return
                _abLoop.value = AbLoopState()
                sponsorSkipSegments = emptyList()
                lastSkippedSegmentStartMs = -1L
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    sleepTimerController.onTrackBoundary { pausePlayback() }
                }
                syncFromController()
                probeCurrentTrack()
                _state.value.currentTrack?.let { current ->
                    equalizerProcessor.realtimeAnalyzer.setContainerLosslessHint(current.isLosslessCodec)
                    usbDacController?.syncStreamFormat(current.sampleRateHz, current.bitDepth)
                    libraryStore.recordPlay(current)
                    addonManager.notifyTrackStarted(current)
                    if (current.source == TrackSource.YOUTUBE_MUSIC) {
                        val vid = current.contentUri.removePrefix("ytmusic://")
                        if (vid.isNotBlank()) {
                            scope.launch {
                                sponsorSkipSegments = addonManager.fetchSponsorBlockSegments(vid)
                            }
                        }
                    }
                    maybeAppendYtMusicAutoplay(current)
                    scheduleNextTrackPrefetch()
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (isPreviewPlayback) return
                val audioFormat = tracks.groups
                    .firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                    ?.let { grp ->
                        (0 until grp.length).firstOrNull { grp.isTrackSelected(it) }?.let { grp.getTrackFormat(it) }
                    } ?: return
                val current = _state.value.currentTrack ?: return
                val detectedBitDepth = when (audioFormat.pcmEncoding) {
                    C.ENCODING_PCM_8BIT -> 8
                    C.ENCODING_PCM_16BIT -> 16
                    C.ENCODING_PCM_24BIT -> 24
                    C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
                    else -> current.bitDepth
                }
                val liveRate = audioFormat.sampleRate.takeIf { it > 0 } ?: current.sampleRateHz
                val liveBitrate = audioFormat.bitrate.takeIf { it > 0 }?.div(1000) ?: current.bitrateKbps
                val liveChannels = audioFormat.channelCount.takeIf { it > 0 } ?: current.channelCount
                val liveMime = audioFormat.sampleMimeType ?: current.mimeType
                val enriched = current.copy(
                    mimeType = liveMime,
                    sampleRateHz = liveRate,
                    bitDepth = detectedBitDepth,
                    bitrateKbps = liveBitrate,
                    channelCount = liveChannels,
                )
                trackLookup[enriched.id] = enriched
                equalizerProcessor.realtimeAnalyzer.setContainerLosslessHint(enriched.isLosslessCodec)
                usbDacController?.syncStreamFormat(enriched.sampleRateHz, enriched.bitDepth)
                _livePcmTelemetry.value = equalizerProcessor.realtimeAnalyzer.snapshot()
                _state.update { state ->
                    state.copy(
                        currentTrack = if (state.currentTrack?.id == enriched.id) enriched else state.currentTrack,
                        activeSignalInfo = state.activeSignalInfo.copy(
                            codec = enriched.codecLabel,
                            sampleRateHz = enriched.sampleRateHz,
                            bitDepth = enriched.bitDepth,
                            bitrateKbps = enriched.bitrateKbps,
                            channelCount = enriched.channelCount,
                            tier = enriched.qualityTier,
                        ),
                    )
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (isPreviewPlayback) return
                syncFromController()
                if (playbackState == Player.STATE_READY && mc.playWhenReady) {
                    startPositionTicker()
                }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (isPreviewPlayback) return
                _state.update { it.copy(shuffleEnabled = shuffleModeEnabled) }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                if (isPreviewPlayback) return
                _state.update { it.copy(repeatMode = repeatMode.toRepeatState()) }
            }
        })

        pendingSkipSilence?.let { enabled ->
            pendingSkipSilence = null
            setSkipSilence(enabled)
        }
        pendingPlaybackSpeed?.let { speed ->
            pendingPlaybackSpeed = null
            setPlaybackSpeed(speed)
        }

        pendingTracks?.let { (tracks, index) ->
            pendingTracks = null
            playTracks(tracks, index)
        } ?: if (!isPreviewPlayback) {
            syncFromController()
        } else Unit
    }

    fun playTracks(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        tracks.forEach { trackLookup[it.id] = it }
        val selected = tracks[safeIndex]
        queueGeneration.incrementAndGet()
        radioJob?.cancel()
        radioJob = null
        activeRadioSeedKey = null

        if (selected.contentUri.startsWith("preview://")) {
            isPreviewPlayback = true
            _abLoop.value = AbLoopState()
            runCatching { controller?.pause() }
            _positionMs.value = 0L
            _state.update {
                it.copy(
                    queue = tracks,
                    currentIndex = safeIndex,
                    currentTrack = selected,
                    isPlaying = true,
                    durationMs = selected.durationMs,
                    activeSignalInfo = it.activeSignalInfo.copy(
                        sourceLabel = "Lirava Preview",
                        codec = selected.codecLabel,
                        sampleRateHz = selected.sampleRateHz,
                        bitDepth = selected.bitDepth,
                        bitrateKbps = selected.bitrateKbps,
                        channelCount = selected.channelCount,
                        tier = selected.qualityTier,
                    ),
                )
            }
            startPositionTicker()
            return
        }

        isPreviewPlayback = false
        synchronized(autoplayIds) { autoplayIds.clear() }
        val mc = controller
        if (mc == null) {
            pendingTracks = tracks to safeIndex
            _positionMs.value = 0L
            _state.update {
                it.copy(
                    queue = tracks,
                    currentIndex = safeIndex,
                    currentTrack = selected,
                    durationMs = selected.durationMs,
                    autoplayTrackIds = emptySet(),
                )
            }
            return
        }

        val items = tracks.map { it.toMediaItem() }
        _abLoop.value = AbLoopState()
        equalizerProcessor.realtimeAnalyzer.setContainerLosslessHint(selected.isLosslessCodec)
        usbDacController?.syncStreamFormat(selected.sampleRateHz, selected.bitDepth)
        mc.setMediaItems(items, safeIndex, 0L)
        mc.prepare()
        mc.play()
        _positionMs.value = 0L
        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = safeIndex,
                currentTrack = selected,
                isPlaying = true,
                durationMs = selected.durationMs,
                autoplayTrackIds = emptySet(),
            )
        }
        libraryStore.recordPlay(selected)
        probeCurrentTrack()
        maybeAppendYtMusicAutoplay(selected)
        scheduleNextTrackPrefetch()
        startPositionTicker()
    }

    suspend fun findHigherQualitySources(track: Track): List<Track> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val pool = mutableListOf<Track>()
        pool += localCatalog.filter {
            it.id != track.id && SmartQueueEngine.isSameSongTitle(it.title, track.title)
        }
        val query = "${track.artist} ${track.title}".trim()
        if (query.isNotBlank()) {
            runCatching { addonManager.searchHiResOnline(query) }
                .getOrDefault(emptyList())
                .filter { cand ->
                    cand.id != track.id &&
                        cand.durationMs != 0L &&
                        SmartQueueEngine.isSameSongTitle(cand.title, track.title)
                }
                .forEach { pool += it }
        }
        pool.distinctBy { it.id }
            .sortedWith(
                compareByDescending<Track> { it.qualityTier.ordinal }
                    .thenByDescending { it.sampleRateHz ?: 0 }
                    .thenByDescending { it.bitDepth ?: 0 }
                    .thenByDescending { it.bitrateKbps ?: 0 },
            )
            .take(6)
    }

    fun hotSwapCurrentTrack(replacement: Track) {
        val cur = _state.value
        val curIdx = cur.currentIndex
        if (curIdx !in cur.queue.indices) return
        val resumePos = _positionMs.value.coerceAtLeast(0L)
        trackLookup[replacement.id] = replacement
        equalizerProcessor.realtimeAnalyzer.setContainerLosslessHint(replacement.isLosslessCodec)
        usbDacController?.syncStreamFormat(replacement.sampleRateHz, replacement.bitDepth)

        val updatedQueue = cur.queue.mapIndexed { idx, item ->
            if (idx == curIdx) replacement else item
        }
        _state.update {
            it.copy(
                queue = updatedQueue,
                currentTrack = replacement,
                durationMs = replacement.durationMs.takeIf { d -> d > 0L } ?: it.durationMs,
            )
        }
        if (isPreviewPlayback || replacement.contentUri.startsWith("preview://")) {
            startPositionTicker()
            return
        }
        val mc = controller ?: return
        val wasPlaying = mc.playWhenReady || mc.isPlaying
        mc.setMediaItems(updatedQueue.map { it.toMediaItem() }, curIdx, resumePos)
        mc.prepare()
        if (wasPlaying) mc.play()
        probeCurrentTrack()
        startPositionTicker()
    }

    fun togglePlayPause() {
        if (isPreviewPlayback) {
            val nowPlaying = !_state.value.isPlaying
            _state.update { it.copy(isPlaying = nowPlaying) }
            if (nowPlaying) startPositionTicker() else stopPositionTicker()
            return
        }

        val mc = controller ?: return
        if (mc.isPlaying) {
            mc.pause()
        } else {
            if (mc.playbackState == Player.STATE_IDLE && mc.mediaItemCount > 0) {
                mc.prepare()
            }
            mc.play()
        }
    }

    fun pausePlayback() {
        if (isPreviewPlayback) {
            _state.update { it.copy(isPlaying = false) }
            stopPositionTicker()
            return
        }
        controller?.pause()
    }

    fun resumeIfPaused() {
        if (isPreviewPlayback) {
            if (!_state.value.isPlaying && _state.value.currentTrack != null) {
                _state.update { it.copy(isPlaying = true) }
                startPositionTicker()
            }
            return
        }
        val mc = controller ?: return
        if (!mc.isPlaying && mc.mediaItemCount > 0) {
            if (mc.playbackState == Player.STATE_IDLE) mc.prepare()
            mc.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(positionMs.coerceAtLeast(0L)))
        _positionMs.value = clamped
        if (isPreviewPlayback) return
        controller?.seekTo(clamped)
    }

    fun seekByDeltaMs(deltaMs: Long) {
        val cur = _positionMs.value
        val dur = _state.value.durationMs
        val target = if (dur > 0L) (cur + deltaMs).coerceIn(0L, dur) else (cur + deltaMs).coerceAtLeast(0L)
        seekTo(target)
    }

    fun setLoopPointA() {
        val pos = _positionMs.value.coerceAtLeast(0L)
        val curB = _abLoop.value.pointBMs
        _abLoop.value = if (curB != null && curB <= pos + 500L) {
            AbLoopState(pointAMs = pos, pointBMs = null)
        } else {
            AbLoopState(pointAMs = pos, pointBMs = curB)
        }
    }

    fun setLoopPointB() {
        val pos = _positionMs.value.coerceAtLeast(0L)
        val curA = _abLoop.value.pointAMs ?: 0L
        if (pos > curA + 500L) {
            _abLoop.value = AbLoopState(pointAMs = curA, pointBMs = pos)
        }
    }

    fun clearAbLoop() {
        _abLoop.value = AbLoopState()
    }

    fun skipNext() {
        if (isPreviewPlayback) {
            val q = _state.value.queue
            if (q.isEmpty()) return
            val nextIdx = if (_state.value.shuffleEnabled && q.size > 1) {
                (q.indices - _state.value.currentIndex).random()
            } else {
                (_state.value.currentIndex + 1) % q.size
            }
            playTracks(q, nextIdx)
            return
        }

        val mc = controller ?: return
        if (mc.hasNextMediaItem()) {
            mc.seekToNextMediaItem()
        } else if (mc.mediaItemCount > 0) {
            mc.seekTo(0, 0L)
        }
    }

    fun skipPrevious() {
        if (isPreviewPlayback) {
            val q = _state.value.queue
            if (q.isEmpty()) return
            if (_positionMs.value > 3_500L) {
                _positionMs.value = 0L
                return
            }
            val prevIdx = (_state.value.currentIndex - 1 + q.size) % q.size
            playTracks(q, prevIdx)
            return
        }

        val mc = controller ?: return
        if (mc.currentPosition > 3_500L) {
            mc.seekTo(0L)
            _positionMs.value = 0L
        } else if (mc.hasPreviousMediaItem()) {
            mc.seekToPreviousMediaItem()
        } else {
            mc.seekTo(0L)
            _positionMs.value = 0L
        }
    }

    fun playQueueItem(index: Int) {
        if (isPreviewPlayback) {
            val q = _state.value.queue
            if (index in q.indices) playTracks(q, index)
            return
        }

        val mc = controller ?: return
        if (index in 0 until mc.mediaItemCount) {
            mc.seekTo(index, 0L)
            mc.play()
        }
    }

    fun playNext(track: Track) {
        trackLookup[track.id] = track
        synchronized(autoplayIds) { autoplayIds.remove(track.id) }
        if (isPreviewPlayback || track.contentUri.startsWith("preview://")) {
            val cur = _state.value
            if (cur.queue.isEmpty()) {
                playTracks(listOf(track), 0)
                return
            }
            val insertAt = (cur.currentIndex + 1).coerceIn(0, cur.queue.size)
            val updated = cur.queue.toMutableList().apply { add(insertAt, track) }
            val ap = synchronized(autoplayIds) { autoplayIds.toSet() }
            _state.update { it.copy(queue = updated, autoplayTrackIds = ap) }
            return
        }

        val mc = controller
        if (mc == null || mc.mediaItemCount == 0) {
            playTracks(listOf(track), 0)
            return
        }
        val insertIndex = (mc.currentMediaItemIndex + 1).coerceAtMost(mc.mediaItemCount)
        mc.addMediaItem(insertIndex, track.toMediaItem())
        syncFromController()
        scheduleNextTrackPrefetch()
    }

    fun addToQueue(track: Track) {
        trackLookup[track.id] = track
        synchronized(autoplayIds) { autoplayIds.remove(track.id) }
        val cur = _state.value
        val apSnapshot = synchronized(autoplayIds) { autoplayIds.toSet() }
        val insertAt = UpNextQueueBuilder.computeUserQueueInsertIndex(cur.queue, cur.currentIndex, apSnapshot)

        if (isPreviewPlayback || track.contentUri.startsWith("preview://")) {
            if (cur.queue.isEmpty()) {
                playTracks(listOf(track), 0)
                return
            }
            val updated = cur.queue.toMutableList().apply { add(insertAt.coerceIn(0, size), track) }
            _state.update { it.copy(queue = updated, autoplayTrackIds = apSnapshot) }
            return
        }

        val mc = controller
        if (mc == null || mc.mediaItemCount == 0) {
            playTracks(listOf(track), 0)
            return
        }
        mc.addMediaItem(insertAt.coerceIn(0, mc.mediaItemCount), track.toMediaItem())
        syncFromController()
        scheduleNextTrackPrefetch()
    }

    fun removeQueueItem(index: Int) {
        val cur = _state.value
        if (index !in cur.queue.indices || index == cur.currentIndex) return
        val removedId = cur.queue.getOrNull(index)?.id
        val wasImmediateNext = index == cur.currentIndex + 1
        val remaining = cur.queue.filterIndexed { idx, _ -> idx != index }
        if (removedId != null && remaining.none { it.id == removedId }) {
            synchronized(autoplayIds) { autoplayIds.remove(removedId) }
        }
        if (isPreviewPlayback) {
            val newIdx = if (index < cur.currentIndex) cur.currentIndex - 1 else cur.currentIndex
            val ap = synchronized(autoplayIds) { autoplayIds.toSet() }
            _state.update { it.copy(queue = remaining, currentIndex = newIdx, autoplayTrackIds = ap) }
            return
        }
        val mc = controller ?: return
        if (index in 0 until mc.mediaItemCount && index != mc.currentMediaItemIndex) {
            mc.removeMediaItem(index)
            syncFromController()
            if (wasImmediateNext) {
                scheduleNextTrackPrefetch()
            }
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val cur = _state.value
        if (fromIndex !in cur.queue.indices || toIndex !in cur.queue.indices || fromIndex == toIndex) return
        cur.queue.getOrNull(fromIndex)?.let { moved ->
            synchronized(autoplayIds) { autoplayIds.remove(moved.id) }
        }
        if (isPreviewPlayback) {
            val updated = cur.queue.toMutableList()
            val item = updated.removeAt(fromIndex)
            updated.add(toIndex, item)
            val curId = cur.currentTrack?.id
            val newIdx = updated.indexOfFirst { it.id == curId }.coerceAtLeast(0)
            val ap = synchronized(autoplayIds) { autoplayIds.toSet() }
            _state.update { it.copy(queue = updated, currentIndex = newIdx, autoplayTrackIds = ap) }
            return
        }
        val mc = controller ?: return
        if (fromIndex in 0 until mc.mediaItemCount && toIndex in 0 until mc.mediaItemCount) {
            mc.moveMediaItem(fromIndex, toIndex)
            syncFromController()
            scheduleNextTrackPrefetch()
        }
    }

    fun clearUpcomingQueue() {
        queueGeneration.incrementAndGet()
        radioJob?.cancel()
        radioJob = null
        activeRadioSeedKey = null
        val cur = _state.value
        val curIdx = cur.currentIndex
        if (curIdx in cur.queue.indices && curIdx < cur.queue.lastIndex) {
            synchronized(autoplayIds) { autoplayIds.clear() }
            if (isPreviewPlayback) {
                _state.update { it.copy(queue = cur.queue.take(curIdx + 1), autoplayTrackIds = emptySet()) }
            } else {
                val mc = controller
                if (mc != null) {
                    val start = mc.currentMediaItemIndex + 1
                    if (start < mc.mediaItemCount) {
                        mc.removeMediaItems(start, mc.mediaItemCount)
                        syncFromController()
                    }
                }
            }
        }
        if (currentAutoPlayMode != AutoPlayMode.OFF) {
            _state.value.currentTrack?.let { maybeAppendYtMusicAutoplay(it, forceRefresh = true) }
        }
    }

    fun toggleShuffle() {
        if (isPreviewPlayback) {
            _state.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
            return
        }
        val mc = controller ?: return
        mc.shuffleModeEnabled = !mc.shuffleModeEnabled
    }

    fun cycleRepeatMode() {
        if (isPreviewPlayback) {
            _state.update {
                val next = when (it.repeatMode) {
                    RepeatModeState.OFF -> RepeatModeState.ALL
                    RepeatModeState.ALL -> RepeatModeState.ONE
                    RepeatModeState.ONE -> RepeatModeState.OFF
                }
                it.copy(repeatMode = next)
            }
            return
        }
        val mc = controller ?: return
        val next = when (mc.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        mc.repeatMode = next
    }

    fun toggleFavorite(track: Track) {
        trackLookup[track.id] = track
        libraryStore.toggleFavorite(track)
    }

    fun toggleFavorite(trackId: String) {
        val target = _state.value.currentTrack?.takeIf { it.id == trackId }
            ?: _state.value.queue.firstOrNull { it.id == trackId }
            ?: libraryStore.favorites.value.firstOrNull { it.id == trackId }
            ?: trackLookup[trackId]
            ?: return
        libraryStore.toggleFavorite(target)
    }

    fun setVolumeFraction(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = (clamped * maxVol).toInt().coerceIn(0, maxVol)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        _state.update { it.copy(volumeFraction = clamped) }
    }

    fun refreshVolume() {
        _state.update { it.copy(volumeFraction = readSystemVolumeFraction()) }
    }

    fun setSkipSilence(enabled: Boolean) {
        val mc = controller
        if (mc == null) {
            pendingSkipSilence = enabled
            return
        }
        mc.sendCustomCommand(
            SessionCommand(LiravaPlaybackService.CMD_SET_SKIP_SILENCE, Bundle.EMPTY),
            bundleOf(LiravaPlaybackService.ARG_ENABLED to enabled),
        )
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        val mc = controller
        if (mc == null) {
            pendingPlaybackSpeed = clamped
            return
        }
        mc.sendCustomCommand(
            SessionCommand(LiravaPlaybackService.CMD_SET_PLAYBACK_SPEED, Bundle.EMPTY),
            bundleOf(LiravaPlaybackService.ARG_SPEED to clamped),
        )
    }

    fun setSleepTimer(preset: SleepTimerPreset) {
        sleepTimerController.startPreset(preset) {
            pausePlayback()
        }
    }

    fun updateSignalDescriptor(
        eqEnabled: Boolean,
        bitPerfectUsb: Boolean,
        crossfadeEnabled: Boolean,
        soundCheckEnabled: Boolean = false,
        automixEnabled: Boolean = false,
        bassBoostDb: Float = 0f,
        spatialWidth: Float = 0f,
        monoAudio: Boolean = false,
        playbackSpeed: Float = 1.0f,
        channelBalance: Float = 0.0f,
        dacStatus: UsbDacStatus = UsbDacStatus(),
        pureDirectEnabled: Boolean = false,
        vocalFocus: Float = 0f,
    ) {
        _state.update { current ->
            val track = current.currentTrack
            val isOfflineYt = track?.source == TrackSource.YOUTUBE_MUSIC &&
                downloadStore.localFileForVideoId(track.contentUri.removePrefix("ytmusic://")) != null

            val automixBpm = equalizerProcessor.automixAnalyzer.metrics().estimatedBpm
            val dspParts = if (pureDirectEnabled) {
                "Pure Direct · Bit-Transparent"
            } else {
                buildList {
                    if (automixEnabled) {
                        add(if (automixBpm != null) "Automix DJ · $automixBpm BPM" else "Automix DJ")
                    } else if (crossfadeEnabled) {
                        add("Crossfade")
                    }
                    if (soundCheckEnabled) add("Sound Check")
                    if (eqEnabled) add("10-Band EQ")
                    if (bassBoostDb > 0.2f) add("Sub-Bass +${bassBoostDb.toInt()}dB")
                    if (vocalFocus <= -0.05f) add("Karaoke ${(-vocalFocus * 100).toInt()}%")
                    else if (vocalFocus >= 0.05f) add("Vocal +${(vocalFocus * 100).toInt()}%")
                    if (monoAudio) add("Mono") else if (spatialWidth > 0.05f) add("Spatial ${(spatialWidth * 100).toInt()}%")
                    if (kotlin.math.abs(channelBalance) > 0.02f) add("Balance")
                    if (kotlin.math.abs(playbackSpeed - 1.0f) > 0.02f) {
                        add(String.format(java.util.Locale.US, "%.2fx", playbackSpeed))
                    }
                    if (isEmpty()) add("Bit-Transparent DSP")
                }.joinToString(" + ")
            }

            val outputTarget = when {
                dacStatus.isBitPerfectActive && !dacStatus.connectedDacName.isNullOrBlank() ->
                    "Bit-Perfect USB · ${dacStatus.connectedDacName}"
                dacStatus.isUsbConnected && !dacStatus.connectedDacName.isNullOrBlank() ->
                    if (bitPerfectUsb) "${dacStatus.connectedDacName} · USB Direct" else dacStatus.connectedDacName
                else -> dacStatus.activeOutputName
            }

            current.copy(
                activeSignalInfo = current.activeSignalInfo.copy(
                    sourceLabel = when {
                        isPreviewPlayback -> "Lirava Preview"
                        isOfflineYt -> "Offline Download"
                        else -> track?.source?.label ?: "On Device"
                    },
                    codec = track?.codecLabel ?: current.activeSignalInfo.codec,
                    sampleRateHz = track?.sampleRateHz,
                    bitDepth = track?.bitDepth,
                    bitrateKbps = track?.bitrateKbps,
                    channelCount = if (monoAudio) 1 else (track?.channelCount ?: 2),
                    dspChain = dspParts,
                    outputTarget = outputTarget,
                    tier = track?.qualityTier ?: AudioQualityTier.STANDARD,
                ),
            )
        }
    }

    private fun maybeAppendYtMusicAutoplay(track: Track, forceRefresh: Boolean = false) {
        val cur = _state.value
        val remainingUpcoming = if (cur.currentIndex in cur.queue.indices) {
            (cur.queue.lastIndex - cur.currentIndex).coerceAtLeast(0)
        } else {
            0
        }
        val needs = forceRefresh || UpNextQueueBuilder.autoplayNeedsRefresh(
            enabled = currentAutoPlayMode != AutoPlayMode.OFF,
            repeatAll = cur.repeatMode == RepeatModeState.ALL,
            currentIndex = cur.currentIndex,
            queueSize = cur.queue.size,
            remainingUpcoming = remainingUpcoming,
        )
        if (!needs) return

        val seedTrack = if (remainingUpcoming > 0) cur.queue.lastOrNull() ?: track else track
        val gen = queueGeneration.get()
        val seedKey = gen to seedTrack.id
        if (!forceRefresh && radioJob?.isActive == true && activeRadioSeedKey == seedKey) return

        radioJob?.cancel()
        activeRadioSeedKey = seedKey
        radioJob = scope.launch {
            try {
                val existingSnapshot = cur.queue
                val toAdd = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    val seedVideoId = if (seedTrack.source == TrackSource.YOUTUBE_MUSIC) {
                        seedTrack.contentUri.removePrefix("ytmusic://").takeIf { it.isNotBlank() }
                    } else {
                        val artistPart = seedTrack.artist.takeUnless {
                            it.isBlank() || it.equals("Unknown Artist", ignoreCase = true)
                        }.orEmpty()
                        val lookupQ = "$artistPart ${seedTrack.title}".trim()
                        if (lookupQ.isNotEmpty()) {
                            ytMusicClient.search(lookupQ, YtSearchFilter.SONGS)
                                .getOrNull()
                                ?.flatMap { it.items }
                                ?.firstNotNullOfOrNull { it.videoId?.takeIf { vid -> vid.isNotBlank() } }
                        } else null
                    }

                    val rawCandidates = if (!seedVideoId.isNullOrBlank()) {
                        ytMusicClient.getRadioCandidates(seedVideoId).getOrNull().orEmpty()
                    } else {
                        emptyList()
                    }

                    val filtered = UpNextQueueBuilder.extend(
                        existing = existingSnapshot,
                        candidates = rawCandidates,
                        limit = UpNextQueueBuilder.MAX_QUEUED_AUTOPLAY,
                    )

                    if (filtered.isNotEmpty() || seedTrack.source != TrackSource.LOCAL) {
                        filtered
                    } else {
                        val existingIds = existingSnapshot.map { it.id }.toSet()
                        val offlinePool = localCatalog.filter { cand ->
                            cand.id != seedTrack.id &&
                                cand.id !in existingIds &&
                                cand.durationMs >= 45_000L &&
                                !UpNextQueueBuilder.isUnwantedAutoplayVariant(cand, seedTrack) &&
                                !SmartQueueEngine.isSameSongTitle(cand.title, seedTrack.title) &&
                                existingSnapshot.none { ex -> SmartQueueEngine.isSameSongTitle(ex.title, cand.title) }
                        }
                        val sameArtist = offlinePool.filter {
                            it.artist.equals(seedTrack.artist, ignoreCase = true)
                        }
                        val others = offlinePool.filterNot {
                            it.artist.equals(seedTrack.artist, ignoreCase = true)
                        }
                        (sameArtist + others).take(UpNextQueueBuilder.MAX_QUEUED_AUTOPLAY)
                    }
                }

                if (queueGeneration.get() != gen || currentAutoPlayMode == AutoPlayMode.OFF) return@launch
                if (toAdd.isEmpty()) return@launch
                val liveQueue = _state.value.queue
                val dedupedToAdd = toAdd.filterNot { cand ->
                    liveQueue.any {
                        UpNextQueueBuilder.isSameRecording(it, cand) ||
                            SmartQueueEngine.isSameSongTitle(it.title, cand.title)
                    }
                }
                if (dedupedToAdd.isEmpty()) return@launch

                dedupedToAdd.forEach { trackLookup[it.id] = it }
                synchronized(autoplayIds) {
                    dedupedToAdd.forEach { autoplayIds.add(it.id) }
                }

                if (isPreviewPlayback) {
                    val ap = synchronized(autoplayIds) { autoplayIds.toSet() }
                    _state.update { it.copy(queue = it.queue + dedupedToAdd, autoplayTrackIds = ap) }
                    scheduleNextTrackPrefetch()
                    return@launch
                }
                val mc = controller ?: return@launch
                val mcIds = (0 until mc.mediaItemCount).map { mc.getMediaItemAt(it).mediaId }.toSet()
                val finalToAdd = dedupedToAdd.filter { it.id !in mcIds }
                if (finalToAdd.isEmpty()) return@launch
                mc.addMediaItems(finalToAdd.map { it.toMediaItem() })
                syncFromController()
                scheduleNextTrackPrefetch()
            } finally {
                if (activeRadioSeedKey == seedKey) activeRadioSeedKey = null
            }
        }
    }

    private fun scheduleNextTrackPrefetch() {
        val prefetcher = streamPrefetcher ?: return
        val stateNow = _state.value
        val nextTrack = stateNow.queue.getOrNull(stateNow.currentIndex + 1) ?: return
        if (nextTrack.contentUri.startsWith("preview://") || nextTrack.source == TrackSource.LOCAL) return
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            kotlinx.coroutines.delay(650L)
            runCatching { prefetcher(nextTrack) }
        }
    }

    private fun syncFromController() {
        val mc = controller ?: return
        val items = (0 until mc.mediaItemCount).mapNotNull { idx ->
            val item = mc.getMediaItemAt(idx)
            trackLookup[item.mediaId] ?: item.toFallbackTrack()
        }
        val currentIdx = mc.currentMediaItemIndex.takeIf { it in items.indices } ?: -1
        val currentTrack = items.getOrNull(currentIdx)
        val duration = mc.duration.takeIf { it > 0L } ?: currentTrack?.durationMs ?: 0L
        val ap = synchronized(autoplayIds) {
            autoplayIds.intersect(items.map { it.id }.toSet())
        }

        _positionMs.value = mc.currentPosition.coerceAtLeast(0L)
        _state.update {
            it.copy(
                queue = items,
                currentIndex = currentIdx,
                currentTrack = currentTrack,
                isPlaying = mc.isPlaying,
                durationMs = duration,
                shuffleEnabled = mc.shuffleModeEnabled,
                repeatMode = mc.repeatMode.toRepeatState(),
                autoplayTrackIds = ap,
                volumeFraction = readSystemVolumeFraction(),
            )
        }
    }

    private fun probeCurrentTrack() {
        val current = _state.value.currentTrack ?: return
        if (current.contentUri.startsWith("preview://")) return

        if (current.source == TrackSource.YOUTUBE_MUSIC) {
            val videoId = current.contentUri.removePrefix("ytmusic://")
            val offlineFile = downloadStore.localFileForVideoId(videoId)
            if (offlineFile != null) {
                probeJob?.cancel()
                probeJob = scope.launch {
                    val probed = localMusicRepository.probeAudioFormat(Uri.fromFile(offlineFile).toString())
                    val enriched = if (probed != null) {
                        current.copy(
                            mimeType = probed.mimeType ?: current.mimeType,
                            sampleRateHz = probed.sampleRateHz ?: current.sampleRateHz,
                            bitrateKbps = probed.bitrateKbps ?: current.bitrateKbps,
                            bitDepth = probed.bitDepth ?: current.bitDepth,
                            channelCount = probed.channelCount,
                        )
                    } else {
                        current
                    }
                    trackLookup[enriched.id] = enriched
                    _state.update { state ->
                        val updatedQueue = state.queue.map { if (it.id == enriched.id) enriched else it }
                        state.copy(
                            queue = updatedQueue,
                            currentTrack = if (state.currentTrack?.id == enriched.id) enriched else state.currentTrack,
                            activeSignalInfo = state.activeSignalInfo.copy(
                                sourceLabel = "Offline Download",
                                codec = enriched.codecLabel,
                                sampleRateHz = enriched.sampleRateHz,
                                bitDepth = enriched.bitDepth,
                                bitrateKbps = enriched.bitrateKbps,
                                channelCount = enriched.channelCount,
                                tier = enriched.qualityTier,
                            ),
                        )
                    }
                }
                return
            }

            probeJob?.cancel()
            probeJob = scope.launch {
                // ResolvingDataSource usually finishes within ~1.2s; refresh metadata once resolved
                repeat(4) { attempt ->
                    val meta = ytStreamResolver.latestResolvedMeta(videoId)
                    if (meta != null) {
                        val enriched = current.copy(
                            mimeType = meta.mimeType,
                            bitrateKbps = meta.bitrateKbps,
                            sampleRateHz = if (meta.mimeType.contains("opus", ignoreCase = true)) 48_000 else 44_100,
                        )
                        trackLookup[enriched.id] = enriched
                        _state.update { state ->
                            val updatedQueue = state.queue.map { if (it.id == enriched.id) enriched else it }
                            state.copy(
                                queue = updatedQueue,
                                currentTrack = if (state.currentTrack?.id == enriched.id) enriched else state.currentTrack,
                                activeSignalInfo = state.activeSignalInfo.copy(
                                    sourceLabel = "YouTube Music · ${meta.clientName}",
                                    codec = enriched.codecLabel,
                                    sampleRateHz = enriched.sampleRateHz,
                                    bitDepth = null,
                                    bitrateKbps = enriched.bitrateKbps,
                                    channelCount = 2,
                                    tier = enriched.qualityTier,
                                ),
                            )
                        }
                        return@launch
                    }
                    if (attempt < 3) delay(550L)
                }
            }
            return
        }

        probeJob?.cancel()
        probeJob = scope.launch {
            val probed = localMusicRepository.probeAudioFormat(current.contentUri)
            val enriched = if (probed != null) {
                current.copy(
                    mimeType = probed.mimeType ?: current.mimeType,
                    sampleRateHz = probed.sampleRateHz ?: current.sampleRateHz,
                    bitrateKbps = probed.bitrateKbps ?: current.bitrateKbps,
                    bitDepth = probed.bitDepth ?: current.bitDepth,
                    channelCount = probed.channelCount,
                )
            } else {
                current
            }
            trackLookup[enriched.id] = enriched
            equalizerProcessor.realtimeAnalyzer.setContainerLosslessHint(enriched.isLosslessCodec)
            usbDacController?.syncStreamFormat(enriched.sampleRateHz, enriched.bitDepth)
            _state.update { state ->
                val updatedQueue = state.queue.map { if (it.id == enriched.id) enriched else it }
                state.copy(
                    queue = updatedQueue,
                    currentTrack = if (state.currentTrack?.id == enriched.id) enriched else state.currentTrack,
                    activeSignalInfo = state.activeSignalInfo.copy(
                        sourceLabel = enriched.source.label,
                        codec = enriched.codecLabel,
                        sampleRateHz = enriched.sampleRateHz,
                        bitDepth = enriched.bitDepth,
                        bitrateKbps = enriched.bitrateKbps,
                        channelCount = enriched.channelCount,
                        tier = enriched.qualityTier,
                    ),
                )
            }
        }
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            var tick = 0
            while (true) {
                val loop = _abLoop.value
                if (isPreviewPlayback) {
                    val curState = _state.value
                    if (!curState.isPlaying) break
                    val nextPos = _positionMs.value + 120L
                    if (loop.isActive && loop.pointAMs != null && loop.pointBMs != null && nextPos >= loop.pointBMs) {
                        _positionMs.value = loop.pointAMs
                    } else if (curState.durationMs > 0L && nextPos >= curState.durationMs) {
                        if (curState.repeatMode == RepeatModeState.ONE) {
                            _positionMs.value = 0L
                        } else {
                            var stoppedBySleepTimer = false
                            sleepTimerController.onTrackBoundary {
                                stoppedBySleepTimer = true
                                pausePlayback()
                            }
                            if (!stoppedBySleepTimer) skipNext()
                        }
                    } else {
                        _positionMs.value = nextPos
                    }
                } else {
                    val mc = controller
                    if (mc != null && (mc.isPlaying || mc.playWhenReady)) {
                        val pos = mc.currentPosition.coerceAtLeast(0L)
                        val skipHit = sponsorSkipSegments.firstOrNull { pos in it }
                        if (loop.isActive && loop.pointAMs != null && loop.pointBMs != null && pos >= loop.pointBMs) {
                            mc.seekTo(loop.pointAMs)
                            _positionMs.value = loop.pointAMs
                        } else if (skipHit != null && lastSkippedSegmentStartMs != skipHit.first) {
                            lastSkippedSegmentStartMs = skipHit.first
                            mc.seekTo(skipHit.last)
                            _positionMs.value = skipHit.last
                        } else {
                            _positionMs.value = pos
                        }
                        val dur = mc.duration
                        if (dur > 0L && dur != _state.value.durationMs) {
                            _state.update { it.copy(durationMs = dur) }
                        }
                    } else {
                        break
                    }
                }
                if (tick % 2 == 0) {
                    _livePcmTelemetry.value = equalizerProcessor.realtimeAnalyzer.snapshot()
                }
                tick++
                delay(120L)
            }
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
        _livePcmTelemetry.value = equalizerProcessor.realtimeAnalyzer.snapshot()
    }

    private fun readSystemVolumeFraction(): Float {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (current.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
    }

    private fun Track.toMediaItem(): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(artworkUri?.let(Uri::parse))
            .setExtras(bundleOf("folder" to folderName, "source" to source.name))
            .build()
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(contentUri)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun MediaItem.toFallbackTrack(): Track {
        val srcName = mediaMetadata.extras?.getString("source") ?: TrackSource.LOCAL.name
        val source = runCatching { TrackSource.valueOf(srcName) }.getOrDefault(TrackSource.LOCAL)
        return Track(
            id = mediaId,
            title = mediaMetadata.title?.toString() ?: "Unknown Track",
            artist = mediaMetadata.artist?.toString() ?: "Unknown Artist",
            album = mediaMetadata.albumTitle?.toString() ?: "Singles",
            durationMs = 0L,
            contentUri = localConfiguration?.uri?.toString().orEmpty(),
            artworkUri = mediaMetadata.artworkUri?.toString(),
            source = source,
        )
    }

    private fun Int.toRepeatState(): RepeatModeState = when (this) {
        Player.REPEAT_MODE_ALL -> RepeatModeState.ALL
        Player.REPEAT_MODE_ONE -> RepeatModeState.ONE
        else -> RepeatModeState.OFF
    }
}
