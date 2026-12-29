package io.sadaftube.app.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import io.sadaftube.app.data.extractor.OkHttpDownloader
import io.sadaftube.app.data.network.NetDiag
import io.sadaftube.app.domain.model.StreamOption
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong

/**
 * Port of NewPipe's `YoutubeHttpDataSource` & `PlaybackResolver` conventions for Media3 + OkHttp:
 * - Appends `&rn=<counter>` request number to `/videoplayback` URLs.
 * - Converts `Range: bytes=start-end` header to `&range=start-end` query parameter for DASH streams.
 * - Sends `POST` with `{0x78, 0}` body to `/videoplayback` (with automatic fallback to `GET` on 400/405).
 * - Aligns `User-Agent`, `Origin`, `Referer`, `Sec-Fetch-*`, and `TE: trailers` with the exact InnerTube client.
 * - Builds `DashMediaSource` from `YoutubeProgressiveDashManifestCreator` XML manifests when available.
 */
object YouTubePlaybackHttp {

    private const val YOUTUBE_ORIGIN = "https://www.youtube.com"
    private val POST_BODY = byteArrayOf(0x78, 0x00)
    private val requestNumber = AtomicLong(0L)

    private val streamUserAgents: MutableMap<String, String> =
        Collections.synchronizedMap(object : LinkedHashMap<String, String>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                size > 256
        })

    fun registerStreamUserAgent(url: String, userAgent: String?) {
        if (url.isBlank() || userAgent.isNullOrBlank()) return
        streamUserAgents[streamKey(url)] = userAgent
    }

    private fun streamKey(url: String): String = url.substringBefore("&range=").substringBefore("&rn=")

    fun resolveUserAgent(rawUrl: String, explicitUa: String? = null): String {
        if (!explicitUa.isNullOrBlank()) return explicitUa
        streamUserAgents[streamKey(rawUrl)]?.let { return it }
        if (runCatching { YoutubeParsingHelper.isVisionOsStreamingUrl(rawUrl) }.getOrDefault(false)) {
            return runCatching { YoutubeParsingHelper.getVisionOsUserAgent(null) }
                .getOrDefault("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15")
        }
        val client = rawUrl.toHttpUrlOrNull()?.queryParameter("c")
        return when (client) {
            "VISIONOS" -> runCatching { YoutubeParsingHelper.getVisionOsUserAgent(null) }
                .getOrDefault("Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15")
            "TVHTML5" -> "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
            "TVHTML5_SIMPLY_EMBEDDED_PLAYER" ->
                "Mozilla/5.0 (PlayStation; PlayStation 4/12.02) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.4 Safari/605.1.15"
            "TVHTML5_SIMPLY" ->
                "Mozilla/5.0 (PS4; Leanback Shell) Gecko/20100101 Firefox/65.0 LeanbackShell/01.00.01.75 Sony PS4/ (PS4, , no, CH)"
            "ANDROID_VR" -> "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
            "ANDROID" -> "com.google.android.youtube/21.26.364 (Linux; U; Android 11) gzip"
            "IOS" -> "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
            else -> OkHttpDownloader.USER_AGENT
        }
    }

    fun buildClient(
        base: OkHttpClient,
        rangeParameterEnabled: Boolean,
        rnParameterEnabled: Boolean
    ): OkHttpClient {
        return base.newBuilder()
            .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host.lowercase()
                if (!host.endsWith("googlevideo.com")) {
                    return@addInterceptor chain.proceed(req)
                }

                val isVideoPlayback = req.url.encodedPath.startsWith("/videoplayback")
                var targetUrl = req.url.toString()

                if (isVideoPlayback && rnParameterEnabled && !targetUrl.contains("&rn=") && !targetUrl.contains("?rn=")) {
                    val sep = if (targetUrl.contains("?")) "&" else "?"
                    targetUrl += "${sep}rn=${requestNumber.getAndIncrement()}"
                }

                val rangeHeader = req.header("Range")
                var removeRangeHeader = false
                if (isVideoPlayback && rangeParameterEnabled && rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                    val rangeSpec = rangeHeader.removePrefix("bytes=").trim()
                    if (rangeSpec.isNotEmpty() && !targetUrl.contains("&range=")) {
                        val parts = rangeSpec.split("-", limit = 2)
                        val start = parts.getOrNull(0).orEmpty()
                        val end = parts.getOrNull(1).orEmpty()
                        if (start.isNotEmpty() && !(start == "0" && end.isEmpty())) {
                            val sep = if (targetUrl.contains("?")) "&" else "?"
                            targetUrl += if (end.isNotEmpty()) {
                                "${sep}range=$start-$end"
                            } else {
                                "${sep}range=$start-"
                            }
                            removeRangeHeader = true
                        }
                    }
                }

                val ua = resolveUserAgent(req.url.toString())
                val clientParam = req.url.queryParameter("c")
                val isWebUrl = runCatching { YoutubeParsingHelper.isWebStreamingUrl(targetUrl) }.getOrDefault(false) ||
                    clientParam == "WEB" || clientParam == "MWEB" || clientParam == "TVHTML5" ||
                    clientParam == "TVHTML5_SIMPLY_EMBEDDED_PLAYER" || clientParam == "TVHTML5_SIMPLY" ||
                    clientParam == "WEB_EMBEDDED_PLAYER" || clientParam == "WEB_REMIX" ||
                    clientParam == "WEB_CREATOR"
                val webOrigin = if (clientParam == "WEB_REMIX") "https://music.youtube.com" else YOUTUBE_ORIGIN

                fun buildAttempt(usePost: Boolean): Request {
                    val b = req.newBuilder()
                        .url(targetUrl)
                        .header("User-Agent", ua)
                    if (removeRangeHeader) {
                        b.removeHeader("Range")
                    }
                    if (isWebUrl) {
                        b.header("TE", "trailers")
                        b.header("Origin", webOrigin)
                        b.header("Referer", "$webOrigin/")
                        b.header("Sec-Fetch-Dest", "empty")
                        b.header("Sec-Fetch-Mode", "cors")
                        b.header("Sec-Fetch-Site", "cross-site")
                    }
                    if (usePost && rangeParameterEnabled && isVideoPlayback && req.method == "GET") {
                        b.method("POST", POST_BODY.toRequestBody(null))
                    }
                    return b.build()
                }

                val tryPostFirst = rangeParameterEnabled && isVideoPlayback && req.method == "GET" && isWebUrl
                var response = try {
                    chain.proceed(buildAttempt(usePost = tryPostFirst))
                } catch (e: java.io.IOException) {
                    if (isVideoPlayback) {
                        NetDiag.lastFailure = "${e.javaClass.simpleName} ${e.message?.take(50).orEmpty()} " +
                            "dns=${NetDiag.resolvedFor(req.url.host)}"
                    }
                    throw e
                }
                if (tryPostFirst && (response.code == 400 || response.code == 403 || response.code == 405)) {
                    response.close()
                    response = chain.proceed(buildAttempt(usePost = false))
                }
                if (isVideoPlayback && !response.isSuccessful) {
                    NetDiag.lastFailure = "HTTP ${response.code} c=$clientParam " +
                        "urlIp=${req.url.queryParameter("ip") ?: "?"} dns=${NetDiag.resolvedFor(req.url.host)}"
                }
                // Media3 OkHttpDataSource skips `dataSpec.position` bytes whenever response.code == 200
                // and position > 0, assuming the server ignored Range and returned the full file.
                // Because `&range=start-end` makes googlevideo return 200 with ONLY the slice bytes,
                // normalize 200 -> 206 Partial Content so OkHttpDataSource sets bytesToSkip = 0.
                if (removeRangeHeader && response.code == 200) {
                    return@addInterceptor response.newBuilder()
                        .code(206)
                        .message("Partial Content")
                        .build()
                }
                response
            }
            .build()
    }

    /**
     * Probes a candidate stream URL with a short timeout using a clean GET Range request first,
     * verifying HTTP 2xx, non-UMP/non-HTML `Content-Type`, and at least 1 readable media byte.
     */
    fun probeStream(base: OkHttpClient, url: String, userAgent: String): Int {
        registerStreamUserAgent(url, userAgent)
        val probeClient = buildClient(base, rangeParameterEnabled = false, rnParameterEnabled = false)
            .newBuilder()
            .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-1023")
            .build()
        val firstCode = probeClient.newCall(req).execute().use { resp ->
            if (resp.code !in 200..299) return@use resp.code
            val ct = resp.header("Content-Type")?.lowercase().orEmpty()
            if (ct.contains("vnd.yt-ump") || ct.startsWith("text/html") || ct.startsWith("text/plain")) {
                return@use 415
            }
            val hasBytes = runCatching { resp.body?.source()?.request(1) == true }.getOrDefault(false)
            if (!hasBytes) 502 else resp.code
        }
        if (firstCode in 200..299 || firstCode == 415 || firstCode == 502) return firstCode

        // Fallback: try with `&range=0-1023` + POST `{0x78,0}` for DASH/web clients that expect it
        val dashProbeClient = buildClient(base, rangeParameterEnabled = true, rnParameterEnabled = true)
            .newBuilder()
            .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val dashReq = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-1023")
            .build()
        return dashProbeClient.newCall(dashReq).execute().use { resp ->
            if (resp.code !in 200..299) return@use resp.code
            val ct = resp.header("Content-Type")?.lowercase().orEmpty()
            if (ct.contains("vnd.yt-ump") || ct.startsWith("text/html") || ct.startsWith("text/plain")) {
                return@use 415
            }
            val hasBytes = runCatching { resp.body?.source()?.request(1) == true }.getOrDefault(false)
            if (!hasBytes) 502 else resp.code
        }
    }

    @OptIn(UnstableApi::class)
    fun createStreamMediaSource(
        option: StreamOption,
        mediaItem: MediaItem,
        dashDataSourceFactory: OkHttpDataSource.Factory,
        progressiveDataSourceFactory: OkHttpDataSource.Factory
    ): MediaSource {
        option.userAgent?.let { registerStreamUserAgent(option.url, it) }
        val manifestXml = option.dashManifest
        if (!manifestXml.isNullOrBlank()) {
            val parsedManifest = runCatching {
                DashManifestParser().parse(Uri.parse(option.url), manifestXml.byteInputStream())
            }.getOrNull()
            if (parsedManifest != null) {
                return DashMediaSource.Factory(dashDataSourceFactory)
                    .createMediaSource(parsedManifest, mediaItem)
            }
        }
        return ProgressiveMediaSource.Factory(progressiveDataSourceFactory)
            .createMediaSource(mediaItem)
    }

    @OptIn(UnstableApi::class)
    fun createHlsMediaSource(
        mediaItem: MediaItem,
        hlsDataSourceFactory: OkHttpDataSource.Factory
    ): MediaSource {
        return HlsMediaSource.Factory(hlsDataSourceFactory).createMediaSource(mediaItem)
    }
}
