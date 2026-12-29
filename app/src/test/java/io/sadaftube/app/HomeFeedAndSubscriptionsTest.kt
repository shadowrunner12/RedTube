package io.sadaftube.app

import io.sadaftube.app.data.auth.InnerTubeAccountClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeedAndSubscriptionsTest {

    @Test
    fun parseAccountHomePageExtractsVideosRealChipsAndContinuation() {
        val raw = """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [
                    {
                      "tabRenderer": {
                        "content": {
                          "richGridRenderer": {
                            "header": {
                              "feedFilterChipBarRenderer": {
                                "contents": [
                                  {
                                    "chipCloudChipRenderer": {
                                      "text": { "simpleText": "All" },
                                      "isSelected": true
                                    }
                                  },
                                  {
                                    "chipCloudChipRenderer": {
                                      "text": { "runs": [{ "text": "Music" }] },
                                      "isSelected": false,
                                      "navigationEndpoint": {
                                        "continuationCommand": { "token": "CHIP_MUSIC_TOKEN" }
                                      }
                                    }
                                  }
                                ]
                              }
                            },
                            "contents": [
                              {
                                "richItemRenderer": {
                                  "content": {
                                    "videoRenderer": {
                                      "videoId": "abcdefghijk",
                                      "title": { "runs": [{ "text": "Sample Home Video" }] },
                                      "ownerText": { "runs": [{ "text": "My Channel" }] },
                                      "publishedTimeText": { "simpleText": "2 hours ago" },
                                      "lengthText": { "simpleText": "10:15" },
                                      "viewCountText": { "simpleText": "15K views" }
                                    }
                                  }
                                }
                              },
                              {
                                "continuationItemRenderer": {
                                  "continuationEndpoint": {
                                    "continuationCommand": { "token": "NEXT_PAGE_TOKEN_123" }
                                  }
                                }
                              }
                            ]
                          }
                        }
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val page = InnerTubeAccountClient.parseAccountHomePageJson(raw)
        assertEquals(1, page.videos.size)
        assertEquals("abcdefghijk", page.videos[0].id)
        assertEquals("2 hours ago", page.videos[0].uploadDate)
        assertEquals(2, page.chips.size)
        assertEquals("All", page.chips[0].label)
        assertTrue(page.chips[0].isSelected)
        assertEquals("Music", page.chips[1].label)
        assertEquals("CHIP_MUSIC_TOKEN", page.chips[1].continuationToken)
        assertFalse(page.chips[1].isSelected)
        assertEquals("NEXT_PAGE_TOKEN_123", page.continuationToken)
    }

    @Test
    fun parseAccountHomePageReadsAppendContinuationActions() {
        val raw = """
            {
              "onResponseReceivedActions": [
                {
                  "appendContinuationItemsAction": {
                    "continuationItems": [
                      {
                        "continuationItemRenderer": {
                          "continuationEndpoint": {
                            "continuationCommand": { "token": "APPEND_TOKEN_999" }
                          }
                        }
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val page = InnerTubeAccountClient.parseAccountHomePageJson(raw)
        assertEquals("APPEND_TOKEN_999", page.continuationToken)
    }

    @Test
    fun parseChannelsFromBrowseJsonParsesSubscribedChannelsAndToken() {
        val raw = """
            {
              "contents": {
                "sectionListRenderer": {
                  "contents": [
                    {
                      "channelRenderer": {
                        "channelId": "UC_CHANNEL_111",
                        "title": { "simpleText": "Subscribed Creator" },
                        "thumbnail": { "thumbnails": [{ "url": "//yt3.ggpht.com/avatar1.jpg" }] },
                        "subscriberCountText": { "simpleText": "1.5M subscribers" }
                      }
                    },
                    {
                      "continuationItemRenderer": {
                        "continuationEndpoint": {
                          "continuationCommand": { "token": "CH_NEXT_PAGE" }
                        }
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val (channels, token) = InnerTubeAccountClient.parseChannelsFromBrowseJson(raw)
        assertEquals(1, channels.size)
        assertEquals("UC_CHANNEL_111", channels[0].id)
        assertEquals("Subscribed Creator", channels[0].name)
        assertEquals("https://yt3.ggpht.com/avatar1.jpg", channels[0].avatarUrl)
        assertEquals(1_500_000L, channels[0].subscriberCount)
        assertEquals("CH_NEXT_PAGE", token)
    }

    @Test
    fun buildVideostatsUrlMergesParamsWithoutDuplicatesAndSwapsHost() {
        val url = InnerTubeAccountClient.buildVideostatsUrl(
            baseUrl = "https://s.youtube.com/api/stats/watchtime?ns=yt&el=detailpage&ver=2&fmt=243&docid=abc123def45",
            cpn = "CPNTEST123456789",
            currentTimeSec = 35L,
            elapsedRealSec = 40L,
            durationSec = 180L,
            isWatchtime = true,
            isFinal = true
        )
        assertNotNull(url)
        val u = url!!
        assertTrue(u.startsWith("https://www.youtube.com/api/stats/watchtime?"))
        assertEquals(1, Regex("(?<=[?&])ns=").findAll(u).count())
        assertEquals(1, Regex("(?<=[?&])el=").findAll(u).count())
        assertEquals(1, Regex("(?<=[?&])ver=").findAll(u).count())
        assertEquals(1, Regex("(?<=[?&])fmt=").findAll(u).count())
        assertTrue(u.contains("fmt=243"))
        assertTrue(u.contains("docid=abc123def45"))
        assertTrue(u.contains("cmt=35"))
        assertTrue(u.contains("et=35"))
        assertTrue(u.contains("c=WEB"))
        assertTrue(u.contains("final=1"))
        assertTrue(u.contains("state=paused"))
    }

    @Test
    fun parseWatchNextMetaReadsLiveSubscribedStatusAndChannelId() {
        val rawSubscribed = """
            {
              "contents": {
                "twoColumnWatchNextResults": {
                  "results": {
                    "results": {
                      "contents": [
                        {
                          "videoPrimaryInfoRenderer": {
                            "dateText": { "simpleText": "Dec 20, 2026" }
                          }
                        },
                        {
                          "videoSecondaryInfoRenderer": {
                            "owner": {
                              "videoOwnerRenderer": {
                                "subscriberCountText": { "simpleText": "2.4M subscribers" }
                              }
                            },
                            "subscribeButton": {
                              "subscribeButtonRenderer": {
                                "subscribed": true,
                                "channelId": "UCuAXFkgsw1L7xaCfnd5JJOw"
                              }
                            }
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()
        val meta = InnerTubeAccountClient.parseWatchNextMetaJson(rawSubscribed, "dQw4w9WgXcQ")
        assertEquals(true, meta.isSubscribed)
        assertEquals("UCuAXFkgsw1L7xaCfnd5JJOw", meta.channelId)
        assertEquals("Dec 20, 2026", meta.publishDate)
        assertEquals(2_400_000L, meta.subscriberCount)

        // Fallback to frameworkUpdates.entityBatchUpdate.mutations[*].payload.subscriptionStateEntity
        val rawEntityOnly = """
            {
              "frameworkUpdates": {
                "entityBatchUpdate": {
                  "mutations": [
                    {
                      "payload": {
                        "subscriptionStateEntity": {
                          "key": "EhhVQ3VBWEZrZ3N3MUw3eGFDZm5kNUpKT3cgMygB",
                          "subscribed": true
                        }
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val meta2 = InnerTubeAccountClient.parseWatchNextMetaJson(rawEntityOnly, "dQw4w9WgXcQ")
        assertEquals(true, meta2.isSubscribed)
    }

    @Test
    fun parseChannelsFromGuideAndGridChannelRenderers() {
        val raw = """
            {
              "items": [
                {
                  "guideSubscriptionsSectionRenderer": {
                    "items": [
                      {
                        "guideEntryRenderer": {
                          "navigationEndpoint": {
                            "browseEndpoint": { "browseId": "UC12345678901234567890" }
                          },
                          "formattedTitle": { "simpleText": "Guide Sub Channel" },
                          "thumbnail": { "thumbnails": [{ "url": "https://yt3.ggpht.com/g1.jpg" }] }
                        }
                      }
                    ]
                  }
                },
                {
                  "gridChannelRenderer": {
                    "channelId": "UC09876543210987654321",
                    "title": { "simpleText": "Grid Sub Channel" }
                  }
                }
              ]
            }
        """.trimIndent()
        val (channels, _) = InnerTubeAccountClient.parseChannelsFromBrowseJson(raw)
        assertEquals(2, channels.size)
        assertEquals("UC12345678901234567890", channels[0].id)
        assertEquals("Guide Sub Channel", channels[0].name)
        assertEquals("UC09876543210987654321", channels[1].id)
        assertEquals("Grid Sub Channel", channels[1].name)
    }

    @Test
    fun webViewPoTokenProviderParsesChallengeAndAppendsPotParam() {
        val html = """
            <script>ytcfg.set({"EVENT_ID":"EVT_12345","HL":"en"});</script>
            <script>window.ytAtN(1, { R: "{\"bgChallenge\":{\"interpreterUrl\":{\"privateDoNotAccessOrElseTrustedResourceUrlWrappedValue\":\"//www.google.com/js/th/AbCdEfGhIjKlMnOpQrStUvWxYz1234.js\"},\"interpreterHash\":\"h1\",\"program\":\"prog1\",\"globalName\":\"bgVm\"}}" });</script>
        """.trimIndent()
        val ctx = io.sadaftube.app.data.auth.WebViewPoTokenProvider.extractWebPageAttestationContext(html)
        assertNotNull(ctx)
        assertEquals("EVT_12345", ctx!!.eventId)
        val interpUrl = io.sadaftube.app.data.auth.WebViewPoTokenProvider.parseAttestationInterpreterUrl(ctx.challenge)
        assertEquals("https://www.google.com/js/th/AbCdEfGhIjKlMnOpQrStUvWxYz1234.js", interpUrl)

        val evilChallenge = """{"bgChallenge":{"interpreterUrl":{"privateDoNotAccessOrElseTrustedResourceUrlWrappedValue":"https://evil.example.com/botguard.js"}}}"""
        assertEquals(null, io.sadaftube.app.data.auth.WebViewPoTokenProvider.parseAttestationInterpreterUrl(evilChallenge))

        val integrity = io.sadaftube.app.data.auth.WebViewPoTokenProvider.parseIntegrityTokenData("""["AQIDBA==", 3600]""")
        assertNotNull(integrity)
        assertEquals(3600L, integrity!!.lifetimeSeconds)
        assertEquals("new Uint8Array([1,2,3,4])", integrity.tokenUint8Js)

        val withPot = io.sadaftube.app.data.auth.WebViewPoTokenProvider.appendPoTokenParam(
            "https://rr1---sn.googlevideo.com/videoplayback?itag=137&pot=old",
            "NEW_POT_TOKEN"
        )
        assertTrue(withPot.contains("pot=NEW_POT_TOKEN"))
        assertFalse(withPot.contains("pot=old"))
    }

    @Test
    fun buildFullAuthHeaderRespectsCustomMusicOrigin() {
        val cookie = "SAPISID=test_sapi; __Secure-3PAPISID=test_sapi"
        val webAuth = InnerTubeAccountClient.buildFullAuthHeader(cookie, "test_sapi", 1700000000L, "https://www.youtube.com")
        val musicAuth = InnerTubeAccountClient.buildFullAuthHeader(cookie, "test_sapi", 1700000000L, "https://music.youtube.com")
        assertTrue(webAuth.contains("SAPISIDHASH 1700000000_"))
        assertTrue(musicAuth.contains("SAPISIDHASH 1700000000_"))
        assertFalse(webAuth == musicAuth)
    }
}

