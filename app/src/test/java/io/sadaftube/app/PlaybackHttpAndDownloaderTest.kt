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
        assertEquals(
            org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.getVisionOsUserAgent(null),
            YouTubePlaybackHttp.resolveUserAgent("https://rr1---sn-test.googlevideo.com/videoplayback?c=VISIONOS")
        )
        assertEquals(
            "Mozilla/5.0 (PlayStation; PlayStation 4/12.02) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.4 Safari/605.1.15",
            YouTubePlaybackHttp.resolveUserAgent("https://rr1---sn-test.googlevideo.com/videoplayback?c=TVHTML5_SIMPLY_EMBEDDED_PLAYER")
        )
        assertNotNull(details)
        assertEquals(1, details!!.audioStreams.size)
        val audio = details.audioStreams.first()
        assertNotNull("Expected generated DASH manifest XML for adaptive itag 140", audio.dashManifest)
        assertTrue(audio.dashManifest!!.contains("<MPD"))
        assertEquals("Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version", audio.userAgent)
    }

    @Test
    fun `YouTubeCipherSolver resolves signatureCipher and transforms throttling n parameter via QuackJS without Rhino`() =
        kotlinx.coroutines.test.runTest {
            val syntheticPlayerJs = """
                var _yt_player={};(function(g){
                var sigFn=function(a,b,c){return c.split("").reverse().join("")};
                g.UrlCls=function(u,f){this.j={}};
                g.UrlCls.prototype.set=function(k,v){this.j[k]=v};
                g.UrlCls.prototype.get=function(k){if(k==="n"&&this.j.n){this.set("n","ok_"+this.j.n.split("").reverse().join(""))}return this.j[k]};
                })(_yt_player);
            """.trimIndent()

            val program = meow.nyx.quackjs.PlayerProgram.compile(
                syntheticPlayerJs,
                meow.nyx.quackjs.PlayerHints(
                    signatureExpression = "sigFn(1,2,INPUT)",
                    nClass = "UrlCls",
                    signatureTimestamp = 20055
                )
            )
            assertEquals(20055, program.signatureTimestamp)
            assertEquals("FEDCBA", program.decipherSignature("ABCDEF"))
            assertEquals("ok_987xyz", program.transformN("zyx789"))

            val solver = io.sadaftube.app.data.extractor.YouTubeCipherSolver(
                okHttpClient = OkHttpClient(),
                cacheRootDir = java.io.File(System.getProperty("java.io.tmpdir"), "redtube_cipher_test")
            )
            val fmtJson = kotlinx.serialization.json.Json.parseToJsonElement(
                """
                {
                  "itag": 18,
                  "signatureCipher": "s=ABCDEF&sp=sig&url=https%3A%2F%2Frr1---sn-test.googlevideo.com%2Fvideoplayback%3Fitag%3D18%26n%3Dzyx789%26c%3DTVHTML5"
                }
                """.trimIndent()
            ) as kotlinx.serialization.json.JsonObject

            val resolved = solver.resolveFormatUrlsWithProgram(listOf(fmtJson, fmtJson), program)
            assertEquals(2, resolved.size)
            assertEquals(
                "https://rr1---sn-test.googlevideo.com/videoplayback?itag=18&n=ok_987xyz&c=TVHTML5&sig=FEDCBA",
                resolved[0]
            )
            assertEquals(resolved[0], resolved[1])
        }

    @Test
    fun `GoogleVideoDns defaults to IPv4-only on dual-stack, falls back to IPv6 when IPv4 absent, and rotates cleanly`() {
        val v4 = InetAddress.getByName("142.250.190.46")
        val v6 = InetAddress.getByName("2607:f8b0:4005:80b::200e")

        val dualStackDns = io.sadaftube.app.data.network.GoogleVideoDns(
            systemDns = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> = listOf(v6, v4)
            }
        )
        assertEquals(io.sadaftube.app.data.network.FamilyMode.IPV4_ONLY, dualStackDns.mode)
        assertEquals(listOf(v4), dualStackDns.lookup("rr1---sn-test.googlevideo.com"))
        assertEquals(listOf(v4), dualStackDns.lookup("youtubei.googleapis.com"))

        // Rotating to IPV6_ONLY returns only IPv6
        dualStackDns.rotate()
        assertEquals(io.sadaftube.app.data.network.FamilyMode.IPV6_ONLY, dualStackDns.mode)
        assertEquals(listOf(v6), dualStackDns.lookup("rr1---sn-test.googlevideo.com"))

        // Rotating to AUTO returns IPv4 first, IPv6 second
        dualStackDns.rotate()
        assertEquals(io.sadaftube.app.data.network.FamilyMode.AUTO, dualStackDns.mode)
        assertEquals(listOf(v4, v6), dualStackDns.lookup("rr1---sn-test.googlevideo.com"))

        // On an IPv6-only network, IPV4_ONLY mode still falls back to IPv6 instead of failing
        val v6OnlyDns = io.sadaftube.app.data.network.GoogleVideoDns(
            systemDns = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> = listOf(v6)
            }
        )
        assertEquals(listOf(v6), v6OnlyDns.lookup("rr1---sn-test.googlevideo.com"))
    }
}
