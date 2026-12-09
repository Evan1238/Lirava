package com.lirava.music

import com.lirava.music.data.ytmusic.YtMusicParser
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import com.lirava.music.playback.UpNextQueueBuilder
import com.lirava.music.ui.poster.PosterVideoExporter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase14FeaturesTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun upNextQueueBuilderFiltersVideosDeduplicatesRecordingsAndCapsArtists() {
        val seed = track("yt:seed", "After Hours", "The Weeknd")
        val videoDuplicate = YtMusicParser.YtRadioCandidate(
            track = track("yt:vid1", "Starboy", "The Weeknd"),
            isVideo = true,
        )
        val studioDupRecording = YtMusicParser.YtRadioCandidate(
            track = track("yt:dup_id", "After Hours (Official Audio)", "The Weeknd - Topic"),
            isVideo = false,
        )
        val reorderedCollabSeed = track("yt:collab1", "Die For You", "The Weeknd, Ariana Grande")
        val reorderedCollabCand = YtMusicParser.YtRadioCandidate(
            track = track("yt:collab2", "Die For You [Official Video]", "Ariana Grande & The Weeknd"),
            isVideo = false,
        )
        val otherA1 = YtMusicParser.YtRadioCandidate(track("yt:a1", "Nightcall", "Kavinsky"), isVideo = false)
        val otherA2 = YtMusicParser.YtRadioCandidate(track("yt:a2", "Odd Look", "Kavinsky"), isVideo = false)
        val otherA3 = YtMusicParser.YtRadioCandidate(track("yt:a3", "Pacific Coast Highway", "Kavinsky"), isVideo = false)

        val result = UpNextQueueBuilder.extend(
            existing = listOf(seed, reorderedCollabSeed),
            candidates = listOf(
                videoDuplicate,
                studioDupRecording,
                reorderedCollabCand,
                otherA1,
                otherA2,
                otherA3,
            ),
            limit = UpNextQueueBuilder.MAX_QUEUED_AUTOPLAY,
        )

        // videoDuplicate dropped because studio tracks exist; dup & reordered collab skipped; 3rd Kavinsky capped at 2
        assertEquals(listOf("yt:a1", "yt:a2"), result.map { it.id })
    }

    @Test
    fun upNextQueueBuilderSameRecordingPreservesRemixesAndCovers() {
        assertEquals(
            "kesariya",
            UpNextQueueBuilder.normalisedTitle("Kesariya (From \"Brahmastra\") | Official Video"),
        )
        val orig = track("yt:1", "Creepin'", "Metro Boomin, The Weeknd, 21 Savage")
        val remix = track("yt:2", "Creepin' (Diddy Remix)", "Metro Boomin, The Weeknd, 21 Savage")
        assertFalse(UpNextQueueBuilder.isSameRecording(orig, remix))

        val reordered = track("yt:3", "Creepin' (Official Audio)", "21 Savage, The Weeknd & Metro Boomin")
        assertTrue(UpNextQueueBuilder.isSameRecording(orig, reordered))
    }

    @Test
    fun upNextQueueBuilderRejectsSameTitleCoversAndUnwantedVariants() {
        val seed = track("yt:seed_sial", "Sial", "Mahalini")
        val sameTitleCover = YtMusicParser.YtRadioCandidate(
            track = track("yt:cov1", "Sial (Acoustic Cover)", "Other Singer"),
            isVideo = false,
        )
        val sameTitleDifferentArtist = YtMusicParser.YtRadioCandidate(
            track = track("yt:cov2", "Sial", "Another Artist"),
            isVideo = false,
        )
        val slowed = YtMusicParser.YtRadioCandidate(
            track = track("yt:slow", "Kisah Sempurna (Slowed + Reverb)", "Mahalini"),
            isVideo = false,
        )
        val shortClip = YtMusicParser.YtRadioCandidate(
            track = Track(
                id = "yt:short",
                title = "Bohongi Hati",
                artist = "Mahalini",
                album = "Single",
                durationMs = 28_000L,
                contentUri = "ytmusic://short",
                source = TrackSource.YOUTUBE_MUSIC,
            ),
            isVideo = false,
        )
        val zeroDurValid = YtMusicParser.YtRadioCandidate(
            track = Track(
                id = "yt:valid0",
                title = "Tak Segampang Itu",
                artist = "Anggi Marito",
                album = "Single",
                durationMs = 0L,
                contentUri = "ytmusic://valid0",
                source = TrackSource.YOUTUBE_MUSIC,
            ),
            isVideo = false,
        )
        val validNext = YtMusicParser.YtRadioCandidate(
            track = track("yt:valid1", "Komang", "Raim Laode"),
            isVideo = false,
        )

        val extended = UpNextQueueBuilder.extend(
            existing = listOf(seed),
            candidates = listOf(
                sameTitleCover,
                sameTitleDifferentArtist,
                slowed,
                shortClip,
                zeroDurValid,
                validNext,
            ),
            limit = UpNextQueueBuilder.MAX_QUEUED_AUTOPLAY,
        )

        assertEquals(listOf("yt:valid0", "yt:valid1"), extended.map { it.id })
    }

    @Test
    fun parseRadioResponsePrefersAudioCounterpartOverMusicVideo() {
        val payload = """
        {
          "contents": {
            "singleColumnMusicWatchNextResultsRenderer": {
              "tabbedRenderer": {
                "watchNextTabbedResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "musicQueueRenderer": {
                          "content": {
                            "playlistPanelRenderer": {
                              "contents": [
                                {
                                  "playlistPanelVideoWrapperRenderer": {
                                    "primaryRenderer": {
                                      "playlistPanelVideoRenderer": {
                                        "videoId": "omvVideo99",
                                        "title": { "runs": [{ "text": "About You (Official Video)" }] },
                                        "longBylineText": {
                                          "runs": [
                                            { "text": "The 1975" },
                                            { "text": " • " },
                                            { "text": "98M views" }
                                          ]
                                        },
                                        "lengthText": { "runs": [{ "text": "5:26" }] }
                                      }
                                    },
                                    "counterpart": [{
                                      "counterpartRenderer": {
                                        "playlistPanelVideoRenderer": {
                                          "videoId": "atvStudio99",
                                          "title": { "runs": [{ "text": "About You" }] },
                                          "longBylineText": {
                                            "runs": [
                                              { "text": "The 1975" },
                                              { "text": " • " },
                                              { "text": "Being Funny in a Foreign Language" }
                                            ]
                                          },
                                          "lengthText": { "runs": [{ "text": "5:26" }] },
                                          "navigationEndpoint": {
                                            "watchEndpoint": {
                                              "videoId": "atvStudio99",
                                              "watchEndpointMusicSupportedConfigs": {
                                                "watchEndpointMusicConfig": {
                                                  "musicVideoType": "MUSIC_VIDEO_TYPE_ATV"
                                                }
                                              }
                                            }
                                          }
                                        }
                                      }
                                    }]
                                  }
                                }
                              ]
                            }
                          }
                        }
                      }
                    }
                  }]
                }
              }
            }
          }
        }
        """.trimIndent()

        val resp = YtMusicParser.parseRadioResponse(json.parseToJsonElement(payload).jsonObject)
        assertEquals(1, resp.candidates.size)
        assertEquals("yt:atvStudio99", resp.candidates[0].track.id)
        assertEquals("About You", resp.candidates[0].track.title)
        assertEquals("The 1975", resp.candidates[0].track.artist)
        assertFalse(resp.candidates[0].isVideo)
    }

    @Test
    fun posterAudioClipWindowClampsStartAndDurationSafely() {
        // Normal 3:30 song asking 15s at 0:30 -> exact 30s..45s
        assertEquals(30_000L to 15_000L, PosterVideoExporter.computeAudioClipWindow(210_000L, 30_000L, 15))
        // Start too close to end (205s in 210s song) -> shifts start back cleanly to 195s
        assertEquals(195_000L to 15_000L, PosterVideoExporter.computeAudioClipWindow(210_000L, 205_000L, 15))
        // Very short 10s track asking 30s clip -> clamps clip to 10s, start to 0ms
        assertEquals(0L to 10_000L, PosterVideoExporter.computeAudioClipWindow(10_000L, 5_000L, 30))
        // Unknown duration (0ms) -> respects requested start & clamped 5..30s duration
        assertEquals(20_000L to 20_000L, PosterVideoExporter.computeAudioClipWindow(0L, 20_000L, 20))
    }

    private fun track(id: String, title: String, artist: String) = Track(
        id = id,
        title = title,
        artist = artist,
        album = "Single",
        durationMs = 210_000L,
        contentUri = "ytmusic://${id.removePrefix("yt:")}",
        source = TrackSource.YOUTUBE_MUSIC,
    )
}
