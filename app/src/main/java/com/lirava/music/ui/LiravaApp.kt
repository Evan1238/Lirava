package com.lirava.music.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lirava.music.AppContainer
import com.lirava.music.data.db.PinnedKind
import com.lirava.music.data.settings.DeviceAudioProfile
import com.lirava.music.data.sync.PlaylistExportFormat
import com.lirava.music.data.sync.PlaylistTransferCodec
import com.lirava.music.data.ytmusic.YtCollectionDetail
import com.lirava.music.data.ytmusic.YtItem
import com.lirava.music.data.ytmusic.YtItemKind
import com.lirava.music.data.ytmusic.YtShelf
import com.lirava.music.designsystem.components.BottomEdgeFadeScrim
import com.lirava.music.designsystem.components.LiquidGlassSurface
import com.lirava.music.designsystem.components.LocalCustomArtworks
import com.lirava.music.designsystem.components.LocalLiravaBackdrop
import com.lirava.music.designsystem.components.TopEdgeFadeScrim
import com.lirava.music.designsystem.components.TrackArtwork
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.components.liravaBackdropSource
import com.lirava.music.designsystem.components.rememberArtworkPalette
import com.lirava.music.designsystem.components.rememberLiravaBackdropState
import com.lirava.music.designsystem.theme.LiravaTheme
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.model.AutoPlayMode
import com.lirava.music.model.Track
import com.lirava.music.model.UserPlaylist
import com.lirava.music.ui.addons.AddonHubScreen
import com.lirava.music.ui.components.AppleDockScrollController
import com.lirava.music.ui.components.AppleLaunchSplashOverlay
import com.lirava.music.ui.components.AppleLiquidBottomDock
import com.lirava.music.ui.components.AppleWelcomeOnboardingScreen
import com.lirava.music.ui.components.LiravaTab
import com.lirava.music.ui.components.LiravaUpdateDialog
import com.lirava.music.ui.components.PlaylistPickerSheet
import com.lirava.music.ui.detail.DetailScreen
import com.lirava.music.ui.explore.NewScreen
import com.lirava.music.ui.home.HomeScreen
import com.lirava.music.ui.library.LibraryScreen
import com.lirava.music.ui.player.DriveModeOverlay
import com.lirava.music.ui.player.NowPlayingSheet
import com.lirava.music.ui.poster.PosterStudioScreen
import com.lirava.music.ui.search.SearchScreen
import com.lirava.music.ui.settings.EqualizerScreen
import com.lirava.music.ui.settings.SettingsScreen
import com.lirava.music.ui.share.LyricCardSharer
import com.lirava.music.ui.stats.ListeningStatsScreen
import com.lirava.music.ui.sync.ConnectServicesScreen
import com.lirava.music.ui.sync.DesktopSyncScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private sealed interface DetailTarget {
    data class YtCollection(
        val browseId: String,
        val title: String,
        val subtitle: String,
        val artworkUri: String?,
        val kind: YtItemKind,
    ) : DetailTarget

    data class UserPlaylist(val playlistId: String) : DetailTarget
}

