package com.lirava.music.data.sync

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.lirava.music.data.db.LibraryBackupCodec
import com.lirava.music.data.db.LibraryStore
import com.lirava.music.data.db.TrackJsonCodec
import com.lirava.music.data.security.SecretVault
import com.lirava.music.model.Track
import com.lirava.music.playback.PlayerController
import com.lirava.music.playback.StreamQualityRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import okio.source
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Bidirectional Android <-> Linux desktop synchronization manager ("Lirava Link").
 * Handles LAN UDP discovery, USB ADB probing, 6-digit PIN pairing, WebSocket real-time control,
 * 2-way favorites/playlist merge, exact-position handoff, and local audio transfer.
 */
class DesktopSyncManager(
    private val context: Context,
    private val libraryStore: LibraryStore,
    private val playerController: PlayerController,
    private val streamQualityRouter: StreamQualityRouter,
    private val okHttpClient: OkHttpClient,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val shortClient = okHttpClient.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private val uploadClient = okHttpClient.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()

    private val _discoveredHosts = MutableStateFlow<List<DiscoveredLaptopHost>>(emptyList())
    val discoveredHosts: StateFlow<List<DiscoveredLaptopHost>> = _discoveredHosts.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _pairedConfig = MutableStateFlow(loadSavedConfig())
    val pairedConfig: StateFlow<PairedLaptopConfig?> = _pairedConfig.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _laptopPlayback = MutableStateFlow(RemoteLaptopPlaybackState())
    val laptopPlayback: StateFlow<RemoteLaptopPlaybackState> = _laptopPlayback.asStateFlow()

    private val _laptopLibrary = MutableStateFlow<List<Track>>(emptyList())
    val laptopLibrary: StateFlow<List<Track>> = _laptopLibrary.asStateFlow()

    private val _lastSyncSummary = MutableStateFlow<SyncMergeSummary?>(null)
    val lastSyncSummary: StateFlow<SyncMergeSummary?> = _lastSyncSummary.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    @Volatile
    private var activeWebSocket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var reconnectAttempt = 0

    init {
        if (_pairedConfig.value != null) {
            connectWebSocket()
        }
    }

    fun clearMessages() {
        _statusMessage.value = null
        _errorMessage.value = null
    }

    fun scanLan(timeoutMs: Long = 1600L) {
        if (_isScanning.value) return
        scope.launch {
            _isScanning.value = true
            _errorMessage.value = null
            try {
                val found = LinkedHashMap<String, DiscoveredLaptopHost>()

                // 1) Probe USB ADB reverse tunnel (`adb reverse tcp:48731 tcp:48731`)
                probeDirectHost("127.0.0.1", DesktopSyncProtocol.DEFAULT_HTTP_PORT)?.let { host ->
                    found["${host.host}:${host.port}"] = host.copy(viaUsb = true)
                }

                // 2) Broadcast UDP discovery across Wi-Fi / LAN / Hotspot subnets
                runCatching {
                    DatagramSocket().use { socket ->
                        socket.broadcast = true
                        socket.soTimeout = 320
                        val reqBytes = DesktopSyncProtocol.DISCOVERY_MAGIC_REQ.toByteArray(Charsets.UTF_8)
                        val targets = LinkedHashSet<InetAddress>()
                        runCatching { targets += InetAddress.getByName("255.255.255.255") }
                        runCatching {
                            val ifaces = NetworkInterface.getNetworkInterfaces()
                            while (ifaces.hasMoreElements()) {
                                val iface = ifaces.nextElement()
                                if (!iface.isUp || iface.isLoopback) continue
                                iface.interfaceAddresses.forEach { addr ->
                                    addr.broadcast?.let { targets += it }
                                }
                            }
                        }

                        targets.forEach { target ->
                            runCatching {
                                socket.send(
                                    DatagramPacket(
                                        reqBytes,
                                        reqBytes.size,
                                        target,
                                        DesktopSyncProtocol.DISCOVERY_UDP_PORT,
                                    )
                                )
                            }
                        }

                        val deadline = System.currentTimeMillis() + timeoutMs
                        val buf = ByteArray(2048)
                        while (System.currentTimeMillis() < deadline) {
                            try {
                                val pkt = DatagramPacket(buf, buf.size)
                                socket.receive(pkt)
                                val senderIp = pkt.address?.hostAddress ?: continue
                                val raw = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                                DesktopSyncProtocol.parseDiscoveryResponse(raw, senderIp)?.let { host ->
                                    found["${host.host}:${host.port}"] = host
                                }
                            } catch (_: SocketTimeoutException) {
                                // Keep polling until deadline
                            }
                        }
                    }
                }

                _discoveredHosts.value = found.values.toList()
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun probeManualHost(endpoint: String, onFound: (DiscoveredLaptopHost) -> Unit = {}) {
        val parsed = DesktopSyncProtocol.parseManualEndpoint(endpoint)
        if (parsed == null) {
            _errorMessage.value = "Invalid IP address format (e.g. 192.168.1.10:48731)"
            return
        }
        scope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            try {
                val found = probeDirectHost(parsed.first, parsed.second)
                if (found == null) {
                    _errorMessage.value = "Laptop not found at ${parsed.first}:${parsed.second}"
                } else {
                    val existing = _discoveredHosts.value.filterNot {
                        it.host == found.host && it.port == found.port
                    }
                    _discoveredHosts.value = listOf(found) + existing
                    _statusMessage.value = "Detected ${found.name} (${found.host}:${found.port})"
                    withContext(Dispatchers.Main) { onFound(found) }
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun pairFromQrOrLink(rawInput: String, onSuccess: () -> Unit = {}) {
        val parsed = DesktopSyncProtocol.parsePairingQrPayload(rawInput)
        if (parsed == null) {
            _errorMessage.value = "Invalid pairing link or QR code. Example: lirava://pair?host=192.168.1.5&pin=123456"
            return
        }
        pairWithPin(parsed.host, parsed.port, parsed.pin, onSuccess)
    }

    fun pairWithPin(
        host: String,
        port: Int = DesktopSyncProtocol.DEFAULT_HTTP_PORT,
        pin: String,
        onSuccess: () -> Unit = {},
    ) {
        val cleanHost = host.trim().removePrefix("http://").removePrefix("https://").substringBefore(':')
        val cleanPin = pin.trim()
        if (cleanHost.isBlank() || cleanPin.length < 4) {
            _errorMessage.value = "Enter a valid laptop IP address and 6-digit PIN"
            return
        }
        scope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            try {
                val bodyJson = buildJsonObject {
                    put("pin", JsonPrimitive(cleanPin))
                    put("deviceName", JsonPrimitive(deviceLabel()))
                }.toString()
                val req = Request.Builder()
                    .url("http://$cleanHost:$port/api/sync/pair")
                    .post(bodyJson.toRequestBody(jsonMediaType))
                    .build()
                shortClient.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                    if (!resp.isSuccessful || obj == null || obj["ok"]?.jsonPrimitive?.booleanOrNull != true) {
                        val err = obj?.get("error")?.jsonPrimitive?.contentOrNull
                            ?: "Incorrect PIN or laptop did not respond (${resp.code})"
                        _errorMessage.value = err
                        return@launch
                    }
                    val token = obj["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val hostName = obj["hostname"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { cleanHost }
                    if (token.isBlank()) {
                        _errorMessage.value = "Empty pairing token returned by Linux server"
                        return@launch
                    }
                    val cfg = PairedLaptopConfig(
                        host = cleanHost,
                        port = port,
                        token = token,
                        deviceName = hostName,
                    )
                    saveConfig(cfg)
                    _pairedConfig.value = cfg
                    _statusMessage.value = "Connected to $hostName"
                    connectWebSocket()
                    syncLibraryInternal(cfg)
                    fetchLaptopLibraryInternal(cfg)
                    withContext(Dispatchers.Main) { onSuccess() }
                }
            } catch (e: Exception) {
                _errorMessage.value = "Failed to connect to $cleanHost:$port — ${e.message ?: "Network error"}"
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun unpair() {
        reconnectJob?.cancel()
        activeWebSocket?.close(1000, "Unpaired")
        activeWebSocket = null
        prefs.edit().clear().apply()
        _pairedConfig.value = null
        _isConnected.value = false
        _laptopPlayback.value = RemoteLaptopPlaybackState()
        _laptopLibrary.value = emptyList()
        _lastSyncSummary.value = null
        _statusMessage.value = "Disconnected from laptop"
    }

    fun connectWebSocket() {
        val cfg = _pairedConfig.value ?: return
        reconnectJob?.cancel()
        activeWebSocket?.cancel()

        val wsUrl = "ws://${cfg.host}:${cfg.port}/ws?token=${urlEncode(cfg.token)}&name=${urlEncode(deviceLabel())}"
        val request = Request.Builder().url(wsUrl).build()

        activeWebSocket = shortClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                reconnectAttempt = 0
                _isConnected.value = true
                _errorMessage.value = null
                scope.launch { fetchLaptopLibraryInternal(cfg) }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleWsMessage(cfg, text)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (activeWebSocket === webSocket) {
                    _isConnected.value = false
                    scheduleReconnect()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (activeWebSocket === webSocket) {
                    _isConnected.value = false
                    if (response?.code == 401) {
                        _errorMessage.value = "Pairing session was revoked by laptop. Pair with a new PIN."
                    } else {
                        scheduleReconnect()
                    }
                }
            }
        })
    }

    fun syncLibraryNow() {
        val cfg = _pairedConfig.value ?: run {
            _errorMessage.value = "Not connected to laptop"
            return
        }
        scope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            try {
                syncLibraryInternal(cfg)
                fetchLaptopLibraryInternal(cfg)
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun fetchLaptopLibrary() {
        val cfg = _pairedConfig.value ?: return
        scope.launch { fetchLaptopLibraryInternal(cfg) }
    }

    fun handoffCurrentToLaptop() {
        val state = playerController.state.value
        val track = state.currentTrack ?: run {
            _errorMessage.value = "Play a song on your phone before handing off to laptop"
            return
        }
        handoffTrackToLaptop(
            track = track,
            queue = state.queue.ifEmpty { listOf(track) },
            index = state.currentIndex.coerceAtLeast(0),
            positionMs = playerController.positionMs.value,
            pausePhoneAfterHandoff = true,
        )
    }

    fun handoffTrackToLaptop(
        track: Track,
        queue: List<Track> = listOf(track),
        index: Int = 0,
        positionMs: Long = 0L,
        pausePhoneAfterHandoff: Boolean = false,
    ) {
        val cfg = _pairedConfig.value ?: run {
            _errorMessage.value = "Connect to Lirava Linux first to Continue on Laptop"
            return
        }
        scope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            try {
                var syncedLocalId: String? = null
                var resolvedUrl: String? = null
                var resolvedHeaders: Map<String, String> = emptyMap()

                if (track.id.startsWith("linux:")) {
                    syncedLocalId = track.id
                } else if (DesktopSyncProtocol.isLocalUploadCandidate(track)) {
                    _statusMessage.value = "Sending audio to laptop..."
                    val uploaded = uploadTrackInternal(cfg, track)
                    if (uploaded != null) {
                        syncedLocalId = uploaded.id
                    } else {
                        _errorMessage.value = "Failed to send local audio file to laptop"
                        return@launch
                    }
                } else {
                    val route = runCatching {
                        streamQualityRouter.resolveForExportBlocking(Uri.parse(track.contentUri), track)
                    }.getOrNull()
                    if (route != null) {
                        resolvedUrl = route.uri.toString()
                        resolvedHeaders = route.headers
                    }
                }

                val bodyJson = DesktopSyncProtocol.buildHandoffBody(
                    track = track,
                    queue = queue,
                    currentIndex = index,
                    positionMs = positionMs,
                    isPlaying = true,
                    resolvedStreamUrl = resolvedUrl,
                    headers = resolvedHeaders,
                    syncedLocalTrackId = syncedLocalId,
                )
                val req = Request.Builder()
                    .url("${cfg.baseUrl}/api/sync/handoff")
                    .header("X-Lirava-Token", cfg.token)
                    .post(bodyJson.toRequestBody(jsonMediaType))
                    .build()

                shortClient.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                    if (!resp.isSuccessful || obj == null || obj["ok"]?.jsonPrimitive?.booleanOrNull != true) {
                        _errorMessage.value = obj?.get("error")?.jsonPrimitive?.contentOrNull
                            ?: "Failed to hand off track to laptop (${resp.code})"
                        return@launch
                    }
                    _laptopPlayback.value = DesktopSyncProtocol.parseRemotePlaybackState(obj, cfg.baseUrl, cfg.token)
                    if (pausePhoneAfterHandoff) {
                        withContext(Dispatchers.Main) {
                            playerController.pausePlayback()
                        }
                    }
                    _statusMessage.value = "Playing on ${cfg.deviceName} · ${track.title}"
                }
            } catch (e: Exception) {
                _errorMessage.value = "Handoff failed: ${e.message ?: "Network error"}"
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun requestHandoffFromLaptop() {
        val cfg = _pairedConfig.value ?: run {
            _errorMessage.value = "Not connected to laptop"
            return
        }
        scope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            try {
                val req = Request.Builder()
                    .url("${cfg.baseUrl}/api/sync/handoff-to-phone")
                    .header("X-Lirava-Token", cfg.token)
                    .post("{}".toRequestBody(jsonMediaType))
                    .build()
                shortClient.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                    if (!resp.isSuccessful || obj?.get("ok")?.jsonPrimitive?.booleanOrNull != true) {
                        _errorMessage.value = obj?.get("error")?.jsonPrimitive?.contentOrNull
                            ?: "Laptop is not playing anything yet"
                    } else {
                        _statusMessage.value = "Taking over playback from ${cfg.deviceName}..."
                    }
                }
            } catch (e: Exception) {
                _errorMessage.value = "Failed to pull track from laptop: ${e.message}"
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun sendRemoteAction(action: String, value: Any? = null) {
        val cfg = _pairedConfig.value ?: return
        scope.launch {
            try {
                val payload = buildJsonObject {
                    put("action", JsonPrimitive(action))
                    when (value) {
                        is Boolean -> put("value", JsonPrimitive(value))
                        is Number -> put("value", JsonPrimitive(value))
                        is String -> put("value", JsonPrimitive(value))
                    }
                }.toString()
                val req = Request.Builder()
                    .url("${cfg.baseUrl}/api/sync/remote")
                    .header("X-Lirava-Token", cfg.token)
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()
                shortClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val raw = resp.body?.string().orEmpty()
                        runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()?.let { obj ->
                            _laptopPlayback.value = DesktopSyncProtocol.parseRemotePlaybackState(obj, cfg.baseUrl, cfg.token)
                        }
                    }
                }
            } catch (_: Exception) {
                // Silent failure for transient remote taps
            }
        }
    }

    fun uploadLocalTrackToLaptop(track: Track) {
        val cfg = _pairedConfig.value ?: run {
            _errorMessage.value = "Not connected to laptop"
            return
        }
        scope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            try {
                val uploaded = uploadTrackInternal(cfg, track)
                if (uploaded != null) {
                    _statusMessage.value = "Saved on laptop: ~/Music/Lirava Sync (${track.title})"
                    fetchLaptopLibraryInternal(cfg)
                } else {
                    _errorMessage.value = "Failed to upload ${track.title} to laptop"
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    private suspend fun syncLibraryInternal(cfg: PairedLaptopConfig) {
        try {
            val reqJson = DesktopSyncProtocol.encodeLibrarySyncRequest(
                favorites = libraryStore.favorites.value,
                playlists = libraryStore.playlists.value,
                history = libraryStore.history.value,
            )
            val req = Request.Builder()
                .url("${cfg.baseUrl}/api/sync/library")
                .header("X-Lirava-Token", cfg.token)
                .post(reqJson.toRequestBody(jsonMediaType))
                .build()
            shortClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val merged = DesktopSyncProtocol.parseMergedLibraryResponse(raw)
                if (!resp.isSuccessful || merged == null) {
                    _errorMessage.value = "Failed to sync library (${resp.code})"
                    return
                }
                val phoneReadyFavs = merged.favorites.map {
                    DesktopSyncProtocol.rewriteTrackForPhonePlayback(it, cfg.baseUrl, cfg.token)
                }
                val phoneReadyPlaylists = merged.playlists.map { pl ->
                    pl.copy(tracks = pl.tracks.map {
                        DesktopSyncProtocol.rewriteTrackForPhonePlayback(it, cfg.baseUrl, cfg.token)
                    })
                }
                val backupJson = LibraryBackupCodec.encode(phoneReadyFavs, phoneReadyPlaylists)
                libraryStore.importBackupJson(backupJson)
                _lastSyncSummary.value = SyncMergeSummary(
                    favoritesAddedOnLaptop = merged.favoritesAddedOnLaptop,
                    playlistsAddedOnLaptop = merged.playlistsAddedOnLaptop,
                    mergedFavoritesCount = merged.favorites.size,
                    mergedPlaylistsCount = merged.playlists.size,
                )
                _statusMessage.value = "Two-way sync complete · ${merged.favorites.size} favorites · ${merged.playlists.size} playlists"
            }
        } catch (e: Exception) {
            _errorMessage.value = "Sync library error: ${e.message}"
        }
    }

    private fun fetchLaptopLibraryInternal(cfg: PairedLaptopConfig) {
        runCatching {
            val req = Request.Builder()
                .url("${cfg.baseUrl}/api/library")
                .header("X-Lirava-Token", cfg.token)
                .get()
                .build()
            shortClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return
                val raw = resp.body?.string().orEmpty()
                val obj = json.parseToJsonElement(raw).jsonObject
                val tracks = DesktopSyncProtocol.decodeTracksArray(obj["tracks"] as? JsonArray)
                    .map { DesktopSyncProtocol.rewriteTrackForPhonePlayback(it, cfg.baseUrl, cfg.token) }
                _laptopLibrary.value = tracks
            }
        }
    }

    private fun uploadTrackInternal(cfg: PairedLaptopConfig, track: Track): Track? {
        val uri = Uri.parse(track.contentUri)
        val filename = resolveDisplayFilename(uri, track)
        val body: RequestBody = object : RequestBody() {
            override fun contentType() = (track.mimeType ?: "application/octet-stream").toMediaType()
            override fun writeTo(sink: BufferedSink) {
                val input = when (uri.scheme?.lowercase()) {
                    "content" -> context.contentResolver.openInputStream(uri)
                    "file" -> uri.path?.let { File(it).inputStream() }
                    else -> if (track.contentUri.startsWith("/")) File(track.contentUri).inputStream() else null
                } ?: error("Audio file unreachable: ${track.contentUri}")
                input.use { stream ->
                    stream.source().use { source ->
                        sink.writeAll(source)
                    }
                }
            }
        }

        val req = Request.Builder()
            .url("${cfg.baseUrl}/api/sync/upload-track")
            .header("X-Lirava-Token", cfg.token)
            .header("X-Track-Filename", urlEncode(filename))
            .header("X-Track-Title", urlEncode(track.title))
            .header("X-Track-Artist", urlEncode(track.artist))
            .header("X-Track-Album", urlEncode(track.album))
            .post(body)
            .build()

        return runCatching {
            uploadClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string().orEmpty()
                val obj = json.parseToJsonElement(raw).jsonObject
                (obj["track"] as? JsonObject)?.let { TrackJsonCodec.fromJsonObject(it) }
            }
        }.getOrNull()
    }

    private fun resolveDisplayFilename(uri: Uri, track: Track): String {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val name = cursor.getString(0)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        } else {
            val seg = uri.lastPathSegment
            if (!seg.isNullOrBlank()) return seg
        }
        val ext = when {
            track.codecLabel == "FLAC" -> "flac"
            track.codecLabel == "WAV" -> "wav"
            track.codecLabel == "AAC" || track.codecLabel == "ALAC" -> "m4a"
            track.codecLabel == "OPUS" -> "opus"
            else -> "mp3"
        }
        return "${track.artist} - ${track.title}.$ext"
    }

    private fun handleWsMessage(cfg: PairedLaptopConfig, rawText: String) {
        val obj = runCatching { json.parseToJsonElement(rawText).jsonObject }.getOrNull() ?: return
        val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: return
        when (type) {
            "state" -> {
                _laptopPlayback.value = DesktopSyncProtocol.parseRemotePlaybackState(obj, cfg.baseUrl, cfg.token)
            }
            "tick" -> {
                val cur = _laptopPlayback.value
                _laptopPlayback.value = cur.copy(
                    positionMs = obj["positionMs"]?.jsonPrimitive?.longOrNull ?: cur.positionMs,
                    durationMs = obj["durationMs"]?.jsonPrimitive?.longOrNull ?: cur.durationMs,
                    isPlaying = obj["isPlaying"]?.jsonPrimitive?.booleanOrNull ?: cur.isPlaying,
                    currentIndex = obj["currentIndex"]?.jsonPrimitive?.intOrNull ?: cur.currentIndex,
                )
            }
            "library_updated" -> {
                scope.launch { fetchLaptopLibraryInternal(cfg) }
            }
            "library_synced" -> {
                val favs = DesktopSyncProtocol.decodeTracksArray(obj["favorites"] as? JsonArray)
                    .map { DesktopSyncProtocol.rewriteTrackForPhonePlayback(it, cfg.baseUrl, cfg.token) }
                val playlists = DesktopSyncProtocol.decodePlaylistsArray(obj["playlists"] as? JsonArray)
                    .map { pl ->
                        pl.copy(tracks = pl.tracks.map {
                            DesktopSyncProtocol.rewriteTrackForPhonePlayback(it, cfg.baseUrl, cfg.token)
                        })
                    }
                scope.launch {
                    val backupJson = LibraryBackupCodec.encode(favs, playlists)
                    libraryStore.importBackupJson(backupJson)
                }
            }
            "handoff_to_phone" -> {
                val rawQueue = DesktopSyncProtocol.decodeTracksArray(obj["queue"] as? JsonArray)
                val singleTrack = (obj["track"] as? JsonObject)?.let { TrackJsonCodec.fromJsonObject(it) }
                val effectiveQueue = (if (rawQueue.isNotEmpty()) rawQueue else listOfNotNull(singleTrack))
                    .map { DesktopSyncProtocol.rewriteTrackForPhonePlayback(it, cfg.baseUrl, cfg.token) }
                if (effectiveQueue.isEmpty()) return
                val idx = (obj["currentIndex"]?.jsonPrimitive?.intOrNull ?: 0)
                    .coerceIn(0, effectiveQueue.lastIndex)
                val posMs = obj["positionMs"]?.jsonPrimitive?.longOrNull ?: 0L
                val title = effectiveQueue[idx].title

                scope.launch(Dispatchers.Main) {
                    playerController.playTracks(effectiveQueue, idx)
                    if (posMs > 1200L) {
                        delay(350L)
                        playerController.seekTo(posMs)
                    }
                    _statusMessage.value = "Diputar dari Laptop · $title"
                }
            }
        }
    }

    private fun probeDirectHost(host: String, port: Int): DiscoveredLaptopHost? {
        return runCatching {
            val probeClient = shortClient.newBuilder()
                .connectTimeout(900, TimeUnit.MILLISECONDS)
                .readTimeout(1200, TimeUnit.MILLISECONDS)
                .build()
            val req = Request.Builder().url("http://$host:$port/api/sync/info").get().build()
            probeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string().orEmpty()
                DesktopSyncProtocol.parseDiscoveryResponse(raw, host)
            }
        }.getOrNull()
    }

    private fun scheduleReconnect() {
        val cfg = _pairedConfig.value ?: return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            val backoffMs = (1500L * (1 shl reconnectAttempt.coerceAtMost(4))).coerceAtMost(15_000L)
            reconnectAttempt++
            delay(backoffMs)
            if (_pairedConfig.value == cfg && !_isConnected.value) {
                connectWebSocket()
            }
        }
    }

    private fun loadSavedConfig(): PairedLaptopConfig? {
        val host = prefs.getString(KEY_HOST, null)?.takeIf { it.isNotBlank() } ?: return null
        val storedToken = prefs.getString(KEY_TOKEN, null)
        val token = SecretVault.decrypt(storedToken)?.takeIf { it.isNotBlank() } ?: return null
        if (storedToken != null && !SecretVault.isEncrypted(storedToken)) {
            prefs.edit().putString(KEY_TOKEN, SecretVault.encrypt(token)).apply()
        }
        val port = prefs.getInt(KEY_PORT, DesktopSyncProtocol.DEFAULT_HTTP_PORT)
        val name = prefs.getString(KEY_NAME, host) ?: host
        val pairedAt = prefs.getLong(KEY_PAIRED_AT, System.currentTimeMillis())
        return PairedLaptopConfig(host = host, port = port, token = token, deviceName = name, pairedAtMs = pairedAt)
    }

    private fun saveConfig(cfg: PairedLaptopConfig) {
        prefs.edit()
            .putString(KEY_HOST, cfg.host)
            .putInt(KEY_PORT, cfg.port)
            .putString(KEY_TOKEN, SecretVault.encrypt(cfg.token))
            .putString(KEY_NAME, cfg.deviceName)
            .putLong(KEY_PAIRED_AT, cfg.pairedAtMs)
            .apply()
    }

    private fun deviceLabel(): String {
        val brand = Build.BRAND.orEmpty().replaceFirstChar { it.uppercaseChar() }
        val model = Build.MODEL.orEmpty()
        return if (model.startsWith(brand, ignoreCase = true)) model else "$brand $model".trim()
    }

    private fun urlEncode(v: String): String =
        URLEncoder.encode(v, "UTF-8").replace("+", "%20")

    companion object {
        private const val PREFS_NAME = "lirava_desktop_sync"
        private const val KEY_HOST = "host"
        private const val KEY_PORT = "port"
        private const val KEY_TOKEN = "token"
        private const val KEY_NAME = "device_name"
        private const val KEY_PAIRED_AT = "paired_at_ms"
    }
}
