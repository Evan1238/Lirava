package com.lirava.music.ui.poster

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.lirava.music.data.lyrics.LyricsDocument
import com.lirava.music.data.lyrics.LyricsRepository
import com.lirava.music.data.lyrics.LyricsSyncKind
import com.lirava.music.model.Track
import com.lirava.music.playback.StreamQualityRouter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class BestPartSource(val badge: String) {
    MOST_REPLAYED_CHORUS("Most Replayed · Chorus"),
    MOST_REPLAYED("Most Replayed"),
    AUDIO_CHORUS_SYNC("Chorus Drop"),
    AUDIO_ENERGY_PEAK("Peak Energy"),
    LYRICS_CHORUS("Chorus Lyric"),
    STRUCTURAL_FALLBACK("Auto Hook"),
}

data class HeatmapMarker(
    val startMs: Long,
    val durationMs: Long,
    val intensity: Float,
)

data class BestPartResult(
    val startMs: Long,
    val durationMs: Long,
    val source: BestPartSource,
    val confidence: Float,
    val previewLine: String? = null,
)

/**
 * Turbo song highlight ("Best Part") detector for Story Poster Studio.
 *
 * Combines 4 signal layers in fastest-first priority order:
 * 1. BitChord-style YouTube "Most Replayed" heatmap (`HEATSEEKER` / `macroMarkersListEntity`) + lyric snap (~200-350ms)
 * 2. Synced lyrics repeated-chorus phrase detection (0 audio download if already cached)
 * 3. Turbo stride-probed `MediaExtractor + MediaCodec` RMS energy & chorus drop analysis
 * 4. Structural ~29% fallback when network/lyrics/audio seek are unavailable
 */
object BestPartDetector {

    private const val PROBE_SAMPLE_POINTS = 16
    private const val MAX_PROBE_DOWNLOAD_BYTES = 4L * 1024L * 1024L
    private const val YOUTUBE_WEB_NEXT_URL = "https://www.youtube.com/youtubei/v1/next?prettyPrint=false"
    private const val YOUTUBE_WEB_CLIENT_VERSION = "2.20260707.00.00"
    private const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val cache = ConcurrentHashMap<String, BestPartResult>()
    private val heatmapCache = ConcurrentHashMap<String, List<HeatmapMarker>>()
    private val energyCache = ConcurrentHashMap<String, FloatArray>()

