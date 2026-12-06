package io.sadaftube.app

import io.sadaftube.app.data.auth.InnerTubeAccountClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthAndInnerTubeTest {

    @Test
    fun `extractSapisid extracts SAPISID or Secure-3PAPISID from cookie header`() {
        val header = "HSID=abc; SAPISID=my_secret_token/123; SID=xyz"
        assertEquals("my_secret_token/123", InnerTubeAccountClient.extractSapisid(header))

        val secureOnly = "SID=xyz; __Secure-3PAPISID=fallback_token"
        assertEquals("fallback_token", InnerTubeAccountClient.extractSapisid(secureOnly))

        assertNull(InnerTubeAccountClient.extractSapisid("SID=xyz; HSID=abc"))
    }

    @Test
    fun `buildSapisidHash produces valid deterministic SAPISIDHASH header`() {
        val header = InnerTubeAccountClient.buildSapisidHash(sapisid = "test_sapisid", timestampSec = 1700000000L)
        assertTrue(header.startsWith("SAPISIDHASH 1700000000_"))
        assertEquals(40, header.substringAfter("_").length)
        assertEquals(header, InnerTubeAccountClient.buildSapisidHash(sapisid = "test_sapisid", timestampSec = 1700000000L))
    }

    @Test
    fun `parseVideosFromBrowseJson extracts videoRenderer entries cleanly`() {
        val sampleJson = """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [
                    {
                      "tabRenderer": {
                        "content": {
                          "richGridRenderer": {
                            "contents": [
                              {
                                "richItemRenderer": {
                                  "content": {
                                    "videoRenderer": {
                                      "videoId": "dQw4w9WgXcQ",
                                      "title": { "runs": [ { "text": "Account Feed Video" } ] },
                                      "ownerText": {
                                        "runs": [
                                          {
                                            "text": "Sample Channel",
                                            "navigationEndpoint": {
                                              "browseEndpoint": { "browseId": "UCuAXFkgsw1L7xaCfnd5JJOw" }
                                            }
                                          }
                                        ]
                                      },
                                      "lengthText": { "simpleText": "3:33" },
                                      "publishedTimeText": { "simpleText": "2 days ago" },
                                      "thumbnail": {
                                        "thumbnails": [
                                          { "url": "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg" }
                                        ]
                                      }
                                    }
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

        val videos = InnerTubeAccountClient.parseVideosFromBrowseJson(sampleJson)
        assertEquals(1, videos.size)
        assertEquals("dQw4w9WgXcQ", videos[0].id)
        assertEquals("Account Feed Video", videos[0].title)
        assertEquals("Sample Channel", videos[0].channelName)
        assertEquals("UCuAXFkgsw1L7xaCfnd5JJOw", videos[0].channelId)
        assertEquals(213L, videos[0].durationSeconds)
    }

    @Test
    fun `parseVideosFromBrowseJson extracts modern lockupViewModel entries`() {
        val lockupJson = """
            {
              "contents": {
                "lockupViewModel": {
                  "contentId": "9bZkp7q19f0",
                  "contentType": "LOCKUP_CONTENT_TYPE_VIDEO",
                  "metadata": {
                    "lockupMetadataViewModel": {
                      "title": { "content": "Modern Home Feed Video" },
                      "metadata": {
                        "contentMetadataViewModel": {
                          "metadataRows": [
                            { "metadataParts": [ { "text": { "content": "My Subscribed Channel" } } ] },
                            { "metadataParts": [ { "text": { "content": "12K views" } }, { "text": { "content": "3 hours ago" } } ] }
                          ]
                        }
                      }
                    }
                  },
                  "contentImage": {
                    "thumbnailViewModel": {
                      "image": {
                        "sources": [
                          { "url": "https://i.ytimg.com/vi/9bZkp7q19f0/hqdefault.jpg" }
                        ]
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val videos = InnerTubeAccountClient.parseVideosFromBrowseJson(lockupJson)
        assertEquals(1, videos.size)
        assertEquals("9bZkp7q19f0", videos[0].id)
        assertEquals("Modern Home Feed Video", videos[0].title)
        assertEquals("My Subscribed Channel", videos[0].channelName)
    }

    @Test
    fun `isYouTubeHost only matches YouTube web hosts and rejects third-party hosts`() {
        assertTrue(io.sadaftube.app.data.extractor.OkHttpDownloader.isYouTubeWebHost("https://www.youtube.com/youtubei/v1/player"))
        assertTrue(io.sadaftube.app.data.extractor.OkHttpDownloader.isYouTubeWebHost("https://m.youtube.com/watch?v=abc"))
        org.junit.Assert.assertFalse(io.sadaftube.app.data.extractor.OkHttpDownloader.isYouTubeWebHost("https://youtubei.googleapis.com/youtubei/v1/player"))
        org.junit.Assert.assertFalse(io.sadaftube.app.data.extractor.OkHttpDownloader.isYouTubeWebHost("https://sponsor.ajay.app/api/skipSegments"))
        org.junit.Assert.assertFalse(io.sadaftube.app.data.extractor.OkHttpDownloader.isYouTubeWebHost("https://evil-youtube.com/watch"))
    }
}
