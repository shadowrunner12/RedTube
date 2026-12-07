package io.sadaftube.app.ui.components

import android.annotation.SuppressLint
import android.net.Uri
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
 * streams return HTTP 403 (PO Token / SABR enforcement).
 *
 * Uses `loadDataWithBaseURL("https://<applicationId>", ...)` with
 * `strict-origin-when-cross-origin` referrer policy and explicit `origin` /
 * `widget_referrer` parameters so YouTube's embed identity verification
 * succeeds without Error 152-4 or Error 153. If a video creator disabled
 * embedding (Error 101/150/152), automatically falls back to `m.youtube.com`
 * formatted to fill the player surface cleanly.
 *
 * Security notes:
 * - Zero JavaScript bridges (`addJavascriptInterface` is never called).
 * - Cleartext traffic disabled (`MIXED_CONTENT_NEVER_ALLOW`).
 * - Navigation restricted strictly to YouTube/Google domains.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebVideoPlayer(
    videoId: String,
    incognitoMode: Boolean,
    mobileWebMode: Boolean,
    keepScreenOn: Boolean,
    loop: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val safeVideoId = remember(videoId) {
        videoId.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(16)
    }
    val appOrigin = remember(context) { "https://${context.packageName.lowercase()}" }
    val loadKey = remember(safeVideoId, incognitoMode, mobileWebMode, loop) {
        "$safeVideoId|$incognitoMode|$mobileWebMode|$loop"
    }

    val embedHtml = remember(safeVideoId, appOrigin, loop) {
        val loopParams = if (loop) "&loop=1&playlist=$safeVideoId" else ""
        val embedSrc = "https://www.youtube-nocookie.com/embed/$safeVideoId" +
            "?autoplay=1&playsinline=1&rel=0&modestbranding=1&fs=0&enablejsapi=1" +
            "&origin=$appOrigin&widget_referrer=$appOrigin$loopParams"
        """
        <!DOCTYPE html>
        <html>
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
          <meta name="referrer" content="strict-origin-when-cross-origin">
          <style>
            html, body {
              margin: 0;
              padding: 0;
              width: 100%;
              height: 100%;
              background-color: #000;
              overflow: hidden;
            }
            #ytplayer {
              position: fixed;
              inset: 0;
              width: 100%;
              height: 100%;
              border: 0;
            }
          </style>
        </head>
        <body>
          <iframe
            id="ytplayer"
            src="$embedSrc"
            allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share"
            referrerpolicy="strict-origin-when-cross-origin"
            allowfullscreen>
          </iframe>
          <script>
            var tag = document.createElement('script');
            tag.src = 'https://www.youtube.com/iframe_api';
            document.head.appendChild(tag);
            function onYouTubeIframeAPIReady() {
              new YT.Player('ytplayer', {
                events: {
                  onReady: function(e) {
                    try { e.target.playVideo(); } catch (_) {}
                  },
                  onError: function(e) {
                    window.location.replace('https://m.youtube.com/watch?v=$safeVideoId');
                  }
                }
              });
            }
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    val mobileCleanCssJs = remember {
        """
        (function() {
          if (!location.hostname.includes('youtube.com') || !location.pathname.startsWith('/watch')) return;
          var id = 'redtube-clean-player';
          if (!document.getElementById(id)) {
            var s = document.createElement('style');
            s.id = id;
            s.textContent = `
              html, body { overflow: hidden !important; background: #000 !important; margin: 0 !important; }
              ytm-mobile-topbar-renderer, .mobile-topbar-header, ytm-pivot-bar-renderer,
              ytm-single-column-watch-next-results-renderer, ytm-item-section-renderer,
              ytm-slim-video-metadata-section-renderer, ytm-comments-entry-point-header-renderer,
              ytm-companion-slot, .related-chips-slot-wrapper { display: none !important; }
              #player-container-id, .player-size, #player, .html5-video-player {
                position: fixed !important;
                top: 0 !important;
                left: 0 !important;
                width: 100vw !important;
                height: 100vh !important;
                max-height: 100vh !important;
                padding: 0 !important;
                margin: 0 !important;
                z-index: 9999 !important;
                background: #000 !important;
              }
              video {
                width: 100vw !important;
                height: 100vh !important;
                object-fit: contain !important;
              }
            `;
            document.head.appendChild(s);
          }
          var v = document.querySelector('video');
          if (v && v.paused) { v.play().catch(function(){}); }
        })();
        """.trimIndent()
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
                // Standard mobile Chrome UA (without "; wv") for clean HTML5 playback.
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
                    val uri = request?.url ?: return true
                    val scheme = uri.scheme?.lowercase().orEmpty()
                    if (scheme == "intent" || scheme == "vnd.youtube") {
                        val raw = uri.toString()
                        val vid = Regex("[?&]v=([A-Za-z0-9_-]{11})").find(raw)?.groupValues?.get(1)
                            ?: safeVideoId
                        view?.loadUrl("https://m.youtube.com/watch?v=$vid")
                        return true
                    }
                    if (scheme != "https") return true
                    val host = uri.host?.lowercase().orEmpty()
                    if ((host == "www.youtube.com" || host == "youtube.com") && uri.path == "/watch") {
                        val vid = uri.getQueryParameter("v") ?: safeVideoId
                        view?.loadUrl("https://m.youtube.com/watch?v=$vid")
                        return true
                    }
                    val allowed = host == context.packageName.lowercase() ||
                        host.endsWith("youtube.com") ||
                        host.endsWith("youtube-nocookie.com") ||
                        host.endsWith("youtu.be") ||
                        host.endsWith("googlevideo.com") ||
                        host.endsWith("google.com") ||
                        host.endsWith("ytimg.com") ||
                        host.endsWith("ggpht.com")
                    return !allowed
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (url != null && url.contains("youtube.com/watch")) {
                        view?.evaluateJavascript(mobileCleanCssJs, null)
                    }
                }
            }
        }
    }

    DisposableEffect(webView) {
        onDispose {
            runCatching {
                webView.stopLoading()
                webView.onPause()
                webView.loadUrl("about:blank")
            }
        }
    }

    AndroidView(
        factory = { webView },
        update = { view ->
            view.keepScreenOn = keepScreenOn
            CookieManager.getInstance().setAcceptThirdPartyCookies(view, !incognitoMode)
            if (view.tag != loadKey) {
                view.tag = loadKey
                view.stopLoading()
                if (mobileWebMode) {
                    view.loadUrl("https://m.youtube.com/watch?v=$safeVideoId")
                } else {
                    view.loadDataWithBaseURL(
                        appOrigin,
                        embedHtml,
                        "text/html",
                        "UTF-8",
                        null
                    )
                }
            }
        },
        modifier = modifier
    )
}
