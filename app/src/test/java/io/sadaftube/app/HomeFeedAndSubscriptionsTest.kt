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
    fun buildVideostatsUrlMergesParamsWithoutDuplicates() {
        val url = InnerTubeAccountClient.buildVideostatsUrl(
            baseUrl = "https://s.youtube.com/api/stats/watchtime?ns=yt&el=detailpage&ver=2&fmt=243&docid=abc123def45",
            cpn = "CPNTEST123456789",
            currentTimeSec = 35L,
            elapsedRealSec = 40L,
            durationSec = 180L,
            isWatchtime = true
        )
        assertNotNull(url)
        val u = url!!
        assertEquals(1, Regex("(?<=[?&])ns=").findAll(u).count())
        assertEquals(1, Regex("(?<=[?&])el=").findAll(u).count())
        assertEquals(1, Regex("(?<=[?&])ver=").findAll(u).count())
        assertEquals(1, Regex("(?<=[?&])fmt=").findAll(u).count())
        assertTrue(u.contains("fmt=243"))
        assertTrue(u.contains("docid=abc123def45"))
        assertTrue(u.contains("cmt=35"))
        assertTrue(u.contains("et=35"))
    }
}
