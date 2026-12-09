package com.lirava.music

import com.lirava.music.data.sync.PlaylistExportFormat
import com.lirava.music.data.sync.PlaylistTransferCodec
import com.lirava.music.data.sync.SpotifyBridgeClient
import com.lirava.music.data.sync.SpotifyTargetKind
import com.lirava.music.data.ytmusic.YtMusicClient
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.model.UserPlaylist
import com.lirava.music.ui.poster.PosterCardTheme
import com.lirava.music.ui.poster.PosterConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase10FeaturesTest {

    private val samplePlaylist = UserPlaylist(
        id = "pl_test_1",
        name = "Midnight Flight",
        createdAtMs = 1_765_000_000_000L,
        tracks = listOf(
            Track(
                id = "t1",
                title = "About You",
                artist = "The 1975",
                album = "Being Funny in a Foreign Language",
                durationMs = 326_000L,
                contentUri = "content://media/external/audio/media/101",
                mimeType = "audio/flac",
                sampleRateHz = 96_000,
                bitDepth = 24,
                source = TrackSource.LOCAL,
            ),
            Track(
                id = "t2",
                title = "Merry Christmas, Please Don't Call",
                artist = "Bleachers",
                album = "Single",
                durationMs = 205_000L,
                contentUri = "yt:abc123",
                source = TrackSource.YOUTUBE_MUSIC,
            ),
        ),
    )

    @Test
    fun playlistTransferCodecExportsAndParsesM3u8JsonCsvAndPlainText() {
        // M3U8 round-trip
        val m3u8 = PlaylistTransferCodec.encode(samplePlaylist, PlaylistExportFormat.M3U8)
        assertTrue(m3u8.startsWith("#EXTM3U"))
        val parsedM3u = PlaylistTransferCodec.parseImportedFile("midnight.m3u8", m3u8)
        assertNotNull(parsedM3u)
        assertEquals("Midnight Flight", parsedM3u!!.name)
        assertEquals(2, parsedM3u.entries.size)
        assertEquals("The 1975", parsedM3u.entries[0].artist)
        assertEquals("About You", parsedM3u.entries[0].title)
        assertEquals("yt:abc123", parsedM3u.entries[1].directUri)

        // JSON round-trip (preserving exactTrack)
        val jsonText = PlaylistTransferCodec.encode(samplePlaylist, PlaylistExportFormat.JSON)
        val parsedJson = PlaylistTransferCodec.parseImportedFile("midnight.json", jsonText)
        assertNotNull(parsedJson)
        assertEquals(2, parsedJson!!.entries.size)
        assertEquals(96_000, parsedJson.entries[0].exactTrack?.sampleRateHz)
        assertEquals("Bleachers", parsedJson.entries[1].artist)

        // CSV round-trip with comma inside track title
        val csvText = PlaylistTransferCodec.encode(samplePlaylist, PlaylistExportFormat.CSV)
        val parsedCsv = PlaylistTransferCodec.parseImportedFile("midnight.csv", csvText)
        assertNotNull(parsedCsv)
        assertEquals(2, parsedCsv!!.entries.size)
        assertEquals("Merry Christmas, Please Don't Call", parsedCsv.entries[1].title)

        // Plain text fallback
        val plain = """
            # Favorite Mix
            - NIKI - La La Lost You
            Alex Crichton - What If I Call
        """.trimIndent()
        val parsedPlain = PlaylistTransferCodec.parseImportedFile("fav_mix.txt", plain)
        assertNotNull(parsedPlain)
        assertEquals("fav mix", parsedPlain!!.name)
        assertEquals(2, parsedPlain.entries.size)
        assertEquals("NIKI", parsedPlain.entries[0].artist)
        assertEquals("What If I Call", parsedPlain.entries[1].title)
    }

    @Test
    fun spotifyBridgeParsesUrlsAndEmbedNextDataHtml() {
        val plTarget = SpotifyBridgeClient.parseSpotifyUrl(
            "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=xyz",
        )
        assertEquals(SpotifyTargetKind.PLAYLIST, plTarget?.kind)
        assertEquals("37i9dQZF1DXcBWIGoYBM5M", plTarget?.id)

        val albumTarget = SpotifyBridgeClient.parseSpotifyUrl(
            "https://open.spotify.com/intl-id/album/6akEvsycLGftJxYudPjmqK",
        )
        assertEquals(SpotifyTargetKind.ALBUM, albumTarget?.kind)
        assertEquals("6akEvsycLGftJxYudPjmqK", albumTarget?.id)

        val uriTarget = SpotifyBridgeClient.parseSpotifyUrl("spotify:track:4uLU6hMCjMI75M1A2tKUQC")
        assertEquals(SpotifyTargetKind.TRACK, uriTarget?.kind)
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", uriTarget?.id)

        assertNull(SpotifyBridgeClient.parseSpotifyUrl("https://example.com/not-spotify"))

        val fakeEmbedHtml = """
            <html><head></head><body>
            <script id="__NEXT_DATA__" type="application/json">
            {"props":{"pageProps":{"state":{"data":{"entity":{
              "name":"Cloud Lounge",
              "trackList":[
                {"title":"About You","subtitle":"The\u00a01975","duration":326000},
                {"title":"Ribs","subtitle":"Lorde","duration":258000}
              ]
            }}}}}}
            </script></body></html>
        """.trimIndent()
        val imported = SpotifyBridgeClient.parseEmbedHtml(fakeEmbedHtml)
        assertNotNull(imported)
        assertEquals("Cloud Lounge", imported!!.name)
        assertEquals(2, imported.entries.size)
        assertEquals("The 1975", imported.entries[0].artist)
        assertEquals(258_000L, imported.entries[1].durationMs)
    }

    @Test
    fun ytMusicComputesSapisidHashAndExtractsPlaylistIds() {
        val hash = YtMusicClient.computeSapisidHash(
            cookieHeader = "PREF=tz=Asia.Jakarta; SAPISID=mySecretToken/123; SID=abc",
            timestampSec = 1_765_000_123L,
            origin = "https://music.youtube.com",
        )
        assertNotNull(hash)
        assertTrue(hash!!.startsWith("1765000123_"))
        assertEquals(1_765_000_123L.toString().length + 1 + 40, hash.length)

        val secureOnly = YtMusicClient.computeSapisidHash(
            cookieHeader = "__Secure-3PAPISID=secToken999; HSID=11",
            timestampSec = 1000L,
        )
        assertNotNull(secureOnly)
        assertNull(YtMusicClient.computeSapisidHash("SID=noSapisidHere"))

        assertEquals(
            "PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI",
            YtMusicClient.extractPlaylistIdFromUrl(
                "https://music.youtube.com/playlist?list=PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI",
            ),
        )
        assertEquals(
            "OLAK5uy_k9xTest123",
            YtMusicClient.extractPlaylistIdFromUrl(
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=OLAK5uy_k9xTest123",
            ),
        )
        assertEquals(
            "VLPL12345",
            YtMusicClient.extractPlaylistIdFromUrl("VLPL12345"),
        )
    }

    @Test
    fun posterConfigUsesLiquidFrostDefaultsAndFrostedOpacity() {
        val config = PosterConfig()
        assertEquals(PosterCardTheme.LIQUID_FROST, config.cardTheme)
        assertEquals(0.62f, config.cardOpacity, 0.001f)
    }
}
