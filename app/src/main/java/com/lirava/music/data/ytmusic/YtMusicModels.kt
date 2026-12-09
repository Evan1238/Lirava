package com.lirava.music.data.ytmusic

import androidx.compose.runtime.Immutable
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource

enum class YtItemKind {
    SONG,
    ALBUM,
    ARTIST,
    PLAYLIST,
}

enum class YtSearchFilter(val label: String, val params: String?) {
    ALL("All", null),
    SONGS("Songs", "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"),
    ALBUMS("Albums", "EgWKAQIYAWoKEAkQBRAKEAMQBA%3D%3D"),
    ARTISTS("Artists", "EgWKAQIgAWoKEAkQBRAKEAMQBA%3D%3D"),
    PLAYLISTS("Playlists", "EgeKAQQoAEABagoQAxAEEAoQCRAF"),
}

@Immutable
data class YtItem(
    val id: String,
    val kind: YtItemKind,
    val title: String,
    val subtitle: String,
    val artworkUri: String?,
    val videoId: String? = null,
    val browseId: String? = null,
    val durationMs: Long = 0L,
    val artist: String = "",
    val album: String = "",
) {
    fun toTrack(): Track? {
        val vid = videoId?.takeIf { it.isNotBlank() } ?: return null
        return Track(
            id = "yt:$vid",
            title = title,
            artist = artist.ifBlank { subtitle.substringBefore(" · ").ifBlank { "YouTube Music" } },
            album = album.ifBlank { "YouTube Music" },
            durationMs = durationMs,
            contentUri = "ytmusic://$vid",
            artworkUri = artworkUri,
            mimeType = "audio/webm",
            bitrateKbps = 128,
            source = TrackSource.YOUTUBE_MUSIC,
        )
    }
}

@Immutable
data class YtShelf(
    val title: String,
    val subtitle: String? = null,
    val items: List<YtItem>,
)

@Immutable
data class YtCollectionDetail(
    val id: String,
    val kind: YtItemKind,
    val title: String,
    val subtitle: String,
    val description: String?,
    val artworkUri: String?,
    val tracks: List<Track>,
    val relatedShelves: List<YtShelf> = emptyList(),
)
