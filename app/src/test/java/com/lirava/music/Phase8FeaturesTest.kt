package com.lirava.music

import com.lirava.music.data.addons.AddonCategory
import com.lirava.music.data.addons.AddonManager
import com.lirava.music.data.addons.AddonManifest
import com.lirava.music.data.addons.AddonManifestCodec
import com.lirava.music.data.addons.BuiltInAddons
import com.lirava.music.data.hires.HiResRadioCatalog
import com.lirava.music.data.hires.OpenSubsonicClient
import com.lirava.music.model.AudioQualityTier
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.ui.poster.PosterAspectRatio
import com.lirava.music.ui.poster.PosterConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase8FeaturesTest {

    @Test
    fun addonManifestCodecRoundTripsAndValidatesUrls() {
        val sample = AddonManifest(
            id = "test-hires",
            name = "Test Hi-Res",
            version = "1.2.0",
            author = "QA",
            description = "Endpoint test",
            category = AddonCategory.HIRES_AUDIO,
            enabled = true,
            config = mapOf("searchUrl" to "https://audio.example.com/search?q={query}"),
        )
        val encoded = AddonManifestCodec.encodeList(listOf(sample))
        val decoded = AddonManifestCodec.decodeList(encoded)
        assertEquals(1, decoded.size)
        assertEquals(sample.id, decoded.first().id)
        assertEquals(AddonCategory.HIRES_AUDIO, decoded.first().category)

        val badJson = """
            {"id":"bad","name":"Bad URL","category":"HIRES_AUDIO","config":{"serverUrl":"ftp://invalid-scheme"}}
        """.trimIndent()
        assertTrue(AddonManifestCodec.decode(badJson).isFailure)
        assertTrue(AddonManifestCodec.decode(BuiltInAddons.SAMPLE_HIRES_JSON).isSuccess)
    }

    @Test
    fun openSubsonicBuildsSaltedMd5AuthAndParsesHiResFlac() {
        val query = OpenSubsonicClient.buildAuthQuery("audiophile", "secret", saltOverride = "deadbeef")
        assertTrue(query.contains("u=audiophile"))
        assertTrue(query.contains("s=deadbeef"))
        val expectedToken = OpenSubsonicClient.md5Hex("secretdeadbeef")
        assertTrue(query.contains("t=$expectedToken"))

        val songRaw = """
            {
              "id": "track-99",
              "title": "Blue in Green",
              "artist": "Miles Davis",
              "album": "Kind of Blue",
              "duration": 327,
              "suffix": "flac",
              "contentType": "audio/flac",
              "bitRate": 5120,
              "samplingRate": 192000,
              "bitDepth": 24,
              "channelCount": 2,
              "coverArt": "al-1"
            }
        """.trimIndent()
        val obj = Json.parseToJsonElement(songRaw).jsonObject
        val track = OpenSubsonicClient.parseSongJson(obj, "https://music.local", "u", "p", "abc")
        assertEquals(TrackSource.HIRES_ONLINE, track?.source)
        assertEquals("FLAC", track?.codecLabel)
        assertEquals(AudioQualityTier.HI_RES_LOSSLESS, track?.qualityTier)
        assertEquals(192_000, track?.sampleRateHz)
        assertEquals(24, track?.bitDepth)
        assertTrue(track!!.contentUri.contains("format=raw"))
        assertTrue(track.artworkUri!!.contains("getCoverArt.view"))
    }

    @Test
    fun hiResRadioCatalogContainsValidLosslessAndHiResStreams() {
        assertTrue(HiResRadioCatalog.stations.size >= 6)
        assertTrue(HiResRadioCatalog.stations.all { it.contentUri.startsWith("https://") })
        assertTrue(HiResRadioCatalog.stations.all { it.source == TrackSource.HIRES_ONLINE })
        assertTrue(HiResRadioCatalog.stations.any { it.qualityTier == AudioQualityTier.HI_RES_LOSSLESS })
        assertTrue(HiResRadioCatalog.filter("Mother Earth").isNotEmpty())
        assertTrue(HiResRadioCatalog.filter("zzznomatch").isEmpty())
    }

    @Test
    fun sponsorBlockParserAndPosterConfigRespectBounds() {
        val rawSb = """
            [
              {"segment": [12.5, 28.0], "category": "music_offtopic"},
              {"segment": [45.0, 45.2], "category": "intro"}
            ]
        """.trimIndent()
        val ranges = AddonManager.parseSponsorBlockJson(rawSb)
        assertEquals(1, ranges.size)
        assertEquals(12_500L..28_000L, ranges.first())

        var cfg = PosterConfig()
        repeat(7) { idx ->
            cfg = cfg.withAddedTrack(
                Track(
                    id = "t$idx",
                    title = "Track $idx",
                    artist = "Artist",
                    album = "Album",
                    durationMs = 180_000L,
                    contentUri = "file:///t$idx.flac",
                ),
            )
        }
        assertEquals(PosterConfig.MAX_SONGS, cfg.tracks.size)
        assertEquals(1080, PosterAspectRatio.STORY_9_16.widthPx)
        assertEquals(1920, PosterAspectRatio.STORY_9_16.heightPx)
    }

    @Test
    fun missingTitleInSubsonicReturnsNull() {
        val obj = Json.parseToJsonElement("""{"id":"1"}""").jsonObject
        assertNull(OpenSubsonicClient.parseSongJson(obj, "https://a.b", "u", "p", "salt"))
    }
}
