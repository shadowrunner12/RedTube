package io.sadaftube.app

import io.sadaftube.app.data.auth.GoogleSession
import io.sadaftube.app.data.auth.InnerTubeAccountClient
import io.sadaftube.app.data.extractor.OkHttpDownloader
import io.sadaftube.app.player.YouTubePlaybackHttp
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class PlaybackHttpAndDownloaderTest {

    @Test
    fun `OkHttpDownloader never leaks Web cookies onto VISIONOS InnerTube requests without X-YouTube-Client-Name`() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"playabilityStatus":{"status":"OK"}}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"contents":{}}"""))
        server.start()
        try {
            val baseClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val orig = chain.request()
                    val redirected = orig.url.newBuilder()
                        .scheme("http")
                        .host(server.hostName)
                        .port(server.port)
                        .build()
                    chain.proceed(orig.newBuilder().url(redirected).build())
                }
                .build()

            val session = GoogleSession(
                cookieHeader = "SID=abc; SAPISID=my_sapisid_secret",
                sapisid = "my_sapisid_secret"
            )
            val downloader = OkHttpDownloader(
                client = baseClient,
                sessionProvider = { session },
                isIncognitoProvider = { false }
            )

            // 1. VISIONOS request to www.youtube.com/youtubei/v1/player WITHOUT X-YouTube-Client-Name header
            val visionPayload = """{"context":{"client":{"clientName":"VISIONOS","clientVersion":"0.1"}},"videoId":"dQw4w9WgXcQ"}"""
                .toByteArray(Charsets.UTF_8)
            val visionReq = org.schabi.newpipe.extractor.downloader.Request.Builder()
                .post("https://www.youtube.com/youtubei/v1/player?prettyPrint=false", visionPayload)
                .addHeader("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15")
                .addHeader("X-Goog-Api-Format-Version", "2")
                .build()
            downloader.execute(visionReq)

            val recordedVision = server.takeRequest()
            assertNull("VISIONOS request must not carry Web Cookie", recordedVision.getHeader("Cookie"))
            assertNull("VISIONOS request must not carry SAPISIDHASH Authorization", recordedVision.getHeader("Authorization"))
            assertNull("VISIONOS request must not carry Web Origin", recordedVision.getHeader("Origin"))

            // 2. WEB request to www.youtube.com/youtubei/v1/browse WITH X-YouTube-Client-Name: 1
            val webPayload = """{"context":{"client":{"clientName":"WEB","clientVersion":"2.20260708.00.00"}}}"""
                .toByteArray(Charsets.UTF_8)
            val webReq = org.schabi.newpipe.extractor.downloader.Request.Builder()
                .post("https://www.youtube.com/youtubei/v1/browse?prettyPrint=false", webPayload)
                .addHeader("X-YouTube-Client-Name", "1")
                .build()
            downloader.execute(webReq)

            val recordedWeb = server.takeRequest()
            assertTrue(recordedWeb.getHeader("Cookie").orEmpty().contains("SAPISID=my_sapisid_secret"))
            assertTrue(recordedWeb.getHeader("Authorization").orEmpty().contains("SAPISIDHASH"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `YouTubePlaybackHttp transforms googlevideo DASH request to POST 0x78_00 with rn and range query params`() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("OK"))
        server.start()
        try {
            val dashClient = YouTubePlaybackHttp.buildClient(
                base = OkHttpClient(),
                rangeParameterEnabled = true,
                rnParameterEnabled = true
            ).newBuilder()
                .addInterceptor { chain ->
                    val orig = chain.request()
                    val redirected = orig.url.newBuilder()
                        .scheme("http")
                        .host(server.hostName)
                        .port(server.port)
                        .build()
                    chain.proceed(orig.newBuilder().url(redirected).build())
                }
                .build()

            val streamUrl = "https://rr1---sn-test.googlevideo.com/videoplayback?expire=1999999999&itag=140&c=VISIONOS"
            val req = Request.Builder()
                .url(streamUrl.toHttpUrl())
                .header("Range", "bytes=0-650")
                .build()

            dashClient.newCall(req).execute().use { resp ->
                assertEquals(206, resp.code)
            }

            val recorded = server.takeRequest()
            assertEquals("POST", recorded.method)
            assertArrayEquals(byteArrayOf(0x78, 0x00), recorded.body.readByteArray())
            assertNull("Range header must be moved to query param in DASH mode", recorded.getHeader("Range"))
            val path = recorded.path.orEmpty()
            assertTrue("URL must contain &range=0-650, got $path", path.contains("range=0-650"))
            assertTrue("URL must contain &rn=, got $path", path.contains("rn="))
            assertEquals(
                org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.getVisionOsUserAgent(null),
                recorded.getHeader("User-Agent")
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `parsePlayerResponseJson generates DASH MPD manifest when initRange and indexRange are present`() {
        val samplePlayerJson = """
            {
              "playabilityStatus": { "status": "OK" },
              "videoDetails": {
                "videoId": "dQw4w9WgXcQ",
                "title": "DASH Manifest Test",
                "author": "Rick",
                "channelId": "UCuAXFkgsw1L7xaCfnd5JJOw",
                "lengthSeconds": "212",
                "viewCount": "1000"
              },
              "streamingData": {
                "adaptiveFormats": [
                  {
                    "itag": 140,
                    "url": "https://rr1---sn-test.googlevideo.com/videoplayback?itag=140&c=TVHTML5",
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "bitrate": 129500,
                    "initRange": { "start": "0", "end": "631" },
                    "indexRange": { "start": "632", "end": "903" },
                    "approxDurationMs": "212000",
                    "contentLength": "3421000",
                    "audioSampleRate": "44100",
                    "audioChannels": 2
                  }
                ]
              }
            }
        """.trimIndent()

        val details = InnerTubeAccountClient.parsePlayerResponseJson(
            rawJson = samplePlayerJson,
            videoId = "dQw4w9WgXcQ",
            userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
        )
        assertNotNull(details)
        assertEquals(1, details!!.audioStreams.size)
        val audio = details.audioStreams.first()
        assertNotNull("Expected generated DASH manifest XML for adaptive itag 140", audio.dashManifest)
        assertTrue(audio.dashManifest!!.contains("<MPD"))
        assertEquals("Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version", audio.userAgent)
    }
}
