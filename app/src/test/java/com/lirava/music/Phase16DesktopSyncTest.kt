package com.lirava.music

import com.lirava.music.data.sync.DesktopSyncProtocol
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.model.UserPlaylist
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase16DesktopSyncTest {

    @Test
    fun `parsePairingQrPayload handles lirava scheme and json and rejects invalid`() {
        val uriParsed = DesktopSyncProtocol.parsePairingQrPayload(
            "lirava://pair?host=192.168.0.102&port=48731&pin=839201&name=CachyOS%20Laptop"
        )
        assertNotNull(uriParsed)
        assertEquals("192.168.0.102", uriParsed!!.host)
        assertEquals(48731, uriParsed.port)
        assertEquals("839201", uriParsed.pin)
        assertEquals("CachyOS Laptop", uriParsed.name)

        val jsonParsed = DesktopSyncProtocol.parsePairingQrPayload(
            """{"host":"10.42.0.1","port":49000,"pin":"112233","name":"LinuxBox"}"""
        )
        assertNotNull(jsonParsed)
        assertEquals("10.42.0.1", jsonParsed!!.host)
        assertEquals(49000, jsonParsed.port)
        assertEquals("112233", jsonParsed.pin)
        assertEquals("LinuxBox", jsonParsed.name)

        assertNull(DesktopSyncProtocol.parsePairingQrPayload("lirava://pair?host=192.168.0.5"))
        assertNull(DesktopSyncProtocol.parsePairingQrPayload("not a valid payload"))
    }

    @Test
    fun `parseManualEndpoint resolves default port and strips http scheme`() {
        assertEquals("192.168.1.15" to 48731, DesktopSyncProtocol.parseManualEndpoint("192.168.1.15"))
        assertEquals("192.168.1.15" to 49123, DesktopSyncProtocol.parseManualEndpoint("http://192.168.1.15:49123/"))
        assertEquals("127.0.0.1" to 48731, DesktopSyncProtocol.parseManualEndpoint("127.0.0.1:48731"))
        assertNull(DesktopSyncProtocol.parseManualEndpoint("192.168.1.15:99999"))
        assertNull(DesktopSyncProtocol.parseManualEndpoint(""))
    }

    @Test
    fun `parseDiscoveryResponse flags loopback host as USB ADB tunnel`() {
        val lanHost = DesktopSyncProtocol.parseDiscoveryResponse(
            """{"magic":"LIRAVA_HOST_V1","name":"ThinkPad CachyOS","port":48731,"version":"1.5.0"}""",
            senderHost = "192.168.0.102",
        )
        assertNotNull(lanHost)
        assertFalse(lanHost!!.viaUsb)
        assertEquals("http://192.168.0.102:48731", lanHost.baseUrl)

        val usbHost = DesktopSyncProtocol.parseDiscoveryResponse(
            """{"magic":"LIRAVA_HOST_V1","name":"ThinkPad CachyOS","port":48731,"version":"1.5.0"}""",
            senderHost = "127.0.0.1",
        )
        assertNotNull(usbHost)
        assertTrue(usbHost!!.viaUsb)
        assertNull(DesktopSyncProtocol.parseDiscoveryResponse("""{"magic":"OTHER"}""", "192.168.0.10"))
    }

    @Test
    fun `encodeLibrarySyncRequest and parseMergedLibraryResponse preserve tracks and playlists`() {
        val trackA = Track(
            id = "yt:songA",
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up, We're Dreaming",
            durationMs = 243000L,
            contentUri = "ytmusic://songA",
            source = TrackSource.YOUTUBE_MUSIC,
        )
        val playlist = UserPlaylist(
            id = "pl-road",
            name = "Late Night Drive",
            tracks = listOf(trackA),
            createdAtMs = 1700000000000L,
        )

        val reqRaw = DesktopSyncProtocol.encodeLibrarySyncRequest(
            favorites = listOf(trackA),
            playlists = listOf(playlist),
            history = listOf(trackA),
        )
        val reqObj = Json.parseToJsonElement(reqRaw).jsonObject
        val mergedJson = """
            {
              "ok": true,
              "favoritesAddedOnLaptop": 1,
              "playlistsAddedOnLaptop": 1,
              "favorites": ${reqObj["favorites"]},
              "playlists": ${reqObj["playlists"]}
            }
        """.trimIndent()

        val merged = DesktopSyncProtocol.parseMergedLibraryResponse(mergedJson)
        assertNotNull(merged)
        assertEquals(1, merged!!.favoritesAddedOnLaptop)
        assertEquals(1, merged.playlistsAddedOnLaptop)
        assertEquals(1, merged.favorites.size)
        assertEquals("Midnight City", merged.favorites.first().title)
        assertEquals("Late Night Drive", merged.playlists.first().name)
    }

    @Test
    fun `rewriteTrackForPhonePlayback maps linux local files to authenticated LAN stream`() {
        val linuxTrack = Track(
            id = "linux:abc 123",
            title = "Hi-Res Master",
            artist = "Acoustic Ens",
            album = "Studio Session",
            durationMs = 215000L,
            contentUri = "/home/user/Music/master.flac",
            artworkUri = "/api/art/linux:abc%20123",
            mimeType = "audio/flac",
            sampleRateHz = 96000,
            bitDepth = 24,
            source = TrackSource.LOCAL,
        )

        val rewritten = DesktopSyncProtocol.rewriteTrackForPhonePlayback(
            linuxTrack,
            baseUrl = "http://192.168.0.102:48731/",
            token = "tok+123",
        )
        assertEquals(
            "http://192.168.0.102:48731/api/stream/linux%3Aabc%20123?token=tok%2B123",
            rewritten.contentUri,
        )
        assertEquals(
            "http://192.168.0.102:48731/api/art/linux:abc%20123?token=tok%2B123",
            rewritten.artworkUri,
        )
        assertEquals(TrackSource.LOCAL, rewritten.source)

        val onlineLegacyTrack = linuxTrack.copy(
            id = "saavn:99",
            contentUri = "https://cdn.example.com/song.m4a",
            artworkUri = "https://cdn.example.com/cover.jpg",
            source = TrackSource.LOCAL,
        )
        val normalized = DesktopSyncProtocol.rewriteTrackForPhonePlayback(
            onlineLegacyTrack,
            baseUrl = "http://192.168.0.102:48731",
            token = "tok123",
        )
        assertEquals("https://cdn.example.com/song.m4a", normalized.contentUri)
        assertEquals(TrackSource.HIRES_ONLINE, normalized.source)
    }

    @Test
    fun `isLocalUploadCandidate excludes remote http and ytmusic URIs`() {
        val baseTrack = Track(
            id = "t1",
            title = "Test",
            artist = "Artist",
            album = "Album",
            durationMs = 120000L,
            contentUri = "content://media/external/audio/media/42",
            source = TrackSource.LOCAL,
        )
        assertTrue(DesktopSyncProtocol.isLocalUploadCandidate(baseTrack))
        assertTrue(DesktopSyncProtocol.isLocalUploadCandidate(baseTrack.copy(contentUri = "/storage/emulated/0/Music/a.flac")))
        assertFalse(DesktopSyncProtocol.isLocalUploadCandidate(baseTrack.copy(contentUri = "http://192.168.0.102:48731/api/stream/x")))
        assertFalse(DesktopSyncProtocol.isLocalUploadCandidate(baseTrack.copy(contentUri = "https://example.com/a.m4a")))
        assertFalse(DesktopSyncProtocol.isLocalUploadCandidate(baseTrack.copy(contentUri = "ytmusic://xyz", source = TrackSource.YOUTUBE_MUSIC)))
    }

    @Test
    fun `buildHandoffBody and parseRemotePlaybackState preserve position and pureDirect`() {
        val track = Track(
            id = "linux:track9",
            title = "Studio Take",
            artist = "Jazz Quartet",
            album = "Sessions",
            durationMs = 310000L,
            contentUri = "/home/user/Music/take.flac",
            source = TrackSource.LOCAL,
        )
        val body = DesktopSyncProtocol.buildHandoffBody(
            track = track,
            queue = listOf(track),
            currentIndex = 0,
            positionMs = 78450L,
            isPlaying = true,
            syncedLocalTrackId = "linux:track9",
        )
        val reqObj = Json.parseToJsonElement(body).jsonObject
        val stateObj = Json.parseToJsonElement(
            """
            {
              "playback": {
                "currentTrack": ${reqObj["track"]},
                "queue": ${reqObj["queue"]},
                "currentIndex": 0,
                "isPlaying": true,
                "positionMs": 78450,
                "durationMs": 310000,
                "volume": 92,
                "pureDirect": true
              }
            }
            """.trimIndent()
        ).jsonObject

        val parsed = DesktopSyncProtocol.parseRemotePlaybackState(
            stateObj,
            baseUrl = "http://192.168.0.102:48731",
            token = "tok",
        )
        assertEquals(78450L, parsed.positionMs)
        assertEquals(92, parsed.volume)
        assertTrue(parsed.pureDirect)
        assertTrue(parsed.isPlaying)
        assertEquals("http://192.168.0.102:48731/api/stream/linux%3Atrack9?token=tok", parsed.currentTrack?.contentUri)
    }
}
