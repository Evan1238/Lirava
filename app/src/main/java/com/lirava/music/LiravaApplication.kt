package com.lirava.music

import android.app.Application
import android.content.Context
import com.lirava.music.data.addons.AddonManager
import com.lirava.music.data.artwork.CustomArtworkStore
import com.lirava.music.data.cache.StorageCacheManager
import com.lirava.music.data.db.LibraryStore
import com.lirava.music.data.download.DownloadStore
import com.lirava.music.data.download.TrackDownloader
import com.lirava.music.data.local.LocalMusicRepository
import com.lirava.music.data.lyrics.LyricsRepository
import com.lirava.music.data.lyrics.LyricsTranslator
import com.lirava.music.data.settings.DeviceAudioProfileStore
import com.lirava.music.data.settings.SettingsRepository
import com.lirava.music.data.sync.DesktopSyncManager
import com.lirava.music.data.sync.ServiceSyncManager
import com.lirava.music.data.update.AppUpdateManager
import com.lirava.music.data.ytmusic.YtMusicClient
import com.lirava.music.data.ytmusic.YtStreamResolver
import com.lirava.music.playback.AutomixLiveState
import com.lirava.music.playback.NetworkQualityMonitor
import com.lirava.music.playback.PlayerController
import com.lirava.music.playback.SleepTimerController
import com.lirava.music.playback.StreamQualityRouter
import com.lirava.music.playback.dac.UsbDacController
import com.lirava.music.playback.dsp.EqualizerAudioProcessor
import kotlinx.coroutines.flow.MutableStateFlow

class AppContainer(context: Context) {
    val settingsRepository = SettingsRepository(context)
    val deviceAudioProfileStore = DeviceAudioProfileStore(context)
    val localMusicRepository = LocalMusicRepository(context)
    val libraryStore = LibraryStore(context)
    val downloadStore = DownloadStore(context)
    val customArtworkStore = CustomArtworkStore(context)
    val storageCacheManager = StorageCacheManager(context, customArtworkStore)
    val ytMusicClient = YtMusicClient()
    val addonManager = AddonManager(context, ytMusicClient.okHttpClient)
    val serviceSyncManager = ServiceSyncManager(context, ytMusicClient, libraryStore)
    val ytStreamResolver = YtStreamResolver(context, ytMusicClient.okHttpClient)
    val equalizerProcessor = EqualizerAudioProcessor()
    val automixState = MutableStateFlow(AutomixLiveState())
    val usbDacController = UsbDacController(context)
    val sleepTimerController = SleepTimerController()
    val lyricsRepository = LyricsRepository(context, ytMusicClient.okHttpClient, addonManager)
    val lyricsTranslator = LyricsTranslator(context, ytMusicClient.okHttpClient)
    val playerController = PlayerController(
        context = context,
        localMusicRepository = localMusicRepository,
        libraryStore = libraryStore,
        downloadStore = downloadStore,
        ytMusicClient = ytMusicClient,
        ytStreamResolver = ytStreamResolver,
        sleepTimerController = sleepTimerController,
        equalizerProcessor = equalizerProcessor,
        addonManager = addonManager,
        usbDacController = usbDacController,
    )
    val networkQualityMonitor = NetworkQualityMonitor(context)
    val streamQualityRouter = StreamQualityRouter(
        networkMonitor = networkQualityMonitor,
        settingsRepository = settingsRepository,
        downloadStore = downloadStore,
        addonManager = addonManager,
        ytStreamResolver = ytStreamResolver,
        localCatalogProvider = { playerController.currentLocalCatalog() },
        okHttpClient = ytMusicClient.okHttpClient,
    )
    val trackDownloader = TrackDownloader(
        context = context,
        ytStreamResolver = ytStreamResolver,
        okHttpClient = ytMusicClient.okHttpClient,
        downloadStore = downloadStore,
        streamQualityRouter = streamQualityRouter,
        downloadQualityProvider = { settingsRepository.settings.value.downloadQuality },
    )
    val desktopSyncManager = DesktopSyncManager(
        context = context,
        libraryStore = libraryStore,
        playerController = playerController,
        streamQualityRouter = streamQualityRouter,
        okHttpClient = ytMusicClient.okHttpClient,
    )
    val appUpdateManager = AppUpdateManager(
        context = context,
        okHttpClient = ytMusicClient.okHttpClient,
    )

    init {
        playerController.setStreamPrefetcher { track ->
            streamQualityRouter.prefetchTrack(track)
        }
    }
}

class LiravaApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.ytStreamResolver.warmUp()
    }
}
