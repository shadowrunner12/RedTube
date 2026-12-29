package io.sadaftube.app.data.auth

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Pure interface for minting YouTube Web PO Tokens (BotGuard attestation) so InnerTube clients
 * (`WEB_REMIX`, `WEB_CREATOR`, `WEB`) can play full HD adaptive DASH & HLS streams without 403s
 * even on VPN/datacenter IPs and signed-in accounts.
 */
interface PoTokenProvider {
    suspend fun mintPoToken(identifier: String, videoId: String, cookieHeader: String?): String?
    fun reset()
}

internal data class AttestationPageContext(
    val challenge: String,
    val eventId: String
)

internal data class IntegrityTokenInfo(
    val tokenUint8Js: String,
    val lifetimeSeconds: Long
)

/**
 * On-device Android WebView BotGuard PO Token generator.
 *
 * Uses a single offline WebView (`blockNetworkLoads = true`) anchored on `https://www.youtube.com`
 * and routes all HTTP requests through our VPN-safe [OkHttpClient]. After one ~1-2s initialization
 * per integrity-token lifetime (typically several hours), minting a token bound to a `videoId`
 * takes <15 ms.
 */
class WebViewPoTokenProvider(
    private val context: Context,
    private val okHttpClient: OkHttpClient
) : PoTokenProvider {

    private val initMutex = Mutex()
    private val mintMutex = Mutex()

    @Volatile
    private var runtime: OfflineBotGuardWebView? = null

    @Volatile
    private var minterExpiresAtMs: Long = 0L

    @Volatile
    private var minterCookieHash: Int = 0

    @Volatile
    private var lastFailureAtMs: Long = 0L

    private val fastHttp: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(14, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }

    override suspend fun mintPoToken(
        identifier: String,
        videoId: String,
        cookieHeader: String?
    ): String? {
        if (identifier.isBlank() || videoId.isBlank()) return null
        val now = System.currentTimeMillis()
        // Brief failure backoff so a broken WebView never adds latency to every single tap
        if (minterExpiresAtMs <= now && (now - lastFailureAtMs) < FAILURE_COOLDOWN_MS) {
            return null
        }

        val readyRuntime = runCatching {
            ensureInitialized(videoId, cookieHeader)
        }.onFailure {
            lastFailureAtMs = System.currentTimeMillis()
        }.getOrNull() ?: return null

        return mintMutex.withLock {
            runCatching {
                val byteCsv = readyRuntime.runPromise(
                    resultName = "__stPoToken",
                    promise = "obtainPoToken(${stringToUint8ArrayJs(identifier)})",
                    onValue = """Array.from(value).join(",")"""
                )
                u8CsvToUrlSafeBase64(byteCsv)
            }.onFailure {
                // Force clean re-init on next video if the minter errored
                minterExpiresAtMs = 0L
                lastFailureAtMs = System.currentTimeMillis()
            }.getOrNull()
        }
    }

    override fun reset() {
        minterExpiresAtMs = 0L
        minterCookieHash = 0
        lastFailureAtMs = 0L
    }

    private suspend fun ensureInitialized(videoId: String, cookieHeader: String?): OfflineBotGuardWebView? {
        val cookieHash = cookieHeader.orEmpty().hashCode()
        val now = System.currentTimeMillis()
        val existing = runtime
        if (existing != null && existing.available && now < minterExpiresAtMs && minterCookieHash == cookieHash) {
            return existing
        }

        return initMutex.withLock {
            val nowLocked = System.currentTimeMillis()
            val cur = runtime
            if (cur != null && cur.available && nowLocked < minterExpiresAtMs && minterCookieHash == cookieHash) {
                return@withLock cur
            }

            val rt = if (cur != null && cur.available) {
                runCatching { cur.evaluate(RESET_SCRIPT) }
                cur
            } else {
                val created = OfflineBotGuardWebView.create(context)
                runtime = created
                created
            }

            val ua = rt.userAgent.ifBlank {
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Mobile Safari/537.36"
            }

            // 1. Fetch /watch desktop HTML with the WebView's real UA + session cookies to obtain bgChallenge & EVENT_ID
            val watchHtml = withContext(Dispatchers.IO) {
                val cookies = buildList {
                    if (!cookieHeader.isNullOrBlank()) add(cookieHeader)
                    add("SOCS=CAI")
                }.joinToString("; ")
                val req = Request.Builder()
                    .url("https://www.youtube.com/watch?v=$videoId&app=desktop")
                    .header("User-Agent", ua)
                    .header("Accept", "text/html")
                    .header("Cookie", cookies)
                    .build()
                fastHttp.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Watch page HTTP ${resp.code}")
                    resp.body?.string().orEmpty()
                }
            }

            val attestation = extractWebPageAttestationContext(watchHtml)
                ?: error("No BotGuard attestation challenge in watch page")
            val interpreterUrl = parseAttestationInterpreterUrl(attestation.challenge)
                ?: error("No trusted BotGuard interpreter URL")

            // 2. Download the BotGuard JS interpreter
            val interpreterJs = withContext(Dispatchers.IO) {
                val req = Request.Builder()
                    .url(interpreterUrl)
                    .header("User-Agent", ua)
                    .build()
                fastHttp.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Interpreter HTTP ${resp.code}")
                    resp.body?.string().orEmpty()
                }
            }
            if (interpreterJs.isBlank()) error("Empty BotGuard interpreter")

            // 3. Execute BotGuard challenge in the offline WebView to get botguardResponse + webPoSignalOutput
            val challengeDataJson = parseAttestationChallengeData(attestation.challenge, interpreterJs)
                ?: error("Invalid BotGuard challenge payload")

            val eventIdJson = Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(attestation.eventId))
            val bgResponse = rt.runPromise(
                resultName = "__stBgSnap",
                setup = "globalThis.yt = { config_: { EVENT_ID: $eventIdJson } }; globalThis.window.yt = globalThis.yt;",
                promise = "runBotGuard($challengeDataJson)",
                onValue = "(globalThis.__stSignalOut = value.webPoSignalOutput, value.botguardResponse)"
            )
            if (bgResponse.isBlank()) error("Empty BotGuard snapshot response")

            // 4. Exchange BotGuard response for an Integrity Token via Google's jnn/v1/GenerateIT endpoint
            val integrityBody = withContext(Dispatchers.IO) {
                val bgJson = Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(bgResponse))
                val body = """["$REQUEST_KEY",$bgJson]"""
                val req = Request.Builder()
                    .url(GENERATE_IT_URL)
                    .post(body.toRequestBody("application/json+protobuf".toMediaType()))
                    .header("Accept", "application/json")
                    .header("User-Agent", ua)
                    .header("x-goog-api-key", GOOGLE_API_KEY)
                    .header("x-user-agent", "grpc-web-javascript/0.1")
                    .build()
                fastHttp.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("GenerateIT HTTP ${resp.code}")
                    resp.body?.string().orEmpty()
                }
            }

            val integrity = parseIntegrityTokenData(integrityBody)
                ?: error("Invalid BotGuard integrity token response")

            // 5. Instantiate the reusable poTokenMinter inside the WebView
            rt.runPromise(
                resultName = "__stMinterInit",
                promise = "createPoTokenMinter(globalThis.__stSignalOut, ${integrity.tokenUint8Js})",
                onValue = "\"ready\""
            )

            val ttlSec = (integrity.lifetimeSeconds - EXPIRY_MARGIN_SECONDS).coerceAtLeast(120L)
            minterExpiresAtMs = System.currentTimeMillis() + ttlSec * 1000L
            minterCookieHash = cookieHash
            rt
        }
    }

    private class OfflineBotGuardWebView private constructor(
        private val webView: WebView
    ) {
        private val loaded = CompletableDeferred<Unit>()
        private val pending = mutableSetOf<kotlinx.coroutines.CancellableContinuation<String>>()

        @Volatile
        var available: Boolean = true
            private set

        val userAgent: String = webView.settings.userAgentString.orEmpty()

        init {
            @SuppressLint("SetJavaScriptEnabled")
            webView.settings.apply {
                javaScriptEnabled = true
                blockNetworkLoads = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
            }
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    loaded.complete(Unit)
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    fail("BotGuard WebView renderer exited")
                    return true
                }
            }
        }

        suspend fun evaluate(script: String): String = withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { cont ->
                if (!available) {
                    cont.resumeWithException(IllegalStateException("BotGuard WebView unavailable"))
                    return@suspendCancellableCoroutine
                }
                pending += cont
                cont.invokeOnCancellation { webView.post { pending -= cont } }
                webView.evaluateJavascript(script) { rawJson ->
                    if (pending.remove(cont)) {
                        val decoded = runCatching { Json.parseToJsonElement(rawJson.orEmpty()) as? JsonPrimitive }
                            .getOrNull()
                            ?.takeUnless { it is JsonNull }
                            ?.content
                            .orEmpty()
                        cont.resume(decoded)
                    }
                }
            }
        }

        suspend fun runPromise(
            resultName: String,
            promise: String,
            onValue: String,
            setup: String = ""
        ): String {
            val script = """
                (function() {
                    const result = { state: "running" };
                    globalThis.$resultName = result;
                    function fail(err) {
                        result.value = String(err);
                        result.state = "error";
                    }
                    try {
                        $setup
                        $promise.then(function(value) {
                            result.value = $onValue;
                            result.state = "ready";
                        }).catch(fail);
                    } catch (err) {
                        fail(err);
                    }
                    return "started";
                })();
            """.trimIndent()
            evaluate(script)
            return withTimeoutOrNull(JS_PROMISE_TIMEOUT_MS) {
                while (true) {
                    val raw = evaluate("JSON.stringify(globalThis.$resultName || null)")
                    val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
                    when (obj?.get("state")?.jsonPrimitive?.contentOrNull) {
                        "ready" -> return@withTimeoutOrNull obj["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        "error" -> error(obj["value"]?.jsonPrimitive?.contentOrNull ?: "BotGuard JS error")
                    }
                    delay(25L)
                }
                @Suppress("UNREACHABLE_CODE")
                ""
            } ?: error("BotGuard JS timed out")
        }

        private fun fail(reason: String) {
            available = false
            val err = IllegalStateException(reason)
            loaded.completeExceptionally(err)
            val copy = pending.toList()
            pending.clear()
            copy.forEach { if (it.isActive) it.resumeWithException(err) }
        }

        fun close() {
            if (available) fail("BotGuard WebView closed")
            webView.destroy()
        }

        companion object {
            suspend fun create(context: Context): OfflineBotGuardWebView = withContext(Dispatchers.Main.immediate) {
                val rt = OfflineBotGuardWebView(WebView(context.applicationContext))
                try {
                    rt.webView.loadDataWithBaseURL(
                        "https://www.youtube.com",
                        "<!DOCTYPE html><html><head><script>$BOTGUARD_HOST_SCRIPT</script></head><body></body></html>",
                        "text/html",
                        "utf-8",
                        null
                    )
                    withTimeout(8_000L) { rt.loaded.await() }
                } catch (e: CancellationException) {
                    rt.close()
                    throw e
                } catch (e: Throwable) {
                    rt.close()
                    throw e
                }
                rt
            }
        }
    }

    companion object {
        private const val REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"
        private const val GOOGLE_API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw"
        private const val GENERATE_IT_URL = "https://www.youtube.com/api/jnn/v1/GenerateIT"
        private const val EXPIRY_MARGIN_SECONDS = 600L
        private const val FAILURE_COOLDOWN_MS = 25_000L
        private const val JS_PROMISE_TIMEOUT_MS = 14_000L

        private val YT_CONFIG_SET = Regex("""ytcfg\s*\.\s*set""")
        private val YT_AT_N = Regex("""window\s*\.\s*ytAtN""")
        private val YT_AT_R = Regex("""window\s*\.\s*ytAtR""")
        private val CHALLENGE_KEY = Regex("""(?:["']R["']|\bR)\s*:""")
        private val TRUSTED_INTERPRETER_HOSTS = setOf("www.google.com", "www.gstatic.com")
        private val TRUSTED_TH_PATH = Regex("""^/js/th/[A-Za-z0-9_-]{20,256}\.js$""")

        private const val RESET_SCRIPT = """
            globalThis.bgVmFunctions = null;
            globalThis.poTokenMinter = null;
            delete globalThis.__stSignalOut;
            delete globalThis.__stBgSnap;
            delete globalThis.__stMinterInit;
            delete globalThis.__stPoToken;
            "reset";
        """

        private const val BOTGUARD_HOST_SCRIPT = """
            var bgVmFunctions = null;
            var poTokenMinter = null;
            function loadBotGuard(challengeData) {
              var bgVm = window[challengeData.globalName];
              bgVmFunctions = null;
              if (!bgVm || !bgVm.a) throw new Error("BotGuard VM unavailable");
              var vmLoad = bgVm.a(challengeData.program, function(asyncSnapshotFunction, shutdownFunction, passEventFunction, checkCameraFunction) {
                bgVmFunctions = { asyncSnapshotFunction: asyncSnapshotFunction, shutdownFunction: shutdownFunction,
                  passEventFunction: passEventFunction, checkCameraFunction: checkCameraFunction };
              }, true, undefined, function() {}, [[], []], undefined, false,
                [function() {}, function() {}, function() {}, function() {}, function() {}]);
              return Promise.resolve(vmLoad).then(function() {
                return new Promise(function(resolve, reject) {
                  var attempts = 0;
                  var interval = setInterval(function() {
                    if (bgVmFunctions && bgVmFunctions.asyncSnapshotFunction) { clearInterval(interval); resolve(bgVmFunctions); }
                    else if (++attempts >= 10000) { clearInterval(interval); reject(new Error("BotGuard snapshot timeout")); }
                  }, 1);
                });
              });
            }
            function snapshot(vmFunctions, webPoSignalOutput) {
              return new Promise(function(resolve, reject) {
                try { vmFunctions.asyncSnapshotFunction(function(response) { resolve(response); },
                  [undefined, undefined, webPoSignalOutput, undefined]); } catch (error) { reject(error); }
              });
            }
            function runBotGuard(challengeData) {
              var interpreter = challengeData.interpreterJavascript.privateDoNotAccessOrElseSafeScriptWrappedValue;
              if (!interpreter) throw new Error("BotGuard interpreter unavailable");
              new Function(interpreter)();
              var webPoSignalOutput = [];
              return loadBotGuard({ globalName: challengeData.globalName, program: challengeData.program })
                .then(function(vmFunctions) { return snapshot(vmFunctions, webPoSignalOutput); })
                .then(function(response) { return { webPoSignalOutput: webPoSignalOutput, botguardResponse: response }; });
            }
            async function createPoTokenMinter(webPoSignalOutput, integrityToken) {
              var getMinter = webPoSignalOutput[0];
              if (typeof getMinter !== "function") throw new Error("BotGuard minter factory unavailable");
              poTokenMinter = await getMinter(integrityToken);
              if (typeof poTokenMinter !== "function") throw new Error("BotGuard minter unavailable");
            }
            async function obtainPoToken(identifier) {
              if (!poTokenMinter) throw new Error("BotGuard minter uninitialized");
              var result = await poTokenMinter(identifier);
              if (!(result instanceof Uint8Array)) throw new Error("Invalid BotGuard token");
              return result;
            }
        """

        /** Appends or replaces the `pot` query parameter on a googlevideo / HLS URL safely. */
        internal fun appendPoTokenParam(url: String, poToken: String?): String {
            if (url.isBlank() || poToken.isNullOrBlank()) return url
            val parsed = url.toHttpUrlOrNull() ?: return url
            return parsed.newBuilder()
                .setQueryParameter("pot", poToken)
                .build()
                .toString()
        }

        internal fun extractWebPageAttestationContext(webPage: String): AttestationPageContext? {
            val challenge = extractYtAtN(webPage) ?: extractYtAtR(webPage)?.let(::validateChallengeJson) ?: return null
            val eventId = extractYtConfigEventId(webPage) ?: return null
            return AttestationPageContext(challenge = challenge, eventId = eventId)
        }

        internal fun parseAttestationInterpreterUrl(rawChallenge: String): String? {
            val root = runCatching { Json.parseToJsonElement(rawChallenge) as? JsonObject }.getOrNull() ?: return null
            val bg = root["bgChallenge"] as? JsonObject ?: return null
            val rawUrl = (bg["interpreterUrl"] as? JsonObject)
                ?.get("privateDoNotAccessOrElseTrustedResourceUrlWrappedValue")
                ?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() } ?: return null
            val fullUrl = if (rawUrl.startsWith("//")) "https:$rawUrl" else rawUrl
            val parsed = fullUrl.toHttpUrlOrNull() ?: return null
            if (parsed.scheme != "https" || parsed.host !in TRUSTED_INTERPRETER_HOSTS) return null
            val path = parsed.encodedPath
            if (path != "/botguard.js" && !(parsed.host == "www.google.com" && TRUSTED_TH_PATH.matches(path))) {
                return null
            }
            return parsed.toString()
        }

        internal fun parseAttestationChallengeData(rawChallenge: String, interpreterJs: String): String? {
            val root = runCatching { Json.parseToJsonElement(rawChallenge) as? JsonObject }.getOrNull() ?: return null
            val bg = root["bgChallenge"] as? JsonObject ?: return null
            val interpreterUrl = parseAttestationInterpreterUrl(rawChallenge) ?: return null
            val interpreterHash = bg["interpreterHash"] ?: return null
            val program = bg["program"] ?: return null
            val globalName = bg["globalName"] ?: return null
            val out = JsonObject(
                mapOf(
                    "interpreterJavascript" to JsonObject(
                        mapOf(
                            "privateDoNotAccessOrElseSafeScriptWrappedValue" to JsonPrimitive(interpreterJs),
                            "privateDoNotAccessOrElseTrustedResourceUrlWrappedValue" to JsonPrimitive(interpreterUrl)
                        )
                    ),
                    "interpreterHash" to interpreterHash,
                    "program" to program,
                    "globalName" to globalName
                )
            )
            return Json.encodeToString(JsonObject.serializer(), out)
        }

        internal fun parseIntegrityTokenData(rawJson: String): IntegrityTokenInfo? {
            val arr = runCatching { Json.parseToJsonElement(rawJson).jsonArray }.getOrNull() ?: return null
            if (arr.size !in 2..3) return null
            val b64 = arr[0].jsonPrimitive.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
            val ttl = arr[1].jsonPrimitive.longOrNull ?: return null
            val normalized = b64.replace('+', '-').replace('/', '_').replace('.', '=')
            val padded = normalized + "=".repeat((4 - normalized.length % 4) % 4)
            val bytes = runCatching { java.util.Base64.getUrlDecoder().decode(padded) }.getOrNull() ?: return null
            return IntegrityTokenInfo(
                tokenUint8Js = bytesToUint8ArrayJs(bytes),
                lifetimeSeconds = ttl
            )
        }

        internal fun stringToUint8ArrayJs(text: String): String =
            bytesToUint8ArrayJs(text.toByteArray(Charsets.UTF_8))

        internal fun u8CsvToUrlSafeBase64(csv: String): String {
            val parts = csv.split(',').filter { it.isNotBlank() }
            require(parts.isNotEmpty()) { "Empty token byte list" }
            val bytes = ByteArray(parts.size) { idx ->
                val v = parts[idx].trim().toInt()
                require(v in 0..255) { "Byte out of range" }
                v.toByte()
            }
            return java.util.Base64.getUrlEncoder().encodeToString(bytes)
        }

        private fun bytesToUint8ArrayJs(bytes: ByteArray): String =
            "new Uint8Array([${bytes.joinToString(",") { (it.toInt() and 0xff).toString() }}])"

        private fun validateChallengeJson(raw: String): String? {
            val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
            val bg = root["bgChallenge"] ?: return null
            return Json.encodeToString(JsonObject.serializer(), JsonObject(mapOf("bgChallenge" to bg)))
        }

        private fun extractYtConfigEventId(webPage: String): String? {
            var pos = 0
            while (pos < webPage.length) {
                val m = YT_CONFIG_SET.find(webPage, pos) ?: break
                val open = webPage.indexOf('(', m.range.last + 1)
                if (open < 0) break
                val (objText, nextPos) = scanJsObject(webPage, open + 1)
                pos = nextPos
                if (objText != null) {
                    val eventId = runCatching {
                        (Json.parseToJsonElement(objText) as? JsonObject)
                            ?.get("EVENT_ID")?.jsonPrimitive?.contentOrNull
                    }.getOrNull()
                    if (!eventId.isNullOrBlank()) return eventId
                }
            }
            return null
        }

        private fun extractYtAtN(webPage: CharSequence): String? {
            var pos = 0
            while (pos < webPage.length) {
                val m = YT_AT_N.find(webPage, pos) ?: break
                val open = webPage.indexOf('(', m.range.last + 1)
                if (open < 0) break
                var cur = open + 1
                var quote: Char? = null
                var esc = false
                while (cur < webPage.length) {
                    val ch = webPage[cur]
                    if (quote != null) {
                        if (esc) esc = false
                        else if (ch == '\\') esc = true
                        else if (ch == quote) quote = null
                    } else {
                        when (ch) {
                            '\'', '"' -> quote = ch
                            '{' -> break
                            ')' -> { cur = webPage.length; break }
                        }
                    }
                    cur++
                }
                if (cur >= webPage.length) break
                val (wrapper, nextPos) = scanJsObject(webPage, cur)
                pos = nextPos
                if (wrapper != null) {
                    val keyMatch = CHALLENGE_KEY.find(wrapper) ?: continue
                    var p = keyMatch.range.last + 1
                    while (p < wrapper.length && wrapper[p].isWhitespace()) p++
                    val raw = when (wrapper.getOrNull(p)) {
                        '\'', '"' -> decodeJsString(wrapper, p)
                        '{' -> scanJsObject(wrapper, p).first
                        else -> null
                    }
                    raw?.let(::validateChallengeJson)?.let { return it }
                }
            }
            return null
        }

        private fun extractYtAtR(webPage: String): String? {
            val m = YT_AT_R.find(webPage) ?: return null
            val eq = webPage.indexOf('=', m.range.last + 1)
            if (eq < 0) return null
            var p = eq + 1
            while (p < webPage.length && webPage[p].isWhitespace()) p++
            return decodeJsString(webPage, p)
        }

        private fun scanJsObject(source: CharSequence, start: Int): Pair<String?, Int> {
            var pos = start
            while (pos < source.length && source[pos].isWhitespace()) pos++
            if (pos >= source.length || source[pos] != '{') return null to pos
            val objStart = pos
            var depth = 0
            var quote: Char? = null
            var esc = false
            while (pos < source.length) {
                val ch = source[pos++]
                if (quote != null) {
                    if (esc) esc = false
                    else if (ch == '\\') esc = true
                    else if (ch == quote) quote = null
                    continue
                }
                when (ch) {
                    '\'', '"' -> quote = ch
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return source.subSequence(objStart, pos).toString() to pos
                    }
                }
            }
            return null to source.length
        }

        private fun decodeJsString(source: String, start: Int): String? {
            var pos = start
            if (pos >= source.length || source[pos] !in charArrayOf('\'', '"')) return null
            val quote = source[pos++]
            val sb = StringBuilder()
            while (pos < source.length) {
                val ch = source[pos++]
                if (ch == quote) return sb.toString()
                if (ch != '\\') {
                    sb.append(ch)
                    continue
                }
                if (pos >= source.length) return null
                when (val esc = source[pos++]) {
                    '\'', '"', '\\', '/' -> sb.append(esc)
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000c')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u', 'x' -> {
                        val digits = if (esc == 'u') 4 else 2
                        if (pos + digits > source.length) return null
                        val cp = source.substring(pos, pos + digits).toIntOrNull(16) ?: return null
                        sb.append(cp.toChar())
                        pos += digits
                    }
                    '\n' -> continue
                    else -> sb.append(esc)
                }
            }
            return null
        }
    }
}
