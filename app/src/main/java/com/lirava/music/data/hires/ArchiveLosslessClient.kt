package com.lirava.music.data.hires

import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.playback.StreamQualityRouter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

data class ArchiveItemSummary(
    val identifier: String,
    val title: String,
    val creator: String,
)

/**
 * Pure-Kotlin Internet Archive public 16-bit & 24-bit Lossless FLAC catalog searcher.
 */
class ArchiveLosslessClient(
    private val okHttpClient: OkHttpClient,
) {
    suspend fun searchFlacTracks(query: String, limit: Int = 12): List<Track> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        val lucene = URLEncoder.encode("($clean) AND mediatype:audio AND format:Flac", "UTF-8")
        val searchUrl =
            "https://archive.org/advancedsearch.php?q=$lucene&fl[]=identifier,title,creator&rows=4&output=json"
        val rawSearch = executeGet(searchUrl) ?: return@withContext emptyList()
        val items = parseSearchIdentifiers(rawSearch).take(4)

        val tracks = mutableListOf<Track>()
        for (item in items) {
            if (tracks.size >= limit) break
            val metaUrl = "https://archive.org/metadata/${URLEncoder.encode(item.identifier, "UTF-8")}"
            val rawMeta = executeGet(metaUrl) ?: continue
            tracks += parseFlacFilesFromMetadata(
                identifier = item.identifier,
                fallbackTitle = item.title,
                fallbackArtist = item.creator,
                rawJson = rawMeta,
            ).take(4)
        }
        tracks.distinctBy { it.id }.take(limit)
    }

    suspend fun findStrictMatch(
        title: String,
        artist: String,
        durationMs: Long,
    ): Track? {
        val cleanArtist = artist.takeUnless {
            it.equals("YouTube Music", ignoreCase = true) || it.equals("Unknown Artist", ignoreCase = true)
        }.orEmpty()
        val q = "$cleanArtist $title".trim()
        if (q.isEmpty()) return null
        return searchFlacTracks(q, limit = 10)
            .filter { cand -> StreamQualityRouter.isStrictTrackMatch(title, artist, durationMs, cand) }
            .sortedWith(
                compareByDescending<Track> { it.bitDepth ?: 16 }
                    .thenByDescending { it.sampleRateHz ?: 44_100 },
            )
            .firstOrNull()
    }

    private fun executeGet(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Lirava/1.1")
            .get()
            .build()
        okHttpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@use null
            res.body.string()
        }
    }.getOrNull()

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parseSearchIdentifiers(rawJson: String): List<ArchiveItemSummary> = runCatching {
            val root = json.parseToJsonElement(rawJson.trim()) as? JsonObject ?: return@runCatching emptyList()
            val docs = (root["response"] as? JsonObject)?.get("docs") as? JsonArray
                ?: return@runCatching emptyList()
            docs.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj["identifier"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifEmpty { id }
                val creator = obj["creator"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifEmpty { "Archive FLAC" }
                ArchiveItemSummary(identifier = id, title = title, creator = creator)
            }
        }.getOrDefault(emptyList())

        fun parseFlacFilesFromMetadata(
            identifier: String,
            fallbackTitle: String,
            fallbackArtist: String,
            rawJson: String,
        ): List<Track> = runCatching {
            val root = json.parseToJsonElement(rawJson.trim()) as? JsonObject ?: return@runCatching emptyList()
            val files = root["files"] as? JsonArray ?: return@runCatching emptyList()
            val meta = root["metadata"] as? JsonObject
            val albumName = meta?.get("title")?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifEmpty { fallbackTitle }
            val defaultArtist = meta?.get("creator")?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifEmpty { fallbackArtist }
            val isHiResItem = albumName.contains("24bit", ignoreCase = true) ||
                albumName.contains("24-bit", ignoreCase = true) ||
                albumName.contains("96k", ignoreCase = true)

            files.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val fileName = obj["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                if (!fileName.endsWith(".flac", ignoreCase = true)) return@mapNotNull null

                val lengthSec = obj["length"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                val durationMs = ((lengthSec ?: 0.0) * 1000.0).toLong()
                if (durationMs in 1L..29_999L) return@mapNotNull null

                val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    ?: fileName.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ').trim()
                val artist = obj["artist"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    ?: obj["creator"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    ?: defaultArtist

                val encodedFile = fileName.split('/').joinToString("/") { seg ->
                    URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
                }
                val is24Bit = isHiResItem ||
                    fileName.contains("24bit", ignoreCase = true) ||
                    fileName.contains("24-bit", ignoreCase = true) ||
                    obj["format"]?.jsonPrimitive?.contentOrNull?.contains("24bit", ignoreCase = true) == true

                Track(
                    id = "archive:$identifier:${fileName.hashCode().toUInt()}",
                    title = title,
                    artist = artist,
                    album = albumName,
                    durationMs = durationMs,
                    contentUri = "https://archive.org/download/$identifier/$encodedFile",
                    artworkUri = "https://archive.org/services/img/$identifier",
                    mimeType = "audio/flac",
                    bitrateKbps = if (is24Bit) 2800 else 1024,
                    sampleRateHz = if (is24Bit) 96_000 else 44_100,
                    bitDepth = if (is24Bit) 24 else 16,
                    channelCount = 2,
                    folderName = "Archive FLAC",
                    source = TrackSource.HIRES_ONLINE,
                )
            }
        }.getOrDefault(emptyList())
    }
}
