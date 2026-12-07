package io.sadaftube.app.data.extractor

import io.sadaftube.app.data.auth.GoogleSession
import io.sadaftube.app.data.auth.InnerTubeAccountClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException

/**
 * Clean OkHttp-backed Downloader for NewPipeExtractor.
 * - Preserves NewPipeExtractor's native client headers (e.g. ANDROID / IOS / VISIONOS on
 *   youtubei.googleapis.com) untouched so YouTube never rejects them with "VISIONOS player is not valid".
 * - On YouTube Web hosts (www.youtube.com, m.youtube.com, music.youtube.com):
 *   - When signed in (and not in Incognito): attaches the user's encrypted Google session
 *     cookies and SAPISIDHASH authorization for WEB client requests.
 *   - Otherwise: sends only SOCS=CAI consent cookie.
 * - Never sends Google cookies to any non-YouTube host.
 */
class OkHttpDownloader(
    private val client: OkHttpClient,
    private val sessionProvider: () -> GoogleSession? = { null },
    private val isIncognitoProvider: () -> Boolean = { false }
) : Downloader() {

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
        private const val YOUTUBE_CONSENT_COOKIE = "SOCS=CAI"
        private const val YOUTUBE_ORIGIN = "https://www.youtube.com"
        private val WEB_CLIENT_NAMES = setOf("1", "2", "67")

        internal fun isYouTubeWebHost(url: String): Boolean {
            val host = url.toHttpUrlOrNull()?.host?.lowercase() ?: return false
            return host == "youtube.com" ||
                host == "www.youtube.com" ||
                host == "m.youtube.com" ||
                host == "music.youtube.com"
        }
    }

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val headers = request.headers()
        val dataToSend = request.dataToSend()

        val requestBody = dataToSend?.toRequestBody(null)

        val requestBuilder = okhttp3.Request.Builder()
            .method(httpMethod, requestBody)
            .url(url)
            .header("User-Agent", USER_AGENT)

        var hasCookie = false
        var hasAcceptLanguage = false
        var ytClientName: String? = null
        for ((headerName, headerValueList) in headers) {
            if (headerName.equals("Cookie", ignoreCase = true)) hasCookie = true
            if (headerName.equals("Accept-Language", ignoreCase = true)) hasAcceptLanguage = true
            if (headerName.equals("X-YouTube-Client-Name", ignoreCase = true)) {
                ytClientName = headerValueList.firstOrNull()
            }
            if (headerValueList.size > 1) {
                requestBuilder.removeHeader(headerName)
                for (headerValue in headerValueList) {
                    requestBuilder.addHeader(headerName, headerValue)
                }
            } else if (headerValueList.size == 1) {
                requestBuilder.header(headerName, headerValueList[0])
            }
        }

        if (!hasAcceptLanguage) {
            requestBuilder.header("Accept-Language", "en-US,en;q=0.9")
        }

        val bodyPreview = if (dataToSend != null && url.contains("/youtubei/")) {
            runCatching { String(dataToSend, Charsets.UTF_8) }.getOrDefault("")
        } else {
            ""
        }
        val isNonWebBody = bodyPreview.contains("\"VISIONOS\"") ||
            bodyPreview.contains("\"ANDROID") ||
            bodyPreview.contains("\"IOS\"") ||
            bodyPreview.contains("\"TVHTML5")
        val isWebClientRequest = !isNonWebBody && (
            ytClientName in WEB_CLIENT_NAMES ||
                (ytClientName == null && !url.contains("/youtubei/")) ||
                (ytClientName == null && (
                    bodyPreview.contains("\"WEB\"") ||
                        bodyPreview.contains("\"MWEB\"") ||
                        bodyPreview.contains("\"WEB_REMIX\"")
                    ))
            )
        if (isYouTubeWebHost(url) && isWebClientRequest) {
            val activeSession = if (isIncognitoProvider()) null else sessionProvider()
            if (activeSession != null && activeSession.cookieHeader.isNotBlank()) {
                val cookie = if (activeSession.cookieHeader.contains("SOCS=")) {
                    activeSession.cookieHeader
                } else {
                    "${activeSession.cookieHeader}; $YOUTUBE_CONSENT_COOKIE"
                }
                requestBuilder.header("Cookie", cookie)
                if (activeSession.sapisid.isNotBlank() && url.contains("/youtubei/")) {
                    requestBuilder.header(
                        "Authorization",
                        InnerTubeAccountClient.buildFullAuthHeader(activeSession.cookieHeader, activeSession.sapisid)
                    )
                    requestBuilder.header("Origin", YOUTUBE_ORIGIN)
                    requestBuilder.header("X-Origin", YOUTUBE_ORIGIN)
                    requestBuilder.header("X-Goog-AuthUser", "0")
                }
            } else if (!hasCookie) {
                requestBuilder.header("Cookie", YOUTUBE_CONSENT_COOKIE)
            }
        }

        client.newCall(requestBuilder.build()).execute().use { response ->
            if (response.code == 429) {
                throw ReCaptchaException("reCaptcha Challenge requested", url)
            }
            val bodyString = response.body?.string()
            val latestUrl = response.request.url.toString()
            return Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                bodyString,
                latestUrl
            )
        }
    }
}
