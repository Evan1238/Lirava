package com.lirava.music.data.ytmusic

import com.lirava.music.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * HTTP client for YouTube Music's `music.youtube.com/youtubei/v1` WEB_REMIX API.
 */
class YtMusicClient(
    val okHttpClient: OkHttpClient = defaultOkHttpClient(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var visitorData: String? = null

    @Volatile
    private var authCookie: String? = null

    fun setAuthCookie(cookie: String?) {
        authCookie = cookie?.trim()?.takeIf { it.isNotBlank() }
    }

    fun isAuthenticated(): Boolean = !authCookie.isNullOrBlank()

    suspend fun fetchLibraryPlaylists(): Result<List<YtItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val root = postYoutubei(
                endpoint = "browse",
                body = buildContextBody {
                    put("browseId", "FEmusic_liked_playlists")
                },
            )
            YtMusicParser.parseHomeOrExploreShelves(root)
                .flatMap { it.items }
                .filter { it.browseId != null && (it.kind == YtItemKind.PLAYLIST || it.browseId.startsWith("VL") || it.browseId.startsWith("PL")) }
                .distinctBy { it.browseId }
        }
    }

    suspend fun browseHome(): Result<List<YtShelf>> = withContext(Dispatchers.IO) {
        runCatching {
            val root = postYoutubei(
                endpoint = "browse",
                body = buildContextBody {
                    put("browseId", "FEmusic_home")
                },
            )
            YtMusicParser.parseHomeOrExploreShelves(root)
        }
    }

    suspend fun browseExplore(): Result<List<YtShelf>> = withContext(Dispatchers.IO) {
        runCatching {
            val root = postYoutubei(
                endpoint = "browse",
                body = buildContextBody {
                    put("browseId", "FEmusic_explore")
                },
            )
            YtMusicParser.parseHomeOrExploreShelves(root)
        }
    }

    suspend fun search(query: String, filter: YtSearchFilter = YtSearchFilter.ALL): Result<List<YtShelf>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val root = postYoutubei(
                    endpoint = "search",
                    body = buildContextBody {
                        put("query", query)
                        filter.params?.let { put("params", it) }
                    },
                )
                YtMusicParser.parseSearchShelves(root)
            }
        }

    suspend fun searchSuggestions(query: String): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            if (query.isBlank()) return@runCatching emptyList()
            val root = postYoutubei(
                endpoint = "music/get_search_suggestions",
                body = buildContextBody {
                    put("input", query)
                },
            )
            YtMusicParser.parseSearchSuggestions(root)
        }
    }

    suspend fun browseDetail(browseId: String): Result<YtCollectionDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedId = if (browseId.startsWith("PL")) "VL$browseId" else browseId
            val root = postYoutubei(
                endpoint = "browse",
                body = buildContextBody {
                    put("browseId", normalizedId)
                },
            )
            YtMusicParser.parseCollectionDetail(browseId, root)
        }
    }

    suspend fun getRadioQueue(videoId: String): Result<List<Track>> =
        getRadioCandidates(videoId).map { list -> list.map { it.track } }

    suspend fun getRadioCandidates(videoId: String): Result<List<YtMusicParser.YtRadioCandidate>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val root = postYoutubei(
                    endpoint = "next",
                    body = buildContextBody {
                        put("videoId", videoId)
                        put("playlistId", "RDAMVM$videoId")
                        put("enablePersistentPlaylistPanel", true)
                        put("isAudioOnly", true)
                        put("tunerSettingValue", "AUTOMIX_SETTING_NORMAL")
                        put("params", "wAEB")
                    },
                )
                val initial = YtMusicParser.parseRadioResponse(root)
                if (initial.candidates.size >= 6) {
                    return@runCatching initial.candidates.distinctBy { it.track.id }
                }

                val followUpRoot = when {
                    initial.automixPlaylistId != null -> postYoutubei(
                        endpoint = "next",
                        body = buildContextBody {
                            put("videoId", videoId)
                            put("playlistId", initial.automixPlaylistId)
                            put("enablePersistentPlaylistPanel", true)
                            put("isAudioOnly", true)
                            initial.automixParams?.let { put("params", it) }
                        },
                    )
                    initial.continuation != null -> postYoutubei(
                        endpoint = "next",
                        body = buildContextBody {
                            put("continuation", initial.continuation)
                            put("enablePersistentPlaylistPanel", true)
                            put("isAudioOnly", true)
                        },
                    )
                    else -> null
                }

                val followUpCandidates = followUpRoot
                    ?.let { YtMusicParser.parseRadioResponse(it).candidates }
                    .orEmpty()
                var combined = (initial.candidates + followUpCandidates).distinctBy { it.track.id }

                if (combined.size <= 1) {
                    val noParamsCandidates = runCatching {
                        val fallbackRoot = postYoutubei(
                            endpoint = "next",
                            body = buildContextBody {
                                put("videoId", videoId)
                                put("playlistId", "RDAMVM$videoId")
                                put("enablePersistentPlaylistPanel", true)
                                put("isAudioOnly", true)
                            },
                        )
                        YtMusicParser.parseRadioResponse(fallbackRoot).candidates
                    }.getOrDefault(emptyList())
                    combined = (combined + noParamsCandidates).distinctBy { it.track.id }
                }

                if (combined.size <= 1) {
                    val rdCandidates = runCatching {
                        val rdRoot = postYoutubei(
                            endpoint = "next",
                            body = buildContextBody {
                                put("videoId", videoId)
                                put("playlistId", "RD$videoId")
                                put("enablePersistentPlaylistPanel", true)
                                put("isAudioOnly", true)
                            },
                        )
                        YtMusicParser.parseRadioResponse(rdRoot).candidates
                    }.getOrDefault(emptyList())
                    combined = (combined + rdCandidates).distinctBy { it.track.id }
                }

                combined
            }
        }

    private fun postYoutubei(
        endpoint: String,
        body: JsonObject,
    ): JsonObject {
        val url = "$MUSIC_API_BASE/$endpoint?prettyPrint=false"
        val reqBuilder = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Origin", MUSIC_ORIGIN)
            .header("Referer", "$MUSIC_ORIGIN/")
            .header("User-Agent", WEB_USER_AGENT)
            .header("X-YouTube-Client-Name", WEB_REMIX_CLIENT_ID)
            .header("X-YouTube-Client-Version", WEB_REMIX_VERSION)

        visitorData?.let { reqBuilder.header("X-Goog-Visitor-Id", it) }
        authCookie?.let { rawCookie ->
            reqBuilder.header("Cookie", rawCookie)
            reqBuilder.header("X-Origin", MUSIC_ORIGIN)
            computeSapisidHash(rawCookie)?.let { hash ->
                reqBuilder.header("Authorization", "SAPISIDHASH $hash")
            }
        }

        okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body.string()
            if (!resp.isSuccessful) {
                throw IOException("InnerTube HTTP ${resp.code} on $endpoint")
            }
            val parsed = json.parseToJsonElement(raw).jsonObject
            extractVisitorData(parsed)?.let { visitorData = it }
            return parsed
        }
    }

    private fun extractVisitorData(root: JsonObject): String? {
        val ctx = root["responseContext"] as? JsonObject ?: return null
        val vd = (ctx["visitorData"] as? JsonPrimitive)?.contentOrNull
        return vd?.takeIf { it.isNotBlank() }
    }

    private fun buildContextBody(
        extra: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ): JsonObject {
        val locale = Locale.getDefault()
        val hl = locale.language.ifBlank { "en" }
        val gl = locale.country.ifBlank { "US" }
        return buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", WEB_REMIX_VERSION)
                    put("hl", hl)
                    put("gl", gl)
                    visitorData?.let { put("visitorData", it) }
                }
            }
            extra()
        }
    }

    companion object {
        private const val MUSIC_API_BASE = "https://music.youtube.com/youtubei/v1"
        private const val MUSIC_ORIGIN = "https://music.youtube.com"
        private const val WEB_REMIX_CLIENT_ID = "67"
        private const val WEB_REMIX_VERSION = "1.20260707.12.00"
        private const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()

        fun computeSapisidHash(
            cookieHeader: String,
            timestampSec: Long = System.currentTimeMillis() / 1000L,
            origin: String = MUSIC_ORIGIN,
        ): String? {
            val sapisid = cookieHeader.split(';')
                .asSequence()
                .map { it.trim() }
                .firstOrNull {
                    it.startsWith("SAPISID=") ||
                        it.startsWith("__Secure-3PAPISID=") ||
                        it.startsWith("__Secure-1PAPISID=")
                }
                ?.substringAfter('=')
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: return null
            val input = "$timestampSec $sapisid $origin"
            val sha1 = MessageDigest.getInstance("SHA-1")
                .digest(input.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            return "${timestampSec}_$sha1"
        }

        fun extractPlaylistIdFromUrl(url: String): String? {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return null
            val listMatch = Regex("""[?&]list=([A-Za-z0-9_-]+)""").find(trimmed)
            if (listMatch != null) return listMatch.groupValues[1]
            if ((trimmed.startsWith("PL") || trimmed.startsWith("VL") || trimmed.startsWith("OLAK5uy_")) &&
                !trimmed.contains(' ') && !trimmed.contains('/')
            ) {
                return trimmed
            }
            return null
        }
    }
}
