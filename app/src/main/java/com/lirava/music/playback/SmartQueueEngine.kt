package com.lirava.music.playback

import com.lirava.music.model.AudioQualityTier
import com.lirava.music.model.AutoPlayMode
import com.lirava.music.model.Track
import kotlin.math.abs

/**
 * Smart Auto-Next recommendation & neural-radio ranking engine modeled on Spotify,
 * YouTube Music, and Apple Music radio:
 * - Normalizes core song titles to eliminate cover/remix/slowed/reupload duplicates
 * - Rejects live radio streams (`durationMs == 0`), short clips (`< 45s`), and noise variants
 * - Combines YouTube Music neural `RDAMVM` radio rank, listening-taste artist affinity,
 *   genre buckets, audio fidelity tier, and strict artist-spacing passes
 */
object SmartQueueEngine {

    private val GENRE_KEYWORDS: List<Pair<String, List<String>>> = listOf(
        "Indonesian Pop" to listOf("indo", "galau", "senja", "koplo", "dangdut", "pop indo", "lagu indonesia"),
        "Lo-Fi / Chill" to listOf("lofi", "lo-fi", "chill", "ambient", "study", "sleep", "rain", "beats"),
        "Hip-Hop / R&B" to listOf("hip-hop", "hip hop", "rap", "trap", "r&b", "rnb", "soul", "drill"),
        "Rock" to listOf("rock", "metal", "punk", "grunge", "alt rock", "hardcore", "guitar"),
        "Indie / Alt" to listOf("indie", "alternative", "shoegaze", "dream pop", "bedroom"),
        "Jazz / Acoustic" to listOf("jazz", "acoustic", "bossa", "piano", "blues", "folk", "unplugged"),
        "Electronic" to listOf("edm", "house", "techno", "synthwave", "electronic", "trance", "dnb", "dubstep"),
        "Classical" to listOf("classical", "orchestra", "symphony", "chamber", "violin", "baroque", "klassik"),
        "J-Pop / K-Pop" to listOf("j-pop", "jpop", "anime", "city pop", "k-pop", "kpop", "ost"),
        "Pop" to listOf("pop", "dance", "hits", "ballad"),
    )

    private val PAREN_BRACKET_REGEX = Regex("""(\([^)]*\)|\[[^]]*])""")
    private val TRAILING_QUALIFIER_REGEX = Regex(
        """\s[-–—|]\s.*?(official|audio|video|lyric|lyrics|live|acoustic|cover|remix|slowed|reverb|sped|nightcore|instrumental|karaoke|8d|remaster|version|edit|Visualizer).*$""",
        RegexOption.IGNORE_CASE,
    )
    private val FEAT_REGEX = Regex("""\s+(feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
    private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}\s]""")

