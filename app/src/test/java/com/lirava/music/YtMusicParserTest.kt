package com.lirava.music

import com.lirava.music.data.ytmusic.YtItemKind
import com.lirava.music.data.ytmusic.YtMusicParser
import com.lirava.music.model.TrackSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YtMusicParserTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `upsizes googleusercontent artwork URLs and preserves others`() {
        val raw = "https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"
        assertEquals("https://lh3.googleusercontent.com/abc=w544-h544-l90-rj", YtMusicParser.upsizeArtworkUrl(raw))

        val sRaw = "https://yt3.ggpht.com/xyz=s120-c-k-c0x00ffffff-no-rj"
        assertEquals("https://yt3.ggpht.com/xyz=w544-h544-l90-rj", YtMusicParser.upsizeArtworkUrl(sRaw))
    }

    @Test
    fun `parses minute and hour duration strings`() {
        assertEquals(225_000L, YtMusicParser.parseDurationText("3:45"))
        assertEquals(3_729_000L, YtMusicParser.parseDurationText("1:02:09"))
        assertEquals(0L, YtMusicParser.parseDurationText("Live"))
    }

    @Test
    fun `parses home carousel shelves and song items`() {
        val payload = """
        {
          "contents": {
            "singleColumnBrowseResultsRenderer": {
              "tabs": [{
                "tabRenderer": {
                  "content": {
                    "sectionListRenderer": {
                      "contents": [{
                        "musicCarouselShelfRenderer": {
                          "header": {
                            "musicCarouselShelfBasicHeaderRenderer": {
                              "title": { "runs": [{ "text": "Quick picks" }] }
                            }
                          },
                          "contents": [{
                            "musicTwoRowItemRenderer": {
                              "title": { "runs": [{ "text": "Instant Crush" }] },
                              "subtitle": {
                                "runs": [
                                  { "text": "Daft Punk", "navigationEndpoint": { "browseEndpoint": { "browseId": "UCartist1" } } }
                                ]
                              },
                              "navigationEndpoint": { "watchEndpoint": { "videoId": "a5uQMwRMHcs" } },
                              "thumbnailRenderer": {
                                "musicThumbnailRenderer": {
                                  "thumbnail": { "thumbnails": [{ "url": "https://lh3.googleusercontent.com/img=w120-h120-l90-rj" }] }
                                }
                              }
                            }
                          }, {
                            "musicTwoRowItemRenderer": {
                              "title": { "runs": [{ "text": "Random Access Memories" }] },
                              "subtitle": { "runs": [{ "text": "Album · Daft Punk" }] },
                              "navigationEndpoint": { "browseEndpoint": { "browseId": "MPREb_ram" } }
                            }
                          }]
                        }
                      }]
                    }
                  }
                }
              }]
            }
          }
        }
        """.trimIndent()

        val shelves = YtMusicParser.parseHomeOrExploreShelves(json.parseToJsonElement(payload).jsonObject)
        assertEquals(1, shelves.size)
        assertEquals("Quick picks", shelves[0].title)
        assertEquals(2, shelves[0].items.size)

        val song = shelves[0].items[0]
        assertEquals(YtItemKind.SONG, song.kind)
        assertEquals("a5uQMwRMHcs", song.videoId)
        val track = song.toTrack()
        assertNotNull(track)
        assertEquals(TrackSource.YOUTUBE_MUSIC, track!!.source)
        assertEquals("ytmusic://a5uQMwRMHcs", track.contentUri)
        assertEquals("Daft Punk", track.artist)

        val album = shelves[0].items[1]
        assertEquals(YtItemKind.ALBUM, album.kind)
        assertEquals("MPREb_ram", album.browseId)
    }

    @Test
    fun `parses two-column album detail and inherits album cover & artist`() {
        val payload = """
        {
          "contents": {
            "twoColumnBrowseResultsRenderer": {
              "tabs": [{
                "tabRenderer": {
                  "content": {
                    "sectionListRenderer": {
                      "contents": [{
                        "musicResponsiveHeaderRenderer": {
                          "title": { "runs": [{ "text": "Discovery" }] },
                          "straplineTextOne": { "runs": [{ "text": "Daft Punk" }] },
                          "subtitle": { "runs": [{ "text": "Album · 2001" }] },
                          "thumbnail": {
                            "musicThumbnailRenderer": {
                              "thumbnail": { "thumbnails": [{ "url": "https://lh3.googleusercontent.com/album=w226-h226-l90-rj" }] }
                            }
                          }
                        }
                      }]
                    }
                  }
                }
              }],
              "secondaryContents": {
                "sectionListRenderer": {
                  "contents": [{
                    "musicShelfRenderer": {
                      "contents": [{
                        "musicResponsiveListItemRenderer": {
                          "playlistItemData": { "videoId": "FGBhQbmPwH8" },
                          "flexColumns": [{
                            "musicResponsiveListItemFlexColumnRenderer": {
                              "text": { "runs": [{ "text": "One More Time" }] }
                            }
                          }],
                          "fixedColumns": [{
                            "musicResponsiveListItemFixedColumnRenderer": {
                              "text": { "runs": [{ "text": "5:20" }] }
                            }
                          }]
                        }
                      }]
                    }
                  }]
                }
              }
            }
          }
        }
        """.trimIndent()

        val detail = YtMusicParser.parseCollectionDetail("MPREb_disc", json.parseToJsonElement(payload).jsonObject)
        assertEquals("Discovery", detail.title)
        assertEquals(YtItemKind.ALBUM, detail.kind)
        assertEquals(1, detail.tracks.size)
        assertEquals("One More Time", detail.tracks[0].title)
        assertEquals("Daft Punk", detail.tracks[0].artist)
        assertEquals("Discovery", detail.tracks[0].album)
        assertEquals(320_000L, detail.tracks[0].durationMs)
        assertTrue(detail.tracks[0].artworkUri!!.contains("=w544-h544-l90-rj"))
    }

    @Test
    fun `parseRadioResponse handles wrapper renderers automix and radio continuations`() {
        val radioPayload = """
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
                                  "playlistPanelVideoRenderer": {
                                    "videoId": "vidSeed1",
                                    "title": { "runs": [{ "text": "Midnight City" }] },
                                    "shortBylineText": { "runs": [{ "text": "M83" }] },
                                    "lengthText": { "runs": [{ "text": "4:03" }] }
                                  }
                                },
                                {
                                  "playlistPanelVideoWrapperRenderer": {
                                    "primaryRenderer": {
                                      "playlistPanelVideoRenderer": {
                                        "videoId": "vidWrap2",
                                        "title": { "runs": [{ "text": "Wait" }] },
                                        "shortBylineText": { "runs": [{ "text": "M83" }] },
                                        "lengthText": { "runs": [{ "text": "5:43" }] }
                                      }
                                    }
                                  }
                                },
                                {
                                  "automixPreviewVideoRenderer": {
                                    "content": {
                                      "automixPlaylistVideoRenderer": {
                                        "navigationEndpoint": {
                                          "watchPlaylistEndpoint": {
                                            "playlistId": "RDAMVMvidSeed1",
                                            "params": "wAEB8gECKAE%3D"
                                          }
                                        }
                                      }
                                    }
                                  }
                                }
                              ],
                              "continuations": [
                                { "nextRadioContinuationData": { "continuation": "radioToken123" } }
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

        val parsed = YtMusicParser.parseRadioResponse(json.parseToJsonElement(radioPayload).jsonObject)
        assertEquals(2, parsed.tracks.size)
        assertEquals("yt:vidSeed1", parsed.tracks[0].id)
        assertEquals("yt:vidWrap2", parsed.tracks[1].id)
        assertEquals("Wait", parsed.tracks[1].title)
        assertEquals("RDAMVMvidSeed1", parsed.automixPlaylistId)
        assertEquals("wAEB8gECKAE%3D", parsed.automixParams)
        assertEquals("radioToken123", parsed.continuation)

        val continuationPayload = """
        {
          "continuationContents": {
            "playlistPanelContinuation": {
              "contents": [
                {
                  "playlistPanelVideoRenderer": {
                    "videoId": "vidCont3",
                    "title": { "runs": [{ "text": "Outro" }] },
                    "shortBylineText": { "runs": [{ "text": "M83" }] },
                    "lengthText": { "runs": [{ "text": "4:07" }] }
                  }
                }
              ]
            }
          }
        }
        """.trimIndent()

        val contParsed = YtMusicParser.parseRadioResponse(json.parseToJsonElement(continuationPayload).jsonObject)
        assertEquals(1, contParsed.tracks.size)
        assertEquals("yt:vidCont3", contParsed.tracks[0].id)
        assertEquals("Outro", contParsed.tracks[0].title)
    }
}