    suspend fun detectBestPart(
        context: Context,
        track: Track,
        clipDurationSec: Int,
        streamQualityRouter: StreamQualityRouter? = null,
        okHttpClient: OkHttpClient? = null,
        lyricsRepository: LyricsRepository? = null,
    ): BestPartResult = withContext(Dispatchers.IO) {
        val safeSec = clipDurationSec.coerceIn(5, PosterVideoExporter.MAX_CLIP_DURATION_SEC)
        val cacheKey = "${track.id}:$safeSec:${track.durationMs}"
        cache[cacheKey]?.let { return@withContext it }

        val ytVideoId = extractYouTubeVideoId(track.contentUri)
        val isLocal = isLocalContentUri(track.contentUri)
        val isPreview = track.contentUri.startsWith("preview://")

        val result = coroutineScope {
            val lyricsDeferred = async {
                runCatching { lyricsRepository?.fetchLyrics(track) }.getOrNull()
            }
            val heatmapDeferred = if (ytVideoId != null && okHttpClient != null) {
                async { fetchYouTubeMostReplayedHeatmap(ytVideoId, okHttpClient) }
            } else {
                null
            }

            // Tier 1: BitChord-style YouTube "Most Replayed" heatmap + quick synced-lyric snap
            if (heatmapDeferred != null) {
                val markers = heatmapDeferred.await()
                val heatmapPeak = findBestPartFromHeatmap(markers, safeSec, track.durationMs)
                if (heatmapPeak != null) {
                    val doc = withTimeoutOrNull(350L) { lyricsDeferred.await() }
                    return@coroutineScope snapBestPartWithLyrics(
                        base = heatmapPeak,
                        doc = doc,
                        trackDurationMs = track.durationMs,
                    )
                }
            }

            // Tier 2/3: Fast local RMS audio probe vs online lyric short-circuit + bounded stream probe
            val energy: FloatArray?
            val doc: LyricsDocument?

            if (isPreview) {
                doc = withTimeoutOrNull(900L) { lyricsDeferred.await() }
                energy = null
            } else if (isLocal) {
                val cachedEnergy = energyCache[track.id]
                val energyDeferred = if (cachedEnergy != null) null else async {
                    probeAudioEnergyPerSecond(
                        context = context,
                        track = track,
                        streamQualityRouter = streamQualityRouter,
                        okHttpClient = okHttpClient,
                    )?.also { energyCache[track.id] = it }
                }
                doc = withTimeoutOrNull(700L) { lyricsDeferred.await() }
                energy = cachedEnergy ?: energyDeferred?.await()
            } else {
                // Online stream without heatmap: check lyrics first so cached/fast LRC avoids downloading audio
                doc = withTimeoutOrNull(1_200L) { lyricsDeferred.await() }
                val earlyDurMs = track.durationMs.coerceAtLeast(180_000L)
                val earlyLyrics = detectChorusFromLyrics(doc, safeSec, earlyDurMs)
                if (earlyLyrics != null) {
                    return@coroutineScope earlyLyrics
                }
                energy = energyCache[track.id] ?: probeAudioEnergyPerSecond(
                    context = context,
                    track = track,
                    streamQualityRouter = streamQualityRouter,
                    okHttpClient = okHttpClient,
                )?.also { energyCache[track.id] = it }
            }

            val trackDurMs = track.durationMs.coerceAtLeast(
                if (energy != null && energy.isNotEmpty()) energy.size * 1000L else 180_000L,
            )
            val audioRes = energy?.let { findBestPartWindowMs(it, safeSec, trackDurMs) }
            val lyricsRes = detectChorusFromLyrics(doc, safeSec, trackDurMs)
            combineAudioAndLyricsBestPart(
                audioResult = audioRes,
                lyricsResult = lyricsRes,
                clipDurationSec = safeSec,
                trackDurationMs = trackDurMs,
            )
        }
        cache[cacheKey] = result
        result
    }

    private fun isLocalContentUri(rawUri: String): Boolean {
        val lower = rawUri.trim().lowercase()
        return lower.startsWith("file://") || lower.startsWith("content://") || lower.startsWith("/")
    }

