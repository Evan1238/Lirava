package com.lirava.music.data.lyrics

import android.content.Context
import android.util.LruCache
import com.lirava.music.data.addons.AddonManager
import com.lirava.music.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * Multi-provider synced lyrics repository:
 * 1. LyricsPlus mirror race (word/syllable-synced)
 * 2. BetterLyrics (Apple Music TTML)
 * 3. LRCLIB (exact + fuzzy synced/plain LRC fallback)
 * Backed by in-memory LRU + disk cache and per-track timing offset storage.
 */
class LyricsRepository(
    context: Context,
    baseClient: OkHttpClient,
    private val addonManager: AddonManager? = null,
) {
    private val appContext = context.applicationContext
    private val http = baseClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }
    private val memoryCache = LruCache<String, LyricsDocument>(24)
    private val diskDir = File(appContext.cacheDir, "lyrics_cache_v1").apply { mkdirs() }
    private val offsetPrefs = appContext.getSharedPreferences("lirava_lyrics_offsets", Context.MODE_PRIVATE)
    private val lastGoodMirror = AtomicReference<String?>(null)

    fun getOffsetMs(trackId: String): Long =
        offsetPrefs.getLong(trackId, 0L).coerceIn(-3000L, 3000L)

    fun setOffsetMs(trackId: String, offsetMs: Long): Long {
        val clamped = offsetMs.coerceIn(-3000L, 3000L)
        offsetPrefs.edit().putLong(trackId, clamped).apply()
        return clamped
    }

    suspend fun fetchLyrics(track: Track, forceRefresh: Boolean = false): LyricsDocument? =
        withContext(Dispatchers.IO) {
            val cacheKey = cacheKeyFor(track)
            if (!forceRefresh) {
                memoryCache.get(cacheKey)?.let { return@withContext it }
                readDiskCache(cacheKey)?.let {
                    memoryCache.put(cacheKey, it)
                    return@withContext it
                }
            }

            val cleanTitle = LyricsParser.cleanTrackTitle(track.title)
            val cleanArtist = LyricsParser.cleanArtistName(track.artist)
            val cleanAlbum = track.album.takeUnless {
                it.isBlank() || it.equals("Singles", ignoreCase = true) || it.equals("YouTube Music", ignoreCase = true)
            }

            val doc = addonManager?.fetchAddonLyrics(cleanTitle, cleanArtist, cleanAlbum, track.durationMs)
                ?: fetchFromLyricsPlus(cleanTitle, cleanArtist, track.durationMs, cleanAlbum)
                ?: fetchFromBetterLyrics(cleanTitle, cleanArtist, track.durationMs, cleanAlbum)
                ?: fetchFromLrcLib(cleanTitle, cleanArtist, track.durationMs)
                ?: return@withContext null

            memoryCache.put(cacheKey, doc)
            writeDiskCache(cacheKey, doc)
            doc
        }

    private suspend fun fetchFromLyricsPlus(
        title: String,
        artist: String,
        durationMs: Long,
        album: String?,
    ): LyricsDocument? = coroutineScope {
        val orderedMirrors = lastGoodMirror.get()
            ?.let { listOf(it) + LYRICS_PLUS_MIRRORS.filterNot { m -> m == it } }
            ?: LYRICS_PLUS_MIRRORS

        val jobs = orderedMirrors.map { host ->
            host to async(Dispatchers.IO) {
                val url = "$host/v2/lyrics/get".toHttpUrl().newBuilder()
                    .addQueryParameter("title", title)
                    .addQueryParameter("artist", artist)
                    .apply {
                        val sec = durationMs / 1000L
                        if (sec > 0L) addQueryParameter("duration", sec.toString())
                        if (!album.isNullOrBlank()) addQueryParameter("album", album)
                    }
                    .build()
                val body = httpGet(url.toString()) ?: return@async null
                val lines = LyricsParser.parseLyricsPlusJson(body)
                lines.takeIf { it.isNotEmpty() }
            }
        }.toMutableList()

        try {
            while (jobs.isNotEmpty()) {
                val (host, lines) = select {
                    jobs.forEach { (h, d) -> d.onAwait { h to it } }
                }
                jobs.removeAll { it.first == host }
                if (!lines.isNullOrEmpty()) {
                    lastGoodMirror.set(host)
                    val kind = if (lines.any { it.words.isNotEmpty() }) {
                        LyricsSyncKind.WORD_SYNCED
                    } else {
                        LyricsSyncKind.LINE_SYNCED
                    }
                    return@coroutineScope LyricsDocument("LyricsPlus", kind, lines)
                }
            }
            null
        } catch (e: CancellationException) {
            throw e
        } finally {
            jobs.forEach { it.second.cancel() }
        }
    }

    private fun fetchFromBetterLyrics(
        title: String,
        artist: String,
        durationMs: Long,
        album: String?,
    ): LyricsDocument? {
        val url = BETTER_LYRICS_URL.toHttpUrl().newBuilder()
            .addQueryParameter("s", title)
            .addQueryParameter("a", artist)
            .apply {
                val sec = durationMs / 1000L
                if (sec > 0L) addQueryParameter("d", sec.toString())
                if (!album.isNullOrBlank()) addQueryParameter("al", album)
            }
            .build()
        val body = httpGet(url.toString()) ?: return null
        val obj = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        val ttml = (obj["ttml"] as? JsonPrimitive)?.contentOrNull
        if (!ttml.isNullOrBlank()) {
            val lines = LyricsParser.parseTtml(ttml)
            if (lines.isNotEmpty()) {
                val kind = if (lines.any { it.words.isNotEmpty() }) {
                    LyricsSyncKind.WORD_SYNCED
                } else {
                    LyricsSyncKind.LINE_SYNCED
                }
                return LyricsDocument("BetterLyrics", kind, lines)
            }
        }
        val lrc = (obj["lrc"] as? JsonPrimitive)?.contentOrNull
        if (!lrc.isNullOrBlank()) {
            val lines = LyricsParser.parseLrc(lrc)
            if (lines.isNotEmpty()) {
                val kind = if (lines.any { it.words.isNotEmpty() }) {
                    LyricsSyncKind.WORD_SYNCED
                } else {
                    LyricsSyncKind.LINE_SYNCED
                }
                return LyricsDocument("BetterLyrics", kind, lines)
            }
        }
        return null
    }

    private fun fetchFromLrcLib(
        title: String,
        artist: String,
        durationMs: Long,
    ): LyricsDocument? {
        val seconds = (durationMs / 1000L).toInt()
        val exactUrl = "$LRCLIB_BASE/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", artist)
            .apply { if (seconds > 0) addQueryParameter("duration", seconds.toString()) }
            .build()

        val exactBody = httpGet(exactUrl.toString())
        val exactObj = exactBody?.let {
            runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull()
        }
        if (exactObj != null) {
            parseLrcLibHit(exactObj)?.let { return it }
        }

        val searchUrl = "$LRCLIB_BASE/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", artist)
            .build()
        val searchBody = httpGet(searchUrl.toString()) ?: return null
        val hits = runCatching { json.parseToJsonElement(searchBody) as? JsonArray }.getOrNull()
            ?: return null

        val objs = hits.mapNotNull { it as? JsonObject }
        val syncedBest = objs
            .filter { !(it["syncedLyrics"] as? JsonPrimitive)?.contentOrNull.isNullOrBlank() }
            .minByOrNull {
                val d = (it["duration"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
                if (seconds > 0) abs(d - seconds) else 0.0
            }
        if (syncedBest != null) {
            parseLrcLibHit(syncedBest)?.let { return it }
        }

        val plainBest = objs.firstOrNull {
            !(it["plainLyrics"] as? JsonPrimitive)?.contentOrNull.isNullOrBlank()
        }
        return plainBest?.let(::parseLrcLibHit)
    }

    private fun parseLrcLibHit(obj: JsonObject): LyricsDocument? {
        val synced = (obj["syncedLyrics"] as? JsonPrimitive)?.contentOrNull
        if (!synced.isNullOrBlank()) {
            val lines = LyricsParser.parseLrc(synced)
            if (lines.isNotEmpty()) {
                val kind = if (lines.any { it.words.isNotEmpty() }) {
                    LyricsSyncKind.WORD_SYNCED
                } else {
                    LyricsSyncKind.LINE_SYNCED
                }
                return LyricsDocument("LRCLIB", kind, lines)
            }
        }
        val plain = (obj["plainLyrics"] as? JsonPrimitive)?.contentOrNull
        if (!plain.isNullOrBlank()) {
            val lines = LyricsParser.parsePlainLines(plain)
            if (lines.isNotEmpty()) {
                return LyricsDocument("LRCLIB", LyricsSyncKind.PLAIN, lines)
            }
        }
        return null
    }

    private fun httpGet(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            resp.body.string()
        }
    }.getOrNull()

    private fun cacheKeyFor(track: Track): String {
        val raw = "${track.id}|${LyricsParser.cleanTrackTitle(track.title)}|${LyricsParser.cleanArtistName(track.artist)}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun readDiskCache(key: String): LyricsDocument? = runCatching {
        val file = File(diskDir, "$key.json")
        if (!file.isFile) return@runCatching null
        val root = JSONObject(file.readText())
        val provider = root.getString("provider")
        val syncKind = LyricsSyncKind.valueOf(root.getString("syncKind"))
        val arr = root.getJSONArray("lines")
        val lines = buildList {
            for (i in 0 until arr.length()) {
                val lo = arr.getJSONObject(i)
                val wArr = lo.optJSONArray("words")
                val words = buildList {
                    if (wArr != null) {
                        for (j in 0 until wArr.length()) {
                            val wo = wArr.getJSONObject(j)
                            add(
                                LyricWord(
                                    text = wo.getString("text"),
                                    startMs = wo.getLong("startMs"),
                                    endMs = wo.getLong("endMs"),
                                ),
                            )
                        }
                    }
                }
                add(
                    LyricLine(
                        startMs = lo.getLong("startMs"),
                        endMs = lo.getLong("endMs"),
                        text = lo.getString("text"),
                        words = words,
                        isRightAligned = lo.optBoolean("isRightAligned", false),
                        isInstrumental = lo.optBoolean("isInstrumental", false),
                    ),
                )
            }
        }
        LyricsDocument(provider, syncKind, lines)
    }.getOrNull()

    private fun writeDiskCache(key: String, doc: LyricsDocument) {
        runCatching {
            val arr = JSONArray()
            for (line in doc.lines) {
                val lo = JSONObject().apply {
                    put("startMs", line.startMs)
                    put("endMs", line.endMs)
                    put("text", line.text)
                    put("isRightAligned", line.isRightAligned)
                    put("isInstrumental", line.isInstrumental)
                    if (line.words.isNotEmpty()) {
                        val wArr = JSONArray()
                        for (w in line.words) {
                            wArr.put(
                                JSONObject().apply {
                                    put("text", w.text)
                                    put("startMs", w.startMs)
                                    put("endMs", w.endMs)
                                },
                            )
                        }
                        put("words", wArr)
                    }
                }
                arr.put(lo)
            }
            val payload = JSONObject().apply {
                put("provider", doc.providerName)
                put("syncKind", doc.syncKind.name)
                put("lines", arr)
            }.toString()
            File(diskDir, "$key.json").writeText(payload)

            val files = diskDir.listFiles()?.sortedByDescending { it.lastModified() } ?: return@runCatching
            if (files.size > MAX_DISK_ENTRIES) {
                files.drop(MAX_DISK_ENTRIES).forEach { it.delete() }
            }
        }
    }

    companion object {
        private const val USER_AGENT = "Lirava/0.3.0 (Android)"
        private const val BETTER_LYRICS_URL = "https://lyrics-api.boidu.dev/getLyrics"
        private const val LRCLIB_BASE = "https://lrclib.net/api"
        private const val MAX_DISK_ENTRIES = 80
        private val LYRICS_PLUS_MIRRORS = listOf(
            "https://lyricsplus.prjktla.my.id",
            "https://lyricsplus.atomix.one",
            "https://lyricsplus.binimum.org",
            "https://lyricsplus.prjktla.workers.dev",
        )
    }
}
