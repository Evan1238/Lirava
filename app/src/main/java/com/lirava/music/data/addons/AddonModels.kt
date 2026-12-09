package com.lirava.music.data.addons

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class AddonCategory(val label: String) {
    HIRES_AUDIO("Hi-Res Online"),
    PLAYBACK("Playback"),
    LYRICS("Lyrics"),
    SCROBBLE("Scrobble & Webhook"),
}

@Immutable
data class AddonManifest(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val category: AddonCategory,
    val isBuiltIn: Boolean = false,
    val enabled: Boolean = true,
    val config: Map<String, String> = emptyMap(),
)

/**
 * Pure-Kotlin JSON codec & validator for Lirava Add-on / Plugin manifests.
 */
object AddonManifestCodec {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    fun encode(manifest: AddonManifest): JsonObject = buildJsonObject {
        put("id", manifest.id)
        put("name", manifest.name)
        put("version", manifest.version)
        put("author", manifest.author)
        put("description", manifest.description)
        put("category", manifest.category.name)
        put("isBuiltIn", manifest.isBuiltIn)
        put("enabled", manifest.enabled)
        put(
            "config",
            buildJsonObject {
                manifest.config.forEach { (k, v) -> put(k, v) }
            },
        )
    }

    fun decode(rawJson: String): Result<AddonManifest> = runCatching {
        val obj = json.parseToJsonElement(rawJson.trim()).jsonObject
        fromJsonObject(obj) ?: error("Invalid add-on manifest JSON: missing required fields")
    }

