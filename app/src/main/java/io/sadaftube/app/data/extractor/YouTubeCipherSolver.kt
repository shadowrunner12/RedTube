package io.sadaftube.app.data.extractor

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import meow.nyx.quackjs.PlayerProgram
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.coroutines.coroutineContext

/**
 * High-speed, zero-WebView, pure-Kotlin YouTube signature & `n`-parameter solver
 * powered by QuackJS (`meow.nyx.quackjs.PlayerProgram`, GPL-3.0).
 *
 * Replaces Mozilla Rhino per-format JS interpretation:
 * - Downloads `base.js` from `www.youtube.com` once per 6 hours (disk-cached).
 * - Compiles `PlayerProgram` once in memory.
 * - Memoizes distinct `s` and `n` challenges across all formats in a `/player` response,
 *   eliminating 150x repeated JS evaluations and phone CPU heating.
 */
class YouTubeCipherSolver(
    private val okHttpClient: OkHttpClient,
    private val cacheRootDir: File
) {
    companion object {
        private const val IFRAME_API_URL = "https://www.youtube.com/iframe_api"
        private const val PLAYER_JS_TEMPLATE = "https://www.youtube.com/s/player/%s/player_ias.vflset/en_GB/base.js"
        private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L // 6 hours
        private val PLAYER_HASH_REGEX = Regex("""\\?/s\\?/player\\?/([a-zA-Z0-9_-]{8,16})\\?/""")
        private val STS_REGEX = Regex("""(?:signatureTimestamp|sts)\s*[:=]\s*(\d{5,6})""")
        private val N_PARAM_REGEX = Regex("""([?&])n=([^&]+)""")
    }

    private data class CachedProgram(
        val hash: String,
        val program: PlayerProgram?,
        val fallbackSts: Int?
    )

    private val mutex = Mutex()

    @Volatile
    private var activeProgram: CachedProgram? = null

    private val cipherCacheDir: File
        get() = File(cacheRootDir, "cipher_cache")

    suspend fun getSignatureTimestamp(): Int? {
        val state = ensureProgram(forceRefresh = false) ?: return null
        return state.program?.signatureTimestamp ?: state.fallbackSts
    }

    fun invalidate() {
        activeProgram = null
    }

    /**
     * Resolves all format objects in a single batch, memoizing distinct `s` and `n` values
     * so each unique challenge is solved at most once. Automatically refreshes `base.js` once
     * if a cached player program fails to decipher a newly rotated signature.
     */
    suspend fun resolveFormatUrls(
        formats: List<JsonObject>,
        skipNTransform: Boolean = false
    ): List<String?> = withContext(Dispatchers.Default) {
        if (formats.isEmpty()) return@withContext emptyList()
        val hasCipher = formats.any {
            it["url"]?.jsonPrimitive?.contentOrNull.isNullOrBlank() &&
                !(it["signatureCipher"] ?: it["cipher"])?.jsonPrimitive?.contentOrNull.isNullOrBlank()
        }
        val hasNParam = !skipNTransform && formats.any {
            val directUrl = it["url"]?.jsonPrimitive?.contentOrNull
            !directUrl.isNullOrBlank() && N_PARAM_REGEX.containsMatchIn(directUrl)
        }
        // Fast path for mobile/VR clients (VISIONOS, ANDROID_VR, IOS, ANDROID): URLs are already direct
        // and unthrottled; never download 3 MB web base.js or run web n-transforms on them.
        if (!hasCipher && !hasNParam) {
            return@withContext formats.map { obj ->
                obj["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            }
        }
        var state = ensureProgram(forceRefresh = false)
        var resolved = resolveFormatUrlsWithProgram(formats, state?.program)
        if (hasCipher && resolved.all { it == null }) {
            state = ensureProgram(forceRefresh = true)
            resolved = resolveFormatUrlsWithProgram(formats, state?.program)
        }
        resolved
    }

    internal suspend fun resolveFormatUrlsWithProgram(
        formats: List<JsonObject>,
        program: PlayerProgram?
    ): List<String?> {
        val sigMemo = HashMap<String, String?>()
        val nMemo = HashMap<String, String?>()

        val results = ArrayList<String?>(formats.size)
        for (obj in formats) {
            coroutineContext.ensureActive()
            val directUrl = obj["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            var workingUrl: String? = directUrl

            if (workingUrl == null) {
                val cipher = (obj["signatureCipher"] ?: obj["cipher"])?.jsonPrimitive?.contentOrNull
                if (cipher.isNullOrBlank() || program == null) {
                    results.add(null)
                    continue
                }
                val params = parseFormParams(cipher)
                val base = params["url"]
                val sig = params["s"]
                val sp = params["sp"]?.takeIf { it.isNotBlank() } ?: "signature"
                if (base.isNullOrBlank() || sig.isNullOrBlank()) {
                    results.add(null)
                    continue
                }
                val solvedSig = if (sigMemo.containsKey(sig)) {
                    sigMemo[sig]
                } else {
                    val deciphered = try {
                        program.decipherSignature(sig).takeIf { it.isNotBlank() && it != sig }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        null
                    }
                    sigMemo[sig] = deciphered
                    deciphered
                }
                if (solvedSig == null) {
                    results.add(null)
                    continue
                }
                val sep = if (base.contains("?")) "&" else "?"
                workingUrl = "$base$sep$sp=${encodeQueryComponent(solvedSig)}"
            }

            // Transform throttling `n` parameter if present
            val finalUrl = if (program != null) {
                val nMatch = N_PARAM_REGEX.find(workingUrl)
                if (nMatch != null) {
                    val rawN = decodeQueryComponent(nMatch.groupValues[2])
                    val solvedN = if (nMemo.containsKey(rawN)) {
                        nMemo[rawN]
                    } else {
                        val transformed = try {
                            program.transformN(rawN).takeIf { it.isNotBlank() && it != rawN }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            null
                        }
                        nMemo[rawN] = transformed
                        transformed
                    }
                    if (solvedN != null) {
                        workingUrl.replaceFirst(N_PARAM_REGEX, "${nMatch.groupValues[1]}n=${encodeQueryComponent(solvedN)}")
                    } else {
                        workingUrl
                    }
                } else {
                    workingUrl
                }
            } else {
                workingUrl
            }

            results.add(finalUrl)
        }
        return results
    }

    private suspend fun ensureProgram(forceRefresh: Boolean): CachedProgram? {
        if (!forceRefresh) {
            activeProgram?.let { return it }
        }
        return mutex.withLock {
            if (!forceRefresh) {
                activeProgram?.let { return@withLock it }
            }
            val (playerJs, hash) = withContext(Dispatchers.IO) {
                fetchOrReadPlayerJs(forceRefresh)
            } ?: return@withLock null

            val compiled = withContext(Dispatchers.Default) {
                val prog = try {
                    PlayerProgram.compile(playerJs)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
                val fallbackSts = prog?.signatureTimestamp
                    ?: STS_REGEX.find(playerJs)?.groupValues?.getOrNull(1)?.toIntOrNull()
                CachedProgram(hash = hash, program = prog, fallbackSts = fallbackSts)
            }
            activeProgram = compiled
            compiled
        }
    }

    private fun fetchOrReadPlayerJs(forceRefresh: Boolean): Pair<String, String>? {
        val dir = cipherCacheDir
        val metaFile = File(dir, "current_hash.txt")
        if (!forceRefresh && metaFile.exists()) {
            runCatching {
                val lines = metaFile.readLines()
                if (lines.size >= 2) {
                    val hash = lines[0].trim()
                    val ts = lines[1].trim().toLongOrNull() ?: 0L
                    val jsFile = File(dir, "player_$hash.js")
                    if (hash.isNotEmpty() && (System.currentTimeMillis() - ts) < CACHE_TTL_MS && jsFile.exists()) {
                        val text = jsFile.readText()
                        if (text.length > 100_000) {
                            return Pair(text, hash)
                        }
                    }
                }
            }
        }

        val iframeReq = Request.Builder()
            .url(IFRAME_API_URL)
            .header("User-Agent", OkHttpDownloader.USER_AGENT)
            .build()
        val hash = runCatching {
            okHttpClient.newCall(iframeReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                PLAYER_HASH_REGEX.find(body)?.groupValues?.getOrNull(1)
            }
        }.getOrNull() ?: return null

        val jsUrl = String.format(PLAYER_JS_TEMPLATE, hash)
        val jsReq = Request.Builder()
            .url(jsUrl)
            .header("User-Agent", OkHttpDownloader.USER_AGENT)
            .build()
        val playerJs = runCatching {
            okHttpClient.newCall(jsReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                body.takeIf { it.length > 100_000 }
            }
        }.getOrNull() ?: return null

        runCatching {
            if (!dir.exists()) dir.mkdirs()
            dir.listFiles()?.filter { it.name.startsWith("player_") && it.name != "player_$hash.js" }?.forEach { it.delete() }
            File(dir, "player_$hash.js").writeText(playerJs)
            metaFile.writeText("$hash\n${System.currentTimeMillis()}")
        }
        return Pair(playerJs, hash)
    }

    private fun parseFormParams(query: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (part in query.split("&")) {
            if (part.isEmpty()) continue
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            val k = decodeQueryComponent(part.substring(0, idx))
            val v = decodeQueryComponent(part.substring(idx + 1))
            map[k] = v
        }
        return map
    }

    private fun decodeQueryComponent(s: String): String =
        runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    private fun encodeQueryComponent(s: String): String =
        runCatching { URLEncoder.encode(s, "UTF-8").replace("+", "%20") }.getOrDefault(s)
}
