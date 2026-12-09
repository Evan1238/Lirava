package com.lirava.music.data.lyrics

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Pure-Kotlin multi-format lyrics parser supporting:
 * - Standard `[mm:ss.xx]` LRC and Enhanced LRC `<mm:ss.xx>word`
 * - Apple Music TTML (`<p>` + nested `<span>` syllable/word timing)
 * - LyricsPlus v2 JSON (`syllabus` + `element.singer` duet alignment)
 */
object LyricsParser {

    private val json = Json { ignoreUnknownKeys = true }

    private val TITLE_NOISE_REGEX = Regex(
        """\s*[\(\[](?:official\s*(?:music\s*)?(?:video|audio|lyric(?:s)?|visualizer|mv)|lyric(?:s)?\s*video|audio\s*only|hd|4k|hq|remastered(?:\s*\d{4})?|feat\.?[^\)\]]*|ft\.?[^\)\]]*)[\)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val TITLE_SUFFIX_PIPE_REGEX = Regex("""\s*\|\s*.*$""")
    private val ARTIST_TOPIC_REGEX = Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE)

    private val LRC_LINE_TAG = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]""")
    private val ENHANCED_WORD_TAG = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>([^<]+)""")

    private val TTML_P_REGEX = Regex("""<p\b([^>]*)>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val TTML_SPAN_REGEX = Regex("""<span\b([^>]*)>(.*?)</span>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val STRIP_TAGS_REGEX = Regex("""<[^>]+>""")

    fun cleanTrackTitle(raw: String): String {
        val noPipe = raw.replace(TITLE_SUFFIX_PIPE_REGEX, "")
        val noNoise = noPipe.replace(TITLE_NOISE_REGEX, "")
        return noNoise.trim().ifEmpty { raw.trim() }
    }

    fun cleanArtistName(raw: String): String {
        val cleaned = raw
            .replace(ARTIST_TOPIC_REGEX, "")
            .split(",", "&", "feat.", "ft.", ignoreCase = true)
            .firstOrNull()
            ?.trim()
        return cleaned?.takeIf { it.isNotBlank() } ?: raw.trim()
    }

    fun parseLrc(raw: String): List<LyricLine> {
        val parsed = mutableListOf<LyricLine>()
        for (rawLine in raw.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val tags = LRC_LINE_TAG.findAll(line).toList()
            if (tags.isEmpty()) continue

            val afterTags = line.substring(tags.last().range.last + 1).trim()
            val wordMatches = ENHANCED_WORD_TAG.findAll(afterTags).toList()

            for (tag in tags) {
                val lineStartMs = parseLrcTimestamp(tag)
                if (wordMatches.isNotEmpty()) {
                    val words = wordMatches.mapIndexedNotNull { idx, wm ->
                        val wStart = parseLrcTimestamp(wm)
                        val wText = wm.groupValues[4].trim()
                        if (wText.isEmpty()) return@mapIndexedNotNull null
                        val nextStart = wordMatches.getOrNull(idx + 1)?.let(::parseLrcTimestamp)
                            ?: (wStart + 550L)
                        LyricWord(
                            text = wText,
                            startMs = wStart,
                            endMs = nextStart.coerceAtLeast(wStart + 80L),
                        )
                    }
                    if (words.isNotEmpty()) {
                        val fullText = words.joinToString(" ") { it.text }
                        parsed += LyricLine(
                            startMs = minOf(lineStartMs, words.first().startMs),
                            endMs = words.last().endMs,
                            text = fullText,
                            words = words,
                        )
                    }
                } else {
                    val cleanText = afterTags.replace(STRIP_TAGS_REGEX, "").trim()
                    if (cleanText.isNotEmpty()) {
                        parsed += LyricLine(
                            startMs = lineStartMs,
                            endMs = lineStartMs + 3_500L,
                            text = cleanText,
                        )
                    }
                }
            }
        }
        return withInstrumentalInterludes(parsed.sortedBy { it.startMs })
    }

    fun parseTtml(xml: String): List<LyricLine> {
        val parsed = mutableListOf<LyricLine>()
        for (match in TTML_P_REGEX.findAll(xml)) {
            val attrs = match.groupValues[1]
            val body = match.groupValues[2]

            val pBegin = parseTtmlTime(extractXmlAttr(attrs, "begin")) ?: continue
            val pEnd = parseTtmlTime(extractXmlAttr(attrs, "end")) ?: (pBegin + 4_000L)
            val agent = extractXmlAttr(attrs, "ttm:agent") ?: extractXmlAttr(attrs, "agent")
            val isRight = agent?.equals("v2", ignoreCase = true) == true ||
                agent?.contains("2") == true

            val spanMatches = TTML_SPAN_REGEX.findAll(body).toList()
            val timedWords = mutableListOf<LyricWord>()

            for (sm in spanMatches) {
                val sAttrs = sm.groupValues[1]
                val role = extractXmlAttr(sAttrs, "ttm:role") ?: extractXmlAttr(sAttrs, "role")
                if (role.equals("x-bg", ignoreCase = true) || role.equals("x-translation", ignoreCase = true)) {
                    continue
                }
                val sBegin = parseTtmlTime(extractXmlAttr(sAttrs, "begin")) ?: continue
                val sEnd = parseTtmlTime(extractXmlAttr(sAttrs, "end")) ?: (sBegin + 450L)
                val rawSpanText = unescapeXml(sm.groupValues[2].replace(STRIP_TAGS_REGEX, ""))
                val cleaned = rawSpanText.trim()
                if (cleaned.isNotEmpty()) {
                    timedWords += LyricWord(
                        text = cleaned,
                        startMs = sBegin,
                        endMs = sEnd.coerceAtLeast(sBegin + 60L),
                    )
                }
            }

            if (timedWords.isNotEmpty()) {
                val lineText = timedWords.joinToString(" ") { it.text }
                parsed += LyricLine(
                    startMs = minOf(pBegin, timedWords.first().startMs),
                    endMs = maxOf(pEnd, timedWords.last().endMs),
                    text = lineText,
                    words = timedWords,
                    isRightAligned = isRight,
                )
            } else {
                val plain = unescapeXml(body.replace(STRIP_TAGS_REGEX, "")).trim()
                if (plain.isNotEmpty()) {
                    parsed += LyricLine(
                        startMs = pBegin,
                        endMs = pEnd.coerceAtLeast(pBegin + 400L),
                        text = plain,
                        isRightAligned = isRight,
                    )
                }
            }
        }
        return withInstrumentalInterludes(parsed.sortedBy { it.startMs })
    }

    fun parseLyricsPlusJson(raw: String): List<LyricLine> {
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
        val array = root["lyrics"] as? JsonArray ?: return emptyList()
        val parsed = mutableListOf<LyricLine>()

        for (entry in array) {
            val obj = entry as? JsonObject ?: continue
            val lineStart = (obj["time"] as? JsonPrimitive)?.longOrNull ?: continue
            val lineDuration = (obj["duration"] as? JsonPrimitive)?.longOrNull ?: 0L
            val elementObj = obj["element"] as? JsonObject
            val singer = (elementObj?.get("singer") as? JsonPrimitive)?.contentOrNull
            val isRight = singer != null && (singer.equals("v2", ignoreCase = true) || singer.contains("2"))

            val syllabus = obj["syllabus"] as? JsonArray
            val mergedWords = if (syllabus != null && syllabus.isNotEmpty()) {
                mergeSyllabus(syllabus)
            } else {
                emptyList()
            }

            if (mergedWords.isNotEmpty()) {
                val start = minOf(lineStart, mergedWords.first().startMs)
                val end = maxOf(
                    if (lineDuration > 0L) lineStart + lineDuration else 0L,
                    mergedWords.last().endMs,
                )
                parsed += LyricLine(
                    startMs = start,
                    endMs = end.coerceAtLeast(start + 300L),
                    text = mergedWords.joinToString(" ") { it.text },
                    words = mergedWords,
                    isRightAligned = isRight,
                )
            } else {
                val text = (obj["text"] as? JsonPrimitive)?.contentOrNull?.trim()
                if (!text.isNullOrEmpty()) {
                    val end = if (lineDuration > 0L) lineStart + lineDuration else lineStart + 3_500L
                    parsed += LyricLine(
                        startMs = lineStart,
                        endMs = end,
                        text = text,
                        isRightAligned = isRight,
                    )
                }
            }
        }
        return withInstrumentalInterludes(parsed.sortedBy { it.startMs })
    }

    fun parsePlainLines(raw: String): List<LyricLine> =
        raw.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { line ->
                LyricLine(startMs = -1L, endMs = -1L, text = line)
            }

    fun withInstrumentalInterludes(lines: List<LyricLine>): List<LyricLine> {
        if (lines.isEmpty()) return emptyList()
        val out = mutableListOf<LyricLine>()
        for (i in lines.indices) {
            val cur = lines[i]
            val next = lines.getOrNull(i + 1)
            val normalizedEnd = if (next != null && cur.endMs > next.startMs) {
                next.startMs.coerceAtLeast(cur.startMs + 200L)
            } else {
                cur.endMs.coerceAtLeast(cur.startMs + 400L)
            }
            val normalizedWords = if (cur.words.isEmpty()) {
                cur.words
            } else {
                cur.words.map { w ->
                    val wEnd = w.endMs.coerceIn(w.startMs + 60L, normalizedEnd.coerceAtLeast(w.startMs + 60L))
                    w.copy(endMs = wEnd)
                }
            }
            out += cur.copy(endMs = normalizedEnd, words = normalizedWords)

            if (next != null) {
                val gapStart = normalizedEnd
                val gapEnd = next.startMs
                if (gapEnd - gapStart >= INSTRUMENTAL_GAP_MS) {
                    out += LyricLine(
                        startMs = gapStart,
                        endMs = gapEnd,
                        text = "• • •",
                        isInstrumental = true,
                    )
                }
            }
        }
        return out
    }

    /**
     * Produces monotonic proportional word timings across a line-synced lyric so every synced
     * track renders smooth Apple Music Sing-style word progression when native syllables are absent.
     */
    fun estimateWordTimings(line: LyricLine, nextLineStartMs: Long? = null): List<LyricWord> {
        if (line.words.isNotEmpty()) return line.words
        if (line.isInstrumental || line.startMs < 0L || line.text.isBlank()) return emptyList()
        val tokens = line.text.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()

        val rawEnd = line.endMs.coerceAtLeast(line.startMs + 400L)
        val effectiveEnd = if (nextLineStartMs != null && nextLineStartMs > line.startMs + 200L) {
            minOf(rawEnd, nextLineStartMs)
        } else {
            rawEnd
        }.coerceAtLeast(line.startMs + tokens.size * 60L)

        val totalSpan = (effectiveEnd - line.startMs).coerceAtLeast(tokens.size * 60L)
        val weights = tokens.map { (it.length + 1).toLong() }
        val totalWeight = weights.sum().coerceAtLeast(1L)

        var cursor = line.startMs
        var accWeight = 0L
        return tokens.mapIndexed { idx, wordText ->
            accWeight += weights[idx]
            val targetEnd = if (idx == tokens.lastIndex) {
                effectiveEnd
            } else {
                line.startMs + (totalSpan * accWeight) / totalWeight
            }.coerceAtLeast(cursor + 50L)
            val wStart = cursor
            cursor = targetEnd
            LyricWord(
                text = wordText,
                startMs = wStart,
                endMs = targetEnd,
            )
        }
    }

    private fun mergeSyllabus(syllabus: JsonArray): List<LyricWord> {
        val words = mutableListOf<LyricWord>()
        val textBuf = StringBuilder()
        var wordStart = -1L
        var wordEnd = -1L

        fun flush() {
            val txt = textBuf.toString().trim()
            if (txt.isNotEmpty() && wordStart >= 0L) {
                words += LyricWord(
                    text = txt,
                    startMs = wordStart,
                    endMs = wordEnd.coerceAtLeast(wordStart + 60L),
                )
            }
            textBuf.clear()
            wordStart = -1L
            wordEnd = -1L
        }

        for (el in syllabus) {
            val sObj = el as? JsonObject ?: continue
            val rawText = (sObj["text"] as? JsonPrimitive)?.contentOrNull ?: continue
            val sTime = (sObj["time"] as? JsonPrimitive)?.longOrNull ?: continue
            val sDur = (sObj["duration"] as? JsonPrimitive)?.longOrNull ?: 300L
            val isPart = (sObj["isPart"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

            if (wordStart < 0L) wordStart = sTime
            textBuf.append(rawText)
            wordEnd = maxOf(wordEnd, sTime + sDur.coerceAtLeast(40L))

            val endsWithSpace = rawText.endsWith(" ")
            val explicitlyContinues = isPart == true
            if (endsWithSpace && !explicitlyContinues) {
                flush()
            } else if (isPart == false) {
                flush()
            }
        }
        flush()
        return words
    }

    private fun parseLrcTimestamp(match: MatchResult): Long {
        val min = match.groupValues[1].toLongOrNull() ?: 0L
        val sec = match.groupValues[2].toLongOrNull() ?: 0L
        val fracRaw = match.groupValues[3]
        val ms = when (fracRaw.length) {
            0 -> 0L
            1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
            2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
            else -> fracRaw.take(3).toLongOrNull() ?: 0L
        }
        return min * 60_000L + sec * 1_000L + ms
    }

    internal fun parseTtmlTime(raw: String?): Long? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (s.endsWith("s", ignoreCase = true) && !s.contains(":")) {
            val sec = s.dropLast(1).toDoubleOrNull() ?: return null
            return (sec * 1_000.0).toLong()
        }
        val parts = s.split(":")
        return when (parts.size) {
            1 -> {
                val sec = parts[0].toDoubleOrNull() ?: return null
                (sec * 1_000.0).toLong()
            }
            2 -> {
                val min = parts[0].toLongOrNull() ?: return null
                val sec = parts[1].toDoubleOrNull() ?: return null
                min * 60_000L + (sec * 1_000.0).toLong()
            }
            3 -> {
                val hr = parts[0].toLongOrNull() ?: return null
                val min = parts[1].toLongOrNull() ?: return null
                val sec = parts[2].toDoubleOrNull() ?: return null
                hr * 3_600_000L + min * 60_000L + (sec * 1_000.0).toLong()
            }
            else -> null
        }
    }

    private fun extractXmlAttr(attrs: String, name: String): String? {
        val regex = Regex("""\b$name\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        return regex.find(attrs)?.groupValues?.getOrNull(1)
    }

    private fun unescapeXml(raw: String): String =
        raw.replace("&amp;", "&")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")

    private const val INSTRUMENTAL_GAP_MS = 7_500L
}
