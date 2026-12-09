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
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin JioSaavn 320 kbps HD audio search & trending catalog client.
 * Uses DES-ECB media URL decryption (public static key `38346591`) without any API key.
 */
class JioSaavnClient(
    private val okHttpClient: OkHttpClient,
) {
    suspend fun searchSongs(query: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        val enc = URLEncoder.encode(clean, "UTF-8")
        val url =
            "https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&cc=in&includeMetaTags=1&n=$limit&p=1&q=$enc"
        val raw = executeGet(url) ?: return@withContext emptyList()
        parseSongsFromJson(raw)
    }

    suspend fun getTrendingSongs(limit: Int = 14): List<Track> = withContext(Dispatchers.IO) {
        val launchUrl =
            "https://www.jiosaavn.com/api.php?__call=webapi.getLaunchData&_format=json&_marker=0&api_version=4&ctx=web6dot0"
        val raw = executeGet(launchUrl)
        val trending = raw?.let { parseSongsFromJson(it) }.orEmpty()
        if (trending.isNotEmpty()) return@withContext trending.take(limit)
        searchSongs("Top Global Hits", limit)
    }

    suspend fun findStrictMatch(
        title: String,
        artist: String,
        durationMs: Long,
        preset: AudioQualityPreset,
    ): Track? {
        val cleanArtist = artist.takeUnless {
            it.equals("YouTube Music", ignoreCase = true) || it.equals("Unknown Artist", ignoreCase = true)
        }.orEmpty()
        val q = "$cleanArtist $title".trim()
        if (q.isEmpty()) return null
        val match = searchSongs(q, limit = 8).firstOrNull { cand ->
            StreamQualityRouter.isStrictTrackMatch(title, artist, durationMs, cand)
        } ?: return null
        val adaptedUrl = adaptStreamUrlForQuality(match.contentUri, preset)
        val adaptedBitrate = if (preset == AudioQualityPreset.HIGH_EFFICIENCY) 96 else 320
        return match.copy(contentUri = adaptedUrl, bitrateKbps = adaptedBitrate)
    }

    private fun executeGet(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36",
            )
            .header("Accept", "application/json, text/plain, */*")
            .get()
            .build()
        okHttpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@use null
            res.body.string()
        }
    }.getOrNull()

    companion object {
        private const val DES_KEY = "38346591"
        private val json = Json { ignoreUnknownKeys = true }

        fun adaptStreamUrlForQuality(url: String, preset: AudioQualityPreset): String {
            val suffix = if (preset == AudioQualityPreset.HIGH_EFFICIENCY) "_96.mp4" else "_320.mp4"
            return url
                .replace("_320.mp4", suffix)
                .replace("_160.mp4", suffix)
                .replace("_96.mp4", suffix)
        }

        fun decryptMediaUrl(encryptedBase64: String, prefer320Kbps: Boolean = true): String? = runCatching {
            val clean = encryptedBase64.trim()
            if (clean.isEmpty()) return@runCatching null
            val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
            val keySpec = SecretKeySpec(DES_KEY.toByteArray(Charsets.UTF_8), "DES")
            cipher.init(Cipher.DECRYPT_MODE, keySpec)
            val decodedBytes = Base64.getDecoder().decode(clean)
            val rawUrl = String(cipher.doFinal(decodedBytes), Charsets.UTF_8).trim()
            if (!rawUrl.contains(".mp4", ignoreCase = true) && !rawUrl.startsWith("http")) {
                return@runCatching null
            }
            val httpsUrl = rawUrl.replaceFirst("http://", "https://")
            if (prefer320Kbps) {
                httpsUrl
                    .replace("_96.mp4", "_320.mp4")
                    .replace("_160.mp4", "_320.mp4")
            } else {
                httpsUrl
            }
        }.getOrNull()

        fun parseSongsFromJson(rawJson: String): List<Track> = runCatching {
            val el = json.parseToJsonElement(rawJson.trim())
            val arr: JsonArray = when (el) {
                is JsonArray -> el
                is JsonObject -> {
                    el["results"] as? JsonArray
                        ?: el["list"] as? JsonArray
                        ?: el["new_trending"] as? JsonArray
                        ?: el["songs"] as? JsonArray
                        ?: el["data"] as? JsonArray
                        ?: JsonArray(emptyList())
                }
                else -> JsonArray(emptyList())
            }
            arr.mapNotNull { item ->
                val obj = item as? JsonObject ?: return@mapNotNull null
                val more = obj["more_info"] as? JsonObject
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val rawTitle = obj["song"]?.jsonPrimitive?.contentOrNull
                    ?: obj["title"]?.jsonPrimitive?.contentOrNull
                    ?: return@mapNotNull null
                val title = unescapeHtml(rawTitle).takeIf { it.isNotBlank() } ?: return@mapNotNull null

                val encUrl = obj["encrypted_media_url"]?.jsonPrimitive?.contentOrNull
                    ?: more?.get("encrypted_media_url")?.jsonPrimitive?.contentOrNull
                val streamUrl = encUrl?.let { decryptMediaUrl(it, prefer320Kbps = true) }
                    ?: obj["media_preview_url"]?.jsonPrimitive?.contentOrNull?.replaceFirst("http://", "https://")
                    ?: return@mapNotNull null

                val durSec = (obj["duration"]?.jsonPrimitive?.contentOrNull
                    ?: more?.get("duration")?.jsonPrimitive?.contentOrNull)?.toLongOrNull() ?: 0L
                val durationMs = durSec * 1000L
                if (durationMs in 1L..29_999L) return@mapNotNull null

                val primaryFromArtistMap = (more?.get("artistMap") as? JsonObject)
                    ?.get("primary_artists")?.let { it as? JsonArray }
                    ?.mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
                    ?.joinToString(", ")
                    ?.takeIf { it.isNotBlank() }

                val artist = unescapeHtml(
                    obj["primary_artists"]?.jsonPrimitive?.contentOrNull
                        ?: primaryFromArtistMap
                        ?: obj["singers"]?.jsonPrimitive?.contentOrNull
                        ?: obj["subtitle"]?.jsonPrimitive?.contentOrNull
                        ?: "JioSaavn Artist",
                )
                val album = unescapeHtml(
                    obj["album"]?.jsonPrimitive?.contentOrNull
                        ?: more?.get("album")?.jsonPrimitive?.contentOrNull
                        ?: "Singles",
                )
                val rawArt = obj["image"]?.jsonPrimitive?.contentOrNull
                val artworkUri = rawArt
                    ?.replace("-150x150.", "-500x500.")
                    ?.replace("-50x50.", "-500x500.")
                    ?.replace("150x150", "500x500")
                    ?.replaceFirst("http://", "https://")

                Track(
                    id = "jiosaavn:$id",
                    title = title,
                    artist = artist.ifBlank { "JioSaavn" },
                    album = album.ifBlank { "Singles" },
                    durationMs = durationMs,
                    contentUri = streamUrl,
                    artworkUri = artworkUri,
                    mimeType = "audio/mp4",
                    bitrateKbps = 320,
                    sampleRateHz = 44_100,
                    bitDepth = 16,
                    channelCount = 2,
                    folderName = "JioSaavn HD",
                    source = TrackSource.HIRES_ONLINE,
                )
            }
        }.getOrDefault(emptyList())

        private fun unescapeHtml(input: String): String = input
            .replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&#039;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .trim()
    }
}
