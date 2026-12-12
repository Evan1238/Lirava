package com.lirava.music.data.ytmusic

import android.content.Context
import android.content.SharedPreferences
import com.lirava.music.model.AudioQualityPreset
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.InnerTubeLogLevel
import com.metrolist.innertubex.InnerTubeLogger
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.PoTokenResult
import com.metrolist.innertubex.extraction.TokenProvider
import com.metrolist.innertubex.extraction.TokenProviderCapabilities
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.extraction.generateClientPlaybackNonce
import com.metrolist.innertubex.models.YouTubeLocale
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class ResolvedAudioStream(
    val videoId: String,
    val url: String,
    val bitrateKbps: Int,
    val mimeType: String,
    val clientName: String,
    val profileId: String,
    val headers: Map<String, String>,
    val resolvedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Resolves `ytmusic://<videoId>` tracks into playable direct audio URLs + headers
 * via InnerTubeX's cipher & client catalog, with in-memory TTL and preprocessed player cache.
 */
class YtStreamResolver(
    context: Context,
    okHttpClient: OkHttpClient,
) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences("lirava_itx_cfg", Context.MODE_PRIVATE)
    private val playerDir = File(appContext.filesDir, "innertubex_players").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val streamCache = ConcurrentHashMap<String, ResolvedAudioStream>()
    private val latestByVideo = ConcurrentHashMap<String, ResolvedAudioStream>()
    private val excludedByVideo = ConcurrentHashMap<String, ConcurrentHashMap<String, Long>>()

    private val http = HttpClient(OkHttp) {
        engine { preconfigured = okHttpClient }
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true })
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 25_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 20_000
        }
        expectSuccess = false
    }

    private val logger = InnerTubeLogger { event ->
        if (com.lirava.music.BuildConfig.DEBUG &&
            (event.level == InnerTubeLogLevel.ERROR || event.level == InnerTubeLogLevel.WARN)
        ) {
            android.util.Log.w(TAG, "${event.tag}: ${event.message}")
        }
    }

    private val configRepository = object : PlayerConfigRepository {
        override val enabled: Boolean = true
        override val sourceUrl: String = PLAYER_CONFIG_URL
        override val defaultSourceUrl: String = PLAYER_CONFIG_URL
        override var cachedJson: String
            get() = prefs.getString("json", "").orEmpty()
            set(value) { prefs.edit().putString("json", value).apply() }
        override var cachedAtMs: Long
            get() = prefs.getLong("cached_at_ms", 0L)
            set(value) { prefs.edit().putLong("cached_at_ms", value).apply() }
        override var cachedSourceUrl: String
            get() = prefs.getString("source_url", "").orEmpty()
            set(value) { prefs.edit().putString("source_url", value).apply() }
        override var cachedEtag: String
            get() = prefs.getString("etag", "").orEmpty()
            set(value) { prefs.edit().putString("etag", value).apply() }
    }

    private val tokenProvider = object : TokenProvider {
        override val capabilities = TokenProviderCapabilities(
            providers = emptySet(),
            usesWebView = false,
        )

        override suspend fun getPoToken(
            videoId: String,
            visitorData: String,
            cookie: String?,
        ): PoTokenResult? = null

        override suspend fun close() = Unit
    }

    private val innerTube = InnerTube(http, logger = logger)
    private val remoteStore = RemotePlayerConfigStore(http, configRepository, logger)
    private val cipherService = YouTubeCipherService(http, remoteStore, logger)
    private val extractor = InnerTubeExtractor(
        configParser = YtConfigParserImpl(http, innerTube, remoteStore, logger),
        cipherService = cipherService,
        innerTube = innerTube,
        tokenProvider = tokenProvider,
        logger = logger,
    )

    @Volatile
    private var cacheConfigured = false

    private suspend fun ensureCacheConfigured() {
        if (!cacheConfigured) {
            cacheConfigured = true
            cipherService.setPreprocessedPlayerCache(::readPlayer, ::writePlayer)
        }
    }

    fun warmUp() {
        scope.launch {
            delay(1_500L)
            runCatching {
                ensureCacheConfigured()
                applyLocale()
                extractor.prewarm()
            }.onFailure {
                if (it is CancellationException) throw it
            }
        }
    }

    fun resolveBlocking(
        videoId: String,
        qualityPreset: AudioQualityPreset = AudioQualityPreset.HIGH_QUALITY,
    ): ResolvedAudioStream? =
        runBlocking(Dispatchers.IO) {
            resolve(videoId, qualityPreset)
        }

    fun resolveBlocking(videoId: String, maxKbps: Int): ResolvedAudioStream? =
        resolveBlocking(
            videoId = videoId,
            qualityPreset = if (maxKbps <= 64) AudioQualityPreset.HIGH_EFFICIENCY else AudioQualityPreset.HIGH_QUALITY,
        )

    suspend fun resolve(videoId: String, maxKbps: Int): ResolvedAudioStream? =
        resolve(
            videoId = videoId,
            qualityPreset = if (maxKbps <= 64) AudioQualityPreset.HIGH_EFFICIENCY else AudioQualityPreset.HIGH_QUALITY,
        )

    suspend fun resolve(
        videoId: String,
        qualityPreset: AudioQualityPreset = AudioQualityPreset.HIGH_QUALITY,
        forceFresh: Boolean = false,
    ): ResolvedAudioStream? {
        val now = System.currentTimeMillis()
        val cacheKey = "${videoId}_${qualityPreset.name}"
        if (!forceFresh) {
            streamCache[cacheKey]?.let { cached ->
                if (now - cached.resolvedAtMs < CACHE_TTL_MS && cached.url.isNotBlank()) {
                    latestByVideo[videoId] = cached
                    return cached
                }
            }
        }

        ensureCacheConfigured()
        applyLocale()
        val excluded = excludedFor(videoId)
        val requestedQuality = when (qualityPreset) {
            AudioQualityPreset.HIGH_EFFICIENCY -> AudioQuality.LOW
            AudioQualityPreset.HIGH_QUALITY,
            AudioQualityPreset.LOSSLESS,
            AudioQualityPreset.HI_RES_LOSSLESS -> AudioQuality.HIGH
        }

        var stream = extractOnce(videoId, requestedQuality, excluded)
        if ((stream == null || stream.audioUrl.isBlank()) && excluded.isNotEmpty()) {
            // All previously attempted clients failed or were temporarily excluded; clear and retry cleanly
            excludedByVideo.remove(videoId)
            stream = extractOnce(videoId, requestedQuality, emptySet())
        }
        if ((stream == null || stream.audioUrl.isBlank()) && requestedQuality != AudioQuality.LOW) {
            stream = extractOnce(videoId, AudioQuality.LOW, emptySet())
        }
        val finalStream = stream?.takeIf { it.audioUrl.isNotBlank() } ?: return null

        val mime = finalStream.mimeType.orEmpty()
        val fullMime = if (finalStream.codecs.isNullOrBlank()) mime else "$mime; codecs=\"${finalStream.codecs}\""
        val resolved = ResolvedAudioStream(
            videoId = videoId,
            url = finalStream.audioUrl,
            bitrateKbps = ((finalStream.bitrate ?: 128_000) / 1000).coerceAtLeast(32),
            mimeType = fullMime.ifBlank { "audio/webm" },
            clientName = finalStream.clientName,
            profileId = finalStream.profileId,
            headers = finalStream.headers,
            resolvedAtMs = System.currentTimeMillis(),
        )
        streamCache[cacheKey] = resolved
        latestByVideo[videoId] = resolved
        return resolved
    }

    private suspend fun extractOnce(
        videoId: String,
        requestedQuality: AudioQuality,
        excluded: Set<String>,
    ) = runCatching {
        extractor.extract(
            videoId = videoId,
            hints = ContentHints().withStreamCapabilities(
                allowHls = false,
                allowSabr = false,
                allowBoundedRange = true,
            ),
            excludedClients = excluded,
            audioQuality = requestedQuality,
            clientPlaybackNonce = generateClientPlaybackNonce(),
        )
    }.onFailure {
        if (it is CancellationException) throw it
    }.getOrNull()

    fun latestResolvedMeta(videoId: String): ResolvedAudioStream? = latestByVideo[videoId]

    fun invalidate(videoId: String, profileId: String? = null) {
        val prefix = "${videoId}_"
        streamCache.keys.removeIf { it.startsWith(prefix) }
        latestByVideo.remove(videoId)
        if (!profileId.isNullOrBlank()) {
            excludedByVideo.getOrPut(videoId) { ConcurrentHashMap() }[profileId] =
                System.currentTimeMillis() + EXCLUDE_TTL_MS
        }
    }

    private fun applyLocale() {
        val locale = Locale.getDefault()
        innerTube.locale = YouTubeLocale(
            gl = locale.country.ifBlank { "US" },
            hl = locale.language.ifBlank { "en" },
        )
    }

    private fun excludedFor(videoId: String): Set<String> {
        val map = excludedByVideo[videoId] ?: return emptySet()
        val now = System.currentTimeMillis()
        map.entries.removeAll { it.value <= now }
        return map.keys.toSet()
    }

    private fun readPlayer(key: String): String? =
        File(playerDir, key).takeIf { it.isFile }?.readText()

    private fun writePlayer(key: String, value: String?) {
        val target = File(playerDir, key)
        if (value == null) {
            target.delete()
            return
        }
        val tmp = File(playerDir, "$key.tmp")
        tmp.writeText(value)
        tmp.renameTo(target)
        playerDir.listFiles()
            ?.filter { !it.name.endsWith(".tmp") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(3)
            ?.forEach { it.delete() }
    }

    companion object {
        private const val TAG = "LiravaYtStream"
        private const val PLAYER_CONFIG_URL =
            "https://raw.githubusercontent.com/ZemerTeam/zemer-cipher/master/library/src/main/assets/player_configs.json"
        private const val CACHE_TTL_MS = 15 * 60 * 1000L
        private const val EXCLUDE_TTL_MS = 10 * 60 * 1000L
    }
}