    private val UNWANTED_VARIANT_TAGS = listOf(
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

    fun normalizeCoreTitle(title: String): String {
        var s = title.trim()
        s = PAREN_BRACKET_REGEX.replace(s, " ")
        s = TRAILING_QUALIFIER_REGEX.replace(s, " ")
        s = FEAT_REGEX.replace(s, " ")
        s = NON_ALNUM_REGEX.replace(s, " ")
        return s.lowercase().trim().replace(Regex("""\s+"""), " ")
    }

    fun isSameSongTitle(a: String, b: String): Boolean {
        val na = normalizeCoreTitle(a)
        val nb = normalizeCoreTitle(b)
        if (na.isEmpty() || nb.isEmpty()) return false
        if (na == nb) return true
        if (na.length >= 6 && nb.length >= 6 && (na.contains(nb) || nb.contains(na))) return true

        val ta = na.split(' ').filter { it.length > 1 }.toSet()
        val tb = nb.split(' ').filter { it.length > 1 }.toSet()
        if (ta.isEmpty() || tb.isEmpty()) return false
        val inter = ta.intersect(tb).size
        val union = ta.union(tb).size
        return union > 0 && (inter.toDouble() / union.toDouble()) >= 0.72
    }

    fun isUnwantedVariant(candidate: Track, seed: Track): Boolean {
        if (candidate.durationMs == 0L) return true
        if (candidate.durationMs in 1L..44_999L) return true
        val candLow = "${candidate.title} ${candidate.album}".lowercase()
        val seedLow = "${seed.title} ${seed.album}".lowercase()
        return UNWANTED_VARIANT_TAGS.any { tag ->
            candLow.contains(tag) && !seedLow.contains(tag)
        }
    }

    fun inferGenreBucket(track: Track): String {
        val rawGenre = track.genre?.trim().orEmpty()
        val haystack = "$rawGenre ${track.title} ${track.artist} ${track.album} ${track.folderName}".lowercase()
        for ((bucket, words) in GENRE_KEYWORDS) {
            if (words.any { haystack.contains(it) }) return bucket
        }
        return if (rawGenre.isNotBlank()) rawGenre else "Eclectic"
    }

    /**
     * Never queries by raw track title so fallback discovery fetches varied songs
     * instead of covers/re-uploads with identical titles.
     */
    fun buildDiscoveryQuery(seed: Track): String {
        val bucket = inferGenreBucket(seed)
        val hasArtist = seed.artist.isNotBlank() &&
            !seed.artist.equals("Unknown Artist", ignoreCase = true) &&
            !seed.artist.equals("YouTube Music", ignoreCase = true)
        return when {
            bucket != "Eclectic" && hasArtist -> "$bucket ${seed.artist} songs".trim()
            hasArtist -> "${seed.artist} songs mix"
            bucket != "Eclectic" -> "$bucket popular hits"
            else -> "popular music mix"
        }
    }

    fun rankCandidates(
        seed: Track,
        candidates: List<Track>,
        recentIds: Set<String>,
        existingQueueIds: Set<String>,
        mode: AutoPlayMode,
        limit: Int = 12,
        recentTitles: Set<String> = emptySet(),
        existingQueueTitles: Set<String> = emptySet(),
        radioGraphIds: List<String> = emptyList(),
        tasteArtistWeights: Map<String, Double> = emptyMap(),
    ): List<Track> {
        if (mode == AutoPlayMode.OFF || candidates.isEmpty()) return emptyList()

        val seedBucket = inferGenreBucket(seed)
        val seedArtistLower = seed.artist.trim().lowercase()
        val seedAlbumLower = seed.album.trim().lowercase()
        val seedDuration = seed.durationMs
        val radioRankMap = radioGraphIds.withIndex().associate { (i, id) -> id to i }

        val blockedTitles = buildList {
            add(seed.title)
            addAll(existingQueueTitles)
            addAll(recentTitles)
        }

        val scored = candidates
            .asSequence()
            .filter { cand ->
                cand.id != seed.id &&
                    cand.id !in existingQueueIds &&
                    !isUnwantedVariant(cand, seed) &&
                    blockedTitles.none { blocked -> isSameSongTitle(cand.title, blocked) }
            }
            .distinctBy { it.id }
            .map { candidate ->
                val candBucket = inferGenreBucket(candidate)
                val sameGenre = candBucket.equals(seedBucket, ignoreCase = true)
                val candArtistLower = candidate.artist.trim().lowercase()
                val sameArtist = seedArtistLower.isNotBlank() &&
                    seedArtistLower != "unknown artist" &&
                    (candArtistLower == seedArtistLower ||
                        candArtistLower.contains(seedArtistLower) ||
                        seedArtistLower.contains(candArtistLower))
                val sameAlbum = seedAlbumLower.isNotBlank() &&
                    seedAlbumLower != "singles" &&
                    candidate.album.trim().lowercase() == seedAlbumLower
                val isRecent = candidate.id in recentIds
                val tierScore = when (candidate.qualityTier) {
                    AudioQualityTier.HI_RES_LOSSLESS -> 35.0
                    AudioQualityTier.LOSSLESS -> 24.0
                    AudioQualityTier.HIGH -> 10.0
                    AudioQualityTier.STANDARD -> 2.0
                }
                val durationProximity = if (seedDuration > 0L && candidate.durationMs > 0L) {
                    val diffSec = abs(seedDuration - candidate.durationMs) / 1000.0
                    (10.0 - (diffSec / 18.0)).coerceAtLeast(0.0)
                } else {
                    0.0
                }

                val radioRank = radioRankMap[candidate.id]
                val radioBonus = if (radioRank != null) {
                    (38.0 - radioRank * 1.6).coerceAtLeast(10.0)
                } else {
                    0.0
                }
                val tasteBonus = (tasteArtistWeights[candArtistLower] ?: 0.0).coerceIn(0.0, 14.0)

                var score = 0.0
                when (mode) {
                    AutoPlayMode.SMART_MIX -> {
                        score += radioBonus + tasteBonus
                        if (sameGenre) score += 36.0
                        if (sameArtist) score += 14.0
                        if (sameAlbum) score += 6.0
                        score += tierScore * 0.45 + durationProximity
                        if (isRecent) score -= 28.0
                    }
                    AutoPlayMode.SAME_GENRE -> {
                        if (sameGenre) score += 80.0 else score -= 15.0
                        if (sameArtist) score += 12.0
                        score += radioBonus * 0.55 + tasteBonus * 0.4 + durationProximity + tierScore * 0.2
                        if (isRecent) score -= 20.0
                    }
                    AutoPlayMode.SIMILAR_ARTIST -> {
                        if (sameArtist) score += 85.0
                        if (sameAlbum) score += 18.0
                        if (sameGenre) score += 30.0
                        score += radioBonus * 0.5 + tierScore * 0.2
                        if (isRecent) score -= 20.0
                    }
                    AutoPlayMode.HI_RES_FIRST -> {
                        score += tierScore * 2.6 + radioBonus * 0.4 + tasteBonus * 0.4
                        if (sameGenre) score += 28.0
                        if (sameArtist) score += 12.0
                        if (isRecent) score -= 15.0
                    }
                    AutoPlayMode.DISCOVERY -> {
                        score += if (isRecent) -60.0 else 50.0
                        if (sameGenre) score += 34.0
                        if (!sameArtist) score += 16.0 else score -= 10.0
                        score += radioBonus * 0.6 + tierScore * 0.3
                    }
                    AutoPlayMode.OFF -> Unit
                }
                candidate to score
            }
            .sortedByDescending { it.second }
            .distinctBy { normalizeCoreTitle(it.first.title).ifEmpty { it.first.id } }
            .toList()

        // Diversity pass: prevent consecutive same-artist repeats and cap per artist in a batch
        val maxPerArtist = if (mode == AutoPlayMode.SIMILAR_ARTIST) 4 else 2
        val artistCounts = HashMap<String, Int>()
        val result = ArrayList<Track>(limit)
        val remaining = scored.map { it.first }.toMutableList()

        while (result.size < limit && remaining.isNotEmpty()) {
            val prevArtist = result.lastOrNull()?.artist?.trim()?.lowercase()
            var pickIdx = remaining.indexOfFirst { cand ->
                val a = cand.artist.trim().lowercase()
                a != prevArtist && (artistCounts[a] ?: 0) < maxPerArtist
            }
            if (pickIdx < 0) {
                pickIdx = remaining.indexOfFirst { cand ->
                    cand.artist.trim().lowercase() != prevArtist
                }
            }
            if (pickIdx < 0) pickIdx = 0

            val chosen = remaining.removeAt(pickIdx)
            val chosenArtist = chosen.artist.trim().lowercase()
            artistCounts[chosenArtist] = (artistCounts[chosenArtist] ?: 0) + 1
            result += chosen
        }
        return result
    }
}
