package com.lirava.music.data.hires

import com.lirava.music.model.AudioQualityPreset
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pure-Kotlin OpenSubsonic / Navidrome / Hi-Res API client using salted MD5 auth (`v=1.16.1`)
 * and `format=raw` streaming URLs to preserve lossless 16/24-bit FLAC & Hi-Res PCM without transcoding.
 */
class OpenSubsonicClient(
    private val okHttpClient: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun ping(
        serverUrl: String,
        username: String,
        password: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeBaseUrl(serverUrl) ?: error("Invalid server URL")
            val auth = buildAuthQuery(username, password)
            val url = "$base/rest/ping.view?$auth"
            val raw = executeGet(url) ?: error("No response from server")
            val resp = json.parseToJsonElement(raw).jsonObject["subsonic-response"]?.jsonObject
                ?: error("Unexpected server response")
            val status = resp["status"]?.jsonPrimitive?.contentOrNull ?: "failed"
            if (status != "ok") {
                val errMsg = resp["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                error(errMsg ?: "Authentication failed")
            }
            val serverType = resp["type"]?.jsonPrimitive?.contentOrNull ?: "OpenSubsonic"
            val version = resp["serverVersion"]?.jsonPrimitive?.contentOrNull
                ?: resp["version"]?.jsonPrimitive?.contentOrNull
                ?: ""
            "Connected ($serverType $version)".trim()
        }
    }

    suspend fun searchSongs(
        serverUrl: String,
        username: String,
        password: String,
        query: String,
        limit: Int = 25,
    ): List<Track> = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(serverUrl) ?: return@withContext emptyList()
        val auth = buildAuthQuery(username, password)
        val httpUrl = "$base/rest/search3.view?$auth".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("query", query)
            ?.addQueryParameter("songCount", limit.toString())
            ?.addQueryParameter("albumCount", "0")
            ?.addQueryParameter("artistCount", "0")
            ?.build()
            ?: return@withContext emptyList()

        val raw = executeGet(httpUrl.toString()) ?: return@withContext emptyList()
        runCatching {
            val resp = json.parseToJsonElement(raw).jsonObject["subsonic-response"]?.jsonObject
                ?: return@withContext emptyList()
            val songs = resp["searchResult3"]?.jsonObject?.get("song")?.jsonArray
                ?: return@withContext emptyList()
            songs.mapNotNull { el ->
                parseSongJson(el.jsonObject, base, username, password)
            }
        }.getOrDefault(emptyList())
    }

    suspend fun getRandomSongs(
        serverUrl: String,
        username: String,
        password: String,
        size: Int = 16,
    ): List<Track> = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(serverUrl) ?: return@withContext emptyList()
        val auth = buildAuthQuery(username, password)
        val url = "$base/rest/getRandomSongs.view?$auth&size=$size"
        val raw = executeGet(url) ?: return@withContext emptyList()
        runCatching {
            val resp = json.parseToJsonElement(raw).jsonObject["subsonic-response"]?.jsonObject
                ?: return@withContext emptyList()
            val songs = resp["randomSongs"]?.jsonObject?.get("song")?.jsonArray
                ?: return@withContext emptyList()
            songs.mapNotNull { el ->
                parseSongJson(el.jsonObject, base, username, password)
            }
        }.getOrDefault(emptyList())
    }

    suspend fun findBestLosslessMatch(
        serverUrl: String,
        username: String,
        password: String,
        title: String,
        artist: String,
    ): Track? {
        val cleanTitle = title.replace(Regex("\\([^)]*\\)|\\[[^]]*]"), "").trim()
        val q = "$cleanTitle $artist".trim()
        if (q.isBlank()) return null
        val candidates = searchSongs(serverUrl, username, password, q, limit = 10)
        if (candidates.isEmpty()) return null
        val titleLower = cleanTitle.lowercase()
        val artistLower = artist.lowercase()
        return candidates
            .filter {
                it.title.lowercase().contains(titleLower) ||
                    titleLower.contains(it.title.lowercase())
            }
            .sortedWith(
                compareByDescending<Track> { it.isLosslessCodec }
                    .thenByDescending { it.sampleRateHz ?: 0 }
                    .thenByDescending { it.artist.lowercase().contains(artistLower.take(6)) },
            )
            .firstOrNull()
    }

    private fun executeGet(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Lirava/0.8")
            .get()
            .build()
        okHttpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@use null
            res.body?.string()
        }
    }.getOrNull()

    companion object {
        private val SALT_CHARS = "0123456789abcdef"

        fun adaptStreamUrlForQuality(url: String, preset: AudioQualityPreset): String {
            val httpUrl = url.toHttpUrlOrNull() ?: return url
            val builder = httpUrl.newBuilder()
                .removeAllQueryParameters("format")
                .removeAllQueryParameters("maxBitRate")
            when (preset) {
                AudioQualityPreset.HIGH_EFFICIENCY -> builder
                    .addQueryParameter("maxBitRate", "128")
                    .addQueryParameter("format", "mp3")
                AudioQualityPreset.HIGH_QUALITY -> builder
                    .addQueryParameter("maxBitRate", "320")
                    .addQueryParameter("format", "mp3")
                AudioQualityPreset.LOSSLESS,
                AudioQualityPreset.HI_RES_LOSSLESS -> builder
                    .addQueryParameter("format", "raw")
            }
            return builder.build().toString()
        }

        fun normalizeBaseUrl(raw: String): String? {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                trimmed
            } else {
                "https://$trimmed"
            }
            return withScheme.toHttpUrlOrNull()?.toString()?.trimEnd('/')
        }

        fun md5Hex(input: String): String {
            val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun generateSalt(length: Int = 8): String {
            val rnd = SecureRandom()
            return buildString(length) {
                repeat(length) { append(SALT_CHARS[rnd.nextInt(SALT_CHARS.length)]) }
            }
        }

        fun buildAuthQuery(
            username: String,
            password: String,
            saltOverride: String? = null,
        ): String {
            val salt = saltOverride ?: generateSalt()
            val token = md5Hex("$password$salt")
            val encUser = java.net.URLEncoder.encode(username, "UTF-8")
            return "u=$encUser&t=$token&s=$salt&v=1.16.1&c=Lirava&f=json"
        }

        fun parseSongJson(
            obj: JsonObject,
            normalizedBaseUrl: String,
            username: String,
            password: String,
            saltOverride: String? = null,
        ): Track? {
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
            val artist = obj["artist"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
            val album = obj["album"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "Singles"
            val durationSec = obj["duration"]?.jsonPrimitive?.intOrNull ?: 0
            val suffix = obj["suffix"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
            val contentType = obj["contentType"]?.jsonPrimitive?.contentOrNull
                ?: when (suffix) {
                    "flac" -> "audio/flac"
                    "alac", "m4a" -> "audio/mp4"
                    "wav" -> "audio/wav"
                    "opus" -> "audio/opus"
                    "mp3" -> "audio/mpeg"
                    else -> "audio/flac"
                }
            val bitRate = obj["bitRate"]?.jsonPrimitive?.intOrNull
            val samplingRate = obj["samplingRate"]?.jsonPrimitive?.intOrNull
            val bitDepth = obj["bitDepth"]?.jsonPrimitive?.intOrNull
            val channelCount = obj["channelCount"]?.jsonPrimitive?.intOrNull ?: 2
            val coverArtId = obj["coverArt"]?.jsonPrimitive?.contentOrNull

            val auth = buildAuthQuery(username, password, saltOverride)
            val encId = java.net.URLEncoder.encode(id, "UTF-8")
            val streamUrl = "$normalizedBaseUrl/rest/stream.view?$auth&id=$encId&format=raw"
            val artUrl = coverArtId?.takeIf { it.isNotBlank() }?.let { cid ->
                val encCover = java.net.URLEncoder.encode(cid, "UTF-8")
                "$normalizedBaseUrl/rest/getCoverArt.view?$auth&id=$encCover&size=600"
            }

            return Track(
                id = "os:$id",
                title = title,
                artist = artist,
                album = album,
                durationMs = durationSec * 1000L,
                contentUri = streamUrl,
                artworkUri = artUrl,
                mimeType = contentType,
                bitrateKbps = bitRate,
                sampleRateHz = samplingRate,
                bitDepth = bitDepth,
                channelCount = channelCount,
                folderName = "Hi-Res Server",
                source = TrackSource.HIRES_ONLINE,
            )
        }
    }
}
