package io.sadaftube.app.data.auth

import io.sadaftube.app.data.extractor.OkHttpDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** What a signed-in session may do on this video's comment section. */
data class CommentToolkit(
    val createParams: String?,
    /** commentId -> opaque "like" action token handed out by YouTube for the signed-in account. */
    val likeActions: Map<String, String>
)

/**
 * Posting and liking comments needs the opaque params YouTube attaches to the signed-in comment
 * section. We read them from the same /next responses the website uses, then replay them.
 */
class InnerTubeCommentClient(
    private val okHttpClient: OkHttpClient,
    private val sessionStore: EncryptedSessionStore
) {
    private val json = Json { ignoreUnknownKeys = true }

    private fun contextObject() = buildJsonObject {
        putJsonObject("client") {
            put("clientName", "WEB")
            put("clientVersion", CLIENT_VERSION)
            put("hl", "en")
            put("gl", "US")
        }
    }

    private fun post(url: String, body: JsonObject, videoId: String?): String? {
        val session = sessionStore.session.value ?: return null
        val req = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .header("User-Agent", OkHttpDownloader.USER_AGENT)
            .header("Origin", ORIGIN)
            .header("Referer", if (videoId != null) "$ORIGIN/watch?v=$videoId" else ORIGIN)
            .header("X-Origin", ORIGIN)
            .header("Cookie", session.cookieHeader)
            .header("Authorization", InnerTubeAccountClient.buildFullAuthHeader(session.cookieHeader, session.sapisid))
            .header("X-Goog-AuthUser", "0")
            .header("X-Youtube-Client-Name", "1")
            .header("X-Youtube-Client-Version", CLIENT_VERSION)
            .build()
        return okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
    }

    suspend fun loadToolkit(videoId: String): Result<CommentToolkit> = withContext(Dispatchers.IO) {
        runCatching {
            val first = post(NEXT_URL, buildJsonObject {
                put("context", contextObject())
                put("videoId", videoId)
            }, videoId) ?: error("Not signed in")
            val token = findCommentsToken(json.parseToJsonElement(first)) ?: error("No comments section")
            val second = post(NEXT_URL, buildJsonObject {
                put("context", contextObject())
                put("continuation", token)
            }, videoId) ?: error("Not signed in")
            parseToolkit(second)
        }
    }

    suspend fun postComment(params: String, text: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            post(CREATE_URL, buildJsonObject {
                put("context", contextObject())
                put("createCommentParams", params)
                put("commentText", text)
            }, null)
            Unit
        }
    }

    suspend fun performAction(action: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            post(ACTION_URL, buildJsonObject {
                put("context", contextObject())
                putJsonArray("actions") { add(JsonPrimitive(action)) }
            }, null)
            Unit
        }
    }

    internal fun findCommentsToken(root: JsonElement): String? {
        var result: String? = null
        fun walk(e: JsonElement) {
            if (result != null) return
            when (e) {
                is JsonObject -> {
                    val section = e["itemSectionRenderer"] as? JsonObject
                    if (section?.get("sectionIdentifier")?.jsonPrimitive?.contentOrNull == "comment-item-section") {
                        section["contents"]?.jsonArray?.forEach { c ->
                            val t = (c as? JsonObject)?.get("continuationItemRenderer")?.jsonObject
                                ?.get("continuationEndpoint")?.jsonObject
                                ?.get("continuationCommand")?.jsonObject
                                ?.get("token")?.jsonPrimitive?.contentOrNull
                            if (t != null && result == null) result = t
                        }
                    }
                    e.values.forEach { walk(it) }
                }
                is JsonArray -> e.forEach { walk(it) }
                else -> Unit
            }
        }
        walk(root)
        return result
    }

    internal fun parseToolkit(body: String): CommentToolkit {
        val createParams = Regex("\"createCommentParams\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        val root = json.parseToJsonElement(body)

        // New layout: commentViewModel -> toolbarSurfaceKey -> engagementToolbarSurfaceEntityPayload
        val surfaceActions = mutableMapOf<String, String>()
        val commentKeyToId = mutableMapOf<String, String>()
        val viewModels = mutableListOf<JsonObject>()
        val oldRenderers = mutableListOf<JsonObject>()

        fun walk(e: JsonElement) {
            when (e) {
                is JsonObject -> {
                    (e["commentViewModel"] as? JsonObject)?.let { viewModels += it }
                    (e["commentRenderer"] as? JsonObject)?.let { oldRenderers += it }
                    (e["engagementToolbarSurfaceEntityPayload"] as? JsonObject)?.let { p ->
                        val key = p["key"]?.jsonPrimitive?.contentOrNull
                        val action = p["likeCommand"]?.jsonObject?.get("innertubeCommand")?.jsonObject
                            ?.get("performCommentActionEndpoint")?.jsonObject
                            ?.get("action")?.jsonPrimitive?.contentOrNull
                        if (key != null && action != null) surfaceActions[key] = action
                    }
                    (e["commentEntityPayload"] as? JsonObject)?.let { p ->
                        val key = p["key"]?.jsonPrimitive?.contentOrNull
                        val id = p["properties"]?.jsonObject?.get("commentId")?.jsonPrimitive?.contentOrNull
                        if (key != null && id != null) commentKeyToId[key] = id
                    }
                    e.values.forEach { walk(it) }
                }
                is JsonArray -> e.forEach { walk(it) }
                else -> Unit
            }
        }
        walk(root)

        val likeActions = mutableMapOf<String, String>()
        viewModels.forEach { vm ->
            val id = vm["commentId"]?.jsonPrimitive?.contentOrNull
                ?: vm["commentKey"]?.jsonPrimitive?.contentOrNull?.let { commentKeyToId[it] }
            val surfaceKey = vm["toolbarSurfaceKey"]?.jsonPrimitive?.contentOrNull
            val action = surfaceKey?.let { surfaceActions[it] }
            if (id != null && action != null) likeActions[id] = action
        }
        // Old layout
        oldRenderers.forEach { r ->
            val id = r["commentId"]?.jsonPrimitive?.contentOrNull
            val action = r["actionButtons"]?.jsonObject?.get("commentActionButtonsRenderer")?.jsonObject
                ?.get("likeButton")?.jsonObject?.get("toggleButtonRenderer")?.jsonObject
                ?.get("defaultServiceEndpoint")?.jsonObject?.get("performCommentActionEndpoint")?.jsonObject
                ?.get("action")?.jsonPrimitive?.contentOrNull
            if (id != null && action != null) likeActions[id] = action
        }
        return CommentToolkit(createParams, likeActions)
    }

    companion object {
        private const val ORIGIN = "https://www.youtube.com"
        private const val NEXT_URL = "$ORIGIN/youtubei/v1/next?prettyPrint=false"
        private const val CREATE_URL = "$ORIGIN/youtubei/v1/comment/create_comment?prettyPrint=false"
        private const val ACTION_URL = "$ORIGIN/youtubei/v1/comment/perform_comment_action?prettyPrint=false"
        private const val CLIENT_VERSION = "2.20260805.01.00"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
