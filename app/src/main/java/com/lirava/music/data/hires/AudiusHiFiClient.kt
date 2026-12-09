package com.lirava.music.data.hires

import com.lirava.music.model.AudioQualityPreset
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.playback.StreamQualityRouter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

/**
 * Decentralized 320 kbps Audius Hi-Fi streaming client (zero API key required).
 */
class AudiusHiFiClient(
    private val okHttpClient: OkHttpClient,
) {
    suspend fun getTrendingTracks(limit: Int = 14): List<Track> = withContext(Dispatchers.IO) {
        for (host in DISCOVERY_HOSTS) {
            val url = "$host/v1/tracks/trending?app_name=Lirava&limit=$limit"
            val raw = executeGet(url) ?: continue
            val parsed = parseTracksJson(raw, host)
            if (parsed.isNotEmpty()) return@withContext parsed
        }
        emptyList()
    }

    suspend fun searchTracks(query: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        val enc = URLEncoder.encode(clean, "UTF-8")
        for (host in DISCOVERY_HOSTS) {
            val url = "$host/v1/tracks/search?query=$enc&app_name=Lirava&limit=$limit"
            val raw = executeGet(url) ?: continue
            val parsed = parseTracksJson(raw, host)
            if (parsed.isNotEmpty()) return@withContext parsed
        }
        emptyList()
    }

    suspend fun findStrictMatch(
        title: String,
        artist: String,
        durationMs: Long,
        preset: AudioQualityPreset,
    ): Track? = withContext(Dispatchers.IO) {
        val cleanArtist = artist.takeUnless {
            it.equals("YouTube Music", ignoreCase = true) || it.equals("Unknown Artist", ignoreCase = true)
        }.orEmpty()
        val q = "$cleanArtist $title".trim()
        if (q.isEmpty()) return@withContext null
        val wantLossless = preset == AudioQualityPreset.LOSSLESS || preset == AudioQualityPreset.HI_RES_LOSSLESS
        for (host in DISCOVERY_HOSTS) {
            val enc = URLEncoder.encode(q, "UTF-8")
            val raw = executeGet("$host/v1/tracks/search?query=$enc&app_name=Lirava&limit=8") ?: continue
            val match = parseTracksJson(raw, host, preferOriginalLossless = wantLossless).firstOrNull { cand ->
                StreamQualityRouter.isStrictTrackMatch(title, artist, durationMs, cand)
            }
            if (match != null) return@withContext match
        }
        null
    }

    private fun executeGet(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Lirava/1.1")
            .header("Accept", "application/json")
            .get()
            .build()
        okHttpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@use null
            res.body.string()
        }
    }.getOrNull()

    companion object {
        const val DEFAULT_HOST = "https://discoveryprovider.audius.co"
        private val DISCOVERY_HOSTS = listOf(
            "https://discoveryprovider.audius.co",
            "https://discoveryprovider2.audius.co",
        )
        private val json = Json { ignoreUnknownKeys = true }

        fun parseTracksJson(
            rawJson: String,
            hostBase: String = DEFAULT_HOST,
            preferOriginalLossless: Boolean = false,
        ): List<Track> = runCatching {
            val root = json.parseToJsonElement(rawJson.trim()) as? JsonObject ?: return@runCatching emptyList()
            val arr = root["data"] as? JsonArray ?: return@runCatching emptyList()
            val base = hostBase.trimEnd('/')
            arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val durSec = obj["duration"]?.jsonPrimitive?.intOrNull ?: 0
                val durationMs = durSec * 1000L
                if (durationMs in 1L..29_999L) return@mapNotNull null

                val artist = obj["user"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
                    ?.trim()?.takeIf { it.isNotBlank() } ?: "Audius Artist"
                val genre = obj["genre"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val artObj = obj["artwork"] as? JsonObject
                val artUrl = artObj?.get("1000x1000")?.jsonPrimitive?.contentOrNull
                    ?: artObj?.get("480x480")?.jsonPrimitive?.contentOrNull
                    ?: artObj?.get("150x150")?.jsonPrimitive?.contentOrNull

                val isDownloadable = obj["is_downloadable"]?.jsonPrimitive?.booleanOrNull == true
                val origName = obj["orig_filename"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
                val hasLosslessOriginal = isDownloadable &&
                    (origName.endsWith(".flac") || origName.endsWith(".wav") || origName.endsWith(".aiff"))
                val useLosslessDownload = preferOriginalLossless && hasLosslessOriginal
                val streamUri = if (useLosslessDownload) {
                    "$base/v1/tracks/$id/download?original=true&app_name=Lirava"
                } else {
                    "$base/v1/tracks/$id/stream?app_name=Lirava"
                }
                val mime = when {
                    useLosslessDownload && origName.endsWith(".wav") -> "audio/wav"
                    useLosslessDownload -> "audio/flac"
                    else -> "audio/mpeg"
                }

                Track(
                    id = "audius:$id",
                    title = title,
                    artist = artist,
                    album = genre ?: "Audius Hi-Fi",
                    durationMs = durationMs,
                    contentUri = streamUri,
                    artworkUri = artUrl,
                    mimeType = mime,
                    bitrateKbps = if (useLosslessDownload) 1411 else 320,
                    sampleRateHz = 48_000,
                    bitDepth = if (useLosslessDownload) 16 else null,
                    channelCount = 2,
                    folderName = "Audius Hi-Fi",
                    source = TrackSource.HIRES_ONLINE,
                    genre = genre,
                )
            }
        }.getOrDefault(emptyList())
    }
}
