package io.sadaftube.app.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Collections

@Serializable
data class DislikeResponse(
    val id: String = "",
    val likes: Long = -1L,
    val dislikes: Long = -1L
)

class ReturnYouTubeDislikeClient(
    private val okHttpClient: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = Collections.synchronizedMap(LinkedHashMap<String, DislikeResponse>(64, 0.75f, true))

    suspend fun getDislikes(videoId: String): DislikeResponse? = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext null
        cache[videoId]?.let { return@withContext it }

        val request = Request.Builder()
            .url("https://returnyoutubedislikeapi.com/votes?videoId=$videoId")
            .header("Accept", "application/json")
            .build()

        runCatching {
            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@use null
                val parsed = json.decodeFromString<DislikeResponse>(body)
                if (cache.size > 64) {
                    val firstKey = cache.keys.firstOrNull()
                    if (firstKey != null) cache.remove(firstKey)
                }
                cache[videoId] = parsed
                parsed
            }
        }.getOrNull()
    }
}
