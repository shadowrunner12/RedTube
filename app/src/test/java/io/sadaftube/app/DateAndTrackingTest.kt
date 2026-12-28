package io.sadaftube.app

import io.sadaftube.app.data.auth.InnerTubeAccountClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DateAndTrackingTest {

    @Test
    fun formatIsoDateConvertsIsoAndPreservesHumanStrings() {
        assertEquals("Dec 14, 2026", InnerTubeAccountClient.formatIsoDate("2026-12-14"))
        assertEquals("Jan 5, 2025", InnerTubeAccountClient.formatIsoDate("2025-01-05T10:30:00Z"))
        assertEquals("2 days ago", InnerTubeAccountClient.formatIsoDate("2 days ago"))
        assertEquals("", InnerTubeAccountClient.formatIsoDate(""))
        assertEquals("", InnerTubeAccountClient.formatIsoDate(null))
    }

    @Test
    fun parseSubscriberCountParsesCommonSuffixes() {
        assertEquals(1_230_000L, InnerTubeAccountClient.parseSubscriberCount("1.23M subscribers"))
        assertEquals(420_000L, InnerTubeAccountClient.parseSubscriberCount("420K subscribers"))
        assertEquals(950L, InnerTubeAccountClient.parseSubscriberCount("950 subscribers"))
        assertEquals(-1L, InnerTubeAccountClient.parseSubscriberCount(""))
        assertEquals(-1L, InnerTubeAccountClient.parseSubscriberCount(null))
    }

    @Test
    fun parsePlayerResponseExtractsPublishDateFromMicroformat() {
        val rawJson = """
            {
              "playabilityStatus": { "status": "OK" },
              "videoDetails": {
                "videoId": "abc123def45",
                "title": "Sample Video",
                "author": "Creator",
                "channelId": "UC1234567890",
                "lengthSeconds": "120",
                "viewCount": "54321"
              },
              "microformat": {
                "playerMicroformatRenderer": {
                  "publishDate": "2026-08-09"
                }
              },
              "streamingData": {
                "formats": [
                  {
                    "itag": 18,
                    "url": "https://rr1---sn-test.googlevideo.com/videoplayback?itag=18",
                    "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                    "height": 360,
                    "bitrate": 500000
                  }
                ]
              }
            }
        """.trimIndent()
        val parsed = InnerTubeAccountClient.parsePlayerResponseJson(rawJson, "abc123def45")
        assertNotNull(parsed)
        assertEquals("Aug 9, 2026", parsed!!.video.uploadDate)
    }

    @Test
    fun buildVideostatsUrlFormatsStartAndWatchtimeRequestsSafely() {
        val startUrl = InnerTubeAccountClient.buildVideostatsUrl(
            baseUrl = "https://s.youtube.com/api/stats/playback?cl=123&docid=abc123def45",
            cpn = "CPN1234567890123",
            currentTimeSec = 0L,
            elapsedRealSec = 1L,
            isWatchtime = false
        )
        assertNotNull(startUrl)
        assertTrue(startUrl!!.contains("&cpn=CPN1234567890123"))
        assertTrue(startUrl.contains("&cmt=0"))
        assertTrue(startUrl.contains("&ver=2"))

        val wtUrl = InnerTubeAccountClient.buildVideostatsUrl(
            baseUrl = "https://s.youtube.com/api/stats/watchtime?cl=123&docid=abc123def45",
            cpn = "CPN1234567890123",
            currentTimeSec = 45L,
            elapsedRealSec = 48L,
            durationSec = 300L,
            isWatchtime = true
        )
        assertNotNull(wtUrl)
        assertTrue(wtUrl!!.contains("&et=45"))
        assertTrue(wtUrl.contains("&len=300"))
        assertTrue(wtUrl.contains("&state=playing"))

        assertNull(
            InnerTubeAccountClient.buildVideostatsUrl(
                baseUrl = "https://evil.example.com/stats",
                cpn = "CPN",
                currentTimeSec = 0L,
                elapsedRealSec = 1L
            )
        )
    }

    @Test
    fun parseHlsMasterVariantsExtractsSelectableResolutions() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=640x360,FRAME-RATE=30.0
            https://manifest.googlevideo.com/api/manifest/hls_playlist/360.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=3500000,RESOLUTION=1920x1080,FRAME-RATE=60.0
            https://manifest.googlevideo.com/api/manifest/hls_playlist/1080p60.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1800000,RESOLUTION=1280x720,FRAME-RATE=30.0
            https://manifest.googlevideo.com/api/manifest/hls_playlist/720.m3u8
        """.trimIndent()
        val variants = InnerTubeAccountClient.parseHlsMasterVariants(m3u8, "TestUA")
        assertEquals(3, variants.size)
        assertEquals(1080, variants[0].height)
        assertEquals(60, variants[0].fps)
        assertEquals("1080p60", variants[0].label)
        assertEquals("application/x-mpegURL", variants[0].mimeType)
        assertEquals(720, variants[1].height)
        assertEquals(360, variants[2].height)
    }
}
