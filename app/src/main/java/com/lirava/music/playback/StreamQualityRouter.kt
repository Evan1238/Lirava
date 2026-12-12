package com.lirava.music.playback

import android.net.Uri
import com.lirava.music.data.addons.AddonManager
import com.lirava.music.data.addons.BuiltInAddons
import com.lirava.music.data.download.DownloadStore
import com.lirava.music.data.hires.JioSaavnClient
import com.lirava.music.data.hires.OpenSubsonicClient
import com.lirava.music.data.settings.SettingsRepository
import com.lirava.music.data.ytmusic.YtStreamResolver
import com.lirava.music.model.AudioQualityPreset
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class ActiveStreamRoute(
    val trackId: String,
    val transport: NetworkTransportType,
    val appliedPreset: AudioQualityPreset,
    val backendLabel: String,
    val bitrateKbps: Int,
    val isLossless: Boolean,
    val upgradedFromYt: Boolean,
)

data class ResolvedRouteResult(
    val uri: Uri,
    val headers: Map<String, String>,
    val route: ActiveStreamRoute,
)

/**
 * Enforces the user's Wi-Fi vs Mobile Data quality preset across all streaming backends
 * (YouTube Music, JioSaavn HD 320k/96k, Audius 320k/Original Lossless, OpenSubsonic FLAC/MP3,
 * Internet Archive 16/24-bit FLAC, and local lossless files).
 */
