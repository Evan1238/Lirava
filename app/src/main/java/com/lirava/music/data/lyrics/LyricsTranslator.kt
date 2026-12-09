package com.lirava.music.data.lyrics

import android.content.Context
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

sealed interface TranslationResult {
    data class Translated(
        val lines: List<String>,
        val sourceLanguage: String,
    ) : TranslationResult

    data class SameLanguage(val language: String) : TranslationResult
    data object Unavailable : TranslationResult
}

/**
 * On-demand batched lyric translator producing 1:1 line-aligned translations
 * without installing offline ML models.
 */
class LyricsTranslator(
    context: Context,
    baseClient: OkHttpClient,
) {
    private val appContext = context.applicationContext
    private val http = baseClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }
    private val memoryCache = LruCache<String, TranslationResult.Translated>(16)
    private val diskDir = File(appContext.cacheDir, "lyrics_trans_v1").apply { mkdirs() }

    suspend fun translate(
        trackId: String,
        lines: List<LyricLine>,
        targetLanguageName: String,
    ): TranslationResult = withContext(Dispatchers.IO) {
        if (lines.isEmpty()) return@withContext TranslationResult.Unavailable
        val targetCode = languageCodeFor(targetLanguageName)

        val indexedSlots = lines.mapIndexedNotNull { idx, line ->
            if (line.isInstrumental || line.text.isBlank()) null else idx to line.text
        }
        if (indexedSlots.isEmpty()) return@withContext TranslationResult.Unavailable

        val cacheKey = cacheKeyFor(trackId, targetCode, indexedSlots.joinToString("\n") { it.second })
        memoryCache.get(cacheKey)?.let { return@withContext it }
        readDiskCache(cacheKey)?.let {
            memoryCache.put(cacheKey, it)
            return@withContext it
        }

        val translatedMap = HashMap<Int, String>(indexedSlots.size)
        var detectedLang: String? = null

        val batches = buildBatches(indexedSlots)
        for (batch in batches) {
            val joined = batch.joinToString("\n") { (idx, text) ->
                "${MARKER_START}${idx}${MARKER_END} $text"
            }
            val (translatedBody, srcLang) = requestTranslation(joined, targetCode)
                ?: return@withContext TranslationResult.Unavailable
            if (detectedLang == null && !srcLang.isNullOrBlank()) {
                detectedLang = srcLang
                if (normalizeLang(srcLang) == normalizeLang(targetCode)) {
                    return@withContext TranslationResult.SameLanguage(targetLanguageName)
                }
            }

            val parsedBatch = parseMarkedTranslation(translatedBody, batch.map { it.first })
                ?: return@withContext TranslationResult.Unavailable
            translatedMap.putAll(parsedBatch)
        }

        val aligned = lines.mapIndexed { idx, line ->
            if (line.isInstrumental || line.text.isBlank()) ""
            else translatedMap[idx].orEmpty()
        }

        val result = TranslationResult.Translated(
            lines = aligned,
            sourceLanguage = detectedLang ?: "auto",
        )
        memoryCache.put(cacheKey, result)
        writeDiskCache(cacheKey, result)
        result
    }

    private fun buildBatches(slots: List<Pair<Int, String>>): List<List<Pair<Int, String>>> {
        val batches = mutableListOf<List<Pair<Int, String>>>()
        var current = mutableListOf<Pair<Int, String>>()
        var charCount = 0
        for (item in slots) {
            val len = item.second.length + 12
            if (current.isNotEmpty() && charCount + len > MAX_BATCH_CHARS) {
                batches += current
                current = mutableListOf()
                charCount = 0
            }
            current += item
            charCount += len
        }
        if (current.isNotEmpty()) batches += current
        return batches
    }

    private fun requestTranslation(text: String, targetCode: String): Pair<String, String?>? = runCatching {
        val body = FormBody.Builder()
            .add("client", "gtx")
            .add("sl", "auto")
            .add("tl", targetCode)
            .add("dt", "t")
            .add("q", text)
            .build()

        val req = Request.Builder()
            .url(TRANSLATE_ENDPOINT)
            .post(body)
            .header("User-Agent", "Mozilla/5.0")
            .build()

        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val raw = resp.body.string()
            val root = json.parseToJsonElement(raw) as? JsonArray ?: return@use null
            val segments = root.getOrNull(0) as? JsonArray ?: return@use null
            val sb = StringBuilder()
            for (seg in segments) {
                val pair = seg as? JsonArray ?: continue
                val piece = (pair.getOrNull(0) as? JsonPrimitive)?.contentOrNull ?: continue
                sb.append(piece)
            }
            val srcLang = (root.getOrNull(2) as? JsonPrimitive)?.contentOrNull
            sb.toString() to srcLang
        }
    }.getOrNull()

    private fun parseMarkedTranslation(body: String, expectedIndices: List<Int>): Map<Int, String>? {
        val matches = MARKER_REGEX.findAll(body).toList()
        if (matches.size == expectedIndices.size) {
            val map = HashMap<Int, String>(expectedIndices.size)
            for (i in matches.indices) {
                val start = matches[i].range.last + 1
                val end = matches.getOrNull(i + 1)?.range?.first ?: body.length
                val chunk = body.substring(start, end).trim()
                map[expectedIndices[i]] = chunk
            }
            return map
        }

        // Fallback: line-count split when markers were stripped by translator
        val rawLines = body.lines().map { it.replace(MARKER_REGEX, "").trim() }.filter { it.isNotEmpty() }
        if (rawLines.size == expectedIndices.size) {
            return expectedIndices.zip(rawLines).toMap()
        }
        return null
    }

    private fun cacheKeyFor(trackId: String, targetCode: String, sourceJoined: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$trackId|$targetCode|$sourceJoined".toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun readDiskCache(key: String): TranslationResult.Translated? = runCatching {
        val file = File(diskDir, "$key.json")
        if (!file.isFile) return@runCatching null
        val obj = JSONObject(file.readText())
        val src = obj.optString("sourceLanguage", "auto")
        val arr = obj.getJSONArray("lines")
        val lines = List(arr.length()) { i -> arr.getString(i) }
        TranslationResult.Translated(lines = lines, sourceLanguage = src)
    }.getOrNull()

    private fun writeDiskCache(key: String, result: TranslationResult.Translated) {
        runCatching {
            val obj = JSONObject().apply {
                put("sourceLanguage", result.sourceLanguage)
                put("lines", JSONArray(result.lines))
            }
            File(diskDir, "$key.json").writeText(obj.toString())
        }
    }

    companion object {
        private const val TRANSLATE_ENDPOINT = "https://translate.googleapis.com/translate_a/single"
        private const val MAX_BATCH_CHARS = 3_200
        private const val MARKER_START = "\uE000"
        private const val MARKER_END = "\uE001"
        private val MARKER_REGEX = Regex("\\uE000[^\\uE000\\uE001]*[\\uE000\\uE001]")

        fun languageCodeFor(displayName: String): String = when (displayName.trim().lowercase()) {
            "indonesian", "bahasa indonesia", "id" -> "id"
            "english", "en" -> "en"
            "japanese", "ja" -> "ja"
            "korean", "ko" -> "ko"
            "spanish", "es" -> "es"
            "french", "fr" -> "fr"
            "german", "de" -> "de"
            else -> "id"
        }

        private fun normalizeLang(code: String): String = when (val lower = code.lowercase().substringBefore('-')) {
            "in" -> "id"
            "iw" -> "he"
            else -> lower
        }
    }
}
