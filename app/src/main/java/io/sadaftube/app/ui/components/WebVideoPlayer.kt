package io.sadaftube.app.ui.components

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Sandboxed YouTube Web/Embed fallback player used when direct googlevideo.com
 * streams return HTTP 403 (e.g. PO Token / SABR enforcement).
 *
 * Security notes:
 * - Zero JavaScript bridges (addJavascriptInterface is never called).
 * - Cleartext traffic disabled (MIXED_CONTENT_NEVER_ALLOW).
 * - Navigation restricted to YouTube/Google domains.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebVideoPlayer(
    videoId: String,
    incognitoMode: Boolean,
    mobileWebMode: Boolean,
    keepScreenOn: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val targetUrl = remember(videoId, incognitoMode, mobileWebMode) {
        when {
            mobileWebMode -> "https://m.youtube.com/watch?v=$videoId"
            incognitoMode -> "https://www.youtube-nocookie.com/embed/$videoId?autoplay=1&playsinline=1&rel=0"
            else -> "https://www.youtube.com/embed/$videoId?autoplay=1&playsinline=1&rel=0&modestbranding=1"
        }
    }

    val webView = remember(context) {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(android.graphics.Color.BLACK)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                loadWithOverviewMode = true
                useWideViewPort = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                // Remove the "; wv" WebView marker so YouTube serves the standard HTML5 player.
                userAgentString =
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, !incognitoMode)
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val host = request?.url?.host?.lowercase().orEmpty()
                    val allowed = host.endsWith("youtube.com") ||
                        host.endsWith("youtube-nocookie.com") ||
                        host.endsWith("youtu.be") ||
                        host.endsWith("googlevideo.com") ||
                        host.endsWith("google.com")
                    return !allowed
                }
            }
        }
    }

    DisposableEffect(webView) {
        onDispose {
            runCatching {
                webView.onPause()
                webView.loadUrl("about:blank")
                webView.destroy()
            }
        }
    }

    AndroidView(
        factory = { webView },
        update = { view ->
            view.keepScreenOn = keepScreenOn
            if (view.tag != targetUrl) {
                view.tag = targetUrl
                // YouTube's embed player requires a valid Referer header (otherwise Error 153).
                view.loadUrl(targetUrl, mapOf("Referer" to "https://www.youtube.com/"))
            }
        },
        modifier = modifier
    )
}
