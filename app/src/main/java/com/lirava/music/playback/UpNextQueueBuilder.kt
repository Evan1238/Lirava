package com.lirava.music.playback

import com.lirava.music.data.ytmusic.YtMusicParser
import com.lirava.music.model.Track
import java.util.Locale

/**
 * BitChord-style AutoPlay radio queue filter & deduplicator:
 * - Drops music-video duplicates when studio audio cuts exist
 * - Deduplicates identical recordings across different YouTube IDs & reordered artist credits
 * - Caps tracks per artist (`SEED_ARTIST_LIMIT = 4`, `PER_ARTIST_LIMIT = 2`) for balanced flow
 */
object UpNextQueueBuilder {

    const val MAX_QUEUED_AUTOPLAY = 10
    const val PER_ARTIST_LIMIT = 2
    const val SEED_ARTIST_LIMIT = 4

    fun autoplayNeedsRefresh(
        enabled: Boolean,
        repeatAll: Boolean,
        currentIndex: Int,
        queueSize: Int,
        remainingUpcoming: Int,
    ): Boolean = enabled &&
        !repeatAll &&
        currentIndex >= 0 &&
        queueSize > 0 &&
        remainingUpcoming <= 2

    fun computeUserQueueInsertIndex(
        queue: List<Track>,
        currentIndex: Int,
        autoplayTrackIds: Set<String>,
    ): Int {
        if (queue.isEmpty()) return 0
        val startIdx = (currentIndex + 1).coerceAtLeast(0)
        for (idx in startIdx until queue.size) {
            if (queue[idx].id in autoplayTrackIds) {
                return idx
            }
        }
        return queue.size
    }

    fun extend(
        existing: List<Track>,
        candidates: List<YtMusicParser.YtRadioCandidate>,
        limit: Int = MAX_QUEUED_AUTOPLAY,
    ): List<Track> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()

        val taken = existing.toMutableList()
        val perArtist = HashMap<String, Int>()
        val seedTrack = existing.lastOrNull()
        val seedArtists = seedTrack?.artist?.let(::artistSet).orEmpty()
        val out = ArrayList<Track>(limit)

        val songsOnly = candidates.filterNot { it.isVideo }
        val ordered = songsOnly.ifEmpty { candidates }

        for (candidate in ordered) {
            if (out.size >= limit) break
            val tr = candidate.track
            if (isUnwantedAutoplayVariant(tr, seedTrack)) continue
            if (taken.any { isSameRecording(it, tr) || SmartQueueEngine.isSameSongTitle(it.title, tr.title) }) continue

            val artists = artistSet(tr.artist)
            val key = artists.minOrNull()
            if (key != null) {
                val cap = if (artists.any { it in seedArtists }) SEED_ARTIST_LIMIT else PER_ARTIST_LIMIT
                val played = perArtist[key] ?: 0
                if (played >= cap) continue
                perArtist[key] = played + 1
            }

            taken += tr
            out += tr
        }
        return out
    }

    fun isUnwantedAutoplayVariant(candidate: Track, seed: Track?): Boolean {
        if (candidate.durationMs in 1L..44_999L) return true
        val candLow = "${candidate.title} ${candidate.album}".lowercase(Locale.ROOT)
        val seedLow = seed?.let { "${it.title} ${it.album}".lowercase(Locale.ROOT) }.orEmpty()
        return UNWANTED_TAGS.any { tag ->
            candLow.contains(tag) && !seedLow.contains(tag)
        }
    }

    fun isSameRecording(a: Track, b: Track): Boolean {
        if (a.id == b.id) return true
        val normA = normalisedTitle(a.title)
        val normB = normalisedTitle(b.title)
        if (normA.isEmpty() || normA != normB) return false

        val left = artistSet(a.artist)
        val right = artistSet(b.artist)
        return left.isEmpty() || right.isEmpty() || left.any { it in right }
    }

    fun normalisedTitle(raw: String): String = raw.lowercase(Locale.ROOT)
        .substringBefore(" | ")
        .replace(NOISE, " ")
        .replace(PUNCTUATION, " ")
        .replace(SPACES, " ")
        .trim()

    fun artistSet(raw: String): Set<String> = raw.lowercase(Locale.ROOT)
        .replace(TOPIC, " ")
        .split(",", "&", "·", "•", ";", " feat.", " feat ", " ft.", " ft ", " x ", " with ")
        .map { it.replace(PUNCTUATION, " ").replace(SPACES, " ").trim() }
        .filter { it.isNotEmpty() && it != "youtube music" && it != "unknown artist" }
        .toSet()

    private val NOISE = Regex(
        """\((?:official|lyric|lyrics|lyrical|audio|video|visuali[sz]er|full song|hd|4k)[^)]*\)""" +
            """|\(from[^)]*\)""" +
            """|\[[^]]*]""" +
            """|\b(?:official (?:video|audio|music video)|lyrical video|full video|4k video)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val TOPIC = Regex("""\s*-\s*topic\b""", RegexOption.IGNORE_CASE)
    private val PUNCTUATION = Regex("""[^\p{L}\p{N}]+""")
    private val SPACES = Regex("""\s+""")
    private val UNWANTED_TAGS = listOf(
        "instrumental",
        "karaoke",
        "minus one",
        "8d audio",
        "8d ",
        "slowed",
        "sped up",
        "nightcore",
        "1 hour",
        "10 hours",
        "ringtone",
        "type beat",
        "tutorial",
        "reaction",
        "cover by",
    )
}