class StreamQualityRouter(
    private val networkMonitor: NetworkQualityMonitor,
    private val settingsRepository: SettingsRepository,
    private val downloadStore: DownloadStore,
    private val addonManager: AddonManager,
    private val ytStreamResolver: YtStreamResolver,
    private val localCatalogProvider: () -> List<Track>,
    private val okHttpClient: OkHttpClient? = null,
) {
    private data class CachedPrefetch(
        val result: ResolvedRouteResult,
        val cachedAtMs: Long,
    )

    private val prefetchCache = ConcurrentHashMap<String, CachedPrefetch>()

    private val _activeRoute = MutableStateFlow<ActiveStreamRoute?>(null)
    val activeRoute: StateFlow<ActiveStreamRoute?> = _activeRoute.asStateFlow()

    suspend fun prefetchTrack(track: Track) = withContext(Dispatchers.IO) {
        val raw = track.contentUri.trim()
        if (raw.isEmpty() || raw.startsWith("preview://")) return@withContext
        val uri = Uri.parse(raw)
        val result = runCatching { resolveInternal(uri, track, updateActiveRoute = false) }.getOrNull()
            ?: return@withContext
        if (result.route.appliedPreset == AudioQualityPreset.HIGH_EFFICIENCY) return@withContext
        val client = okHttpClient ?: return@withContext
        val scheme = result.uri.scheme?.lowercase().orEmpty()
        if (scheme == "http" || scheme == "https") {
            runCatching {
                val reqBuilder = Request.Builder()
                    .url(result.uri.toString())
                    .header("Range", "bytes=0-65535")
                    .get()
                result.headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                client.newCall(reqBuilder.build()).execute().use { res ->
                    if (res.isSuccessful) {
                        val buf = ByteArray(16_384)
                        val stream = res.body.byteStream()
                        var total = 0
                        while (total < 65_536) {
                            val read = stream.read(buf)
                            if (read <= 0) break
                            total += read
                        }
                    }
                }
            }
        }
    }

    fun resolveForPlaybackBlocking(uri: Uri, trackHint: Track?): ResolvedRouteResult =
        resolveInternal(uri, trackHint, updateActiveRoute = true)

    fun invalidateForExport(videoId: String) {
        val clean = videoId.trim()
        if (clean.isEmpty()) return
        ytStreamResolver.invalidate(clean)
        val prefix = "ytmusic://$clean"
        prefetchCache.keys.removeIf { it.startsWith(prefix) }
    }

    /**
     * Resolves an export-friendly audio stream without mutating [_activeRoute]
     * or spending extra time/bandwidth upgrading to multi-megabyte FLACs.
     */
    fun resolveForExportBlocking(uri: Uri, trackHint: Track?): ResolvedRouteResult {
        val settings = settingsRepository.settings.value
        val (transport, _) = networkMonitor.activePreset(settings)
        val rawUri = uri.toString()
        val exportPreset = AudioQualityPreset.HIGH_QUALITY

        if (uri.scheme == "ytmusic") {
            val videoId = uri.host?.takeIf { it.isNotBlank() }
                ?: uri.schemeSpecificPart.trimStart('/')
            val trackId = trackHint?.id ?: "yt:$videoId"

            val offlineFile = downloadStore.localFileForVideoId(videoId)
            if (offlineFile != null) {
                val route = ActiveStreamRoute(
                    trackId = trackId,
                    transport = transport,
                    appliedPreset = exportPreset,
                    backendLabel = "Offline Download",
                    bitrateKbps = trackHint?.bitrateKbps ?: 256,
                    isLossless = trackHint?.isLosslessCodec == true,
                    upgradedFromYt = false,
                )
                return ResolvedRouteResult(Uri.fromFile(offlineFile), emptyMap(), route)
            }

            if (trackHint != null && addonManager.getAddon(BuiltInAddons.ID_JIOSAAVN)?.enabled == true) {
                val jioExport = runBlocking(Dispatchers.IO) {
                    withTimeoutOrNull(1_600L) {
                        runCatching {
                            addonManager.jioSaavnClient.findStrictMatch(
                                trackHint.title,
                                trackHint.artist,
                                trackHint.durationMs,
                                exportPreset,
                            )
                        }.getOrNull()
                    }
                }
                if (jioExport != null) {
                    val route = ActiveStreamRoute(
                        trackId = trackId,
                        transport = transport,
                        appliedPreset = exportPreset,
                        backendLabel = "JioSaavn 320k AAC",
                        bitrateKbps = jioExport.bitrateKbps ?: 320,
                        isLossless = false,
                        upgradedFromYt = true,
                    )
                    return ResolvedRouteResult(Uri.parse(jioExport.contentUri), emptyMap(), route)
                }
            }

            val resolved = ytStreamResolver.resolveBlocking(videoId, exportPreset)
                ?: throw IOException("Could not resolve stream for $videoId")
            val route = ActiveStreamRoute(
                trackId = trackId,
                transport = transport,
                appliedPreset = exportPreset,
                backendLabel = "YouTube Music · ${resolved.bitrateKbps} kbps",
                bitrateKbps = resolved.bitrateKbps,
                isLossless = false,
                upgradedFromYt = false,
            )
            return ResolvedRouteResult(Uri.parse(resolved.url), resolved.headers, route)
        }

        val adaptedUrl = resolveDirectStreamUrl(rawUri, exportPreset)
        val route = ActiveStreamRoute(
            trackId = trackHint?.id ?: rawUri,
            transport = transport,
            appliedPreset = exportPreset,
            backendLabel = trackHint?.folderName?.ifBlank { "Direct Stream" } ?: "Direct Stream",
            bitrateKbps = trackHint?.bitrateKbps ?: 320,
            isLossless = trackHint?.isLosslessCodec == true,
            upgradedFromYt = false,
        )
        return ResolvedRouteResult(Uri.parse(adaptedUrl), emptyMap(), route)
    }

    private fun resolveInternal(
        uri: Uri,
        trackHint: Track?,
        updateActiveRoute: Boolean,
    ): ResolvedRouteResult {
        val settings = settingsRepository.settings.value
        val (transport, preset) = networkMonitor.activePreset(settings)
        val rawUri = uri.toString()

        // Always prioritize locally downloaded offline files before returning cached online URLs
        val offlineTrackFile = trackHint?.let { downloadStore.localFileForTrackId(it.id) }
            ?: if (uri.scheme == "ytmusic") {
                val videoId = uri.host?.takeIf { it.isNotBlank() }
                    ?: uri.schemeSpecificPart.trimStart('/')
                downloadStore.localFileForVideoId(videoId)
            } else {
                null
            }
        if (offlineTrackFile != null) {
            val trackId = trackHint?.id ?: rawUri
            val route = ActiveStreamRoute(
                trackId = trackId,
                transport = transport,
                appliedPreset = preset,
                backendLabel = "Offline Download",
                bitrateKbps = trackHint?.bitrateKbps ?: 256,
                isLossless = trackHint?.isLosslessCodec == true,
                upgradedFromYt = false,
            )
            val offlineResult = ResolvedRouteResult(Uri.fromFile(offlineTrackFile), emptyMap(), route)
            if (updateActiveRoute) _activeRoute.value = route
            return offlineResult
        }

        val cacheKey = "${rawUri}_${transport.name}_${preset.name}"
        val now = System.currentTimeMillis()
        prefetchCache[cacheKey]?.let { cached ->
            if (now - cached.cachedAtMs < PREFETCH_TTL_MS) {
                if (updateActiveRoute) _activeRoute.value = cached.result.route
                return cached.result
            } else {
                prefetchCache.remove(cacheKey)
            }
        }

        val resolved = resolveUncachedBlocking(uri, rawUri, trackHint, transport, preset)
        prefetchCache[cacheKey] = CachedPrefetch(resolved, now)
        if (updateActiveRoute) {
            _activeRoute.value = resolved.route
        }
        return resolved
    }

    private fun resolveUncachedBlocking(
        uri: Uri,
        rawUri: String,
        trackHint: Track?,
        transport: NetworkTransportType,
        preset: AudioQualityPreset,
    ): ResolvedRouteResult {
        if (uri.scheme == "ytmusic") {
            val videoId = uri.host?.takeIf { it.isNotBlank() }
                ?: uri.schemeSpecificPart.trimStart('/')
            val trackId = trackHint?.id ?: "yt:$videoId"

            val offlineFile = downloadStore.localFileForVideoId(videoId)
            if (offlineFile != null) {
                val route = ActiveStreamRoute(
                    trackId = trackId,
                    transport = transport,
                    appliedPreset = preset,
                    backendLabel = "Offline Download",
                    bitrateKbps = trackHint?.bitrateKbps ?: 256,
                    isLossless = trackHint?.isLosslessCodec == true,
                    upgradedFromYt = false,
                )
                return ResolvedRouteResult(Uri.fromFile(offlineFile), emptyMap(), route)
            }

            if (preset == AudioQualityPreset.HIGH_EFFICIENCY) {
                val resolved = ytStreamResolver.resolveBlocking(videoId, AudioQualityPreset.HIGH_EFFICIENCY)
                    ?: throw IOException("Could not resolve stream for $videoId")
                val route = ActiveStreamRoute(
                    trackId = trackId,
                    transport = transport,
                    appliedPreset = preset,
                    backendLabel = "YouTube Music · Data Saver",
                    bitrateKbps = resolved.bitrateKbps,
                    isLossless = false,
                    upgradedFromYt = false,
                )
                return ResolvedRouteResult(Uri.parse(resolved.url), resolved.headers, route)
            }

            if (trackHint != null) {
                if (preset == AudioQualityPreset.LOSSLESS || preset == AudioQualityPreset.HI_RES_LOSSLESS) {
                    val localMatch = findLocalLosslessMatch(trackHint)
                    if (localMatch != null) {
                        val route = ActiveStreamRoute(
                            trackId = trackId,
                            transport = transport,
                            appliedPreset = preset,
                            backendLabel = "Local Lossless (${localMatch.bitDepth ?: 16}-bit FLAC)",
                            bitrateKbps = localMatch.bitrateKbps ?: 1411,
                            isLossless = true,
                            upgradedFromYt = true,
                        )
                        return ResolvedRouteResult(Uri.parse(localMatch.contentUri), emptyMap(), route)
                    }
                }

                if (addonManager.isAutoHiResUpgradeEnabled()) {
                    val osMatch = addonManager.resolveHiResUpgradeBlocking(trackHint.title, trackHint.artist)
                    if (osMatch != null) {
                        val adaptedUrl = OpenSubsonicClient.adaptStreamUrlForQuality(osMatch.streamUrl, preset)
                        val isRawLossless = preset == AudioQualityPreset.LOSSLESS || preset == AudioQualityPreset.HI_RES_LOSSLESS
                        val route = ActiveStreamRoute(
                            trackId = trackId,
                            transport = transport,
                            appliedPreset = preset,
                            backendLabel = if (isRawLossless) "OpenSubsonic FLAC" else "OpenSubsonic 320 kbps",
                            bitrateKbps = if (isRawLossless) (osMatch.sourceTrack.bitrateKbps ?: 1411) else 320,
                            isLossless = isRawLossless && osMatch.sourceTrack.isLosslessCodec,
                            upgradedFromYt = true,
                        )
                        return ResolvedRouteResult(Uri.parse(adaptedUrl), emptyMap(), route)
                    }
                }

                val bestOnline = runBlocking(Dispatchers.IO) {
                    withTimeoutOrNull(3_500L) {
                        val wantLossless = preset == AudioQualityPreset.LOSSLESS || preset == AudioQualityPreset.HI_RES_LOSSLESS
                        val archiveEnabled = wantLossless &&
                            addonManager.getAddon(BuiltInAddons.ID_ARCHIVE_FLAC)?.enabled == true
                        val audiusEnabled = addonManager.getAddon(BuiltInAddons.ID_AUDIUS)?.enabled == true
                        val jioEnabled = addonManager.getAddon(BuiltInAddons.ID_JIOSAAVN)?.enabled == true

                        val archiveDef = async {
                            if (archiveEnabled) {
                                runCatching {
                                    addonManager.archiveFlacClient.findStrictMatch(
                                        trackHint.title,
                                        trackHint.artist,
                                        trackHint.durationMs,
                                    )
                                }.getOrNull()
                            } else null
                        }
                        val audiusDef = async {
                            if (audiusEnabled) {
                                runCatching {
                                    addonManager.audiusClient.findStrictMatch(
                                        trackHint.title,
                                        trackHint.artist,
                                        trackHint.durationMs,
                                        preset,
                                    )
                                }.getOrNull()
                            } else null
                        }
                        val jioDef = async {
                            if (jioEnabled) {
                                runCatching {
                                    addonManager.jioSaavnClient.findStrictMatch(
                                        trackHint.title,
                                        trackHint.artist,
                                        trackHint.durationMs,
                                        preset,
                                    )
                                }.getOrNull()
                            } else null
                        }

                        val candidates = listOfNotNull(
                            archiveDef.await(),
                            audiusDef.await(),
                            jioDef.await(),
                        )
                        candidates.sortedWith(
                            compareByDescending<Track> { it.isLosslessCodec }
                                .thenByDescending { it.bitDepth ?: 16 }
                                .thenByDescending { it.sampleRateHz ?: 44_100 }
                                .thenByDescending { it.folderName == "JioSaavn HD" }
                                .thenByDescending { it.bitrateKbps ?: 0 },
                        ).firstOrNull()
                    }
                }

                if (bestOnline != null) {
                    val label = when {
                        bestOnline.id.startsWith("archive:") ->
                            "Archive ${bestOnline.bitDepth ?: 16}-bit FLAC"
                        bestOnline.id.startsWith("audius:") && bestOnline.isLosslessCodec ->
                            "Audius Lossless"
                        bestOnline.id.startsWith("audius:") ->
                            "Audius 320k · 48 kHz"
                        bestOnline.id.startsWith("jiosaavn:") ->
                            "JioSaavn 320k AAC"
                        else -> bestOnline.folderName
                    }
                    val route = ActiveStreamRoute(
                        trackId = trackId,
                        transport = transport,
                        appliedPreset = preset,
                        backendLabel = label,
                        bitrateKbps = bestOnline.bitrateKbps ?: 320,
                        isLossless = bestOnline.isLosslessCodec,
                        upgradedFromYt = true,
                    )
                    return ResolvedRouteResult(Uri.parse(bestOnline.contentUri), emptyMap(), route)
                }
            }

            val resolved = ytStreamResolver.resolveBlocking(videoId, preset)
                ?: throw IOException("Could not resolve stream for $videoId")
            val route = ActiveStreamRoute(
                trackId = trackId,
                transport = transport,
                appliedPreset = preset,
                backendLabel = "YouTube Music · ${resolved.bitrateKbps} kbps",
                bitrateKbps = resolved.bitrateKbps,
                isLossless = false,
                upgradedFromYt = false,
            )
            return ResolvedRouteResult(Uri.parse(resolved.url), resolved.headers, route)
        }

        // Direct streams (JioSaavn / Audius / OpenSubsonic / Archive / Local)
        val adaptedUrl = resolveDirectStreamUrl(rawUri, preset)
        val adaptedBitrate = when {
            trackHint?.source == TrackSource.LOCAL -> trackHint.bitrateKbps ?: 0
            rawUri.contains("saavncdn.com", ignoreCase = true) || rawUri.contains(".mp4", ignoreCase = true) ->
                if (preset == AudioQualityPreset.HIGH_EFFICIENCY) 96 else 320
            rawUri.contains("/rest/stream.view", ignoreCase = true) -> when (preset) {
                AudioQualityPreset.HIGH_EFFICIENCY -> 128
                AudioQualityPreset.HIGH_QUALITY -> 320
                else -> trackHint?.bitrateKbps ?: 1411
            }
            else -> trackHint?.bitrateKbps ?: 320
        }
        val adaptedLossless = when {
            rawUri.contains("/rest/stream.view", ignoreCase = true) ->
                (preset == AudioQualityPreset.LOSSLESS || preset == AudioQualityPreset.HI_RES_LOSSLESS) &&
                    trackHint?.isLosslessCodec == true
            else -> trackHint?.isLosslessCodec == true
        }
        val label = when {
            trackHint?.source == TrackSource.LOCAL -> if (adaptedLossless) "Local Lossless" else "Local Storage"
            rawUri.contains("saavncdn.com", ignoreCase = true) ->
                if (preset == AudioQualityPreset.HIGH_EFFICIENCY) "JioSaavn 96k AAC" else "JioSaavn 320k AAC"
            rawUri.contains("audius", ignoreCase = true) ->
                if (adaptedLossless) "Audius Lossless" else "Audius 320k · 48 kHz"
            rawUri.contains("archive.org", ignoreCase = true) ->
                "Archive ${trackHint?.bitDepth ?: 16}-bit FLAC"
            rawUri.contains("/rest/stream.view", ignoreCase = true) ->
                if (adaptedLossless) "OpenSubsonic FLAC" else "OpenSubsonic ${adaptedBitrate}k"
            else -> trackHint?.folderName?.ifBlank { "Hi-Res Stream" } ?: "Direct Stream"
        }

        val route = ActiveStreamRoute(
            trackId = trackHint?.id ?: rawUri,
            transport = transport,
            appliedPreset = preset,
            backendLabel = label,
            bitrateKbps = adaptedBitrate,
            isLossless = adaptedLossless,
            upgradedFromYt = false,
        )
        return ResolvedRouteResult(Uri.parse(adaptedUrl), emptyMap(), route)
    }

    private fun findLocalLosslessMatch(target: Track): Track? =
        localCatalogProvider().firstOrNull { cand ->
            cand.isLosslessCodec &&
                cand.id != target.id &&
                isStrictTrackMatch(target.title, target.artist, target.durationMs, cand)
        }

    companion object {
        private const val PREFETCH_TTL_MS = 10 * 60 * 1000L

        private val REJECTED_VARIANT_WORDS = listOf(
            "nightcore",
            "slowed",
            "reverb",
            "8d audio",
            "8d ",
            "sped up",
            "karaoke",
            "instrumental",
            "cover",
            "remix",
            "tribute",
            "lofi",
            "8-bit",
        )
        private val GENERIC_ARTISTS = setOf(
            "youtube music",
            "unknown artist",
            "various artists",
            "topic",
        )
        private val STOP_WORDS = setOf("the", "and", "feat", "ft", "vs", "with")

        fun resolveDirectStreamUrl(rawUrl: String, preset: AudioQualityPreset): String = when {
            rawUrl.contains("saavncdn.com", ignoreCase = true) ||
                rawUrl.contains("_96.mp4") ||
                rawUrl.contains("_160.mp4") ||
                rawUrl.contains("_320.mp4") -> JioSaavnClient.adaptStreamUrlForQuality(rawUrl, preset)
            rawUrl.contains("/rest/stream.view", ignoreCase = true) ->
                OpenSubsonicClient.adaptStreamUrlForQuality(rawUrl, preset)
            else -> rawUrl
        }

        fun isStrictTrackMatch(
            targetTitle: String,
            targetArtist: String,
            targetDurationMs: Long,
            candidate: Track,
        ): Boolean {
            if (candidate.durationMs == 0L) return false
            if (candidate.durationMs in 1L..29_999L) return false

            val targetLow = targetTitle.lowercase()
            val candLow = "${candidate.title} ${candidate.album}".lowercase()
            for (variant in REJECTED_VARIANT_WORDS) {
                if (candLow.contains(variant) && !targetLow.contains(variant)) {
                    return false
                }
            }

            val normTarget = SmartQueueEngine.normalizeCoreTitle(targetTitle)
            val normCand = SmartQueueEngine.normalizeCoreTitle(candidate.title)
            if (normTarget.isEmpty() || normCand.isEmpty()) return false
            val titleMatched = if (normTarget == normCand) {
                true
            } else if (normTarget.length >= 6 && normCand.length >= 6 &&
                (normCand.contains(normTarget) || normTarget.contains(normCand))
            ) {
                true
            } else {
                val ta = normTarget.split(' ').filter { it.length > 1 }.toSet()
                val tb = normCand.split(' ').filter { it.length > 1 }.toSet()
                ta.isNotEmpty() && tb.isNotEmpty() &&
                    (ta.intersect(tb).size.toDouble() / ta.union(tb).size.toDouble()) >= 0.80
            }
            if (!titleMatched) return false

            val targetTokens = artistTokens(targetArtist)
            val candTokens = artistTokens(candidate.artist)
            if (targetTokens.isNotEmpty() && candTokens.isNotEmpty()) {
                if (targetTokens.intersect(candTokens).isEmpty()) return false
            }

            if (targetDurationMs > 0L && candidate.durationMs > 0L) {
                if (abs(targetDurationMs - candidate.durationMs) > 18_000L) return false
            }
            return true
        }

        private fun artistTokens(artist: String): Set<String> {
            val clean = artist.trim().lowercase()
            if (clean.isEmpty() || clean in GENERIC_ARTISTS) return emptySet()
            return clean
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 2 && it !in STOP_WORDS }
                .toSet()
        }
    }
}
