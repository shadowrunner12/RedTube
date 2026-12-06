package io.sadaftube.app.data.extractor

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException

/**
 * Clean OkHttp-backed Downloader for NewPipeExtractor.
 * Sends SOCS=CAI consent cookie for YouTube hosts so EU/regional consent walls
 * do not break extraction, while sending zero telemetry or tracking headers.
 */
class OkHttpDownloader(
    private val client: OkHttpClient
) : Downloader() {

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
        private const val YOUTUBE_CONSENT_COOKIE = "SOCS=CAI"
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
        for ((headerName, headerValueList) in headers) {
            if (headerName.equals("Cookie", ignoreCase = true)) hasCookie = true
            if (headerName.equals("Accept-Language", ignoreCase = true)) hasAcceptLanguage = true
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
        if (!hasCookie && (url.contains("youtube.com") || url.contains("youtu.be"))) {
            requestBuilder.header("Cookie", YOUTUBE_CONSENT_COOKIE)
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
