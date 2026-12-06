package io.sadaftube.app.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest

@Serializable
data class SponsorSegment(
    val uuid: String = "",
    val category: String,
    val segment: List<Double>,
    val actionType: String = "skip"
) {
    val startMs: Long get() = ((segment.getOrNull(0) ?: 0.0) * 1000.0).toLong()
    val endMs: Long get() = ((segment.getOrNull(1) ?: 0.0) * 1000.0).toLong()
}

@Serializable
private data class HashPrefixEntry(
    val videoID: String,
    val segments: List<SponsorSegment> = emptyList()
)

/**
 * Privacy-preserving SponsorBlock API client using the SHA-256 4-hex-char prefix endpoint
 * so the full videoId is never sent to sponsor.ajay.app.
 */
class SponsorBlockClient(
    private val okHttpClient: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun getSegments(videoId: String, categories: Set<String>): List<SponsorSegment> =
        withContext(Dispatchers.IO) {
            if (videoId.isBlank() || categories.isEmpty()) return@withContext emptyList()
            val prefix = sha256Prefix(videoId)
            val categoriesJson = categories.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
            val url = "https://sponsor.ajay.app/api/skipSegments/$prefix".toHttpUrl()
                .newBuilder()
                .addQueryParameter("categories", categoriesJson)
                .build()

            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build()

            runCatching {
                okHttpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank()) return@use emptyList()
                    val entries = json.decodeFromString<List<HashPrefixEntry>>(body)
                    entries.firstOrNull { it.videoID == videoId }
                        ?.segments
                        ?.filter { it.actionType == "skip" && it.endMs > it.startMs }
                        ?.sortedBy { it.startMs }
                        .orEmpty()
                }
            }.getOrDefault(emptyList())
        }

    companion object {
        fun sha256Prefix(videoId: String, hexChars: Int = 4): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(videoId.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return hex.take(hexChars)
        }
    }
}
