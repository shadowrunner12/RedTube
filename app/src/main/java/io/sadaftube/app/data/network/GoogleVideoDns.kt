package io.sadaftube.app.data.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Last network facts about googlevideo, shown in the playback error so failures can be traced. */
object NetDiag {
    private val resolved = ConcurrentHashMap<String, String>()

    @Volatile
    var lastFailure: String? = null

    fun noteResolved(host: String, source: String, addresses: List<InetAddress>) {
        resolved[host] = "$source ${addresses.take(2).joinToString { it.hostAddress.orEmpty() }}"
    }

    fun resolvedFor(host: String): String = resolved[host] ?: "?"
}

/**
 * googlevideo links only work from the IP address that asked for them. With a split-routing VPN
 * (v2rayNG with an "Iran direct" rule) the system resolver hands back Iranian cache nodes, which get
 * routed outside the tunnel while the player request goes through it. Resolving those hosts over
 * HTTPS from inside the tunnel returns nodes near the VPN exit, so both requests leave from one place.
 */
enum class FamilyMode(val label: String) {
    AUTO("IPv4 first"),
    IPV4_ONLY("IPv4 only"),
    IPV6_ONLY("IPv6 only")
}

class GoogleVideoDns : Dns {
    @Volatile
    var mode: FamilyMode = FamilyMode.AUTO
        private set

    /** Moves to the next address-family mode (auto -> v4 only -> v6 only -> auto) and returns its label. */
    fun rotate(): String {
        mode = when (mode) {
            FamilyMode.AUTO -> FamilyMode.IPV4_ONLY
            FamilyMode.IPV4_ONLY -> FamilyMode.IPV6_ONLY
            FamilyMode.IPV6_ONLY -> FamilyMode.AUTO
        }
        cache.clear()
        return mode.label
    }

    private fun List<InetAddress>.byMode(): List<InetAddress> = when (mode) {
        FamilyMode.AUTO -> sortedBy { if (it is Inet4Address) 0 else 1 }
        FamilyMode.IPV4_ONLY -> filterIsInstance<Inet4Address>().ifEmpty { this }
        FamilyMode.IPV6_ONLY -> filterIsInstance<Inet6Address>().ifEmpty { this }
    }

    private class Entry(val addresses: List<InetAddress>, val expiresAtMs: Long)

    private val cache = ConcurrentHashMap<String, Entry>()
    private val dohClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    override fun lookup(hostname: String): List<InetAddress> {
        val isVideoHost = hostname == "googlevideo.com" || hostname.endsWith(".googlevideo.com")
        val system = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrElse { emptyList() }
        if (!isVideoHost) {
            if (system.isEmpty()) throw java.net.UnknownHostException(hostname)
            return system.byMode()
        }
        val remote = resolveOverHttps(hostname)
        val all = (remote + system).distinct().byMode()
        if (all.isEmpty()) throw java.net.UnknownHostException(hostname)
        NetDiag.noteResolved(hostname, "${mode.label}/${if (remote.isNotEmpty()) "doh" else "system"}", all)
        return all
    }

    private fun resolveOverHttps(host: String): List<InetAddress> {
        val now = System.currentTimeMillis()
        val wantV6 = mode == FamilyMode.IPV6_ONLY
        val key = if (wantV6) "$host#6" else host
        cache[key]?.takeIf { it.expiresAtMs > now }?.let { return it.addresses }
        for (endpoint in ENDPOINTS) {
            val found = runCatching { query(endpoint, host, wantV6) }.getOrNull().orEmpty()
            if (found.isNotEmpty()) {
                cache[key] = Entry(found, now + CACHE_MS)
                return found
            }
        }
        return emptyList()
    }

    private fun query(endpoint: String, host: String, ipv6: Boolean): List<InetAddress> {
        val url = endpoint.toHttpUrl().newBuilder()
            .addQueryParameter("name", host)
            .addQueryParameter("type", if (ipv6) "AAAA" else "A")
            .build()
        val request = Request.Builder().url(url).header("Accept", "application/dns-json").build()
        dohClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val root = Json.parseToJsonElement(response.body?.string().orEmpty()) as? JsonObject
                ?: return emptyList()
            val answers = root["Answer"] as? JsonArray ?: return emptyList()
            return answers.mapNotNull { element ->
                val record = element as? JsonObject ?: return@mapNotNull null
                if (record["type"]?.jsonPrimitive?.intOrNull != (if (ipv6) 28 else 1)) return@mapNotNull null
                val ip = record["data"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                runCatching { InetAddress.getByName(ip) }.getOrNull()
            }
        }
    }

    fun clear() = cache.clear()

    private companion object {
        const val CACHE_MS = 5 * 60 * 1000L
        val ENDPOINTS = listOf("https://1.1.1.1/dns-query", "https://8.8.8.8/resolve")
    }
}
