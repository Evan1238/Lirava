package com.lirava.music.data.sync

import com.lirava.music.data.db.TrackJsonCodec
import com.lirava.music.model.Track
import com.lirava.music.model.UserPlaylist
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

enum class PlaylistExportFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
) {
    M3U8("M3U8", "m3u8", "audio/x-mpegurl"),
    JSON("JSON", "json", "application/json"),
    CSV("CSV", "csv", "text/csv"),
}

data class ImportedTrackEntry(
    val title: String,
    val artist: String,
    val album: String = "Singles",
    val durationMs: Long = 0L,
    val directUri: String? = null,
    val exactTrack: Track? = null,
)

data class ImportedPlaylistData(
    val name: String,
    val entries: List<ImportedTrackEntry>,
    val sourceLabel: String = "Imported File",
)

/**
 * Pure-Kotlin portable playlist encoder & universal importer supporting
 * `.m3u` / `.m3u8`, `.json`, `.csv`, and plain `"Artist - Title"` text files.
 */
object PlaylistTransferCodec {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    fun exportM3u8(playlist: UserPlaylist): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#PLAYLIST:${playlist.name}")
        playlist.tracks.forEach { tr ->
            val sec = (tr.durationMs / 1000L).coerceAtLeast(0L)
            appendLine("#EXTINF:$sec,${tr.artist} - ${tr.title}")
            appendLine(tr.contentUri)
        }
    }

    fun exportJson(playlist: UserPlaylist): String {
        val obj = buildJsonObject {
            put("format", "lirava_playlist_v1")
            put("name", playlist.name)
            put("createdAtMs", playlist.createdAtMs)
            put(
                "tracks",
                buildJsonArray {
                    playlist.tracks.forEach { tr ->
                        add(TrackJsonCodec.toJsonElement(tr))
                    }
                },
            )
        }
        return json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), obj)
    }

    fun exportCsv(playlist: UserPlaylist): String = buildString {
        appendLine("Title,Artist,Album,DurationMs,Codec,Source,URI")
        playlist.tracks.forEach { tr ->
            appendLine(
                listOf(
                    csvEscape(tr.title),
                    csvEscape(tr.artist),
                    csvEscape(tr.album),
                    tr.durationMs.toString(),
                    csvEscape(tr.codecLabel),
                    csvEscape(tr.source.label),
                    csvEscape(tr.contentUri),
                ).joinToString(","),
            )
        }
    }

    fun encode(playlist: UserPlaylist, format: PlaylistExportFormat): String = when (format) {
        PlaylistExportFormat.M3U8 -> exportM3u8(playlist)
        PlaylistExportFormat.JSON -> exportJson(playlist)
        PlaylistExportFormat.CSV -> exportCsv(playlist)
    }

    fun parseImportedFile(fileName: String?, content: String): ImportedPlaylistData? {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return null
        val fallbackName = fileName
            ?.substringBeforeLast('.')
            ?.replace('_', ' ')
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "Imported Playlist"

        // 1. JSON
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            parseJsonPlaylist(trimmed, fallbackName)?.let { return it }
        }

        // 2. M3U / M3U8
        if (trimmed.contains("#EXTM3U", ignoreCase = true) || trimmed.contains("#EXTINF:", ignoreCase = true)) {
            parseM3u(trimmed, fallbackName)?.let { return it }
        }

        // 3. CSV
        val lines = trimmed.lines().filter { it.isNotBlank() }
        if (lines.size >= 2 && lines.first().contains(",")) {
            val header = lines.first().lowercase()
            if (header.contains("title") || header.contains("track") || header.contains("artist")) {
                parseCsv(lines, fallbackName)?.let { return it }
            }
        }

        // 4. Plain text ("Artist - Title" per line)
        val plainEntries = lines.mapNotNull { line ->
            val clean = line.trim().removePrefix("- ").removePrefix("* ")
            if (clean.isEmpty() || clean.startsWith("#")) return@mapNotNull null
            val sepIdx = clean.indexOf(" - ")
            if (sepIdx > 0 && sepIdx + 3 < clean.length) {
                ImportedTrackEntry(
                    artist = clean.substring(0, sepIdx).trim(),
                    title = clean.substring(sepIdx + 3).trim(),
                )
            } else {
                ImportedTrackEntry(title = clean, artist = "")
            }
        }
        return if (plainEntries.isNotEmpty()) {
            ImportedPlaylistData(name = fallbackName, entries = plainEntries, sourceLabel = "Text List")
        } else {
            null
        }
    }

    private fun parseJsonPlaylist(raw: String, fallbackName: String): ImportedPlaylistData? = runCatching {
        val el = json.parseToJsonElement(raw)
        val (name, arr) = when (el) {
            is kotlinx.serialization.json.JsonObject -> {
                val n = el["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: fallbackName
                val tracks = el["tracks"]?.jsonArray ?: JsonArray(emptyList())
                n to tracks
            }
            is JsonArray -> fallbackName to el
            else -> return@runCatching null
        }
        val entries = arr.mapNotNull { item ->
            val obj = item.jsonObject
            val exact = TrackJsonCodec.fromJsonObject(obj)
            if (exact != null) {
                ImportedTrackEntry(
                    title = exact.title,
                    artist = exact.artist,
                    album = exact.album,
                    durationMs = exact.durationMs,
                    directUri = exact.contentUri,
                    exactTrack = exact,
                )
            } else {
                val t = obj["title"]?.jsonPrimitive?.contentOrNull ?: obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val a = obj["artist"]?.jsonPrimitive?.contentOrNull ?: "Unknown Artist"
                ImportedTrackEntry(title = t, artist = a)
            }
        }
        if (entries.isEmpty()) null else ImportedPlaylistData(name = name, entries = entries, sourceLabel = "JSON Playlist")
    }.getOrNull()

    private fun parseM3u(raw: String, fallbackName: String): ImportedPlaylistData? {
        var name = fallbackName
        var pendingTitle: String? = null
        var pendingArtist = ""
        var pendingDurationMs = 0L
        val entries = mutableListOf<ImportedTrackEntry>()

        for (rawLine in raw.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#PLAYLIST:", ignoreCase = true) -> {
                    val plName = line.substringAfter(':').trim()
                    if (plName.isNotBlank()) name = plName
                }
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val afterColon = line.substringAfter(':')
                    val commaIdx = afterColon.indexOf(',')
                    if (commaIdx >= 0) {
                        val sec = afterColon.substring(0, commaIdx).trim().toLongOrNull() ?: 0L
                        pendingDurationMs = (sec * 1000L).coerceAtLeast(0L)
                        val meta = afterColon.substring(commaIdx + 1).trim()
                        val dash = meta.indexOf(" - ")
                        if (dash > 0) {
                            pendingArtist = meta.substring(0, dash).trim()
                            pendingTitle = meta.substring(dash + 3).trim()
                        } else {
                            pendingArtist = "Unknown Artist"
                            pendingTitle = meta
                        }
                    }
                }
                !line.startsWith("#") -> {
                    val title = pendingTitle ?: line.substringAfterLast('/').substringBeforeLast('.').ifBlank { "Track" }
                    entries += ImportedTrackEntry(
                        title = title,
                        artist = pendingArtist.ifBlank { "Unknown Artist" },
                        durationMs = pendingDurationMs,
                        directUri = line,
                    )
                    pendingTitle = null
                    pendingArtist = ""
                    pendingDurationMs = 0L
                }
            }
        }
        return if (entries.isEmpty()) null else ImportedPlaylistData(name = name, entries = entries, sourceLabel = "M3U8 Playlist")
    }

    private fun parseCsv(lines: List<String>, fallbackName: String): ImportedPlaylistData? {
        val headers = splitCsvRow(lines.first()).map { it.trim().lowercase() }
        val titleCol = headers.indexOfFirst { it.contains("title") || it.contains("track") }.takeIf { it >= 0 } ?: 0
        val artistCol = headers.indexOfFirst { it.contains("artist") }.takeIf { it >= 0 } ?: 1
        val albumCol = headers.indexOfFirst { it.contains("album") }
        val uriCol = headers.indexOfFirst { it == "uri" || it == "url" }

        val entries = lines.drop(1).mapNotNull { row ->
            val cols = splitCsvRow(row)
            val title = cols.getOrNull(titleCol)?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val artist = cols.getOrNull(artistCol)?.trim().orEmpty().ifEmpty { "Unknown Artist" }
            val album = if (albumCol >= 0) cols.getOrNull(albumCol)?.trim().orEmpty().ifEmpty { "Singles" } else "Singles"
            val uri = if (uriCol >= 0) cols.getOrNull(uriCol)?.trim()?.takeIf { it.isNotBlank() } else null
            ImportedTrackEntry(title = title, artist = artist, album = album, directUri = uri)
        }
        return if (entries.isEmpty()) null else ImportedPlaylistData(name = fallbackName, entries = entries, sourceLabel = "CSV Playlist")
    }

    private fun csvEscape(raw: String): String {
        val escaped = raw.replace("\"", "\"\"")
        return "\"$escaped\""
    }

    private fun splitCsvRow(row: String): List<String> {
        val cols = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < row.length) {
            val ch = row[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < row.length && row[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    cols += sb.toString()
                    sb.clear()
                }
                else -> sb.append(ch)
            }
            i++
        }
        cols += sb.toString()
        return cols
    }
}