    /**
     * Pure JVM-safe YouTube video ID extractor for `ytmusic://<id>` and `youtube.com` / `youtu.be` links.
     */
    fun extractYouTubeVideoId(contentUri: String): String? {
        val trimmed = contentUri.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("ytmusic://", ignoreCase = true)) {
            val id = trimmed.removePrefix("ytmusic://").trim('/').substringBefore('?').substringBefore('&')
            return id.takeIf { it.length in 6..24 }
        }
        val shortMatch = Regex("""youtu\.be/([A-Za-z0-9_-]{6,20})""").find(trimmed)
        if (shortMatch != null) return shortMatch.groupValues[1]
        val watchMatch = Regex("""[?&]v=([A-Za-z0-9_-]{6,20})""").find(trimmed)
        return watchMatch?.groupValues?.getOrNull(1)
    }

    /**
     * Parses YouTube `next` InnerTube payloads extracting listener replay density markers from both:
     * - Classic `heatMarkerRenderer` (`timeRangeStartMillis`, `markerDurationMillis`, `heatMarkerIntensityScoreNormalized`)
     * - Modern `macroMarkersListEntity` / `markersList` (`startMillis`, `durationMillis`, `intensityScoreNormalized`)
     */
    fun parseYouTubeHeatmapMarkers(rawJson: String): List<HeatmapMarker> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val byStartMs = LinkedHashMap<Long, HeatmapMarker>()

        fun putMarker(startMs: Long?, durMs: Long?, intensity: Float?) {
            if (startMs == null || startMs < 0L || intensity == null) return
            val clamped = intensity.coerceIn(0f, 1f)
            val existing = byStartMs[startMs]
            if (existing == null || clamped > existing.intensity) {
                byStartMs[startMs] = HeatmapMarker(
                    startMs = startMs,
                    durationMs = (durMs ?: 2_000L).coerceAtLeast(250L),
                    intensity = clamped,
                )
            }
        }

        fun walk(el: JsonElement) {
            when (el) {
                is JsonObject -> {
                    val classic = el["heatMarkerRenderer"] as? JsonObject
                    if (classic != null) {
                        putMarker(
                            startMs = readLongField(classic, "timeRangeStartMillis"),
                            durMs = readLongField(classic, "markerDurationMillis"),
                            intensity = readFloatField(classic, "heatMarkerIntensityScoreNormalized"),
                        )
                    }
                    val modernList = el["markersList"] as? JsonObject
                    if (modernList != null) {
                        val type = (modernList["markerType"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        if (type.isBlank() || type.contains("HEATMAP", ignoreCase = true)) {
                            val arr = modernList["markers"] as? JsonArray
                            arr?.forEach { item ->
                                val mo = item as? JsonObject ?: return@forEach
                                putMarker(
                                    startMs = readLongField(mo, "startMillis"),
                                    durMs = readLongField(mo, "durationMillis"),
                                    intensity = readFloatField(mo, "intensityScoreNormalized"),
                                )
                            }
                        }
                    }
                    el.values.forEach { walk(it) }
                }
                is JsonArray -> el.forEach { walk(it) }
                else -> Unit
            }
        }

        walk(root)
        return byStartMs.values.sortedBy { it.startMs }
    }

    private fun readLongField(obj: JsonObject, key: String): Long? {
        val prim = obj[key] as? JsonPrimitive ?: return null
        return prim.longOrNull ?: prim.contentOrNull?.toLongOrNull()
    }

    private fun readFloatField(obj: JsonObject, key: String): Float? {
        val prim = obj[key] as? JsonPrimitive ?: return null
        return prim.doubleOrNull?.toFloat() ?: prim.contentOrNull?.toFloatOrNull()
    }

    /**
     * BitChord-style "Most Replayed" peak selector over heatmap markers.
     * Filters out the artificial `0:00` intro replay artifact and captures the highest listener peak
     * with a 1.5s natural musical build-up lead-in.
     */
    fun findBestPartFromHeatmap(
        markers: List<HeatmapMarker>,
        clipDurationSec: Int,
        trackDurationMs: Long,
    ): BestPartResult? {
        if (markers.size < 4) return null
        val safeClipSec = clipDurationSec.coerceIn(5, PosterVideoExporter.MAX_CLIP_DURATION_SEC)
        val markerHorizonMs = markers.maxOf { it.startMs + it.durationMs.coerceAtLeast(1_000L) }
        val effectiveDurMs = maxOf(trackDurationMs, markerHorizonMs).coerceAtLeast(10_000L)
        val clipMs = minOf(safeClipSec * 1000L, effectiveDurMs)
        val maxStartMs = (effectiveDurMs - clipMs).coerceAtLeast(0L)

        // Exclude YouTube's synthetic 0:00 initial replay spike (introCutoff = max(8s, 8%))
        val introCutoffMs = if (effectiveDurMs >= 30_000L) maxOf(8_000L, (effectiveDurMs * 0.08).toLong()) else 0L
        val outroCutoffMs = (effectiveDurMs * 0.88).toLong().coerceAtLeast(introCutoffMs + 4_000L)
        val candidates = markers.filter { it.startMs in introCutoffMs..outroCutoffMs }
        if (candidates.isEmpty()) return null

        var bestCand = candidates.first()
        var bestScore = -1f
        var bestPeak = 0f

        for (cand in candidates) {
            val winStart = cand.startMs
            val winEnd = winStart + clipMs
            val inside = markers.filter { it.startMs in winStart..winEnd }
            val window = inside.ifEmpty { listOf(cand) }
            val peakMarker = window.maxBy { it.intensity }
            val peak = peakMarker.intensity
            val mean = (window.sumOf { it.intensity.toDouble() } / window.size.toDouble()).toFloat()
            val earlyBonus = if (peakMarker.startMs - winStart <= clipMs / 2L) 0.08f else 0f
            val score = peak * 0.62f + mean * 0.38f + earlyBonus
            if (score > bestScore) {
                bestScore = score
                bestCand = cand
                bestPeak = peak
            }
        }

        if (bestPeak < 0.45f) return null
        val startMs = (bestCand.startMs - 1_500L).coerceIn(0L, maxStartMs)
        return BestPartResult(
            startMs = startMs,
            durationMs = clipMs,
            source = BestPartSource.MOST_REPLAYED,
            confidence = (0.78f + bestPeak * 0.20f).coerceIn(0.75f, 0.98f),
        )
    }

    /**
     * Snaps a heatmap peak onto a nearby synced lyric entrance (`[-3.5s .. +2.5s]`) so the clip
     * starts cleanly on the vocal phrase without cutting a line mid-word.
     */
    fun snapBestPartWithLyrics(
        base: BestPartResult,
        doc: LyricsDocument?,
        trackDurationMs: Long,
    ): BestPartResult {
        if (doc == null || doc.syncKind == LyricsSyncKind.PLAIN || doc.lines.isEmpty()) return base
        val lines = doc.lines.filter { !it.isInstrumental && it.text.isNotBlank() && it.startMs >= 0L }
        if (lines.isEmpty()) return base

        val nearbyLine = lines
            .filter { it.startMs in (base.startMs - 3_500L)..(base.startMs + 2_500L) }
            .minByOrNull { abs(it.startMs - base.startMs) }
            ?: return base

        val maxStartMs = if (trackDurationMs > 0L) (trackDurationMs - base.durationMs).coerceAtLeast(0L) else Long.MAX_VALUE
        val snappedStart = nearbyLine.startMs.coerceIn(0L, maxStartMs)
        val upgradedSource = if (base.source == BestPartSource.MOST_REPLAYED) {
            BestPartSource.MOST_REPLAYED_CHORUS
        } else {
            BestPartSource.AUDIO_CHORUS_SYNC
        }
        return base.copy(
            startMs = snappedStart,
            source = upgradedSource,
            confidence = maxOf(base.confidence, 0.95f),
            previewLine = nearbyLine.text.trim(),
        )
    }

    private fun fetchYouTubeMostReplayedHeatmap(
        videoId: String,
        okHttpClient: OkHttpClient,
    ): List<HeatmapMarker> {
        heatmapCache[videoId]?.let { return it }
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB")
                    put("clientVersion", YOUTUBE_WEB_CLIENT_VERSION)
                    put("hl", "en")
                    put("gl", "US")
                }
            }
            put("videoId", videoId)
        }
        val fastClient = okHttpClient.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
        val req = Request.Builder()
            .url(YOUTUBE_WEB_NEXT_URL)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .header("User-Agent", WEB_UA)
            .header("Content-Type", "application/json")
            .header("Origin", "https://www.youtube.com")
            .build()
        val parsed = runCatching {
            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) emptyList() else parseYouTubeHeatmapMarkers(resp.body.string())
            }
        }.getOrDefault(emptyList())
        if (parsed.isNotEmpty()) {
            heatmapCache[videoId] = parsed
        }
        return parsed
    }

    /**
     * Pure scoring over a per-second RMS energy envelope `[0f..1f]`.
     * Rewards both sustained high energy AND sharp upward chorus/drop transitions while skipping
     * quiet intros/outros.
     */
    fun findBestPartWindowMs(
        energyPerSec: FloatArray,
        clipDurationSec: Int,
        trackDurationMs: Long,
    ): BestPartResult {
        val safeClipSec = clipDurationSec.coerceIn(5, PosterVideoExporter.MAX_CLIP_DURATION_SEC)
        val totalSec = energyPerSec.size
        val fallbackDurMs = if (trackDurationMs > 0L) {
            minOf(safeClipSec * 1000L, trackDurationMs.coerceAtLeast(1_000L))
        } else {
            safeClipSec * 1000L
        }
        if (totalSec <= 0) {
            return estimateStructuralChorusMs(trackDurationMs, safeClipSec)
        }

        val maxVal = energyPerSec.maxOrNull()?.coerceAtLeast(1e-5f) ?: 1f
        val norm = FloatArray(totalSec) { idx ->
            (energyPerSec[idx].coerceAtLeast(0f) / maxVal).coerceIn(0f, 1f)
        }

        val effectiveDurMs = if (trackDurationMs > 0L) trackDurationMs else totalSec * 1000L
        val maxStartSec = (totalSec - safeClipSec).coerceAtLeast(0)
        if (maxStartSec == 0) {
            return BestPartResult(
                startMs = 0L,
                durationMs = fallbackDurMs,
                source = BestPartSource.AUDIO_ENERGY_PEAK,
                confidence = 0.65f,
            )
        }

        val searchStart = (totalSec * 0.12).toInt().coerceIn(0, maxStartSec)
        val searchEnd = (totalSec * 0.84).toInt().coerceIn(searchStart, maxStartSec)

        var bestSec = searchStart
        var bestScore = -1f
        var bestEntryBoost = 0f

        for (s in searchStart..searchEnd) {
            val end = (s + safeClipSec).coerceAtMost(totalSec)
            var sum = 0f
            val count = (end - s).coerceAtLeast(1)
            for (k in s until end) {
                sum += norm[k]
            }
            val meanEnergy = sum / count.toFloat()

            // Positive onset delta: measures how sharply energy surges at `s` vs preceding bars
            val postEnd = (s + 4).coerceAtMost(totalSec)
            var postSum = 0f
            for (k in s until postEnd) postSum += norm[k]
            val postMean = postSum / (postEnd - s).coerceAtLeast(1).toFloat()

            val preStart = (s - 4).coerceAtLeast(0)
            var preSum = 0f
            val preCount = (s - preStart)
            val entryBoost = if (preCount > 0) {
                for (k in preStart until s) preSum += norm[k]
                (postMean - (preSum / preCount.toFloat())).coerceIn(0f, 1f)
            } else {
                0f
            }

            // Favor canonical chorus placement (20%..65% into the track) subtly on near-ties
            val posFrac = s.toFloat() / totalSec.toFloat().coerceAtLeast(1f)
            val positionWeight = when {
                posFrac in 0.20f..0.62f -> 1.12f
                posFrac in 0.14f..0.76f -> 1.04f
                else -> 0.94f
            }

            val score = (meanEnergy * 0.72f + entryBoost * 0.28f) * positionWeight
            if (score > bestScore) {
                bestScore = score
                bestSec = s
                bestEntryBoost = entryBoost
            }
        }

        // Pull back 1s on sharp drops so the hook captures the vocal/beat entrance cleanly
        val leadInSec = if (bestEntryBoost > 0.08f && bestSec > searchStart) bestSec - 1 else bestSec
        val maxStartMs = (effectiveDurMs - fallbackDurMs).coerceAtLeast(0L)
        val startMs = (leadInSec * 1000L).coerceIn(0L, maxStartMs)
        val confidence = (0.45f + bestScore.coerceIn(0f, 1f) * 0.50f).coerceIn(0.40f, 0.96f)

        return BestPartResult(
            startMs = startMs,
            durationMs = fallbackDurMs,
            source = BestPartSource.AUDIO_ENERGY_PEAK,
            confidence = confidence,
        )
    }

    /**
     * Detects the most prominent repeated chorus block in synced lyrics within `[10%..80%]`
     * of the track and returns its entrance timestamp.
     */
    fun detectChorusFromLyrics(
        doc: LyricsDocument?,
        clipDurationSec: Int,
        trackDurationMs: Long,
    ): BestPartResult? {
        if (doc == null || doc.syncKind == LyricsSyncKind.PLAIN) return null
        val lines = doc.lines.filter { !it.isInstrumental && it.text.isNotBlank() && it.startMs >= 0L }
        if (lines.size < 4) return null

        val effectiveDurMs = when {
            trackDurationMs > 0L -> trackDurationMs
            else -> (lines.last().endMs.coerceAtLeast(lines.last().startMs + 5_000L))
        }
        val safeClipMs = minOf(
            clipDurationSec.coerceIn(5, PosterVideoExporter.MAX_CLIP_DURATION_SEC) * 1000L,
            effectiveDurMs.coerceAtLeast(1_000L),
        )
        val maxStartMs = (effectiveDurMs - safeClipMs).coerceAtLeast(0L)

        fun normalize(text: String): String =
            text.lowercase()
                .replace(Regex("[^\\p{L}\\p{Nd}\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()

        val normalized = lines.map { normalize(it.text) }
        val phraseOccurrences = LinkedHashMap<String, MutableList<Int>>()
        for (i in 0 until normalized.size - 1) {
            val l1 = normalized[i]
            val l2 = normalized[i + 1]
            if (l1.length < 4 || l2.length < 4) continue
            val bigram = "$l1 | $l2"
            phraseOccurrences.getOrPut(bigram) { mutableListOf() }.add(i)
        }

        var bestLineIdx = -1
        var bestScore = -1f
        for ((key, indices) in phraseOccurrences) {
            if (indices.size < 2) continue
            for (idx in indices) {
                val startMs = lines[idx].startMs
                val frac = startMs.toFloat() / effectiveDurMs.toFloat().coerceAtLeast(1f)
                if (frac < 0.10f || frac > 0.80f) continue
                val posBonus = if (frac in 0.18f..0.60f) 1.5f else 0.7f
                val earlyChorusBonus = if (idx == indices.firstOrNull()) 0.6f else 0f
                val lenBonus = (key.length.coerceAtMost(80) / 80f) * 0.6f
                val score = indices.size * 2.0f + posBonus + earlyChorusBonus + lenBonus
                if (score > bestScore) {
                    bestScore = score
                    bestLineIdx = idx
                }
            }
        }

        if (bestLineIdx < 0) return null
        val chosen = lines[bestLineIdx]
        return BestPartResult(
            startMs = chosen.startMs.coerceIn(0L, maxStartMs),
            durationMs = safeClipMs,
            source = BestPartSource.LYRICS_CHORUS,
            confidence = 0.85f,
            previewLine = chosen.text.trim(),
        )
    }

    fun combineAudioAndLyricsBestPart(
        audioResult: BestPartResult?,
        lyricsResult: BestPartResult?,
        clipDurationSec: Int,
        trackDurationMs: Long,
    ): BestPartResult {
        if (audioResult != null && lyricsResult != null) {
            if (abs(audioResult.startMs - lyricsResult.startMs) <= 14_000L) {
                return lyricsResult.copy(
                    source = BestPartSource.AUDIO_CHORUS_SYNC,
                    confidence = maxOf(audioResult.confidence, lyricsResult.confidence, 0.92f),
                )
            }
            return if (audioResult.confidence >= 0.68f) {
                audioResult
            } else {
                lyricsResult
            }
        }
        if (audioResult != null) return audioResult
        if (lyricsResult != null) return lyricsResult
        return estimateStructuralChorusMs(trackDurationMs, clipDurationSec)
    }

    fun estimateStructuralChorusMs(
        trackDurationMs: Long,
        clipDurationSec: Int,
    ): BestPartResult {
        val safeClipSec = clipDurationSec.coerceIn(5, PosterVideoExporter.MAX_CLIP_DURATION_SEC)
        if (trackDurationMs <= 0L) {
            return BestPartResult(
                startMs = 0L,
                durationMs = safeClipSec * 1000L,
                source = BestPartSource.STRUCTURAL_FALLBACK,
                confidence = 0.35f,
            )
        }
        val clipMs = minOf(safeClipSec * 1000L, trackDurationMs.coerceAtLeast(1_000L))
        val maxStartMs = (trackDurationMs - clipMs).coerceAtLeast(0L)
        val estimatedStart = (trackDurationMs * 0.29).roundToInt().toLong().coerceIn(0L, maxStartMs)
        return BestPartResult(
            startMs = estimatedStart,
            durationMs = clipMs,
            source = BestPartSource.STRUCTURAL_FALLBACK,
            confidence = 0.35f,
        )
    }

    private suspend fun probeAudioEnergyPerSecond(
        context: Context,
        track: Track,
        streamQualityRouter: StreamQualityRouter?,
        okHttpClient: OkHttpClient?,
    ): FloatArray? {
        val rawUri = Uri.parse(track.contentUri)
        val resolved = runCatching {
            streamQualityRouter?.resolveForExportBlocking(rawUri, track)
        }.getOrNull()
        val effectiveUri = resolved?.uri ?: rawUri
        val headers = resolved?.headers.orEmpty()
        val scheme = effectiveUri.scheme?.lowercase().orEmpty()

        val probeDir = File(context.cacheDir, "best_part_probe").apply { mkdirs() }
        var tempDownloadFile: File? = null

        return try {
            val extractor = MediaExtractor()
            try {
                when (scheme) {
                    "file", "" -> extractor.setDataSource(effectiveUri.path ?: effectiveUri.toString())
                    "http", "https" -> {
                        val directOk = runCatching {
                            extractor.setDataSource(effectiveUri.toString(), headers)
                            true
                        }.getOrDefault(false)
                        if (!directOk) {
                            val client = okHttpClient ?: OkHttpClient()
                            val tmp = File(probeDir, "probe_${System.currentTimeMillis()}.dat")
                            tempDownloadFile = tmp
                            if (downloadProbeHead(client, effectiveUri, headers, tmp)) {
                                extractor.setDataSource(tmp.absolutePath)
                            } else {
                                return null
                            }
                        }
                    }
                    else -> extractor.setDataSource(context, effectiveUri, headers.ifEmpty { null })
                }
                strideProbeExtractorEnergy(extractor, track.durationMs)
            } finally {
                runCatching { extractor.release() }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        } finally {
            tempDownloadFile?.delete()
        }
    }

    private suspend fun downloadProbeHead(
        client: OkHttpClient,
        uri: Uri,
        headers: Map<String, String>,
        outFile: File,
    ): Boolean {
        val bounded = client.newBuilder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)
            .build()
        val req = Request.Builder().url(uri.toString()).get().apply {
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        val call = bounded.newCall(req)
        return try {
            call.execute().use { res ->
                if (!res.isSuccessful) return false
                val cType = res.header("Content-Type")?.lowercase().orEmpty()
                if (cType.contains("text/html") || cType.contains("mpegurl") || cType.contains("application/json")) {
                    return false
                }
                res.body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(16_384)
                        var copied = 0L
                        while (copied < MAX_PROBE_DOWNLOAD_BYTES) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            copied += n
                        }
                        output.flush()
                    }
                }
            }
            outFile.isFile && outFile.length() > 4_096L
        } catch (ce: CancellationException) {
            call.cancel()
            throw ce
        }
    }

    private suspend fun strideProbeExtractorEnergy(
        extractor: MediaExtractor,
        fallbackDurationMs: Long,
    ): FloatArray? {
        var audioTrack = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                audioTrack = i
                format = fmt
                break
            }
        }
        if (audioTrack < 0 || format == null) return null
        extractor.selectTrack(audioTrack)

        val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
        val fmtDurUs = runCatching { format.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
        val totalDurUs = maxOf(fmtDurUs, fallbackDurationMs.coerceAtLeast(0L) * 1000L)
        if (totalDurUs < 15_000_000L) return null

        val totalSec = (totalDurUs / 1_000_000L).toInt().coerceIn(15, 1800)
        val buckets = FloatArray(totalSec)
        val sampleSecs = IntArray(PROBE_SAMPLE_POINTS) { idx ->
            val frac = 0.10 + (0.76 * idx) / (PROBE_SAMPLE_POINTS - 1).coerceAtLeast(1)
            (totalSec * frac).toInt().coerceIn(0, totalSec - 1)
        }.distinct()
        val sampleRms = FloatArray(sampleSecs.size)

        val decoder = MediaCodec.createDecoderByType(mime)
        val bufInfo = MediaCodec.BufferInfo()
        var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
        try {
            decoder.configure(format, null, null, 0)
            decoder.start()

            sampleSecs.forEachIndexed { pointIdx, sec ->
                currentCoroutineContext().ensureActive()
                val seekUs = sec * 1_000_000L
                extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                runCatching { decoder.flush() }

                var decodedPackets = 0
                var fedPackets = 0
                var sumSquares = 0.0
                var sampleCount = 0L
                var idle = 0

                while (decodedPackets < 2 && idle < 28) {
                    idle++
                    if (fedPackets < 4) {
                        val inIdx = decoder.dequeueInputBuffer(2_000L)
                        if (inIdx >= 0) {
                            val inBuf = decoder.getInputBuffer(inIdx)
                            if (inBuf == null) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, 0)
                                continue
                            }
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                fedPackets = 4
                            } else {
                                val pts = extractor.sampleTime.coerceAtLeast(0L)
                                decoder.queueInputBuffer(inIdx, 0, size, pts, 0)
                                extractor.advance()
                                fedPackets++
                            }
                        }
                    }

                    val outIdx = decoder.dequeueOutputBuffer(bufInfo, 2_000L)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        pcmEncoding = runCatching {
                            decoder.outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }.getOrDefault(AudioFormat.ENCODING_PCM_16BIT)
                    } else if (outIdx >= 0) {
                        idle = 0
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && bufInfo.size > 0) {
                            val view = outBuf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                            view.position(bufInfo.offset)
                            view.limit((bufInfo.offset + bufInfo.size).coerceAtMost(outBuf.capacity()))
                            if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                while (view.remaining() >= 4) {
                                    val s = view.float.coerceIn(-1f, 1f).toDouble()
                                    sumSquares += s * s
                                    sampleCount++
                                    if (view.remaining() >= 4) view.position(view.position() + 4)
                                }
                            } else {
                                while (view.remaining() >= 2) {
                                    val s = (view.short.toDouble() / 32768.0).coerceIn(-1.0, 1.0)
                                    sumSquares += s * s
                                    sampleCount++
                                    if (view.remaining() >= 2) view.position(view.position() + 2)
                                }
                            }
                            decodedPackets++
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((bufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }

                sampleRms[pointIdx] = if (sampleCount > 0L) {
                    sqrt(sumSquares / sampleCount.toDouble()).toFloat()
                } else {
                    0f
                }
            }
        } finally {
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
        }

        if (sampleSecs.isEmpty()) return null
        for (idx in sampleSecs.indices) {
            val s0 = sampleSecs[idx]
            val r0 = sampleRms[idx]
            buckets[s0] = r0
            if (idx + 1 < sampleSecs.size) {
                val s1 = sampleSecs[idx + 1]
                val r1 = sampleRms[idx + 1]
                val span = (s1 - s0).coerceAtLeast(1)
                for (s in s0..s1) {
                    val t = (s - s0).toFloat() / span.toFloat()
                    buckets[s] = r0 + (r1 - r0) * t
                }
            }
        }
        return buckets
    }
}
