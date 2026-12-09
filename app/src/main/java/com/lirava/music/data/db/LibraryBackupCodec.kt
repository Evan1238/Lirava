package com.lirava.music.data.db

import com.lirava.music.model.Track
import com.lirava.music.model.UserPlaylist
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class BackupPayload(
    val favorites: List<Track>,
    val playlists: List<UserPlaylist>,
)

data class BackupImportResult(
    val favoritesImported: Int,
    val playlistsImported: Int,
)

/**
 * Pure-Kotlin versioned JSON encoder/decoder for portable Lirava library backups
 * (Favorites + Custom Playlists).
 */
object LibraryBackupCodec {
    private const val BACKUP_VERSION = 1
    private val prettyJson = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    fun encode(
        favorites: List<Track>,
        playlists: List<UserPlaylist>,
        exportedAtMs: Long = System.currentTimeMillis(),
    ): String {
        val root = buildJsonObject {
            put("app", "Lirava")
            put("version", BACKUP_VERSION)
            put("exportedAtMs", exportedAtMs)
            put(
                "favorites",
                buildJsonArray {
                    favorites.forEach { add(TrackJsonCodec.toJsonElement(it)) }
                },
            )
            put(
                "playlists",
                buildJsonArray {
                    playlists.forEach { pl ->
                        add(
                            buildJsonObject {
                                put("id", pl.id)
                                put("name", pl.name)
                                put("createdAtMs", pl.createdAtMs)
                                put(
                                    "tracks",
                                    buildJsonArray {
                                        pl.tracks.forEach { add(TrackJsonCodec.toJsonElement(it)) }
                                    },
                                )
                            },
                        )
                    }
                },
            )
        }
        return prettyJson.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), root)
    }

    fun decode(rawJson: String): BackupPayload? = runCatching {
        val root = prettyJson.parseToJsonElement(rawJson).jsonObject
        if (!root.containsKey("favorites") && !root.containsKey("playlists")) return null

        val favorites = mutableListOf<Track>()
        root["favorites"]?.jsonArray?.forEach { el ->
            TrackJsonCodec.fromJsonObject(el.jsonObject)?.let(favorites::add)
        }

        val playlists = mutableListOf<UserPlaylist>()
        root["playlists"]?.jsonArray?.forEach { el ->
            val obj = el.jsonObject
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@forEach
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: "Imported Playlist"
            val createdAtMs = obj["createdAtMs"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
            val tracks = mutableListOf<Track>()
            obj["tracks"]?.jsonArray?.forEach { trackEl ->
                TrackJsonCodec.fromJsonObject(trackEl.jsonObject)?.let(tracks::add)
            }
            playlists += UserPlaylist(
                id = id,
                name = name,
                tracks = tracks,
                createdAtMs = createdAtMs,
            )
        }

        BackupPayload(favorites = favorites, playlists = playlists)
    }.getOrNull()
}
