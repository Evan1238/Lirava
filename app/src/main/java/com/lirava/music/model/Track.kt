package com.lirava.music.model

import androidx.compose.runtime.Immutable

enum class TrackSource(val label: String) {
    LOCAL("On Device"),
    YOUTUBE_MUSIC("YouTube Music"),
    HIRES_ONLINE("Hi-Res Online"),
}

enum class AudioQualityTier(val badge: String, val description: String) {
    STANDARD("AAC / MP3", "Standard compressed audio"),
    HIGH("HIGH QUALITY", "High-bitrate compressed audio (256+ kbps)"),
    LOSSLESS("LOSSLESS", "CD-quality lossless audio (up to 24-bit / 48 kHz)"),
    HI_RES_LOSSLESS("HI-RES LOSSLESS", "Studio master lossless (above 48 kHz or >24-bit)"),
}

/**
 * Canonical track representation shared across Library, Search, Queue, and Now Playing.
 */
@Immutable
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long = 0L,
    val durationMs: Long,
    val contentUri: String,
    val artworkUri: String? = null,
    val mimeType: String? = null,
    val bitrateKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val channelCount: Int = 2,
    val folderName: String = "Music",
    val dateAddedSec: Long = 0L,
    val source: TrackSource = TrackSource.LOCAL,
    val genre: String? = null,
) {
    val codecLabel: String
        get() = inferCodecLabel(mimeType, contentUri)

    val isLosslessCodec: Boolean
        get() = codecLabel in LOSSLESS_CODECS

    val qualityTier: AudioQualityTier
        get() = classifyQualityTier(
            codec = codecLabel,
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            bitrateKbps = bitrateKbps,
        )

    fun audioSpecSummary(): String {
        val parts = mutableListOf<String>()
        parts += codecLabel
        if (bitDepth != null && bitDepth > 0 && isLosslessCodec) {
            parts += "${bitDepth}-bit"
        }
        if (sampleRateHz != null && sampleRateHz > 0) {
            val khz = sampleRateHz / 1000.0
            val formattedKhz = if (sampleRateHz % 1000 == 0) {
                "${sampleRateHz / 1000} kHz"
            } else {
                String.format(java.util.Locale.US, "%.1f kHz", khz)
            }
            parts += formattedKhz
        } else if (bitrateKbps != null && bitrateKbps > 0) {
            parts += "$bitrateKbps kbps"
        }
        if (channelCount > 2) {
            parts += "${channelCount}ch"
        }
        return parts.joinToString(" · ")
    }

    fun formattedDuration(): String =
        if (durationMs <= 0L && source == TrackSource.HIRES_ONLINE) "LIVE" else formatDurationMs(durationMs)

    companion object {
        private val LOSSLESS_CODECS = setOf("FLAC", "ALAC", "WAV", "AIFF", "PCM", "DSD")

        fun inferCodecLabel(mimeType: String?, uri: String? = null): String {
            val mime = mimeType?.lowercase().orEmpty()
            val path = uri?.substringBefore('?')?.lowercase().orEmpty()
            return when {
                mime.contains("flac") -> "FLAC"
                mime.contains("alac") -> "ALAC"
                mime.contains("wav") || mime.contains("x-wav") -> "WAV"
                mime.contains("aiff") -> "AIFF"
                mime.contains("opus") || mime.contains("webm") -> "OPUS"
                mime.contains("vorbis") || mime.contains("ogg") -> "OGG"
                mime.contains("mp4") || mime.contains("aac") || mime.contains("m4a") -> "AAC"
                mime.contains("mpeg") || mime.contains("mp3") -> "MP3"
                mime.contains("dsd") -> "DSD"
                path.endsWith(".flac") -> "FLAC"
                path.endsWith(".alac") -> "ALAC"
                path.endsWith(".wav") -> "WAV"
                path.endsWith(".aiff") || path.endsWith(".aif") -> "AIFF"
                path.endsWith(".opus") -> "OPUS"
                path.endsWith(".ogg") -> "OGG"
                path.endsWith(".m4a") -> "AAC"
                path.endsWith(".mp3") -> "MP3"
                path.endsWith(".dsf") || path.endsWith(".dff") -> "DSD"
                else -> "AUDIO"
            }
        }

        fun classifyQualityTier(
            codec: String,
            sampleRateHz: Int?,
            bitDepth: Int?,
            bitrateKbps: Int?,
        ): AudioQualityTier {
            if (codec in LOSSLESS_CODECS) {
                val isHiRes = (sampleRateHz != null && sampleRateHz > 48_000) ||
                    (bitDepth != null && bitDepth > 24)
                return if (isHiRes) AudioQualityTier.HI_RES_LOSSLESS else AudioQualityTier.LOSSLESS
            }
            return if (bitrateKbps != null && bitrateKbps >= 256) {
                AudioQualityTier.HIGH
            } else {
                AudioQualityTier.STANDARD
            }
        }
    }
}

fun formatDurationMs(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(java.util.Locale.US, "%d:%02d", minutes, seconds)
    }
}

@Immutable
data class AlbumSummary(
    val id: Long,
    val name: String,
    val artist: String,
    val artworkUri: String?,
    val trackCount: Int,
    val tracks: List<Track>,
)

@Immutable
data class ArtistSummary(
    val name: String,
    val artworkUri: String?,
    val trackCount: Int,
    val albumCount: Int,
    val tracks: List<Track>,
)

@Immutable
data class FolderSummary(
    val name: String,
    val trackCount: Int,
    val tracks: List<Track>,
)

@Immutable
data class UserPlaylist(
    val id: String,
    val name: String,
    val tracks: List<Track>,
    val createdAtMs: Long,
)
