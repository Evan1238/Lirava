package com.lirava.music.data.addons

import android.content.Context
import com.lirava.music.data.hires.ArchiveLosslessClient
import com.lirava.music.data.hires.AudiusHiFiClient
import com.lirava.music.data.hires.HiResRadioCatalog
import com.lirava.music.data.hires.JioSaavnClient
import com.lirava.music.data.hires.OpenSubsonicClient
import com.lirava.music.data.lyrics.LyricLine
import com.lirava.music.data.lyrics.LyricsDocument
import com.lirava.music.data.lyrics.LyricsParser
import com.lirava.music.data.lyrics.LyricsSyncKind
import com.lirava.music.data.security.SecretVault
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

data class ResolvedHiResUpgrade(
    val streamUrl: String,
    val sourceTrack: Track,
)

/**
 * Modular Plugin & Add-on Manager powering:
 * - Built-in & custom Hi-Res Online FLAC endpoints (OpenSubsonic/Navidrome + Radio Pack + Custom JSON)
 * - Auto Hi-Res lossless upgrade for YouTube Music tracks
 * - SponsorBlock non-music segment auto-skip
 * - Custom external LRC/JSON lyrics plugins
 * - ListenBrainz & custom Now Playing Webhook scrobbling
 */
class AddonManager(
    context: Context,
    private val okHttpClient: OkHttpClient,
) {
    private val prefs = context.applicationContext.getSharedPreferences("lirava_addons", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    val subsonicClient = OpenSubsonicClient(okHttpClient)
    val jioSaavnClient = JioSaavnClient(okHttpClient)
    val audiusClient = AudiusHiFiClient(okHttpClient)
    val archiveFlacClient = ArchiveLosslessClient(okHttpClient)

    private val _addons = MutableStateFlow(loadAddons())
    val addons: StateFlow<List<AddonManifest>> = _addons.asStateFlow()

    private val _hiResCatalog = MutableStateFlow<List<Track>>(emptyList())
    val hiResCatalog: StateFlow<List<Track>> = _hiResCatalog.asStateFlow()

    private val sponsorBlockCache = ConcurrentHashMap<String, List<LongRange>>()

    init {
        scope.launch { refreshHiResCatalog() }
    }

    private fun loadAddons(): List<AddonManifest> {
        val storedRaw = prefs.getString(KEY_ADDONS, null)
        val raw = SecretVault.decrypt(storedRaw)
        val saved = raw?.let { AddonManifestCodec.decodeList(it) }.orEmpty()
        val savedById = saved.associateBy { it.id }

        val shouldDisableRadioOnce = !prefs.getBoolean(KEY_MIGRATED_RADIO_DEFAULT_V11, false)
        if (shouldDisableRadioOnce) {
            prefs.edit().putBoolean(KEY_MIGRATED_RADIO_DEFAULT_V11, true).apply()
        }

        val mergedBuiltIns = BuiltInAddons.defaults.map { def ->
            val prev = savedById[def.id]
            if (prev != null) {
                val enabledValue = if (shouldDisableRadioOnce && def.id == BuiltInAddons.ID_HIRES_RADIO) {
                    false
                } else {
                    prev.enabled
                }
                def.copy(
                    enabled = enabledValue,
                    config = def.config + prev.config,
                )
            } else {
                def
            }
        }
        val builtInIds = BuiltInAddons.defaults.map { it.id }.toSet()
        val customOnly = saved.filter { it.id !in builtInIds }.map { it.copy(isBuiltIn = false) }
        val result = mergedBuiltIns + customOnly
        if (shouldDisableRadioOnce || (storedRaw != null && !SecretVault.isEncrypted(storedRaw))) {
            prefs.edit().putString(KEY_ADDONS, SecretVault.encrypt(AddonManifestCodec.encodeList(result))).apply()
        }
        return result
    }

    private fun saveAndEmit(list: List<AddonManifest>) {
        _addons.value = list
        prefs.edit().putString(KEY_ADDONS, SecretVault.encrypt(AddonManifestCodec.encodeList(list))).apply()
    }

    fun getAddon(id: String): AddonManifest? = _addons.value.firstOrNull { it.id == id }

    fun toggleAddon(id: String, enabled: Boolean) {
        val updated = _addons.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
        saveAndEmit(updated)
        scope.launch { refreshHiResCatalog() }
    }

    fun updateConfig(id: String, config: Map<String, String>) {
        val updated = _addons.value.map {
            if (it.id == id) it.copy(config = config) else it
        }
        saveAndEmit(updated)
        scope.launch { refreshHiResCatalog() }
    }

    fun installFromJson(rawJson: String): Result<AddonManifest> =
        AddonManifestCodec.decode(rawJson).map { manifest ->
            val normalized = manifest.copy(isBuiltIn = false)
            val list = _addons.value.toMutableList()
            val idx = list.indexOfFirst { it.id == normalized.id }
            if (idx >= 0) {
                list[idx] = normalized.copy(isBuiltIn = list[idx].isBuiltIn)
            } else {
                list += normalized
            }
            saveAndEmit(list)
            scope.launch { refreshHiResCatalog() }
            normalized
        }

    suspend fun installFromUrl(url: String): Result<AddonManifest> = withContext(Dispatchers.IO) {
        val clean = url.trim()
        if (!clean.startsWith("http://", true) && !clean.startsWith("https://", true)) {
            return@withContext Result.failure(IllegalArgumentException("Add-on URL must start with http:// or https://"))
        }
        val raw = runCatching {
            okHttpClient.newCall(Request.Builder().url(clean).get().build()).execute().use { res ->
                if (!res.isSuccessful) error("HTTP ${res.code}")
                res.body?.string() ?: error("Empty response")
            }
        }.getOrElse { return@withContext Result.failure(it) }
        installFromJson(raw)
    }

    fun removeCustomAddon(id: String) {
        val updated = _addons.value.filterNot { it.id == id && !it.isBuiltIn }
        saveAndEmit(updated)
        scope.launch { refreshHiResCatalog() }
    }

    suspend fun refreshHiResCatalog() = withContext(Dispatchers.IO) {
        val jioEnabled = getAddon(BuiltInAddons.ID_JIOSAAVN)?.enabled == true
        val audiusEnabled = getAddon(BuiltInAddons.ID_AUDIUS)?.enabled == true
        val sub = getAddon(BuiltInAddons.ID_OPENSUBSONIC)
        val subEnabled = sub?.enabled == true && !sub.config["serverUrl"].isNullOrBlank()
        val radioEnabled = getAddon(BuiltInAddons.ID_HIRES_RADIO)?.enabled == true

        val (jioList, audiusList, subList) = coroutineScope {
            val jioDef = async { if (jioEnabled) runCatching { jioSaavnClient.getTrendingSongs(limit = 10) }.getOrDefault(emptyList()) else emptyList() }
            val audiusDef = async { if (audiusEnabled) runCatching { audiusClient.getTrendingTracks(limit = 10) }.getOrDefault(emptyList()) else emptyList() }
            val subDef = async {
                if (subEnabled && sub != null) {
                    runCatching {
                        subsonicClient.getRandomSongs(
                            sub.config["serverUrl"].orEmpty(),
                            sub.config["username"].orEmpty(),
                            sub.config["password"].orEmpty(),
                            size = 12,
                        )
                    }.getOrDefault(emptyList())
                } else emptyList()
            }
            Triple(jioDef.await(), audiusDef.await(), subDef.await())
        }

        // Prioritize real songs with album covers before continuous radio stations
        val realSongs = buildList {
            val maxLen = maxOf(jioList.size, audiusList.size, subList.size)
            for (i in 0 until maxLen) {
                subList.getOrNull(i)?.let(::add)
                jioList.getOrNull(i)?.let(::add)
                audiusList.getOrNull(i)?.let(::add)
            }
        }
        val out = mutableListOf<Track>()
        out += realSongs
        if (radioEnabled) {
            out += HiResRadioCatalog.stations
        }
        _hiResCatalog.value = out.distinctBy { it.id }
    }

    suspend fun searchHiResOnline(query: String): List<Track> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) {
            if (_hiResCatalog.value.isEmpty()) refreshHiResCatalog()
            return@withContext _hiResCatalog.value
        }

        val jioAddon = getAddon(BuiltInAddons.ID_JIOSAAVN)
        val jioEnabled = jioAddon?.enabled == true
        val prefer320 = jioAddon?.config?.get("prefer320Kbps")?.equals("false", ignoreCase = true) != true
        val audiusEnabled = getAddon(BuiltInAddons.ID_AUDIUS)?.enabled == true
        val archiveEnabled = getAddon(BuiltInAddons.ID_ARCHIVE_FLAC)?.enabled == true
        val sub = getAddon(BuiltInAddons.ID_OPENSUBSONIC)
        val subEnabled = sub?.enabled == true && !sub.config["serverUrl"].isNullOrBlank()
        val radioEnabled = getAddon(BuiltInAddons.ID_HIRES_RADIO)?.enabled == true
        val customHiRes = _addons.value.filter {
            it.enabled && !it.isBuiltIn && it.category == AddonCategory.HIRES_AUDIO
        }

        coroutineScope {
            val subDef = async {
                if (subEnabled && sub != null) {
                    subsonicClient.searchSongs(
                        serverUrl = sub.config["serverUrl"].orEmpty(),
                        username = sub.config["username"].orEmpty(),
                        password = sub.config["password"].orEmpty(),
                        query = q,
                        limit = 20,
                    )
                } else emptyList()
            }
            val jioDef = async {
                if (jioEnabled) {
                    val found = jioSaavnClient.searchSongs(q, limit = 16)
                    if (prefer320) found else found
                } else emptyList()
            }
            val audiusDef = async {
                if (audiusEnabled) audiusClient.searchTracks(q, limit = 14) else emptyList()
            }
            val archiveDef = async {
                if (archiveEnabled) archiveFlacClient.searchFlacTracks(q, limit = 10) else emptyList()
            }
            val encQ = URLEncoder.encode(q, "UTF-8")
            val customDefs = customHiRes.mapNotNull { addon ->
                val tmpl = addon.config["searchUrl"]?.trim().orEmpty()
                if (tmpl.isEmpty()) null
                else async { fetchCustomHiResSearch(tmpl.replace("{query}", encQ), addon.name) }
            }

            val buckets = buildList {
                add(subDef.await())
                add(archiveDef.await())
                add(jioDef.await())
                add(audiusDef.await())
                customDefs.forEach { add(it.await()) }
                if (radioEnabled) add(HiResRadioCatalog.filter(q))
            }

            val merged = mutableListOf<Track>()
            val maxSize = buckets.maxOfOrNull { it.size } ?: 0
            for (i in 0 until maxSize) {
                for (bucket in buckets) {
                    bucket.getOrNull(i)?.let(merged::add)
                }
            }
            merged.distinctBy { it.id }
        }
    }

    fun isAutoHiResUpgradeEnabled(): Boolean {
        val sub = getAddon(BuiltInAddons.ID_OPENSUBSONIC) ?: return false
        return sub.enabled &&
            !sub.config["serverUrl"].isNullOrBlank() &&
            sub.config["autoUpgradeYt"]?.equals("true", ignoreCase = true) != false
    }

    fun resolveHiResUpgradeBlocking(title: String, artist: String): ResolvedHiResUpgrade? {
        val sub = getAddon(BuiltInAddons.ID_OPENSUBSONIC) ?: return null
        if (!sub.enabled) return null
        val url = sub.config["serverUrl"].orEmpty().ifBlank { return null }
        val user = sub.config["username"].orEmpty()
        val pass = sub.config["password"].orEmpty()
        return runCatching {
            runBlocking {
                val track = subsonicClient.findBestLosslessMatch(url, user, pass, title, artist)
                    ?: return@runBlocking null
                ResolvedHiResUpgrade(streamUrl = track.contentUri, sourceTrack = track)
            }
        }.getOrNull()
    }

    suspend fun fetchAddonLyrics(
        title: String,
        artist: String,
        album: String?,
        durationMs: Long,
    ): LyricsDocument? = withContext(Dispatchers.IO) {
        val plugins = _addons.value.filter {
            it.enabled && it.category == AddonCategory.LYRICS && !it.config["lyricsUrl"].isNullOrBlank()
        }
        if (plugins.isEmpty()) return@withContext null

        val encTitle = URLEncoder.encode(title, "UTF-8")
        val encArtist = URLEncoder.encode(artist, "UTF-8")
        val encAlbum = URLEncoder.encode(album.orEmpty(), "UTF-8")
        val durSec = (durationMs / 1000L).coerceAtLeast(0L).toString()

        for (addon in plugins) {
            val tmpl = addon.config["lyricsUrl"].orEmpty()
            val url = tmpl
                .replace("{title}", encTitle)
                .replace("{artist}", encArtist)
                .replace("{album}", encAlbum)
                .replace("{durationSec}", durSec)
            val body = executeGet(url) ?: continue
            val doc = parseExternalLyricsResponse(body, addon.name)
            if (doc != null && doc.lines.isNotEmpty()) return@withContext doc
        }
        null
    }

    suspend fun fetchSponsorBlockSegments(videoId: String): List<LongRange> = withContext(Dispatchers.IO) {
        if (getAddon(BuiltInAddons.ID_SPONSORBLOCK)?.enabled != true) return@withContext emptyList()
        sponsorBlockCache[videoId]?.let { return@withContext it }

        val encId = URLEncoder.encode(videoId, "UTF-8")
        val url = "https://sponsor.ajay.app/api/skipSegments?videoID=$encId&category=music_offtopic&category=intro&category=outro"
        val raw = executeGet(url) ?: return@withContext emptyList()
        val parsed = parseSponsorBlockJson(raw)
        sponsorBlockCache[videoId] = parsed
        parsed
    }

    fun notifyTrackStarted(track: Track) {
        val lb = getAddon(BuiltInAddons.ID_LISTENBRAINZ)
        val webhook = getAddon(BuiltInAddons.ID_WEBHOOK)
        val lbEnabled = lb?.enabled == true && !lb.config["userToken"].isNullOrBlank()
        val whEnabled = webhook?.enabled == true && !webhook.config["webhookUrl"].isNullOrBlank()
        if (!lbEnabled && !whEnabled) return

        scope.launch {
            if (lbEnabled && lb != null) {
                submitListenBrainzPlayingNow(lb.config["userToken"].orEmpty(), track)
            }
            if (whEnabled && webhook != null) {
                submitWebhook(
                    url = webhook.config["webhookUrl"].orEmpty(),
                    authHeader = webhook.config["authHeader"].orEmpty(),
                    track = track,
                )
            }
        }
    }

    suspend fun testAddon(id: String): String = withContext(Dispatchers.IO) {
        val addon = getAddon(id) ?: return@withContext "Add-on not found"
        when (id) {
            BuiltInAddons.ID_JIOSAAVN -> {
                val sample = runCatching { jioSaavnClient.getTrendingSongs(limit = 3) }.getOrDefault(emptyList())
                if (sample.isNotEmpty()) {
                    "JioSaavn HD active (${sample.size} 320 kbps tracks loaded)"
                } else {
                    "JioSaavn catalog temporarily unreachable"
                }
            }
            BuiltInAddons.ID_AUDIUS -> {
                val sample = runCatching { audiusClient.getTrendingTracks(limit = 3) }.getOrDefault(emptyList())
                if (sample.isNotEmpty()) {
                    "Audius Hi-Fi active (${sample.size} 320 kbps tracks loaded)"
                } else {
                    "Audius discovery host unreachable"
                }
            }
            BuiltInAddons.ID_ARCHIVE_FLAC -> {
                val sample = runCatching { archiveFlacClient.searchFlacTracks("jazz", limit = 3) }.getOrDefault(emptyList())
                if (sample.isNotEmpty()) {
                    "Internet Archive FLAC active (${sample.size} lossless recordings found)"
                } else {
                    "Archive.org FLAC index unreachable"
                }
            }
            BuiltInAddons.ID_HIRES_RADIO -> {
                val testUrl = HiResRadioCatalog.stations.first().contentUri
                val code = runCatching {
                    okHttpClient.newCall(Request.Builder().url(testUrl).head().build()).execute().use { it.code }
                }.getOrDefault(-1)
                if (code in 200..399) "Hi-Res FLAC stream reachable (HTTP $code)" else "Stream check returned HTTP $code"
            }
            BuiltInAddons.ID_OPENSUBSONIC -> {
                subsonicClient.ping(
                    serverUrl = addon.config["serverUrl"].orEmpty(),
                    username = addon.config["username"].orEmpty(),
                    password = addon.config["password"].orEmpty(),
                ).fold(onSuccess = { it }, onFailure = { "Error: ${it.message}" })
            }
            BuiltInAddons.ID_SPONSORBLOCK -> {
                val res = executeGet("https://sponsor.ajay.app/api/skipSegments?videoID=dQw4w9WgXcQ&category=music_offtopic")
                if (res != null) "SponsorBlock API reachable" else "SponsorBlock unreachable"
            }
            BuiltInAddons.ID_LISTENBRAINZ -> {
                val tok = addon.config["userToken"].orEmpty().trim()
                if (tok.isEmpty()) "Enter your ListenBrainz User Token first"
                else {
                    val body = executeGetWithAuth("https://api.listenbrainz.org/1/validate-token", "Token $tok")
                    if (body?.contains("\"valid\":true") == true) "ListenBrainz token verified" else "Token invalid or unreachable"
                }
            }
            BuiltInAddons.ID_WEBHOOK -> {
                val url = addon.config["webhookUrl"].orEmpty().trim()
                if (url.isEmpty()) "Enter a webhook URL first"
                else "Webhook URL syntax valid ($url)"
            }
            else -> "Add-on \"${addon.name}\" ready (${addon.category.label})"
        }
    }

    fun buildDirectHiResTrack(url: String, customTitle: String = "Hi-Res Direct Stream"): Track? {
        val clean = url.trim()
        if (!clean.startsWith("http://", true) && !clean.startsWith("https://", true)) return null
        val path = clean.substringBefore('?').lowercase()
        val mime = when {
            path.endsWith(".flac") -> "audio/flac"
            path.endsWith(".alac") || path.endsWith(".m4a") -> "audio/mp4"
            path.endsWith(".wav") -> "audio/wav"
            else -> "audio/flac"
        }
        return Track(
            id = "hires_url:${clean.hashCode().toUInt()}",
            title = customTitle.trim().ifEmpty { "Hi-Res Direct Stream" },
            artist = "Direct Online Stream",
            album = "Hi-Res Online",
            durationMs = 0L,
            contentUri = clean,
            artworkUri = "preview://hires_direct",
            mimeType = mime,
            channelCount = 2,
            folderName = "Hi-Res Online",
            source = TrackSource.HIRES_ONLINE,
        )
    }

    private fun fetchCustomHiResSearch(url: String, providerName: String): List<Track> {
        val raw = executeGet(url) ?: return emptyList()
        return runCatching {
            val el = json.parseToJsonElement(raw)
            val arr: JsonArray = when (el) {
                is JsonArray -> el
                is JsonObject -> el["tracks"]?.jsonArray ?: el["data"]?.jsonArray ?: el["results"]?.jsonArray ?: return emptyList()
                else -> return emptyList()
            }
            arr.mapNotNull { item ->
                val obj = item.jsonObject
                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val streamUrl = obj["streamUrl"]?.jsonPrimitive?.contentOrNull
                    ?: obj["url"]?.jsonPrimitive?.contentOrNull
                    ?: return@mapNotNull null
                Track(
                    id = "addon:$id",
                    title = title,
                    artist = obj["artist"]?.jsonPrimitive?.contentOrNull ?: "Unknown Artist",
                    album = obj["album"]?.jsonPrimitive?.contentOrNull ?: providerName,
                    durationMs = obj["durationMs"]?.jsonPrimitive?.longOrNull
                        ?: ((obj["durationSec"]?.jsonPrimitive?.longOrNull ?: 0L) * 1000L),
                    contentUri = streamUrl,
                    artworkUri = obj["artworkUrl"]?.jsonPrimitive?.contentOrNull,
                    mimeType = obj["mimeType"]?.jsonPrimitive?.contentOrNull ?: "audio/flac",
                    sampleRateHz = obj["sampleRateHz"]?.jsonPrimitive?.intOrNull,
                    bitDepth = obj["bitDepth"]?.jsonPrimitive?.intOrNull,
                    bitrateKbps = obj["bitrateKbps"]?.jsonPrimitive?.intOrNull,
                    channelCount = obj["channelCount"]?.jsonPrimitive?.intOrNull ?: 2,
                    folderName = providerName,
                    source = TrackSource.HIRES_ONLINE,
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun parseExternalLyricsResponse(raw: String, sourceName: String): LyricsDocument? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("[")) {
            val lines = LyricsParser.parseLrc(trimmed)
            if (lines.isEmpty()) return null
            val kind = if (lines.any { it.words.isNotEmpty() }) LyricsSyncKind.WORD_SYNCED else LyricsSyncKind.LINE_SYNCED
            return LyricsDocument(providerName = sourceName, syncKind = kind, lines = lines)
        }
        return runCatching {
            val obj = json.parseToJsonElement(trimmed).jsonObject
            val synced = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull
            if (!synced.isNullOrBlank()) {
                val lines = LyricsParser.parseLrc(synced)
                if (lines.isNotEmpty()) {
                    val kind = if (lines.any { it.words.isNotEmpty() }) LyricsSyncKind.WORD_SYNCED else LyricsSyncKind.LINE_SYNCED
                    return@runCatching LyricsDocument(providerName = sourceName, syncKind = kind, lines = lines)
                }
            }
            val plain = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull
            if (!plain.isNullOrBlank()) {
                val lines = plain.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    .map { LyricLine(startMs = 0L, endMs = 0L, text = it) }
                if (lines.isNotEmpty()) {
                    return@runCatching LyricsDocument(providerName = sourceName, syncKind = LyricsSyncKind.PLAIN, lines = lines)
                }
            }
            null
        }.getOrNull()
    }

    private fun submitListenBrainzPlayingNow(token: String, track: Track) {
        val payload = buildJsonObject {
            put("listen_type", "playing_now")
            put(
                "payload",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put(
                                "track_metadata",
                                buildJsonObject {
                                    put("artist_name", track.artist)
                                    put("track_name", track.title)
                                    if (track.album.isNotBlank()) put("release_name", track.album)
                                },
                            )
                        },
                    )
                },
            )
        }.toString()
        runCatching {
            val req = Request.Builder()
                .url("https://api.listenbrainz.org/1/submit-listens")
                .header("Authorization", "Token $token")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            okHttpClient.newCall(req).execute().close()
        }
    }

    private fun submitWebhook(url: String, authHeader: String, track: Track) {
        val payload = buildJsonObject {
            put("event", "track_started")
            put("title", track.title)
            put("artist", track.artist)
            put("album", track.album)
            put("codec", track.codecLabel)
            put("source", track.source.label)
            track.sampleRateHz?.let { put("sampleRateHz", it) }
            track.bitDepth?.let { put("bitDepth", it) }
        }.toString()
        runCatching {
            val req = Request.Builder()
                .url(url)
                .apply {
                    if (authHeader.isNotBlank()) header("Authorization", authHeader)
                }
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            okHttpClient.newCall(req).execute().close()
        }
    }

    private fun executeGet(url: String): String? = executeGetWithAuth(url, null)

    private fun executeGetWithAuth(url: String, auth: String?): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Lirava/0.8")
            .apply { if (!auth.isNullOrBlank()) header("Authorization", auth) }
            .get()
            .build()
        okHttpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@use null
            res.body?.string()
        }
    }.getOrNull()

    companion object {
        private const val KEY_ADDONS = "addons_manifest_v1"
        private const val KEY_MIGRATED_RADIO_DEFAULT_V11 = "addons_migrated_radio_default_v11"

        fun parseSponsorBlockJson(raw: String): List<LongRange> = runCatching {
            val arr = Json { ignoreUnknownKeys = true }.parseToJsonElement(raw).jsonArray
            arr.mapNotNull { el ->
                val seg = el.jsonObject["segment"]?.jsonArray ?: return@mapNotNull null
                if (seg.size < 2) return@mapNotNull null
                val startMs = ((seg[0].jsonPrimitive.doubleOrNull ?: return@mapNotNull null) * 1000.0).toLong()
                val endMs = ((seg[1].jsonPrimitive.doubleOrNull ?: return@mapNotNull null) * 1000.0).toLong()
                if (endMs > startMs + 500L) startMs..endMs else null
            }
        }.getOrDefault(emptyList())
    }
}
