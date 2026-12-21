package io.sadaftube.app

import io.sadaftube.app.data.auth.InnerTubeAccountClient
import io.sadaftube.app.data.extractor.YouTubeExtractorService
import io.sadaftube.app.domain.model.AppSettings
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.player.PlayerUiState
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistsLiveAndQueueTest {

    @Test
    fun `extractPlaylistId parses YouTube playlist URLs and raw playlist IDs`() {
        val extractor = YouTubeExtractorService(OkHttpClient())

        assertEquals(
            "PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI",
            extractor.extractPlaylistId("https://www.youtube.com/playlist?list=PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI")
        )
        assertEquals(
            "PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI",
            extractor.extractPlaylistId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI")
        )
        assertEquals(
            "OLAK5uy_n1234567890abcdef",
            extractor.extractPlaylistId("OLAK5uy_n1234567890abcdef")
        )
        assertEquals(
            "UUuAXFkgsw1L7xaCfnd5JJOw",
            extractor.extractPlaylistId("UUuAXFkgsw1L7xaCfnd5JJOw")
        )
        assertNull(extractor.extractPlaylistId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(extractor.extractPlaylistId("dQw4w9WgXcQ"))
    }

    @Test
    fun `parsePlayerResponseJson distinguishes active live broadcast from archived livestream VOD`() {
        val activeLiveJson = """
            {
              "playabilityStatus": { "status": "OK" },
              "videoDetails": {
                "videoId": "Oy9oIHgXssI",
                "title": "24/7 Live News Stream",
                "author": "Live Channel",
                "channelId": "UC_LIVE_1",
                "lengthSeconds": "0",
                "viewCount": "4820",
                "isLive": true,
                "isLiveContent": true
              },
              "streamingData": {
                "hlsManifestUrl": "https://manifest.googlevideo.com/api/manifest/hls_playlist/id/Oy9oIHgXssI/file/index.m3u8"
              }
            }
        """.trimIndent()

        val liveDetails = InnerTubeAccountClient.parsePlayerResponseJson(activeLiveJson, "Oy9oIHgXssI")
        assertNotNull(liveDetails)
        assertTrue(liveDetails!!.video.isLive)
        assertEquals(
            "https://manifest.googlevideo.com/api/manifest/hls_playlist/id/Oy9oIHgXssI/file/index.m3u8",
            liveDetails.hlsUrl
        )

        val archivedVodJson = """
            {
              "playabilityStatus": { "status": "OK" },
              "videoDetails": {
                "videoId": "aircAruvnKk",
                "title": "Archived Stream Recording",
                "author": "Tech Channel",
                "channelId": "UC_VOD_1",
                "lengthSeconds": "3600",
                "viewCount": "95000",
                "isLiveContent": true
              },
              "streamingData": {
                "hlsManifestUrl": "https://manifest.googlevideo.com/api/manifest/hls_variant/vod/index.m3u8",
                "adaptiveFormats": [
                  {
                    "itag": 137,
                    "url": "https://rr1.googlevideo.com/videoplayback?id=vod",
                    "mimeType": "video/mp4; codecs=\"avc1.640028\"",
                    "bitrate": 2500000,
                    "width": 1920,
                    "height": 1080,
                    "fps": 30,
                    "qualityLabel": "1080p",
                    "initRange": { "start": "0", "end": "740" },
                    "indexRange": { "start": "741", "end": "4200" }
                  },
                  {
                    "itag": 140,
                    "url": "https://rr1.googlevideo.com/videoplayback?id=vodaudio",
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "bitrate": 128000,
                    "initRange": { "start": "0", "end": "631" },
                    "indexRange": { "start": "632", "end": "3900" }
                  }
                ]
              }
            }
        """.trimIndent()

        val vodDetails = InnerTubeAccountClient.parsePlayerResponseJson(archivedVodJson, "aircAruvnKk")
        assertNotNull(vodDetails)
        assertFalse(vodDetails!!.video.isLive)
        assertEquals(1, vodDetails.videoOnlyStreams.size)
        assertEquals(1, vodDetails.audioStreams.size)
    }

    @Test
    fun `parseVideosFromBrowseJson detects LIVE_NOW badges and channel avatar`() {
        val liveSearchJson = """
            {
              "contents": {
                "videoRenderer": {
                  "videoId": "3ZEYj1b1YKs",
                  "title": { "runs": [ { "text": "Live Coding Session" } ] },
                  "ownerText": {
                    "runs": [
                      {
                        "text": "Dev Live",
                        "navigationEndpoint": { "browseEndpoint": { "browseId": "UC_DEV" } }
                      }
                    ]
                  },
                  "badges": [
                    {
                      "metadataBadgeRenderer": {
                        "style": "BADGE_STYLE_TYPE_LIVE_NOW",
                        "label": "LIVE"
                      }
                    }
                  ],
                  "channelThumbnailSupportedRenderers": {
                    "channelThumbnailWithLinkRenderer": {
                      "thumbnail": {
                        "thumbnails": [
                          { "url": "https://yt3.ggpht.com/dev_avatar=s68" }
                        ]
                      }
                    }
                  },
                  "thumbnail": {
                    "thumbnails": [
                      { "url": "https://i.ytimg.com/vi/3ZEYj1b1YKs/hqdefault_live.jpg" }
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val items = InnerTubeAccountClient.parseVideosFromBrowseJson(liveSearchJson)
        assertEquals(1, items.size)
        assertTrue(items[0].isLive)
        assertEquals("https://yt3.ggpht.com/dev_avatar=s68", items[0].channelAvatarUrl)
    }

    @Test
    fun `PlayerUiState queue bounds and default YouTube palette setting work accurately`() {
        assertFalse(AppSettings().dynamicColor)

        val v1 = VideoItem(id = "v1", title = "One", channelName = "Ch", thumbnailUrl = "")
        val v2 = VideoItem(id = "v2", title = "Two", channelName = "Ch", thumbnailUrl = "")
        val v3 = VideoItem(id = "v3", title = "Three", channelName = "Ch", thumbnailUrl = "")

        val emptyState = PlayerUiState()
        assertFalse(emptyState.hasActiveQueue)
        assertFalse(emptyState.hasNextInQueue)
        assertFalse(emptyState.hasPreviousInQueue)

        val firstTrackState = PlayerUiState(queueTitle = "My Mix", queueVideos = listOf(v1, v2, v3), queueIndex = 0)
        assertTrue(firstTrackState.hasActiveQueue)
        assertTrue(firstTrackState.hasNextInQueue)
        assertFalse(firstTrackState.hasPreviousInQueue)

        val middleTrackState = firstTrackState.copy(queueIndex = 1)
        assertTrue(middleTrackState.hasNextInQueue)
        assertTrue(middleTrackState.hasPreviousInQueue)

        val lastTrackState = firstTrackState.copy(queueIndex = 2)
        assertFalse(lastTrackState.hasNextInQueue)
        assertTrue(lastTrackState.hasPreviousInQueue)
    }
}
