package io.sadaftube.app.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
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
 * Sandboxed YouTube Web/IFrame fallback player modeled on `android-youtube-player` v13.1+:
 * - Dynamically constructs the player via `YT.Player('youTubePlayerDOM', ...)` (never a static
 *   `<iframe src="...">` tag, avoiding the race condition where `onError` misses early 152/153 errors).
 * - Preserves the native WebView User-Agent so `User-Agent` and `Sec-CH-UA` client hints never mismatch.
 * - Uses `loadDataWithBaseURL("https://<packageName>", ...)` with `origin` & `widget_referrer`
 *   and `strict-origin-when-cross-origin`.
 * - If any embed error fires (101, 150, 152, 153) or the iframe fails to initialize, immediately
 *   falls back to `https://m.youtube.com/watch?v=...` styled full-bleed inside the 16:9 player box.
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

    val embedHtml = remember(safeVideoId, appOrigin, incognitoMode, loop) {
        val host = if (incognitoMode) "https://www.youtube-nocookie.com" else "https://www.youtube.com"
        val loopVars = if (loop) ", loop: 1, playlist: '$safeVideoId'" else ""
        """
        <!DOCTYPE html>
        <html>
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
          <meta name="referrer" content="strict-origin-when-cross-origin">
          <style>
            html, body {
              height: 100%;
              width: 100%;
              margin: 0;
              padding: 0;
              background-color: #000000;
              overflow: hidden;
              position: fixed;
            }
            #youTubePlayerDOM, iframe {
              width: 100% !important;
              height: 100% !important;
              border: 0 !important;
            }
          </style>
          <script defer src="https://www.youtube.com/iframe_api"
                  onerror="window.location.replace('https://m.youtube.com/watch?v=$safeVideoId')"></script>
        </head>
        <body>
          <div id="youTubePlayerDOM"></div>
          <script>
            var playerReady = false;
            var fallbackTimer = setTimeout(function() {
              if (!playerReady) {
                window.location.replace('https://m.youtube.com/watch?v=$safeVideoId');
              }
            }, 6500);

            function onYouTubeIframeAPIReady() {
              try {
                new YT.Player('youTubePlayerDOM', {
                  height: '100%',
                  width: '100%',
                  host: '$host',
                  videoId: '$safeVideoId',
                  playerVars: {
                    autoplay: 1,
                    controls: 1,
                    enablejsapi: 1,
                    fs: 0,
                    playsinline: 1,
                    rel: 0,
                    iv_load_policy: 3,
                    origin: '$appOrigin',
                    widget_referrer: '$appOrigin'$loopVars
                  },
                  events: {
                    onReady: function(event) {
                      playerReady = true;
                      clearTimeout(fallbackTimer);
                      var iframe = document.querySelector('iframe');
                      if (iframe) {
                        iframe.setAttribute('referrerpolicy', 'strict-origin-when-cross-origin');
                        iframe.setAttribute('allow', 'accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share');
                      }
                      fallbackTimer = setTimeout(function() {
                        window.location.replace('https://m.youtube.com/watch?v=$safeVideoId');
                      }, 5500);
                      try { event.target.playVideo(); } catch (_) {}
                    },
                    onStateChange: function(event) {
                      if (event.data === 1 || event.data === 2 || event.data === 3) {
                        clearTimeout(fallbackTimer);
                      }
                    },
                    onError: function(err) {
                      clearTimeout(fallbackTimer);
                      window.location.replace('https://m.youtube.com/watch?v=$safeVideoId');
                    }
                  }
                });
              } catch (e) {
                clearTimeout(fallbackTimer);
                window.location.replace('https://m.youtube.com/watch?v=$safeVideoId');
              }
            }
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    val mobileCleanCssJs = remember(loop) {
        val loopAttr = if (loop) "v.loop = true;" else ""
        """
        (function() {
          if (!location.hostname.includes('youtube.com')) return;
          if (!location.pathname.startsWith('/watch') && !location.pathname.startsWith('/shorts')) return;
          function applyCleanPlayer() {
            var id = 'redtube-clean-player';
            if (!document.getElementById(id) && document.head) {
              var s = document.createElement('style');
              s.id = id;
              s.textContent = `
                html, body { overflow: hidden !important; background: #000 !important; margin: 0 !important; padding: 0 !important; }
                ytm-mobile-topbar-renderer, .mobile-topbar-header, ytm-pivot-bar-renderer,
                ytm-single-column-watch-next-results-renderer, ytm-item-section-renderer,
                ytm-slim-video-metadata-section-renderer, ytm-comments-entry-point-header-renderer,
                ytm-companion-slot, .related-chips-slot-wrapper, ytm-promoted-sparkles-web-renderer,
                .ytp-OpenInApp, ytm-mealbar-promo-renderer { display: none !important; }
                #player-container-id, .player-size, #player, .html5-video-player, ytm-shorts-player-renderer {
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
            if (v) {
              $loopAttr
              if (v.paused && !v.ended && v.readyState >= 2 && !window.__rtAutoPlayed) {
                window.__rtAutoPlayed = true;
                v.play().catch(function(){});
              }
            }
          }
          applyCleanPlayer();
          if (!window.__rtObserver && document.documentElement) {
            window.__rtObserver = new MutationObserver(applyCleanPlayer);
            window.__rtObserver.observe(document.documentElement, { childList: true, subtree: true });
          }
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
                cacheMode = WebSettings.LOAD_DEFAULT
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, !incognitoMode)
            webChromeClient = object : WebChromeClient() {
                override fun getDefaultVideoPoster(): Bitmap {
                    return Bitmap.createBitmap(1, 1, Bitmap.Config.RGB_565)
                }
            }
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

                override fun onPageCommitVisible(view: WebView?, url: String?) {
                    super.onPageCommitVisible(view, url)
                    if (url != null && (url.contains("youtube.com/watch") || url.contains("youtube.com/shorts"))) {
                        view?.evaluateJavascript(mobileCleanCssJs, null)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (url != null && (url.contains("youtube.com/watch") || url.contains("youtube.com/shorts"))) {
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
                        "utf-8",
                        null
                    )
                }
            }
        },
        modifier = modifier
    )
}
