package io.sadaftube.app.ui.screens

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.sadaftube.app.R
import io.sadaftube.app.data.auth.EncryptedSessionStore
import io.sadaftube.app.data.auth.InnerTubeAccountClient
import kotlinx.coroutines.launch

/**
 * Isolated WebView strictly for Google sign-in.
 * Security hardening:
 * - Zero @JavascriptInterface bridges.
 * - HTTPS-only navigation restricted to Google/YouTube login hosts.
 * - allowFileAccess & allowContentAccess disabled; mixed content never allowed.
 * - Immediately captures session into Android Keystore encrypted storage and destroys WebView.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoogleSignInScreen(
    sessionStore: EncryptedSessionStore,
    onSignedIn: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var captured by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                clearHistory()
                clearCache(true)
                destroy()
            }
            webViewRef = null
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                title = { Text(stringResource(R.string.google_sign_in)) }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.sign_in_risk_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }

            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViewRef = this
                        configureHardenedLoginWebView(this)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val uri = request?.url ?: return true
                                return !isAllowedLoginUri(uri)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (captured || url.isNullOrBlank()) return
                                val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
                                if (host.endsWith("youtube.com")) {
                                    val cookies = CookieManager.getInstance().getCookie("https://www.youtube.com").orEmpty()
                                    val sapisid = InnerTubeAccountClient.extractSapisid(cookies)
                                    if (!sapisid.isNullOrBlank()) {
                                        captured = true
                                        scope.launch {
                                            sessionStore.saveSession(cookies, sapisid)
                                            onSignedIn()
                                        }
                                    }
                                }
                            }
                        }
                        loadUrl("https://accounts.google.com/ServiceLogin?service=youtube&continue=https://m.youtube.com/")
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun configureHardenedLoginWebView(webView: WebView) {
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
    webView.settings.apply {
        javaScriptEnabled = true // Required by accounts.google.com login flow; zero JS bridges added
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        saveFormData = false
    }
}

private fun isAllowedLoginUri(uri: Uri): Boolean {
    if (uri.scheme != "https") return false
    val host = uri.host?.lowercase() ?: return false
    return host == "accounts.google.com" ||
        host.endsWith(".google.com") ||
        host == "youtube.com" ||
        host.endsWith(".youtube.com") ||
        host.endsWith(".gstatic.com")
}
