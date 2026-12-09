package com.lirava.music

import com.lirava.music.data.addons.BuiltInAddons
import com.lirava.music.data.hires.ArchiveLosslessClient
import com.lirava.music.data.hires.AudiusHiFiClient
import com.lirava.music.data.hires.JioSaavnClient
import com.lirava.music.data.local.LocalMusicRepository
import com.lirava.music.model.AutoPlayMode
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.playback.SmartQueueEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class Phase11FeaturesTest {

    private fun track(
        id: String,
        title: String,
        artist: String = "The 1975",
        durationMs: Long = 240_000L,
        genre: String? = "Indie / Alt",
        source: TrackSource = TrackSource.YOUTUBE_MUSIC,
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        album = "Album",
        durationMs = durationMs,
        contentUri = "ytmusic://$id",
        source = source,
        genre = genre,
    )

    @Test
    fun smartQueueStopsSameTitleVariantsRadioAndBackToBackSameArtist() {
        val seed = track(id = "seed", title = "About You", artist = "The 1975")

        assertEquals("about you", SmartQueueEngine.normalizeCoreTitle("About You (Slowed + Reverb)"))
        assertEquals("about you", SmartQueueEngine.normalizeCoreTitle("About You - Official Audio"))
        assertTrue(SmartQueueEngine.isSameSongTitle("About You", "About You [Acoustic Cover]"))
        assertFalse(SmartQueueEngine.isSameSongTitle("About You", "Robbers"))

        val query = SmartQueueEngine.buildDiscoveryQuery(seed)
        assertFalse(query.contains("About You", ignoreCase = true))

        val candidates = listOf(
            track(id = "dup1", title = "About You (Slowed + Reverb)", artist = "Random Uploader"),
            track(id = "dup2", title = "About You - Official Lyric Video", artist = "Other"),
            track(id = "inst", title = "Robbers Instrumental Karaoke", artist = "Karaoke Band"),
            track(id = "radio", title = "Mother Earth Live", artist = "Radio", durationMs = 0L, source = TrackSource.HIRES_ONLINE),
            track(id = "sfx", title = "Short Effect", artist = "Game", durationMs = 12_000L),
            track(id = "s1", title = "Somebody Else", artist = "The 1975"),
            track(id = "s2", title = "Robbers", artist = "The 1975"),
            track(id = "l1", title = "Ribs", artist = "Lorde"),
            track(id = "b1", title = "Rollercoaster", artist = "Bleachers"),
        )

        val ranked = SmartQueueEngine.rankCandidates(
            seed = seed,
            candidates = candidates,
            recentIds = emptySet(),
            existingQueueIds = emptySet(),
            mode = AutoPlayMode.SMART_MIX,
            radioGraphIds = listOf("l1", "b1", "s1"),
        )

        val rankedIds = ranked.map { it.id }
        assertFalse("dup1" in rankedIds)
        assertFalse("dup2" in rankedIds)
        assertFalse("inst" in rankedIds)
        assertFalse("radio" in rankedIds)
        assertFalse("sfx" in rankedIds)
        assertEquals(listOf("l1", "b1", "s1", "s2").toSet(), rankedIds.toSet())
        // First two picks should come cleanly from neural radio graph and never repeat artist consecutively
        for (i in 1 until ranked.size) {
            assertFalse(ranked[i].artist.equals(ranked[i - 1].artist, ignoreCase = true))
        }
    }

    @Test
    fun localMusicFilterRejectsAmbientSfxAndSystemDirectories() {
        assertFalse(
            LocalMusicRepository.isMusicFileEligible(
                title = "inside",
                artist = "Unknown Artist",
                album = "Singles",
                durationMs = 42_000L,
                mimeType = "audio/ogg",
                relativePath = "Android/data/com.game.app/files/",
                filePath = "/storage/emulated/0/Android/data/com.game.app/files/inside.ogg",
            ),
        )
        assertFalse(
            LocalMusicRepository.isMusicFileEligible(
                title = "water",
                artist = "Unknown Artist",
                album = "Singles",
                durationMs = 18_000L,
                mimeType = "audio/ogg",
                relativePath = "Ringtones/",
                filePath = null,
            ),
        )
        assertTrue(
            LocalMusicRepository.isMusicFileEligible(
                title = "About You",
                artist = "The 1975",
                album = "Being Funny in a Foreign Language",
                durationMs = 326_000L,
                mimeType = "audio/flac",
                relativePath = "Music/HiRes/",
                filePath = "/storage/emulated/0/Music/HiRes/AboutYou.flac",
            ),
        )
    }

    @Test
    fun jioSaavnDecryptsMediaUrlTo320KbpsAndParsesCatalog() {
        val rawStreamUrl = "https://aac.saavncdn.com/123/abc_96.mp4"
        val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec("38346591".toByteArray(Charsets.UTF_8), "DES"))
        val encryptedB64 = Base64.getEncoder().encodeToString(cipher.doFinal(rawStreamUrl.toByteArray(Charsets.UTF_8)))

        val decrypted = JioSaavnClient.decryptMediaUrl(encryptedB64, prefer320Kbps = true)
        assertEquals("https://aac.saavncdn.com/123/abc_320.mp4", decrypted)

        val payload = """
            {
              "results": [
                {
                  "id": "jio_1",
                  "song": "Kesariya &amp; Friends",
                  "primary_artists": "Pritam, Arijit Singh",
                  "album": "Brahmastra",
                  "duration": "268",
                  "image": "https://c.saavncdn.com/191/cover-150x150.jpg",
                  "encrypted_media_url": "$encryptedB64"
                }
              ]
            }
        """.trimIndent()
        val tracks = JioSaavnClient.parseSongsFromJson(payload)
        assertEquals(1, tracks.size)
        assertEquals("Kesariya & Friends", tracks.first().title)
        assertEquals("https://c.saavncdn.com/191/cover-500x500.jpg", tracks.first().artworkUri)
        assertEquals(320, tracks.first().bitrateKbps)
        assertEquals(TrackSource.HIRES_ONLINE, tracks.first().source)
    }

    @Test
    fun audiusAndArchiveParsersExtractValidOnlineHiFiTracks() {
        val audiusJson = """
            {
              "data": [
                {
                  "id": "aud_99",
                  "title": "Azure Horizon",
                  "duration": 215,
                  "genre": "Electronic",
                  "user": {"name": "Mako"},
                  "artwork": {"480x480": "https://creatornode.audius.co/art.jpg"}
                }
              ]
            }
        """.trimIndent()
        val audiusTracks = AudiusHiFiClient.parseTracksJson(audiusJson)
        assertEquals(1, audiusTracks.size)
        assertEquals("audius:aud_99", audiusTracks.first().id)
        assertEquals("Mako", audiusTracks.first().artist)
        assertTrue(audiusTracks.first().contentUri.contains("/v1/tracks/aud_99/stream"))

        val archiveSearch = """
            {"response":{"docs":[{"identifier":"live-jazz-24bit","title":"Midnight Jazz Session 24bit","creator":"Quartet"}]}}
        """.trimIndent()
        val items = ArchiveLosslessClient.parseSearchIdentifiers(archiveSearch)
        assertEquals(1, items.size)
        assertEquals("live-jazz-24bit", items.first().identifier)

        val archiveMeta = """
            {
              "metadata": {"title": "Midnight Jazz 24bit", "creator": "Quartet"},
              "files": [
                {"name": "01 Blue Velvet.flac", "title": "Blue Velvet", "length": "242.5", "format": "24bit Flac"},
                {"name": "01 Blue Velvet.mp3", "length": "242.5"}
              ]
            }
        """.trimIndent()
        val flacTracks = ArchiveLosslessClient.parseFlacFilesFromMetadata(
            identifier = "live-jazz-24bit",
            fallbackTitle = "Midnight Jazz 24bit",
            fallbackArtist = "Quartet",
            rawJson = archiveMeta,
        )
        assertEquals(1, flacTracks.size)
        assertEquals("FLAC", flacTracks.first().codecLabel)
        assertEquals(24, flacTracks.first().bitDepth)
        assertEquals(96_000, flacTracks.first().sampleRateHz)
        assertTrue(flacTracks.first().contentUri.endsWith("01%20Blue%20Velvet.flac"))
    }

    @Test
    fun builtInAddonsEnableJioSaavnAudiusArchiveAndDisableRadioByDefault() {
        val byId = BuiltInAddons.defaults.associateBy { it.id }
        assertTrue(byId[BuiltInAddons.ID_JIOSAAVN]?.enabled == true)
        assertTrue(byId[BuiltInAddons.ID_AUDIUS]?.enabled == true)
        assertTrue(byId[BuiltInAddons.ID_ARCHIVE_FLAC]?.enabled == true)
        assertFalse(byId[BuiltInAddons.ID_HIRES_RADIO]?.enabled == true)
    }
}
