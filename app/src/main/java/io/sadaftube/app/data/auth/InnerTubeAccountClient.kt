package io.sadaftube.app.data.auth

import io.sadaftube.app.data.extractor.OkHttpDownloader
import io.sadaftube.app.domain.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest

/**
 * Authenticated YouTube InnerTube client for signed-in Account Home,
 * Account Subscriptions, and Account History feeds.
 * Parses both legacy videoRenderer/gridVideoRenderer and modern 2025/2026 lockupViewModel items.
 */
class InnerTubeAccountClient(
    private val okHttpClient: OkHttpClient,
    private val sessionStore: EncryptedSessionStore
) {
    companion object {
        private const val ORIGIN = "https://www.youtube.com"
        private const val BROWSE_URL = "https://www.youtube.com/youtubei/v1/browse?prettyPrint=false"
        private const val WEB_CLIENT_VERSION = "2.20260401.01.00"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        fun extractSapisid(cookieHeader: String): String? {
            val map = cookieHeader.split(";")
                .mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx <= 0) null else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
                }
                .toMap()
            return map["SAPISID"] ?: map["__Secure-3PAPISID"] ?: map["__Secure-1PAPISID"]
        }

        fun buildSapisidHash(sapisid: String, timestampSec: Long = System.currentTimeMillis() / 1000L): String {
            val input = "$timestampSec $sapisid $ORIGIN"
            val sha1 = MessageDigest.getInstance("SHA-1")
                .digest(input.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            return "SAPISIDHASH ${timestampSec}_$sha1"
        }

        internal fun parseVideosFromBrowseJson(rawJson: String): List<VideoItem> {
            val root = runCatching { Json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
            val collected = LinkedHashMap<String, VideoItem>()
            traverseForVideos(root, collected)
            return collected.values.toList()
        }

        private fun traverseForVideos(element: JsonElement, out: MutableMap<String, VideoItem>) {
            when (element) {
                is JsonObject -> {
                    val videoRenderer = element["videoRenderer"] as? JsonObject
                    if (videoRenderer != null) {
                        parseVideoRenderer(videoRenderer)?.let { out.putIfAbsent(it.id, it) }
                    }
                    val gridVideoRenderer = element["gridVideoRenderer"] as? JsonObject
                    if (gridVideoRenderer != null) {
                        parseVideoRenderer(gridVideoRenderer)?.let { out.putIfAbsent(it.id, it) }
                    }
                    val lockup = element["lockupViewModel"] as? JsonObject
                    if (lockup != null) {
                        parseLockupViewModel(lockup)?.let { out.putIfAbsent(it.id, it) }
                    }
                    for ((_, value) in element) {
                        traverseForVideos(value, out)
                    }
                }
                is JsonArray -> {
                    for (item in element) {
                        traverseForVideos(item, out)
                    }
                }
                else -> Unit
            }
        }

        private fun parseLockupViewModel(obj: JsonObject): VideoItem? {
            val contentType = obj["contentType"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (contentType.isNotEmpty() && !contentType.contains("VIDEO", ignoreCase = true)) {
                return null
            }
            val id = obj["contentId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.length == 11 } ?: return null
            val meta = obj["metadata"]?.jsonObject?.get("lockupMetadataViewModel") as? JsonObject ?: return null
            val title = meta["title"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() } ?: return null

            val metadataRows = meta["metadata"]?.jsonObject
                ?.get("contentMetadataViewModel")?.jsonObject
                ?.get("metadataRows") as? JsonArray
            val rowTexts = metadataRows?.flatMap { row ->
                val parts = (row as? JsonObject)?.get("metadataParts") as? JsonArray ?: emptyList()
                parts.mapNotNull { part ->
                    (part as? JsonObject)?.get("text")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
                }
            }.orEmpty()

            val channelName = rowTexts.firstOrNull().orEmpty()
            val published = rowTexts.lastOrNull()?.takeIf { it != channelName }.orEmpty()

            val thumbSources = obj["contentImage"]?.jsonObject
                ?.get("thumbnailViewModel")?.jsonObject
                ?.get("image")?.jsonObject
                ?.get("sources") as? JsonArray
            val thumbUrl = thumbSources?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"

            val avatarUrl = meta["image"]?.jsonObject
                ?.get("decoratedAvatarViewModel")?.jsonObject
                ?.get("avatar")?.jsonObject
                ?.get("avatarViewModel")?.jsonObject
                ?.get("image")?.jsonObject
                ?.get("sources")?.jsonArray?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull

            val channelId = meta["image"]?.jsonObject
                ?.get("decoratedAvatarViewModel")?.jsonObject
                ?.get("rendererContext")?.jsonObject
                ?.get("commandContext")?.jsonObject
                ?.get("onTap")?.jsonObject
                ?.get("innertubeCommand")?.jsonObject
                ?.get("browseEndpoint")?.jsonObject
                ?.get("browseId")?.jsonPrimitive?.contentOrNull.orEmpty()

            return VideoItem(
                id = id,
                title = title,
                channelName = channelName,
                channelId = channelId,
                channelUrl = if (channelId.isNotBlank()) "https://www.youtube.com/channel/$channelId" else "",
                channelAvatarUrl = avatarUrl,
                thumbnailUrl = thumbUrl,
                uploadDate = published
            )
        }

        private fun parseVideoRenderer(obj: JsonObject): VideoItem? {
            val id = obj["videoId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.length == 11 } ?: return null
            val title = readText(obj["title"]) ?: return null
            val channelName = readText(obj["ownerText"])
                ?: readText(obj["shortBylineText"])
                ?: readText(obj["longBylineText"])
                ?: ""
            val channelId = obj["ownerText"]?.jsonObject?.get("runs")?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("navigationEndpoint")?.jsonObject?.get("browseEndpoint")
                ?.jsonObject?.get("browseId")?.jsonPrimitive?.contentOrNull.orEmpty()
            val thumbs = obj["thumbnail"]?.jsonObject?.get("thumbnails")?.jsonArray
            val thumbUrl = thumbs?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
            val published = readText(obj["publishedTimeText"]).orEmpty()
            val lengthText = readText(obj["lengthText"]).orEmpty()
            return VideoItem(
                id = id,
                title = title,
                channelName = channelName,
                channelId = channelId,
                channelUrl = if (channelId.isNotBlank()) "https://www.youtube.com/channel/$channelId" else "",
                thumbnailUrl = thumbUrl,
                durationSeconds = parseDurationSeconds(lengthText),
                uploadDate = published
            )
        }

        private fun readText(element: JsonElement?): String? {
            val obj = element as? JsonObject ?: return null
            obj["simpleText"]?.jsonPrimitive?.contentOrNull?.let { return it }
            val runs = obj["runs"] as? JsonArray ?: return null
            return runs.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
                .joinToString("")
                .takeIf { it.isNotBlank() }
        }

        private fun parseDurationSeconds(text: String): Long {
            val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
            return when (parts.size) {
                2 -> parts[0] * 60 + parts[1]
                3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                else -> -1L
            }
        }
    }

    suspend fun getHomeFeed(): Result<List<VideoItem>> = browse("FEwhat_to_watch")
    suspend fun getSubscriptionsFeed(): Result<List<VideoItem>> = browse("FEsubscriptions")
    suspend fun getHistoryFeed(): Result<List<VideoItem>> = browse("FEhistory")

    private suspend fun browse(browseId: String): Result<List<VideoItem>> = withContext(Dispatchers.IO) {
        val currentSession = sessionStore.session.value
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))

        runCatching {
            val payload = """
                {
                  "context": {
                    "client": {
                      "clientName": "WEB",
                      "clientVersion": "$WEB_CLIENT_VERSION",
                      "hl": "en",
                      "gl": "US"
                    }
                  },
                  "browseId": "$browseId"
                }
            """.trimIndent()

            val authHeader = buildSapisidHash(currentSession.sapisid)
            val request = Request.Builder()
                .url(BROWSE_URL)
                .post(payload.toRequestBody(JSON_MEDIA))
                .header("User-Agent", OkHttpDownloader.USER_AGENT)
                .header("Origin", ORIGIN)
                .header("Referer", "$ORIGIN/")
                .header("Cookie", currentSession.cookieHeader)
                .header("Authorization", authHeader)
                .header("X-Origin", ORIGIN)
                .header("X-Goog-AuthUser", "0")
                .header("X-Youtube-Client-Name", "1")
                .header("X-Youtube-Client-Version", WEB_CLIENT_VERSION)
                .build()

            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) error("InnerTube HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                parseVideosFromBrowseJson(body)
            }
        }
    }
}