    fun fromJsonObject(obj: JsonObject): AddonManifest? {
        val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val version = obj["version"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifEmpty { "1.0.0" }
        val author = obj["author"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifEmpty { "Community" }
        val description = obj["description"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val catName = obj["category"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val category = runCatching { AddonCategory.valueOf(catName.uppercase()) }
            .getOrDefault(AddonCategory.HIRES_AUDIO)
        val isBuiltIn = obj["isBuiltIn"]?.jsonPrimitive?.booleanOrNull ?: false
        val enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: true

        val configMap = LinkedHashMap<String, String>()
        obj["config"]?.jsonObject?.forEach { (k, v) ->
            val value = v.jsonPrimitive.contentOrNull.orEmpty()
            configMap[k] = value
        }

        validateConfigUrls(configMap)?.let { err ->
            throw IllegalArgumentException(err)
        }

        return AddonManifest(
            id = id,
            name = name,
            version = version,
            author = author,
            description = description,
            category = category,
            isBuiltIn = isBuiltIn,
            enabled = enabled,
            config = configMap,
        )
    }

    fun encodeList(list: List<AddonManifest>): String =
        buildJsonArray { list.forEach { add(encode(it)) } }.toString()

    fun decodeList(raw: String): List<AddonManifest> = runCatching {
        val arr: JsonArray = json.parseToJsonElement(raw).jsonArray
        arr.mapNotNull { runCatching { fromJsonObject(it.jsonObject) }.getOrNull() }
    }.getOrDefault(emptyList())

    private fun validateConfigUrls(config: Map<String, String>): String? {
        val urlKeys = listOf("serverUrl", "webhookUrl", "searchUrl", "lyricsUrl", "streamUrl")
        for (key in urlKeys) {
            val raw = config[key]?.trim().orEmpty()
            if (raw.isEmpty()) continue
            val sample = raw.replace("{query}", "test")
                .replace("{title}", "test")
                .replace("{artist}", "test")
                .replace("{album}", "test")
                .replace("{durationSec}", "180")
            val ok = (sample.startsWith("http://", true) || sample.startsWith("https://", true)) &&
                sample.toHttpUrlOrNull() != null
            if (!ok) return "Invalid URL in config.$key"
        }
        return null
    }
}

object BuiltInAddons {
    const val ID_JIOSAAVN = "hires-jiosaavn"
    const val ID_AUDIUS = "hires-audius"
    const val ID_ARCHIVE_FLAC = "hires-archive-flac"
    const val ID_OPENSUBSONIC = "hires-opensubsonic"
    const val ID_HIRES_RADIO = "hires-lossless-radio"
    const val ID_SPONSORBLOCK = "sponsorblock-music"
    const val ID_LISTENBRAINZ = "listenbrainz-scrobbler"
    const val ID_WEBHOOK = "custom-webhook"

    val defaults: List<AddonManifest> = listOf(
        AddonManifest(
            id = ID_JIOSAAVN,
            name = "JioSaavn HD (320 kbps)",
            version = "1.1.0",
            author = "Lirava Core",
            description = "Browse trending tracks and search full 320 kbps HD songs with album art — ready to stream with zero API key.",
            category = AddonCategory.HIRES_AUDIO,
            isBuiltIn = true,
            enabled = true,
            config = mapOf("prefer320Kbps" to "true"),
        ),
        AddonManifest(
            id = ID_AUDIUS,
            name = "Audius Hi-Fi (320 kbps)",
            version = "1.1.0",
            author = "Lirava Core",
            description = "Decentralized independent music catalog streaming 320 kbps tracks & charts directly with cover art.",
            category = AddonCategory.HIRES_AUDIO,
            isBuiltIn = true,
            enabled = true,
            config = emptyMap(),
        ),
        AddonManifest(
            id = ID_ARCHIVE_FLAC,
            name = "Internet Archive Lossless FLAC",
            version = "1.1.0",
            author = "Lirava Core",
            description = "Search authentic 16-bit & 24-bit/96 kHz DRM-free FLAC live sessions and audiophile recordings.",
            category = AddonCategory.HIRES_AUDIO,
            isBuiltIn = true,
            enabled = true,
            config = emptyMap(),
        ),
        AddonManifest(
            id = ID_OPENSUBSONIC,
            name = "OpenSubsonic / Navidrome Hi-Res",
            version = "1.0.0",
            author = "Lirava Core",
            description = "Connect your Navidrome, Subsonic, Airsonic, or Hi-Fi FLAC bridge server to search & stream raw 24-bit FLAC online.",
            category = AddonCategory.HIRES_AUDIO,
            isBuiltIn = true,
            enabled = false,
            config = mapOf(
                "serverUrl" to "",
                "username" to "",
                "password" to "",
                "autoUpgradeYt" to "true",
            ),
        ),
        AddonManifest(
            id = ID_HIRES_RADIO,
            name = "Hi-Res Lossless Radio Pack",
            version = "1.0.0",
            author = "Lirava Core",
            description = "Optional continuous 16-bit & 24-bit/192 kHz online ambient, jazz, and eclectic FLAC radio stations.",
            category = AddonCategory.HIRES_AUDIO,
            isBuiltIn = true,
            enabled = false,
            config = emptyMap(),
        ),
        AddonManifest(
            id = ID_SPONSORBLOCK,
            name = "SponsorBlock Music Skipper",
            version = "1.0.0",
            author = "Lirava Core",
            description = "Automatically skips non-music intros, outros, and off-topic segments on YouTube Music videos via SponsorBlock API.",
            category = AddonCategory.PLAYBACK,
            isBuiltIn = true,
            enabled = true,
            config = emptyMap(),
        ),
        AddonManifest(
            id = ID_LISTENBRAINZ,
            name = "ListenBrainz Scrobbler",
            version = "1.0.0",
            author = "Lirava Core",
            description = "Submits real-time Playing Now updates to your ListenBrainz profile as you listen.",
            category = AddonCategory.SCROBBLE,
            isBuiltIn = true,
            enabled = false,
            config = mapOf("userToken" to ""),
        ),
        AddonManifest(
            id = ID_WEBHOOK,
            name = "Now Playing Webhook Bridge",
            version = "1.0.0",
            author = "Lirava Core",
            description = "Sends track JSON metadata (title, artist, album, codec, sampleRateHz) to a Discord, OBS, or home-server webhook.",
            category = AddonCategory.SCROBBLE,
            isBuiltIn = true,
            enabled = false,
            config = mapOf("webhookUrl" to "", "authHeader" to ""),
        ),
    )

    val SAMPLE_HIRES_JSON = """
        {
          "id": "custom-hires-endpoint",
          "name": "Custom FLAC Catalog Bridge",
          "version": "1.0.0",
          "author": "User Plugin",
          "description": "Queries an external REST JSON endpoint returning {tracks:[{id,title,artist,album,streamUrl,artworkUrl,mimeType,sampleRateHz,bitDepth}]}",
          "category": "HIRES_AUDIO",
          "enabled": true,
          "config": {
            "searchUrl": "https://example.com/api/search?q={query}"
          }
        }
    """.trimIndent()

    val SAMPLE_LYRICS_JSON = """
        {
          "id": "custom-lyrics-provider",
          "name": "Custom LRC Lyrics Add-on",
          "version": "1.0.0",
          "author": "User Plugin",
          "description": "Fetches synced LRC or JSON lyrics using {title} and {artist} placeholders.",
          "category": "LYRICS",
          "enabled": true,
          "config": {
            "lyricsUrl": "https://lrclib.net/api/get?track_name={title}&artist_name={artist}"
          }
        }
    """.trimIndent()
}