@Composable
fun LiravaApp(
    container: AppContainer,
    incomingSharedText: String? = null,
    onConsumeSharedText: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle()
    val playback by container.playerController.state.collectAsStateWithLifecycle()
    val favorites by container.libraryStore.favorites.collectAsStateWithLifecycle()
    val history by container.libraryStore.history.collectAsStateWithLifecycle()
    val playlists by container.libraryStore.playlists.collectAsStateWithLifecycle()
    val listeningStats by container.libraryStore.listeningStats.collectAsStateWithLifecycle()
    val pinnedItems by container.libraryStore.pinnedItems.collectAsStateWithLifecycle()
    val pinnedKeys by container.libraryStore.pinnedKeys.collectAsStateWithLifecycle()
    val allBookmarks by container.libraryStore.bookmarks.collectAsStateWithLifecycle()
    val abLoop by container.playerController.abLoop.collectAsStateWithLifecycle()
    val customArtworks by container.customArtworkStore.customArtworks.collectAsStateWithLifecycle()
    val storageBreakdown by container.storageCacheManager.breakdown.collectAsStateWithLifecycle()
    val addonsList by container.addonManager.addons.collectAsStateWithLifecycle()
    val hiResCatalog by container.addonManager.hiResCatalog.collectAsStateWithLifecycle()
    val syncState by container.serviceSyncManager.state.collectAsStateWithLifecycle()
    val desktopPaired by container.desktopSyncManager.pairedConfig.collectAsStateWithLifecycle()
    val desktopConnected by container.desktopSyncManager.isConnected.collectAsStateWithLifecycle()
    val downloads by container.downloadStore.downloadedTracks.collectAsStateWithLifecycle()
    val downloadedIds by container.downloadStore.downloadedIds.collectAsStateWithLifecycle()
    val downloadedBytes by container.downloadStore.totalBytes.collectAsStateWithLifecycle()
    val downloadProgress by container.trackDownloader.downloadProgress.collectAsStateWithLifecycle()
    val downloadError by container.trackDownloader.lastError.collectAsStateWithLifecycle()
    val dacStatus by container.usbDacController.status.collectAsStateWithLifecycle()

    LaunchedEffect(downloadError) {
        val err = downloadError ?: return@LaunchedEffect
        Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
        container.trackDownloader.clearError()
    }
    val savedDeviceProfiles by container.deviceAudioProfileStore.profiles.collectAsStateWithLifecycle()
    val sleepTimer by container.sleepTimerController.state.collectAsStateWithLifecycle()
    val updateState by container.appUpdateManager.state.collectAsStateWithLifecycle()

    val effectiveArtworkUri = playback.currentTrack?.let { customArtworks[it.id] ?: it.artworkUri }
    val artworkPalette = rememberArtworkPalette(effectiveArtworkUri)

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, audioPermission) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var localTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isScanningLocal by remember { mutableStateOf(false) }

    val albums = remember(localTracks) { container.localMusicRepository.groupAlbums(localTracks) }
    val artists = remember(localTracks) { container.localMusicRepository.groupArtists(localTracks) }
    val folders = remember(localTracks) { container.localMusicRepository.groupFolders(localTracks) }

    // YouTube Music feeds
    var homeShelves by remember { mutableStateOf<List<YtShelf>>(emptyList()) }
    var isLoadingHome by remember { mutableStateOf(false) }
    var homeError by remember { mutableStateOf<String?>(null) }

    var exploreShelves by remember { mutableStateOf<List<YtShelf>>(emptyList()) }
    var isLoadingExplore by remember { mutableStateOf(false) }
    var exploreError by remember { mutableStateOf<String?>(null) }

    // Detail navigation + playlist picker
    var activeDetail by remember { mutableStateOf<DetailTarget?>(null) }
    var ytDetailData by remember { mutableStateOf<YtCollectionDetail?>(null) }
    var isLoadingDetail by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var playlistPickerTrack by remember { mutableStateOf<Track?>(null) }

    fun scanLibrary() {
        if (!hasAudioPermission) return
        scope.launch {
            isScanningLocal = true
            localTracks = container.localMusicRepository.loadTracks()
            isScanningLocal = false
        }
    }

    fun refreshHomeFeed() {
        scope.launch {
            isLoadingHome = true
            homeError = null
            container.ytMusicClient.browseHome()
                .onSuccess { homeShelves = it }
                .onFailure { homeError = it.message ?: "Network error" }
            isLoadingHome = false
        }
    }

    fun refreshExploreFeed() {
        scope.launch {
            isLoadingExplore = true
            exploreError = null
            container.ytMusicClient.browseExplore()
                .onSuccess { exploreShelves = it }
                .onFailure { exploreError = it.message ?: "Network error" }
            isLoadingExplore = false
        }
    }

    fun openYtCollection(item: YtItem) {
        val bid = item.browseId ?: return
        activeDetail = DetailTarget.YtCollection(
            browseId = bid,
            title = item.title,
            subtitle = item.subtitle,
            artworkUri = item.artworkUri,
            kind = item.kind,
        )
        ytDetailData = null
        detailError = null
        scope.launch {
            isLoadingDetail = true
            container.ytMusicClient.browseDetail(bid)
                .onSuccess { ytDetailData = it }
                .onFailure { detailError = it.message ?: "Failed to load details" }
            isLoadingDetail = false
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasAudioPermission = granted
        if (granted) scanLibrary()
    }

    var backupNotice by remember { mutableStateOf<String?>(null) }
    var pendingPosterKey by remember { mutableStateOf<String?>(null) }

    val posterPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        val key = pendingPosterKey
        pendingPosterKey = null
        if (uri == null || key == null) return@rememberLauncherForActivityResult
        scope.launch {
            container.customArtworkStore.saveCustomArtwork(key, uri)
            container.storageCacheManager.refresh()
        }
    }

    fun pickPoster(key: String) {
        pendingPosterKey = key
        posterPickerLauncher.launch("image/*")
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val json = container.libraryStore.exportBackupJson()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: error("Cannot write backup file")
                }
            }
            backupNotice = if (res.isSuccess) {
                "Backup saved (${favorites.size} favorites, ${playlists.size} playlists)"
            } else {
                "Export failed: ${res.exceptionOrNull()?.message ?: "IO error"}"
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                        ?: return@runCatching null
                    container.libraryStore.importBackupJson(text)
                }.getOrNull()
            }
            backupNotice = if (result != null) {
                "Restored ${result.favoritesImported} favorites & ${result.playlistsImported} playlists"
            } else {
                "Invalid backup JSON file"
            }
        }
    }

    var syncNotice by remember { mutableStateOf<String?>(null) }
    var pendingPlaylistExport by remember { mutableStateOf<Pair<UserPlaylist, PlaylistExportFormat>?>(null) }
    var pendingSharedUrl by remember { mutableStateOf<String?>(null) }

    val exportPlaylistLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        val req = pendingPlaylistExport
        pendingPlaylistExport = null
        if (uri == null || req == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val encoded = PlaylistTransferCodec.encode(req.first, req.second)
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(encoded.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: error("Cannot write playlist file")
                }
            }
            syncNotice = if (res.isSuccess) {
                "Exported \"${req.first.name}\" as ${req.second.label}"
            } else {
                "Export failed: ${res.exceptionOrNull()?.message ?: "IO error"}"
            }
        }
    }

    fun startPlaylistExport(playlist: UserPlaylist, format: PlaylistExportFormat) {
        pendingPlaylistExport = playlist to format
        val safeName = playlist.name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "playlist" }
        exportPlaylistLauncher.launch("$safeName.${format.extension}")
    }

    val importPlaylistLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val parsed = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                        ?: return@runCatching null
                    PlaylistTransferCodec.parseImportedFile(uri.lastPathSegment, text)
                }.getOrNull()
            }
            if (parsed == null) {
                syncNotice = "Unsupported playlist file format"
                return@launch
            }
            container.serviceSyncManager.importFromParsedData(parsed, localTracks, hiResCatalog)
                .onSuccess { res ->
                    syncNotice = "Imported \"${res.playlistName}\" (${res.matchedCount}/${res.totalCount} matched)"
                }
                .onFailure { syncNotice = "Import failed: ${it.message}" }
        }
    }

    LaunchedEffect(Unit) {
        container.usbDacController.onExternalAudioConnected = {
            container.playerController.resumeIfPaused()
        }
        refreshHomeFeed()
        refreshExploreFeed()
        container.appUpdateManager.checkForUpdates(manual = false)
    }

    LaunchedEffect(hasAudioPermission) {
        if (hasAudioPermission) scanLibrary()
    }

    LaunchedEffect(settings.skipSilence) {
        container.playerController.setSkipSilence(settings.skipSilence)
    }
    LaunchedEffect(settings.playbackSpeed) {
        container.playerController.setPlaybackSpeed(settings.playbackSpeed)
    }
    LaunchedEffect(settings.autoPlayOnConnect) {
        container.usbDacController.setAutoPlayOnConnect(settings.autoPlayOnConnect)
    }
    LaunchedEffect(localTracks) {
        container.playerController.setLocalCatalog(localTracks)
    }
    LaunchedEffect(settings.autoPlayMode) {
        container.playerController.setAutoPlayMode(settings.autoPlayMode)
    }
    LaunchedEffect(
        settings.pureDirectEnabled,
        settings.eqEnabled,
        settings.eqBandGainsDb,
        settings.soundCheckReplayGain,
        settings.channelBalance,
        settings.automixEnabled,
        settings.bassBoostDb,
        settings.spatialWidth,
        settings.vocalFocus,
        settings.monoAudioEnabled,
    ) {
        container.equalizerProcessor.updateSettings(
            eqEnabled = settings.eqEnabled,
            bandGainsDb = settings.eqBandGainsDb,
            soundCheckEnabled = settings.soundCheckReplayGain,
            channelBalance = settings.channelBalance,
            automixEnabled = settings.automixEnabled,
            bassBoostDb = settings.bassBoostDb,
            spatialWidth = settings.spatialWidth,
            monoAudio = settings.monoAudioEnabled,
            visualizerEnabled = false,
            pureDirectEnabled = settings.pureDirectEnabled,
            vocalFocus = settings.vocalFocus,
        )
    }
    LaunchedEffect(settings.bitPerfectUsbEnabled, settings.pureDirectEnabled) {
        container.usbDacController.applyBitPerfectPreference(
            settings.bitPerfectUsbEnabled || settings.pureDirectEnabled,
        )
    }
    LaunchedEffect(dacStatus.deviceKey, settings.autoDeviceProfileEnabled) {
        if (settings.autoDeviceProfileEnabled) {
            val saved = container.deviceAudioProfileStore.getProfile(dacStatus.deviceKey)
            if (saved != null) {
                container.settingsRepository.applyDeviceProfile(saved)
            }
        }
    }
    LaunchedEffect(
        settings.pureDirectEnabled,
        settings.eqEnabled,
        settings.bitPerfectUsbEnabled,
        settings.crossfadeEnabled,
        settings.soundCheckReplayGain,
        settings.automixEnabled,
        settings.bassBoostDb,
        settings.spatialWidth,
        settings.vocalFocus,
        settings.monoAudioEnabled,
        settings.playbackSpeed,
        settings.channelBalance,
        dacStatus,
        playback.currentTrack?.id,
    ) {
        container.playerController.updateSignalDescriptor(
            eqEnabled = settings.eqEnabled,
            bitPerfectUsb = settings.bitPerfectUsbEnabled,
            crossfadeEnabled = settings.crossfadeEnabled,
            soundCheckEnabled = settings.soundCheckReplayGain,
            automixEnabled = settings.automixEnabled,
            bassBoostDb = settings.bassBoostDb,
            spatialWidth = settings.spatialWidth,
            monoAudio = settings.monoAudioEnabled,
            playbackSpeed = settings.playbackSpeed,
            channelBalance = settings.channelBalance,
            dacStatus = dacStatus,
            pureDirectEnabled = settings.pureDirectEnabled,
            vocalFocus = settings.vocalFocus,
        )
    }

    var selectedTab by rememberSaveable { mutableStateOf(LiravaTab.HOME) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showEqualizer by rememberSaveable { mutableStateOf(false) }
    var showStats by rememberSaveable { mutableStateOf(false) }
    var showPosterStudio by rememberSaveable { mutableStateOf(false) }
    var pendingPosterCaption by rememberSaveable { mutableStateOf("") }
    var showAddonHub by rememberSaveable { mutableStateOf(false) }
    var showConnectServices by rememberSaveable { mutableStateOf(false) }
    var showDesktopSync by rememberSaveable { mutableStateOf(false) }
    var showDriveMode by rememberSaveable { mutableStateOf(false) }

    val onboardingPrefs = remember {
        context.getSharedPreferences("lirava_onboarding", Context.MODE_PRIVATE)
    }
    var showOnboarding by remember {
        mutableStateOf(!onboardingPrefs.getBoolean("completed_v1", false))
    }
    var showLaunchSplash by remember { mutableStateOf(!settings.reduceAnimations) }
    LaunchedEffect(Unit) {
        if (showLaunchSplash) {
            delay(580L)
            showLaunchSplash = false
        }
    }

    LaunchedEffect(showSettings) {
        if (showSettings) container.storageCacheManager.refresh()
    }

    LaunchedEffect(incomingSharedText) {
        val clean = incomingSharedText?.trim()
        if (!clean.isNullOrBlank()) {
            if (clean.startsWith("lirava://pair", ignoreCase = true)) {
                container.desktopSyncManager.pairFromQrOrLink(clean)
                showDesktopSync = true
            } else {
                pendingSharedUrl = clean
                showConnectServices = true
            }
            onConsumeSharedText()
        }
    }

    val sheetProgress = remember { Animatable(0f) }
    val isNowPlayingVisible by remember { derivedStateOf { sheetProgress.value > 0.001f } }
    val isNowPlayingExpanded by remember { derivedStateOf { sheetProgress.value > 0.5f } }
    var miniArtRect by remember { mutableStateOf<Rect?>(null) }
    var sheetArtRect by remember { mutableStateOf<Rect?>(null) }
    var isPlayerOnCoverPanel by remember { mutableStateOf(true) }
    var rootHeightPx by remember { mutableFloatStateOf(2000f) }

    fun openNowPlaying() {
        container.playerController.refreshVolume()
        scope.launch {
            if (settings.reduceAnimations) {
                sheetProgress.snapTo(1f)
            } else {
                sheetProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 1.0f, stiffness = 210f),
                )
            }
        }
    }

    fun closeNowPlaying(immediate: Boolean = false) {
        scope.launch {
            if (immediate || settings.reduceAnimations) {
                sheetProgress.snapTo(0f)
            } else {
                sheetProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 1.0f, stiffness = 210f),
                )
            }
        }
    }

    LaunchedEffect(playback.currentTrack?.id) {
        if (playback.currentTrack == null) {
            showDriveMode = false
            if (sheetProgress.value > 0f) {
                sheetProgress.snapTo(0f)
            }
        }
    }

    BackHandler(
        enabled = showDriveMode || showPosterStudio || showAddonHub || showConnectServices ||
            showDesktopSync || isNowPlayingExpanded || showEqualizer || showStats ||
            showSettings || activeDetail != null,
    ) {
        when {
            showDriveMode -> showDriveMode = false
            isNowPlayingExpanded -> closeNowPlaying()
            showEqualizer -> showEqualizer = false
            showStats -> showStats = false
            showPosterStudio -> {
                showPosterStudio = false
                pendingPosterCaption = ""
            }
            showAddonHub -> showAddonHub = false
            showConnectServices -> showConnectServices = false
            showDesktopSync -> showDesktopSync = false
            showSettings -> showSettings = false
            activeDetail != null -> activeDetail = null
        }
    }

    val homeListState = rememberLazyListState()
    val newListState = rememberLazyListState()
    val libraryListState = rememberLazyListState()
    val searchListState = rememberLazyListState()

    var lastPillTab by rememberSaveable { mutableStateOf(LiravaTab.HOME) }
    var isDockCollapsed by remember { mutableStateOf(false) }
    val dockScrollController = remember(density) {
        AppleDockScrollController(
            collapseThresholdPx = with(density) { 36.dp.toPx() },
            expandThresholdPx = with(density) { 28.dp.toPx() },
        )
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab != LiravaTab.SEARCH) {
            lastPillTab = selectedTab
        }
        dockScrollController.expand()
        isDockCollapsed = false
    }

    LaunchedEffect(activeDetail, playback.currentTrack == null) {
        dockScrollController.expand()
        isDockCollapsed = false
    }

    val activeListAtTop by remember {
        derivedStateOf {
            if (activeDetail != null) {
                false
            } else {
                val st = when (selectedTab) {
                    LiravaTab.HOME -> homeListState
                    LiravaTab.NEW -> newListState
                    LiravaTab.LIBRARY -> libraryListState
                    LiravaTab.SEARCH -> searchListState
                }
                st.firstVisibleItemIndex == 0 && st.firstVisibleItemScrollOffset == 0
            }
        }
    }

    LaunchedEffect(activeListAtTop) {
        if (activeListAtTop) {
            dockScrollController.expand()
            isDockCollapsed = false
        }
    }

    val dockNestedScrollConnection = remember(dockScrollController) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y != 0f) {
                    isDockCollapsed = dockScrollController.onScrollDeltaY(
                        deltaY = available.y,
                        hasTrack = playback.currentTrack != null,
                    )
                }
                return Offset.Zero
            }
        }
    }

    val backdropState = rememberLiravaBackdropState()

    LiravaTheme(
        settings = settings,
        artworkAccent = artworkPalette.accent,
    ) {
        CompositionLocalProvider(
            LocalLiravaBackdrop provides backdropState,
            LocalCustomArtworks provides customArtworks,
        ) {
            val bottomPadding = if (playback.currentTrack != null) 172.dp else 98.dp
            val modalCornerPx = with(density) { 26.dp.toPx() }
            val morphReady by remember {
                derivedStateOf {
                    !settings.reduceAnimations &&
                        !showPosterStudio &&
                        !showSettings &&
                        !showEqualizer &&
                        !showStats &&
                        !showAddonHub &&
                        !showConnectServices &&
                        !showDesktopSync &&
                        !showDriveMode &&
                        isPlayerOnCoverPanel &&
                        miniArtRect != null &&
                        sheetArtRect != null &&
                        playback.currentTrack != null &&
                        sheetProgress.value in 0.01f..0.99f
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .onSizeChanged { if (it.height > 0) rootHeightPx = it.height.toFloat() },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = sheetProgress.value.coerceIn(0f, 1f)
                            if (p > 0.001f) {
                                val s = 1f - 0.07f * p
                                scaleX = s
                                scaleY = s
                                alpha = 1f - 0.30f * p
                                clip = true
                                shape = RoundedCornerShape(modalCornerPx * p)
                            }
                        },
                ) {
                    if (showEqualizer) {
                        EqualizerScreen(
                            settings = settings,
                            settingsRepository = container.settingsRepository,
                            dacStatus = dacStatus,
                            savedProfiles = savedDeviceProfiles,
                            onSaveDeviceProfile = {
                                container.deviceAudioProfileStore.saveProfile(
                                    DeviceAudioProfile(
                                        deviceKey = dacStatus.deviceKey,
                                        deviceName = dacStatus.activeOutputName,
                                        pureDirect = settings.pureDirectEnabled,
                                        eqEnabled = settings.eqEnabled,
                                        eqPreset = settings.eqPreset,
                                        eqBandGainsDb = settings.eqBandGainsDb,
                                        bassBoostDb = settings.bassBoostDb,
                                        spatialWidth = settings.spatialWidth,
                                        vocalFocus = settings.vocalFocus,
                                        soundCheck = settings.soundCheckReplayGain,
                                    ),
                                )
                            },
                            onDeleteDeviceProfile = { key ->
                                container.deviceAudioProfileStore.deleteProfile(key)
                            },
                            onBack = { showEqualizer = false },
                        )
                    } else if (showStats) {
                        ListeningStatsScreen(
                            stats = listeningStats,
                            onPlayTracks = { list, idx ->
                                showStats = false
                                showSettings = false
                                container.playerController.playTracks(list, idx)
                            },
                            onResetStats = { container.libraryStore.clearListeningStats() },
                            onBack = { showStats = false },
                        )
                    } else if (showPosterStudio) {
                        val candidateTracks = remember(playback.queue, favorites, history, localTracks, hiResCatalog) {
                            (playback.queue + favorites + history + hiResCatalog + localTracks).distinctBy { it.id }
                        }
                        PosterStudioScreen(
                            initialTrack = playback.currentTrack ?: candidateTracks.firstOrNull(),
                            candidateTracks = candidateTracks,
                            palette = artworkPalette,
                            okHttpClient = container.ytMusicClient.okHttpClient,
                            initialCaption = pendingPosterCaption,
                            streamQualityRouter = container.streamQualityRouter,
                            lyricsRepository = container.lyricsRepository,
                            onBack = {
                                showPosterStudio = false
                                pendingPosterCaption = ""
                            },
                        )
                    } else if (showAddonHub) {
                        AddonHubScreen(
                            addonManager = container.addonManager,
                            onPlayDirectHiResTrack = { tr ->
                                showAddonHub = false
                                showSettings = false
                                container.playerController.playTracks(listOf(tr), 0)
                            },
                            onBack = { showAddonHub = false },
                        )
                    } else if (showConnectServices) {
                        ConnectServicesScreen(
                            syncManager = container.serviceSyncManager,
                            playlists = playlists,
                            localTracks = localTracks,
                            hiResTracks = hiResCatalog,
                            externalNotice = syncNotice,
                            initialSharedUrl = pendingSharedUrl,
                            onConsumeSharedUrl = { pendingSharedUrl = null },
                            onImportPlaylistFile = {
                                importPlaylistLauncher.launch(
                                    arrayOf(
                                        "audio/x-mpegurl",
                                        "application/json",
                                        "text/*",
                                        "*/*",
                                    )
                                )
                            },
                            onExportPlaylist = { pl, fmt -> startPlaylistExport(pl, fmt) },
                            onYtAccountConnected = {
                                refreshHomeFeed()
                                refreshExploreFeed()
                            },
                            onBack = { showConnectServices = false },
                        )
                    } else if (showDesktopSync) {
                        DesktopSyncScreen(
                            syncManager = container.desktopSyncManager,
                            currentPhoneTrack = playback.currentTrack,
                            localTracks = localTracks,
                            onPlayLaptopTrackOnPhone = { list, idx ->
                                showDesktopSync = false
                                showSettings = false
                                container.playerController.playTracks(list, idx)
                            },
                            onBack = { showDesktopSync = false },
                        )
                    } else if (showSettings) {
                        SettingsScreen(
                            settings = settings,
                            settingsRepository = container.settingsRepository,
                            dacStatus = dacStatus,
                            sleepTimer = sleepTimer,
                            storageBreakdown = storageBreakdown,
                            localTrackCount = localTracks.size,
                            downloadedCount = downloads.size,
                            downloadedBytes = downloadedBytes,
                            totalPlays = listeningStats.totalPlays,
                            enabledAddonCount = addonsList.count { it.enabled },
                            totalAddonCount = addonsList.size,
                            isScanning = isScanningLocal,
                            backupNotice = backupNotice,
                            connectSummary = buildList {
                                if (syncState.spotifyConnected) add("Spotify")
                                if (syncState.ytConnected) add("YT Music")
                            }.joinToString(" · ").ifEmpty { "Setup" },
                            onRescanLibrary = { scanLibrary() },
                            onOpenEqualizer = { showEqualizer = true },
                            onOpenStats = { showStats = true },
                            onOpenAddonHub = { showAddonHub = true },
                            onOpenConnectServices = { showConnectServices = true },
                            onOpenDesktopSync = { showDesktopSync = true },
                            desktopSyncSummary = when {
                                desktopConnected -> desktopPaired?.deviceName ?: "Online"
                                desktopPaired != null -> "Saved"
                                else -> "Pair"
                            },
                            updateState = updateState,
                            onCheckForUpdates = { container.appUpdateManager.checkForUpdates(manual = true) },
                            onOpenPosterStudio = { showPosterStudio = true },
                            onSetSleepTimer = { container.playerController.setSleepTimer(it) },
                            onClearCaches = { container.storageCacheManager.clearTemporaryCaches() },
                            onClearDownloads = { container.trackDownloader.clearAll() },
                            onExportBackup = { exportBackupLauncher.launch("lirava-library-backup.json") },
                            onImportBackup = { importBackupLauncher.launch(arrayOf("application/json", "text/*")) },
                            onBack = { showSettings = false },
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                                .nestedScroll(dockNestedScrollConnection)
                                .liravaBackdropSource(backdropState),
                        ) {
                            val detailTarget = activeDetail
                            if (detailTarget != null) {
                                when (detailTarget) {
                                    is DetailTarget.YtCollection -> DetailScreen(
                                        title = detailTarget.title,
                                        subtitle = detailTarget.subtitle,
                                        artworkUri = detailTarget.artworkUri,
                                        kind = detailTarget.kind,
                                        detail = ytDetailData,
                                        customTracks = null,
                                        isLoading = isLoadingDetail,
                                        errorMessage = detailError,
                                        isUserPlaylist = false,
                                        currentTrackId = playback.currentTrack?.id,
                                        favoriteIds = playback.favoriteIds,
                                        downloadedIds = downloadedIds,
                                        downloadProgress = downloadProgress,
                                        bottomContentPadding = bottomPadding,
                                        onBack = { activeDetail = null },
                                        onDeleteUserPlaylist = null,
                                        onPlayTracks = { list, idx ->
                                            container.playerController.playTracks(list, idx)
                                        },
                                        onPlayNext = { container.playerController.playNext(it) },
                                        onAddToQueue = { container.playerController.addToQueue(it) },
                                        onToggleFavorite = { container.playerController.toggleFavorite(it) },
                                        onAddToPlaylist = { playlistPickerTrack = it },
                                        onDownloadTrack = { container.trackDownloader.downloadTrack(it) },
                                        onRemoveDownload = { container.trackDownloader.removeDownload(it.id) },
                                        onDownloadPlaylist = { list -> container.trackDownloader.downloadPlaylist(list) },
                                        onCancelPlaylistDownload = { list -> container.trackDownloader.cancelPlaylistDownload(list) },
                                        onShareTrack = { LyricCardSharer.shareTrackText(context, it) },
                                        onOpenYtItem = { openYtCollection(it) },
                                        isPlaying = playback.isPlaying,
                                    )

                                    is DetailTarget.UserPlaylist -> {
                                        val pl = playlists.firstOrNull { it.id == detailTarget.playlistId }
                                        val plPosterKey = "playlist:${detailTarget.playlistId}"
                                        DetailScreen(
                                            title = pl?.name ?: "Playlist",
                                            subtitle = "${pl?.tracks?.size ?: 0} songs",
                                            artworkUri = pl?.tracks?.firstOrNull()?.artworkUri,
                                            playlistArtworkKey = plPosterKey,
                                            kind = YtItemKind.PLAYLIST,
                                            detail = null,
                                            customTracks = pl?.tracks.orEmpty(),
                                            isLoading = false,
                                            errorMessage = null,
                                            isUserPlaylist = true,
                                            isPlaylistPinned = plPosterKey in pinnedKeys,
                                            hasCustomPoster = plPosterKey in customArtworks,
                                            currentTrackId = playback.currentTrack?.id,
                                            favoriteIds = playback.favoriteIds,
                                            downloadedIds = downloadedIds,
                                            downloadProgress = downloadProgress,
                                            bottomContentPadding = bottomPadding,
                                            onBack = { activeDetail = null },
                                            onDeleteUserPlaylist = {
                                                container.customArtworkStore.clearCustomArtwork(plPosterKey)
                                                container.libraryStore.deletePlaylist(detailTarget.playlistId)
                                                container.storageCacheManager.refresh()
                                                activeDetail = null
                                            },
                                            onRenameUserPlaylist = { newName ->
                                                container.libraryStore.renamePlaylist(detailTarget.playlistId, newName)
                                            },
                                            onTogglePinPlaylist = {
                                                pl?.let { container.libraryStore.togglePinPlaylist(it) }
                                            },
                                            onChangePlaylistPoster = { pickPoster(plPosterKey) },
                                            onResetPlaylistPoster = {
                                                container.customArtworkStore.clearCustomArtwork(plPosterKey)
                                                container.storageCacheManager.refresh()
                                            },
                                            onExportPlaylist = pl?.let { userPl ->
                                                { startPlaylistExport(userPl, PlaylistExportFormat.M3U8) }
                                            },
                                            onRemoveFromPlaylist = { track ->
                                                container.libraryStore.removeTrackFromPlaylist(detailTarget.playlistId, track.id)
                                            },
                                            onPlayTracks = { list, idx ->
                                                container.playerController.playTracks(list, idx)
                                            },
                                            onPlayNext = { container.playerController.playNext(it) },
                                            onAddToQueue = { container.playerController.addToQueue(it) },
                                            onToggleFavorite = { container.playerController.toggleFavorite(it) },
                                            onAddToPlaylist = { playlistPickerTrack = it },
                                            onDownloadTrack = { container.trackDownloader.downloadTrack(it) },
                                            onRemoveDownload = { container.trackDownloader.removeDownload(it.id) },
                                            onDownloadPlaylist = { list -> container.trackDownloader.downloadPlaylist(list) },
                                            onCancelPlaylistDownload = { list -> container.trackDownloader.cancelPlaylistDownload(list) },
                                            onAddMusicToPlaylist = {
                                                activeDetail = null
                                                selectedTab = LiravaTab.SEARCH
                                            },
                                            onShareTrack = { LyricCardSharer.shareTrackText(context, it) },
                                            onOpenYtItem = { openYtCollection(it) },
                                            isPlaying = playback.isPlaying,
                                        )
                                    }
                                }
                            } else {
                                Crossfade(
                                    targetState = selectedTab,
                                    animationSpec = tween(durationMillis = if (settings.reduceAnimations) 0 else 180),
                                    label = "tabCrossfade",
                                ) { tab ->
                                    when (tab) {
                                        LiravaTab.HOME -> HomeScreen(
                                            listState = homeListState,
                                            ytShelves = homeShelves,
                                            isLoadingYt = isLoadingHome,
                                            ytError = homeError,
                                            pinnedItems = pinnedItems,
                                            historyTracks = history,
                                            localTracks = localTracks,
                                            hiResTracks = hiResCatalog,
                                            listeningStats = listeningStats,
                                            hasAudioPermission = hasAudioPermission,
                                            bottomContentPadding = bottomPadding,
                                            onRefreshYt = { refreshHomeFeed() },
                                            onRequestPermission = { permissionLauncher.launch(audioPermission) },
                                            onOpenLibrary = { selectedTab = LiravaTab.LIBRARY },
                                            onOpenPosterStudio = { showPosterStudio = true },
                                            onOpenConnectServices = { showConnectServices = true },
                                            onOpenAddonHub = { showAddonHub = true },
                                            isDesktopLinked = desktopConnected,
                                            onOpenDesktopSync = { showDesktopSync = true },
                                            onOpenPinnedItem = { item ->
                                                when (item.kind) {
                                                    PinnedKind.TRACK -> item.track?.let {
                                                        container.playerController.playTracks(listOf(it), 0)
                                                    }
                                                    PinnedKind.PLAYLIST -> item.playlistId?.let {
                                                        activeDetail = DetailTarget.UserPlaylist(it)
                                                    }
                                                }
                                            },
                                            onPlayTracks = { list, idx ->
                                                container.playerController.playTracks(list, idx)
                                            },
                                            onOpenYtItem = { openYtCollection(it) },
                                        )

                                        LiravaTab.NEW -> NewScreen(
                                            listState = newListState,
                                            exploreShelves = exploreShelves,
                                            isLoading = isLoadingExplore,
                                            errorMessage = exploreError,
                                            bottomContentPadding = bottomPadding,
                                            onRefresh = { refreshExploreFeed() },
                                            onPlayTracks = { list, idx ->
                                                container.playerController.playTracks(list, idx)
                                            },
                                            onOpenYtItem = { openYtCollection(it) },
                                        )

                                        LiravaTab.LIBRARY -> LibraryScreen(
                                            listState = libraryListState,
                                            localTracks = localTracks,
                                            albums = albums,
                                            artists = artists,
                                            folders = folders,
                                            favorites = favorites,
                                            downloads = downloads,
                                            downloadedIds = downloadedIds,
                                            downloadProgress = downloadProgress,
                                            history = history,
                                            playlists = playlists,
                                            favoriteIds = playback.favoriteIds,
                                            pinnedKeys = pinnedKeys,
                                            currentTrackId = playback.currentTrack?.id,
                                            totalPlays = listeningStats.totalPlays,
                                            bottomContentPadding = bottomPadding,
                                            onPlayTracks = { list, idx ->
                                                container.playerController.playTracks(list, idx)
                                            },
                                            onPlayNext = { container.playerController.playNext(it) },
                                            onAddToQueue = { container.playerController.addToQueue(it) },
                                            onToggleFavorite = { container.playerController.toggleFavorite(it) },
                                            onTogglePinTrack = { container.libraryStore.togglePinTrack(it) },
                                            onChangeTrackPoster = { pickPoster(it.id) },
                                            onAddToPlaylist = { playlistPickerTrack = it },
                                            onDownloadTrack = { container.trackDownloader.downloadTrack(it) },
                                            onRemoveDownload = { container.trackDownloader.removeDownload(it.id) },
                                            onShareTrack = { LyricCardSharer.shareTrackText(context, it) },
                                            onCreatePlaylist = { name ->
                                                container.libraryStore.createPlaylist(name)
                                            },
                                            onOpenPlaylist = { pl ->
                                                activeDetail = DetailTarget.UserPlaylist(pl.id)
                                            },
                                            onOpenStats = { showStats = true },
                                            onOpenPosterStudio = { showPosterStudio = true },
                                            onOpenConnectServices = { showConnectServices = true },
                                            isPlaying = playback.isPlaying,
                                        )

                                        LiravaTab.SEARCH -> SearchScreen(
                                            listState = searchListState,
                                            ytMusicClient = container.ytMusicClient,
                                            addonManager = container.addonManager,
                                            localTracks = localTracks,
                                            currentTrackId = playback.currentTrack?.id,
                                            favoriteIds = playback.favoriteIds,
                                            downloadedIds = downloadedIds,
                                            downloadProgress = downloadProgress,
                                            bottomContentPadding = bottomPadding,
                                            onPlayTracks = { list, idx ->
                                                container.playerController.playTracks(list, idx)
                                            },
                                            onPlayNext = { container.playerController.playNext(it) },
                                            onAddToQueue = { container.playerController.addToQueue(it) },
                                            onToggleFavorite = { container.playerController.toggleFavorite(it) },
                                            onAddToPlaylist = { playlistPickerTrack = it },
                                            onDownloadTrack = { container.trackDownloader.downloadTrack(it) },
                                            onRemoveDownload = { container.trackDownloader.removeDownload(it.id) },
                                            onShareTrack = { LyricCardSharer.shareTrackText(context, it) },
                                            onOpenYtItem = { openYtCollection(it) },
                                        )
                                    }
                                }
                            }
                        }

                        TopEdgeFadeScrim(
                            backgroundColor = MaterialTheme.colorScheme.background,
                            modifier = Modifier.align(Alignment.TopCenter),
                        )
                        BottomEdgeFadeScrim(
                            backgroundColor = MaterialTheme.colorScheme.background,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )

                        if (activeDetail == null) {
                            LiquidGlassSurface(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .statusBarsPadding()
                                    .padding(top = 14.dp, end = 20.dp)
                                    .size(44.dp)
                                    .bouncableClick(pressedScale = 0.90f) { showSettings = true },
                                shape = CircleShape,
                                cornerRadius = 22.dp,
                            ) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = "Settings",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }

                        AppleLiquidBottomDock(
                            selectedTab = selectedTab,
                            lastPillTab = lastPillTab,
                            currentTrack = playback.currentTrack,
                            isPlaying = playback.isPlaying,
                            positionMsFlow = container.playerController.positionMs,
                            durationMs = playback.durationMs,
                            collapsed = isDockCollapsed,
                            hapticsEnabled = settings.hapticFeedback,
                            sheetProgressValue = { sheetProgress.value },
                            hideArtwork = morphReady,
                            onSelectTab = { tab ->
                                activeDetail = null
                                selectedTab = tab
                            },
                            onExpandDock = {
                                dockScrollController.expand()
                                isDockCollapsed = false
                            },
                            onExpandPlayer = { openNowPlaying() },
                            onTogglePlayPause = { container.playerController.togglePlayPause() },
                            onSkipNext = { container.playerController.skipNext() },
                            onSkipPrevious = { container.playerController.skipPrevious() },
                            onArtworkBoundsChanged = { miniArtRect = it },
                            onVerticalDrag = { dy ->
                                val delta = -dy / rootHeightPx.coerceAtLeast(1f)
                                scope.launch {
                                    sheetProgress.snapTo((sheetProgress.value + delta).coerceIn(0f, 1f))
                                }
                            },
                            onVerticalDragEnd = {
                                if (sheetProgress.value >= 0.16f) openNowPlaying() else closeNowPlaying()
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = 12.dp),
                        )
                    }
                }

                val sheetTrack = playback.currentTrack
                if (isNowPlayingVisible && sheetTrack != null) {
                    val activeTrack = sheetTrack
                    NowPlayingSheet(
                        playback = playback,
                        positionMsFlow = container.playerController.positionMs,
                        liveTelemetryFlow = container.playerController.livePcmTelemetry,
                        activeRouteFlow = container.streamQualityRouter.activeRoute,
                        automixStateFlow = container.automixState,
                        dacStatus = dacStatus,
                        settings = settings,
                        sleepTimer = sleepTimer,
                        abLoop = abLoop,
                        bookmarks = allBookmarks[activeTrack.id].orEmpty(),
                        isPinned = "track:${activeTrack.id}" in pinnedKeys,
                        hasCustomPoster = activeTrack.id in customArtworks,
                        downloadedIds = downloadedIds,
                        downloadProgress = downloadProgress,
                        lyricsRepository = container.lyricsRepository,
                        lyricsTranslator = container.lyricsTranslator,
                        palette = artworkPalette,
                        sheetProgress = sheetProgress,
                        onDismiss = { closeNowPlaying() },
                        onSnapOpen = { openNowPlaying() },
                        onTogglePlayPause = { container.playerController.togglePlayPause() },
                        onSeekTo = { container.playerController.seekTo(it) },
                        onSeekByDeltaMs = { container.playerController.seekByDeltaMs(it) },
                        onSkipNext = { container.playerController.skipNext() },
                        onSkipPrevious = { container.playerController.skipPrevious() },
                        onToggleShuffle = { container.playerController.toggleShuffle() },
                        onCycleRepeat = { container.playerController.cycleRepeatMode() },
                        onToggleFavorite = { container.playerController.toggleFavorite(it) },
                        onTogglePin = { container.libraryStore.togglePinTrack(it) },
                        onChangePoster = { pickPoster(it.id) },
                        onResetPoster = {
                            container.customArtworkStore.clearCustomArtwork(it.id)
                            container.storageCacheManager.refresh()
                        },
                        onAddToPlaylist = { playlistPickerTrack = it },
                        onSaveQueueAsPlaylist = { name, tracks ->
                            container.libraryStore.createPlaylistWithTracks(name, tracks)
                        },
                        onDownloadTrack = { container.trackDownloader.downloadTrack(it) },
                        onRemoveDownload = { container.trackDownloader.removeDownload(it.id) },
                        onPlayQueueItem = { container.playerController.playQueueItem(it) },
                        onRemoveQueueItem = { container.playerController.removeQueueItem(it) },
                        onMoveQueueItem = { from, to -> container.playerController.moveQueueItem(from, to) },
                        onClearUpcomingQueue = { container.playerController.clearUpcomingQueue() },
                        onSetSleepTimer = { container.playerController.setSleepTimer(it) },
                        onSetPlaybackSpeed = { container.settingsRepository.setPlaybackSpeed(it) },
                        onTogglePureDirect = { container.settingsRepository.setPureDirectEnabled(it) },
                        onSetVocalFocus = { v ->
                            if (settings.pureDirectEnabled) container.settingsRepository.setPureDirectEnabled(false)
                            container.settingsRepository.setVocalFocus(v)
                        },
                        onFindHigherQuality = { tr -> container.playerController.findHigherQualitySources(tr) },
                        onHotSwapTrack = { replacement -> container.playerController.hotSwapCurrentTrack(replacement) },
                        onSetLoopA = { container.playerController.setLoopPointA() },
                        onSetLoopB = { container.playerController.setLoopPointB() },
                        onClearLoop = { container.playerController.clearAbLoop() },
                        onAddBookmark = { posMs, note ->
                            container.libraryStore.addBookmark(activeTrack.id, posMs, note)
                        },
                        onDeleteBookmark = { id ->
                            container.libraryStore.deleteBookmark(id)
                        },
                        onOpenDriveMode = { showDriveMode = true },
                        onOpenPosterStudio = {
                            closeNowPlaying(immediate = true)
                            showPosterStudio = true
                        },
                        onOpenPosterWithLyrics = { chosenLines ->
                            pendingPosterCaption = chosenLines.joinToString("\n").take(180)
                            closeNowPlaying(immediate = true)
                            showPosterStudio = true
                        },
                        isDesktopPaired = desktopPaired != null,
                        desktopDeviceName = desktopPaired?.deviceName,
                        onHandoffToLaptop = {
                            if (desktopPaired != null) {
                                container.desktopSyncManager.handoffCurrentToLaptop()
                            } else {
                                closeNowPlaying(immediate = true)
                                showDesktopSync = true
                            }
                        },
                        onStartRadio = { container.playerController.startRadioFromCurrent() },
                        onToggleAutoplay = { enabled ->
                            container.settingsRepository.setAutoPlayMode(
                                if (enabled) AutoPlayMode.SMART_MIX else AutoPlayMode.OFF,
                            )
                        },
                        onToggleAutomix = { enabled ->
                            container.settingsRepository.setAutomixEnabled(enabled)
                        },
                        onOpenEqualizer = {
                            closeNowPlaying(immediate = true)
                            showSettings = true
                            showEqualizer = true
                        },
                        onVolumeChange = { container.playerController.setVolumeFraction(it) },
                        hideCoverArtwork = morphReady,
                        onCoverArtworkBoundsChanged = { sheetArtRect = it },
                        onSubPanelChanged = { isPlayerOnCoverPanel = it },
                    )
                }

                val morphTrack = playback.currentTrack
                val start = miniArtRect
                val rawEnd = sheetArtRect
                if (morphReady && morphTrack != null && start != null && rawEnd != null) {
                    val activeTrack = morphTrack
                    val endScale = if (playback.isPlaying) 1f else 0.85f
                    val endW = rawEnd.width * endScale
                    val endH = rawEnd.height * endScale
                    val endLeft = rawEnd.center.x - endW * 0.5f
                    val endTop = rawEnd.center.y - endH * 0.5f
                    val p = sheetProgress.value.coerceIn(0f, 1f)
                    val curLeft = start.left + (endLeft - start.left) * p
                    val curTop = start.top + (endTop - start.top) * p
                    val curW = start.width + (endW - start.width) * p
                    val curH = start.height + (endH - start.height) * p
                    val cornerDp = lerp(10.dp, 22.dp, p)
                    TrackArtwork(
                        artworkUri = activeTrack.artworkUri,
                        artworkKey = activeTrack.id,
                        contentDescription = activeTrack.album,
                        modifier = Modifier
                            .offset { IntOffset(curLeft.roundToInt(), curTop.roundToInt()) }
                            .size(with(density) { curW.toDp() }, with(density) { curH.toDp() })
                            .shadow(
                                elevation = (6 + 20 * p).dp,
                                shape = RoundedCornerShape(cornerDp),
                                ambientColor = Color.Black.copy(alpha = 0.55f),
                                spotColor = Color.Black.copy(alpha = 0.65f),
                            ),
                        cornerRadius = cornerDp,
                        iconSize = with(density) { (curW * 0.35f).toDp() },
                    )
                }

                if (showDriveMode) {
                    playback.currentTrack?.let { driveTrack ->
                        DriveModeOverlay(
                            track = driveTrack,
                            isPlaying = playback.isPlaying,
                            isFavorite = driveTrack.id in playback.favoriteIds,
                            positionMsFlow = container.playerController.positionMs,
                            durationMs = playback.durationMs,
                            palette = artworkPalette,
                            onTogglePlayPause = { container.playerController.togglePlayPause() },
                            onSkipPrevious = { container.playerController.skipPrevious() },
                            onSkipNext = { container.playerController.skipNext() },
                            onToggleFavorite = { container.playerController.toggleFavorite(driveTrack) },
                            onSeekTo = { container.playerController.seekTo(it) },
                            onExit = { showDriveMode = false },
                        )
                    }
                }

                playlistPickerTrack?.let { trackToAdd ->
                    PlaylistPickerSheet(
                        track = trackToAdd,
                        playlists = playlists,
                        onAddToPlaylist = { plId, tr ->
                            container.libraryStore.addTrackToPlaylist(plId, tr)
                        },
                        onCreatePlaylist = { name, tr ->
                            container.libraryStore.createPlaylist(name, tr)
                        },
                        onDismiss = { playlistPickerTrack = null },
                    )
                }

                if (showOnboarding) {
                    AppleWelcomeOnboardingScreen(
                        settings = settings,
                        onSelectThemePreset = { themeMode, glassMode ->
                            container.settingsRepository.setThemeMode(themeMode)
                            container.settingsRepository.setLiquidGlassMode(glassMode)
                        },
                        onContinue = {
                            onboardingPrefs.edit().putBoolean("completed_v1", true).apply()
                            showOnboarding = false
                        },
                    )
                }

                val availableRelease = updateState.availableUpdate
                if (!showOnboarding &&
                    !showLaunchSplash &&
                    availableRelease != null &&
                    updateState.dismissedTag != availableRelease.tagName
                ) {
                    LiravaUpdateDialog(
                        release = availableRelease,
                        downloadProgress = updateState.downloadProgress,
                        errorMessage = updateState.errorMessage,
                        onDownloadAndInstall = {
                            container.appUpdateManager.downloadAndInstallUpdate(context, availableRelease)
                        },
                        onOpenInBrowser = {
                            container.appUpdateManager.openReleasePage(context, availableRelease)
                        },
                        onDismiss = { container.appUpdateManager.dismissUpdate() },
                    )
                }

                AppleLaunchSplashOverlay(
                    visible = showLaunchSplash,
                    isDark = LocalLiravaTokens.current.isDark,
                )
            }
        }
    }
}
