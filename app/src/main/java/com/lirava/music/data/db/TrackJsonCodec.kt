package com.lirava.music.data.db

import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Pure-Kotlin JSON serialization helper for SQLite-backed track stores and portable backups.
 */
object TrackJsonCodec {
    private val compactJson = Json { ignoreUnknownKeys = true }

    fun toJsonElement(t: Track): JsonObject = buildJsonObject {
        put("id", t.id)
        put("title", t.title)
        put("artist", t.artist)
        put("album", t.album)
        put("albumId", t.albumId)
        put("durationMs", t.durationMs)
        put("contentUri", t.contentUri)
        t.artworkUri?.let { put("artworkUri", it) }
        t.mimeType?.let { put("mimeType", it) }
        t.bitrateKbps?.let { put("bitrateKbps", it) }
        t.sampleRateHz?.let { put("sampleRateHz", it) }
        t.bitDepth?.let { put("bitDepth", it) }
        put("channelCount", t.channelCount)
        put("folderName", t.folderName)
        put("dateAddedSec", t.dateAddedSec)
        put("source", t.source.name)
        t.genre?.let { put("genre", it) }
    }

    fun fromJsonObject(obj: JsonObject): Track? = runCatching {
        val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: return null
        val contentUri = obj["contentUri"]?.jsonPrimitive?.contentOrNull ?: return null
        val sourceName = obj["source"]?.jsonPrimitive?.contentOrNull ?: TrackSource.LOCAL.name
        val source = runCatching { TrackSource.valueOf(sourceName) }.getOrDefault(TrackSource.LOCAL)

        Track(
            id = id,
            title = title,
            artist = obj["artist"]?.jsonPrimitive?.contentOrNull ?: "Unknown Artist",
            album = obj["album"]?.jsonPrimitive?.contentOrNull ?: "Singles",
            albumId = obj["albumId"]?.jsonPrimitive?.longOrNull ?: 0L,
            durationMs = obj["durationMs"]?.jsonPrimitive?.longOrNull ?: 0L,
            contentUri = contentUri,
            artworkUri = obj["artworkUri"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
            mimeType = obj["mimeType"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
            bitrateKbps = obj["bitrateKbps"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 },
            sampleRateHz = obj["sampleRateHz"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 },
            bitDepth = obj["bitDepth"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 },
            channelCount = obj["channelCount"]?.jsonPrimitive?.intOrNull ?: 2,
            folderName = obj["folderName"]?.jsonPrimitive?.contentOrNull ?: "Music",
            dateAddedSec = obj["dateAddedSec"]?.jsonPrimitive?.longOrNull ?: 0L,
            source = source,
            genre = obj["genre"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
        )
    }.getOrNull()

    fun encode(t: Track): String = toJsonElement(t).toString()

    fun decode(raw: String): Track? = runCatching {
        val el = compactJson.parseToJsonElement(raw).jsonObject
        fromJsonObject(el)
    }.getOrNull()
}
