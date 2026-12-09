package com.lirava.music.data.hires

import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource

/**
 * Curated directory of public, DRM-free online Lossless FLAC & 24-bit/192 kHz Hi-Res radio
 * streams so users can stream genuine uncompressed/lossless online audio out of the box.
 */
object HiResRadioCatalog {
    val stations: List<Track> = listOf(
        Track(
            id = "hires:rp_main_flac",
            title = "Radio Paradise · Main Mix (FLAC)",
            artist = "Eclectic · Listener-Supported Lossless",
            album = "Hi-Res Online Radio",
            durationMs = 0L,
            contentUri = "https://stream.radioparadise.com/flac",
            artworkUri = "preview://hires_rp_main",
            mimeType = "audio/flac",
            sampleRateHz = 44_100,
            bitDepth = 16,
            bitrateKbps = 1411,
            channelCount = 2,
            folderName = "Hi-Res Online",
            source = TrackSource.HIRES_ONLINE,
        ),
        Track(
            id = "hires:rp_mellow_flac",
            title = "Radio Paradise · Mellow Mix (FLAC)",
            artist = "Ambient, Acoustic & Soul Lossless",
            album = "Hi-Res Online Radio",
            durationMs = 0L,
            contentUri = "https://stream.radioparadise.com/mellow-flac",
            artworkUri = "preview://hires_rp_mellow",
            mimeType = "audio/flac",
            sampleRateHz = 44_100,
            bitDepth = 16,
            bitrateKbps = 1411,
            channelCount = 2,
            folderName = "Hi-Res Online",
            source = TrackSource.HIRES_ONLINE,
        ),
        Track(
            id = "hires:rp_rock_flac",
            title = "Radio Paradise · Rock Mix (FLAC)",
            artist = "Alt-Rock & Indie Lossless",
            album = "Hi-Res Online Radio",
            durationMs = 0L,
            contentUri = "https://stream.radioparadise.com/rock-flac",
            artworkUri = "preview://hires_rp_rock",
            mimeType = "audio/flac",
            sampleRateHz = 44_100,
            bitDepth = 16,
            bitrateKbps = 1411,
            channelCount = 2,
            folderName = "Hi-Res Online",
            source = TrackSource.HIRES_ONLINE,
        ),
        Track(
            id = "hires:rp_global_flac",
            title = "Radio Paradise · Serengeti Global (FLAC)",
            artist = "World Music & Fusion Lossless",
            album = "Hi-Res Online Radio",
            durationMs = 0L,
            contentUri = "https://stream.radioparadise.com/global-flac",
            artworkUri = "preview://hires_rp_global",
            mimeType = "audio/flac",
            sampleRateHz = 44_100,
            bitDepth = 16,
            bitrateKbps = 1411,
            channelCount = 2,
            folderName = "Hi-Res Online",
            source = TrackSource.HIRES_ONLINE,
        ),
        Track(
            id = "hires:motherearth_main_192",
            title = "Mother Earth Radio · Main (24-bit/192kHz)",
            artist = "Studio Master Hi-Res Vinyl & Digital",
            album = "24-bit / 192 kHz Hi-Res Stream",
            durationMs = 0L,
            contentUri = "https://motherearth.streamserver24.com/listen/motherearth/motherearth.flac",
            artworkUri = "preview://hires_me_main",
            mimeType = "audio/flac",
            sampleRateHz = 192_000,
            bitDepth = 24,
            bitrateKbps = 4608,
            channelCount = 2,
            folderName = "Hi-Res Online",
            source = TrackSource.HIRES_ONLINE,
        ),
        Track(
            id = "hires:motherearth_klassik_192",
            title = "Mother Earth · Klassik (24-bit/192kHz)",
            artist = "Orchestral & Chamber Hi-Res",
            album = "24-bit / 192 kHz Hi-Res Stream",
            durationMs = 0L,
            contentUri = "https://motherearth.streamserver24.com/listen/motherearth_klassik/motherearth.klassik.flac",
            artworkUri = "preview://hires_me_klassik",
            mimeType = "audio/flac",
            sampleRateHz = 192_000,
            bitDepth = 24,
            bitrateKbps = 4608,
            channelCount = 2,
            folderName = "Hi-Res Online",
            source = TrackSource.HIRES_ONLINE,
        ),
        Track(
            id = "hires:motherearth_jazz_192",
            title = "Mother Earth · Jazz (24-bit/192kHz)",
            artist = "Audiophile Jazz & Acoustic Sessions",
            album = "24-bit / 192 kHz Hi-Res Stream",
            durationMs = 0L,
            contentUri = "https://motherearth.streamserver24.com/listen/motherearth_jazz/motherearth.jazz.flac",
            artworkUri = "preview://hires_me_jazz",
            mimeType = "audio/flac",
            sampleRateHz = 192_000,
            bitDepth = 24,
            bitrateKbps = 4608,
            channelCount = 2,
            folderName = "Hi-Res Online",
            source = TrackSource.HIRES_ONLINE,
        ),
        Track(
            id = "hires:motherearth_instrumental_192",
            title = "Mother Earth · Instrumental (24-bit/192kHz)",
            artist = "Pure Uncompressed Instrumental",
            album = "24-bit / 192 kHz Hi-Res Stream",
            durationMs = 0L,
            contentUri = "https://motherearth.streamserver24.com/listen/motherearth_instrumental/motherearth.instrumental.flac",
            artworkUri = "preview://hires_me_inst",
            mimeType = "audio/flac",
            sampleRateHz = 192_000,
            bitDepth = 24,
            bitrateKbps = 4608,
            channelCount = 2,
            folderName = "Hi-Res Online",
            source = TrackSource.HIRES_ONLINE,
        ),
    )

    fun filter(query: String): List<Track> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return stations
        return stations.filter {
            it.title.lowercase().contains(q) ||
                it.artist.lowercase().contains(q) ||
                it.album.lowercase().contains(q)
        }
    }
}
