package io.sadaftube.app.data.auth

import io.sadaftube.app.data.extractor.OkHttpDownloader
import io.sadaftube.app.domain.model.StreamOption
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.domain.model.VideoStreamDetails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest

data class AccountProfile(
    val name: String? = null,
    val handle: String? = null,
    val avatarUrl: String? = null
)

private data class WatchNextMeta(
    val relatedVideos: List<VideoItem> = emptyList(),
    val likeCount: Long = -1L,
    val channelAvatarUrl: String? = null
)

/**
 * Authenticated YouTube InnerTube client for:
 * 1. Account profile (avatar, display name, @handle/email) via /youtubei/v1/account/account_menu
 * 2. Signed-in Account Home, Subscriptions, and History feeds (videoRenderer + lockupViewModel)
 * 3. Signed-in video & Shorts stream extraction via /youtubei/v1/player + /youtubei/v1/next (recommendations)
 * 4. Like / Unlike video via /youtubei/v1/like/like and /youtubei/v1/like/removelike
 */
class InnerTubeAccountClient(
    private val okHttpClient: OkHttpClient,
    private val sessionStore: EncryptedSessionStore
) {
    companion object {
        private const val ORIGIN = "https://www.youtube.com"
        private const val BROWSE_URL = "https://www.youtube.com/youtubei/v1/browse?prettyPrint=false"
        private const val PLAYER_URL = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        private const val NEXT_URL = "https://www.youtube.com/youtubei/v1/next?prettyPrint=false"
        private const val ACCOUNT_MENU_URL = "https://www.youtube.com/youtubei/v1/account/account_menu?prettyPrint=false"
        private const val LIKE_URL = "https://www.youtube.com/youtubei/v1/like/like?prettyPrint=false"
        private const val REMOVE_LIKE_URL = "https://www.youtube.com/youtubei/v1/like/removelike?prettyPrint=false"
        private const val WEB_CLIENT_VERSION = "2.20260401.01.00"
        private const val MWEB_CLIENT_VERSION = "2.20260401.01.00"
        private const val TV_CLIENT_VERSION = "7.20260401.12.00"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        private fun parseCookies(cookieHeader: String): Map<String, String> =
            cookieHeader.split(";")
                .mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx <= 0) null else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
                }
                .toMap()

        fun extractSapisid(cookieHeader: String): String? {
            val map = parseCookies(cookieHeader)
            return map["SAPISID"] ?: map["__Secure-3PAPISID"] ?: map["__Secure-1PAPISID"]
        }

        private fun sha1Hex(input: String): String =
            MessageDigest.getInstance("SHA-1")
                .digest(input.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

        fun buildSapisidHash(sapisid: String, timestampSec: Long = System.currentTimeMillis() / 1000L): String {
            return "SAPISIDHASH ${timestampSec}_${sha1Hex("$timestampSec $sapisid $ORIGIN")}"
        }

        /**
         * Builds the full modern YouTube multi-hash Authorization header
         * (SAPISIDHASH + SAPISID1PHASH + SAPISID3PHASH) required by account_menu, browse, and player.
         */
        fun buildFullAuthHeader(
            cookieHeader: String,
            fallbackSapisid: String,
            timestampSec: Long = System.currentTimeMillis() / 1000L
        ): String {
            val map = parseCookies(cookieHeader)
            val sapisid = map["SAPISID"] ?: map["__Secure-3PAPISID"] ?: fallbackSapisid
            val sapisid1p = map["__Secure-1PAPISID"]
            val sapisid3p = map["__Secure-3PAPISID"] ?: sapisid
            val parts = mutableListOf<String>()
            if (sapisid.isNotBlank()) {
                parts.add("SAPISIDHASH ${timestampSec}_${sha1Hex("$timestampSec $sapisid $ORIGIN")}")
            }
            if (!sapisid1p.isNullOrBlank()) {
                parts.add("SAPISID1PHASH ${timestampSec}_${sha1Hex("$timestampSec $sapisid1p $ORIGIN")}")
            }
            if (sapisid3p.isNotBlank()) {
                parts.add("SAPISID3PHASH ${timestampSec}_${sha1Hex("$timestampSec $sapisid3p $ORIGIN")}")
            }
            return parts.joinToString(" ")
        }

        internal fun parseAccountProfileJson(rawJson: String): AccountProfile? {
            val root = runCatching { Json.parseToJsonElement(rawJson) }.getOrNull() ?: return null
            val header = findObjectByKey(root, "activeAccountHeaderRenderer") ?: return null
            val name = readText(header["accountName"])
            val handle = readText(header["channelHandle"]) ?: readText(header["email"])
            val avatar = header["accountPhoto"]?.jsonObject?.get("thumbnails")?.jsonArray
                ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
            if (name.isNullOrBlank() && handle.isNullOrBlank() && avatar.isNullOrBlank()) return null
            return AccountProfile(name = name, handle = handle, avatarUrl = avatar)
        }

        internal fun parsePlayerResponseJson(
            rawJson: String,
            videoId: String,
            urlResolver: (JsonObject) -> String? = { o -> o["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } },
            userAgent: String? = null
        ): VideoStreamDetails? {
            val root = runCatching { Json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull() ?: return null
            val playability = root["playabilityStatus"] as? JsonObject
            val status = playability?.get("status")?.jsonPrimitive?.contentOrNull.orEmpty()
            if (status != "OK" && status != "LIVE_STREAM_OFFLINE") {
                return null
            }

            val vd = root["videoDetails"] as? JsonObject
            val lengthSec = vd?.get("lengthSeconds")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: -1L
            val safeDur = if (lengthSec > 0) lengthSec else 1L

            val streamingData = root["streamingData"] as? JsonObject ?: return null
            val hlsUrl = streamingData["hlsManifestUrl"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val dashUrl = streamingData["dashManifestUrl"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

            val muxed = mutableListOf<StreamOption>()
            val videoOnly = mutableListOf<StreamOption>()
            val audios = mutableListOf<StreamOption>()

            val formats = streamingData["formats"] as? JsonArray
            formats?.forEachIndexed { idx, el ->
                val obj = el as? JsonObject ?: return@forEachIndexed
                val url = urlResolver(obj) ?: return@forEachIndexed
                val height = obj["height"]?.jsonPrimitive?.intOrNull ?: 0
                val fps = obj["fps"]?.jsonPrimitive?.intOrNull ?: 30
                val bitrate = obj["bitrate"]?.jsonPrimitive?.intOrNull ?: 0
                val mime = obj["mimeType"]?.jsonPrimitive?.contentOrNull?.substringBefore(";").orEmpty()
                val label = obj["qualityLabel"]?.jsonPrimitive?.contentOrNull?.ifBlank { "${height}p" } ?: "${height}p"
                muxed.add(
                    StreamOption(
                        id = "it_muxed_${idx}_$height",
                        label = label,
                        height = height,
                        fps = fps,
                        bitrate = bitrate,
                        mimeType = mime.ifBlank { "video/mp4" },
                        url = url,
                        isVideoOnly = false,
                        userAgent = userAgent
                    )
                )
            }

            val adaptive = streamingData["adaptiveFormats"] as? JsonArray
            adaptive?.forEachIndexed { idx, el ->
                val obj = el as? JsonObject ?: return@forEachIndexed
                val url = urlResolver(obj) ?: return@forEachIndexed
                val mimeFull = obj["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val mime = mimeFull.substringBefore(";")
                val bitrate = obj["bitrate"]?.jsonPrimitive?.intOrNull ?: 0
                val dashXml = buildDashManifestFromFormatJson(obj, url, safeDur)
                if (mime.startsWith("audio/")) {
                    val audioTrack = obj["audioTrack"] as? JsonObject
                    val audioName = audioTrack?.get("displayName")?.jsonPrimitive?.contentOrNull
                    val audioId = audioTrack?.get("id")?.jsonPrimitive?.contentOrNull
                    val isDefault = audioTrack?.get("audioIsDefault")?.jsonPrimitive?.contentOrNull == "true"
                    val isOriginal = audioName == null ||
                        audioName.contains("original", ignoreCase = true) ||
                        isDefault
                    audios.add(
                        StreamOption(
                            id = "it_audio_${idx}_$bitrate",
                            label = "${bitrate / 1000} kbps",
                            bitrate = bitrate / 1000,
                            mimeType = mime,
                            url = url,
                            isAudioOnly = true,
                            audioTrackId = audioId,
                            audioTrackName = audioName,
                            isOriginalAudio = isOriginal,
                            dashManifest = dashXml,
                            userAgent = userAgent
                        )
                    )
                } else if (mime.startsWith("video/")) {
                    val height = obj["height"]?.jsonPrimitive?.intOrNull ?: 0
                    val fps = obj["fps"]?.jsonPrimitive?.intOrNull ?: 30
                    val label = obj["qualityLabel"]?.jsonPrimitive?.contentOrNull?.ifBlank { "${height}p" } ?: "${height}p"
                    videoOnly.add(
                        StreamOption(
                            id = "it_vo_${idx}_${height}_$fps",
                            label = label,
                            height = height,
                            fps = fps,
                            bitrate = bitrate,
                            mimeType = mime,
                            url = url,
                            isVideoOnly = true,
                            dashManifest = dashXml,
                            userAgent = userAgent
                        )
                    )
                }
            }

            if (muxed.isEmpty() && videoOnly.isEmpty() && audios.isEmpty() && hlsUrl == null) {
                return null
            }

            val title = vd?.get("title")?.jsonPrimitive?.contentOrNull.orEmpty()
            val channelName = vd?.get("author")?.jsonPrimitive?.contentOrNull.orEmpty()
            val channelId = vd?.get("channelId")?.jsonPrimitive?.contentOrNull.orEmpty()
            val viewCount = vd?.get("viewCount")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: -1L
            val isLive = vd?.get("isLiveContent")?.jsonPrimitive?.contentOrNull == "true"
            val description = vd?.get("shortDescription")?.jsonPrimitive?.contentOrNull.orEmpty()
            val thumb = vd?.get("thumbnail")?.jsonObject?.get("thumbnails")?.jsonArray
                ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

            val video = VideoItem(
                id = videoId,
                title = title,
                channelName = channelName,
                channelId = channelId,
                channelUrl = if (channelId.isNotBlank()) "https://www.youtube.com/channel/$channelId" else "",
                thumbnailUrl = thumb,
                durationSeconds = lengthSec,
                viewCount = viewCount,
                isLive = isLive
            )

            return VideoStreamDetails(
                video = video,
                description = description,
                muxedStreams = muxed,
                videoOnlyStreams = videoOnly,
                audioStreams = audios,
                hlsUrl = hlsUrl,
                dashUrl = dashUrl
            )
        }

        private fun buildDashManifestFromFormatJson(obj: JsonObject, url: String, durationSec: Long): String? {
            return runCatching {
                val itagId = obj["itag"]?.jsonPrimitive?.intOrNull ?: return null
                val initObj = obj["initRange"] as? JsonObject ?: return null
                val indexObj = obj["indexRange"] as? JsonObject ?: return null
                val initStart = initObj["start"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return null
                val initEnd = initObj["end"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return null
                val indexStart = indexObj["start"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return null
                val indexEnd = indexObj["end"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return null
                if (indexEnd <= 0) return null

                val baseItag = org.schabi.newpipe.extractor.services.youtube.ItagItem.getItag(itagId)
                val item = org.schabi.newpipe.extractor.services.youtube.ItagItem(baseItag)
                item.setInitStart(initStart)
                item.setInitEnd(initEnd)
                item.setIndexStart(indexStart)
                item.setIndexEnd(indexEnd)
                obj["bitrate"]?.jsonPrimitive?.intOrNull?.let { item.setBitrate(it) }
                obj["width"]?.jsonPrimitive?.intOrNull?.let { item.setWidth(it) }
                obj["height"]?.jsonPrimitive?.intOrNull?.let { item.setHeight(it) }
                obj["fps"]?.jsonPrimitive?.intOrNull?.let { item.setFps(it) }
                obj["approxDurationMs"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()?.let { item.setApproxDurationMs(it) }
                obj["contentLength"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()?.let { item.setContentLength(it) }
                obj["audioSampleRate"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.let { item.setSampleRate(it) }
                obj["audioChannels"]?.jsonPrimitive?.intOrNull?.let { item.setAudioChannels(it) }
                val mimeFull = obj["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                Regex("codecs=\"([^\"]+)\"").find(mimeFull)?.groupValues?.getOrNull(1)?.let { item.setCodec(it) }

                org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
                    .fromProgressiveStreamingUrl(url, item, durationSec.coerceAtLeast(1L))
            }.getOrNull()
        }

        /** Resolves a stream URL, handling signatureCipher and throttling "n" parameter via NewPipe's JS player. */
        private fun resolveStreamUrl(obj: JsonObject, videoId: String): String? {
            var url = obj["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            if (url == null) {
                val cipher = (obj["signatureCipher"] ?: obj["cipher"])?.jsonPrimitive?.contentOrNull ?: return null
                val params = cipher.split("&").associate {
                    val kv = it.split("=", limit = 2)
                    java.net.URLDecoder.decode(kv[0], "UTF-8") to java.net.URLDecoder.decode(kv.getOrElse(1) { "" }, "UTF-8")
                }
                val base = params["url"] ?: return null
                val sig = params["s"] ?: return null
                val sp = params["sp"] ?: "signature"
                val deob = runCatching { org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager.deobfuscateSignature(videoId, sig) }.getOrNull() ?: return null
                url = base + (if (base.contains("?")) "&" else "?") + sp + "=" + java.net.URLEncoder.encode(deob, "UTF-8")
            }
            return runCatching { org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager.getUrlWithThrottlingParameterDeobfuscated(videoId, url!!) }.getOrDefault(url)
        }

        internal fun parseVideosFromBrowseJson(rawJson: String): List<VideoItem> {
            val root = runCatching { Json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
            val collected = LinkedHashMap<String, VideoItem>()
            traverseForVideos(root, collected)
            return collected.values.toList()
        }

        private fun findObjectByKey(element: JsonElement, key: String): JsonObject? {
            when (element) {
                is JsonObject -> {
                    val direct = element[key] as? JsonObject
                    if (direct != null) return direct
                    for ((_, value) in element) {
                        val found = findObjectByKey(value, key)
                        if (found != null) return found
                    }
                }
                is JsonArray -> {
                    for (item in element) {
                        val found = findObjectByKey(item, key)
                        if (found != null) return found
                    }
                }
                else -> Unit
            }
            return null
        }

        private fun traverseForVideos(element: JsonElement, out: MutableMap<String, VideoItem>) {
            when (element) {
                is JsonObject -> {
                    (element["videoRenderer"] as? JsonObject)?.let { r ->
                        parseVideoRenderer(r)?.let { out.putIfAbsent(it.id, it) }
                    }
                    (element["gridVideoRenderer"] as? JsonObject)?.let { r ->
                        parseVideoRenderer(r)?.let { out.putIfAbsent(it.id, it) }
                    }
                    (element["compactVideoRenderer"] as? JsonObject)?.let { r ->
                        parseVideoRenderer(r)?.let { out.putIfAbsent(it.id, it) }
                    }
                    (element["lockupViewModel"] as? JsonObject)?.let { l ->
                        parseLockupViewModel(l)?.let { out.putIfAbsent(it.id, it) }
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
            val viewText = rowTexts.firstOrNull { parseViewCount(it) >= 0 }
            val published = rowTexts.lastOrNull { it != channelName && it != viewText }.orEmpty()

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
                uploadDate = published,
                viewCount = viewText?.let { parseViewCount(it) } ?: -1L
            )
        }

        /** Parses "1.2M views", "12,345 views", "No views" into a number; -1 when text is not a view count. */
        internal fun parseViewCount(text: String?): Long {
            if (text.isNullOrBlank()) return -1L
            val t = text.trim()
            if (!Regex("view|watching|بازدید|تماشا", RegexOption.IGNORE_CASE).containsMatchIn(t)) return -1L
            if (Regex("^no\\s+views", RegexOption.IGNORE_CASE).containsMatchIn(t)) return 0L
            val m = Regex("([\\d.,]+)\\s*([KMB])?", RegexOption.IGNORE_CASE).find(t) ?: return -1L
            val num = m.groupValues[1]
            val mult = when (m.groupValues[2].uppercase()) { "K" -> 1_000.0; "M" -> 1_000_000.0; "B" -> 1_000_000_000.0; else -> 1.0 }
            val d = if (mult == 1.0) num.replace(",", "").replace(".", "").toDoubleOrNull() else num.replace(",", "").toDoubleOrNull()
            return d?.let { (it * mult).toLong() } ?: -1L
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
                ?.jsonObject?.get("browseId")?.jsonPrimitive?.contentOrNull
                ?: obj["longBylineText"]?.jsonObject?.get("runs")?.jsonArray?.firstOrNull()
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
                uploadDate = published,
                viewCount = parseViewCount(readText(obj["viewCountText"]) ?: readText(obj["shortViewCountText"]))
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

    suspend fun fetchAndStoreAccountProfile(): Result<AccountProfile> = withContext(Dispatchers.IO) {
        val current = sessionStore.session.value
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        val profile = fetchAccountProfile(current.cookieHeader, current.sapisid)
            ?: return@withContext Result.failure(IllegalStateException("Could not read account profile"))
        sessionStore.updateAccountProfile(
            accountName = profile.name,
            accountHandle = profile.handle,
            accountAvatarUrl = profile.avatarUrl
        )
        Result.success(profile)
    }

    suspend fun fetchAccountProfile(cookieHeader: String, sapisid: String): AccountProfile? = withContext(Dispatchers.IO) {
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
                  }
                }
            """.trimIndent()
            val req = Request.Builder()
                .url(ACCOUNT_MENU_URL)
                .post(payload.toRequestBody(JSON_MEDIA))
                .header("User-Agent", OkHttpDownloader.USER_AGENT)
                .header("Origin", ORIGIN)
                .header("Referer", "$ORIGIN/")
                .header("Cookie", cookieHeader)
                .header("Authorization", buildFullAuthHeader(cookieHeader, sapisid))
                .header("X-Origin", ORIGIN)
                .header("X-Goog-AuthUser", "0")
                .header("X-Youtube-Client-Name", "1")
                .header("X-Youtube-Client-Version", WEB_CLIENT_VERSION)
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                parseAccountProfileJson(resp.body?.string().orEmpty())
            }
        }.getOrNull()
    }

    private data class PlayerClientProfile(
        val label: String,
        val clientName: String,
        val clientVersion: String,
        val clientId: String,
        val userAgent: String,
        val extraClientJson: String = "",
        val extraContextJson: String = "",
        val supportsCookies: Boolean = true,
        val preferHls: Boolean = false
    )

    /**
     * Fetches playable streams AND watch-next recommendations using yt-dlp's late-2026
     * non-POT / signed-in client matrix (TVHTML5 5.x Cobalt & Samsung Tizen ES5, WEB Safari HLS,
     * WEB_EMBEDDED_PLAYER, and VISIONOS). Also works without cookies in Guest/Incognito mode.
     */
    suspend fun getSignedInVideoDetails(
        videoId: String,
        allowCookies: Boolean = true
    ): Result<VideoStreamDetails> = withContext(Dispatchers.IO) {
        val current = if (allowCookies) sessionStore.session.value else null

        coroutineScope {
            val nextDeferred = if (current != null) {
                async { fetchWatchNext(videoId, current) }
            } else {
                null
            }

            val safariUa =
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.5 Safari/605.1.15,gzip(gfe)"
            val tizenUa =
                "Mozilla/5.0 (SMART-TV; Linux; Tizen 2.4.0) AppleWebKit/538.1 (KHTML, like Gecko) Version/2.4.0 TV Safari/538.1"
            val cobaltUa = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
            val visionOsUa = runCatching {
                org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.getVisionOsUserAgent(null)
            }.getOrDefault(
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"
            )

            val profiles = buildList {
                if (current != null) {
                    add(
                        PlayerClientProfile(
                            label = "tv_downgraded",
                            clientName = "TVHTML5",
                            clientVersion = "5.20260707",
                            clientId = "7",
                            userAgent = cobaltUa,
                            supportsCookies = true
                        )
                    )
                }
                add(
                    PlayerClientProfile(
                        label = "tv_samsung",
                        clientName = "TVHTML5",
                        clientVersion = "5.20260707",
                        clientId = "7",
                        userAgent = tizenUa,
                        extraClientJson = ""","deviceMake":"Samsung","deviceModel":"UKS9800","osName":"Tizen","osVersion":"2.4.0","userAgent":"$tizenUa"""",
                        supportsCookies = true
                    )
                )
                if (current != null) {
                    add(
                        PlayerClientProfile(
                            label = "web_safari",
                            clientName = "WEB",
                            clientVersion = "2.20260708.00.00",
                            clientId = "1",
                            userAgent = safariUa,
                            extraClientJson = ""","userAgent":"$safariUa"""",
                            supportsCookies = true,
                            preferHls = true
                        )
                    )
                    add(
                        PlayerClientProfile(
                            label = "web_embedded",
                            clientName = "WEB_EMBEDDED_PLAYER",
                            clientVersion = "2.20260708.00.00",
                            clientId = "56",
                            userAgent = safariUa,
                            extraClientJson = ""","userAgent":"$safariUa"""",
                            extraContextJson = ""","thirdParty":{"embedUrl":"https://www.reddit.com/"}""",
                            supportsCookies = true
                        )
                    )
                } else {
                    add(
                        PlayerClientProfile(
                            label = "tv_downgraded_anon",
                            clientName = "TVHTML5",
                            clientVersion = "5.20260707",
                            clientId = "7",
                            userAgent = cobaltUa,
                            supportsCookies = false
                        )
                    )
                }
                add(
                    PlayerClientProfile(
                        label = "visionos",
                        clientName = "VISIONOS",
                        clientVersion = "1.04",
                        clientId = "101",
                        userAgent = visionOsUa,
                        extraClientJson = ""","deviceMake":"Apple","deviceModel":"RealityDevice17,1","osName":"visionOS","osVersion":"26.6.0.23O770"""",
                        supportsCookies = false
                    )
                )
            }

            val sigTimestamp = runCatching {
                org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager.getSignatureTimestamp(videoId)
            }.getOrNull()
            val resolver: (JsonObject) -> String? = { o -> resolveStreamUrl(o, videoId) }
            var lastError = "Could not extract playable streams"
            var resolved: VideoStreamDetails? = null
            var firstUnverified: VideoStreamDetails? = null

            for (profile in profiles) {
                val stsBlock = if (sigTimestamp != null && sigTimestamp > 0) {
                    """"playbackContext":{"contentPlaybackContext":{"signatureTimestamp":$sigTimestamp}},"""
                } else {
                    ""
                }
                val payload = """
                    {
                      "context": {
                        "client": {
                          "clientName": "${profile.clientName}",
                          "clientVersion": "${profile.clientVersion}"${profile.extraClientJson},
                          "hl": "en",
                          "gl": "US"
                        }${profile.extraContextJson}
                      },
                      "videoId": "$videoId",
                      $stsBlock
                      "contentCheckOk": true,
                      "racyCheckOk": true
                    }
                """.trimIndent()

                val reqBuilder = Request.Builder()
                    .url(PLAYER_URL)
                    .post(payload.toRequestBody(JSON_MEDIA))
                    .header("User-Agent", profile.userAgent)
                    .header("X-Goog-Api-Format-Version", "2")
                    .header("X-Youtube-Client-Name", profile.clientId)
                    .header("X-Youtube-Client-Version", profile.clientVersion)

                if (profile.supportsCookies && current != null && current.cookieHeader.isNotBlank()) {
                    reqBuilder
                        .header("Origin", ORIGIN)
                        .header("Referer", "$ORIGIN/watch?v=$videoId")
                        .header("Cookie", current.cookieHeader)
                        .header("Authorization", buildFullAuthHeader(current.cookieHeader, current.sapisid))
                        .header("X-Origin", ORIGIN)
                        .header("X-Goog-AuthUser", "0")
                }

                val parsed = runCatching {
                    okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            lastError = "InnerTube ${profile.label} HTTP ${resp.code}"
                            return@use null
                        }
                        val body = resp.body?.string().orEmpty()
                        val parsedBody = parsePlayerResponseJson(body, videoId, resolver, profile.userAgent)
                        if (parsedBody == null) {
                            val st = Regex("\"(?:status|reason)\"\\s*:\\s*\"([^\"]*)\"")
                                .findAll(body).take(2).joinToString(" / ") { it.groupValues[1] }
                            lastError = "InnerTube ${profile.label}: ${st.ifBlank { "no playable streams" }}"
                        }
                        parsedBody
                    }
                }.onFailure { lastError = "InnerTube ${profile.label}: ${it.message}" }.getOrNull()

                if (parsed != null) {
                    // Register user-agent for all extracted URLs
                    (parsed.muxedStreams + parsed.videoOnlyStreams + parsed.audioStreams).forEach { opt ->
                        io.sadaftube.app.player.YouTubePlaybackHttp.registerStreamUserAgent(opt.url, profile.userAgent)
                    }

                    // If HLS manifest is available and preferred (e.g. web_safari), probe HLS first since HLS doesn't require GVS PO Token
                    val hlsOk = !parsed.hlsUrl.isNullOrBlank() && runCatching {
                        val hr = Request.Builder()
                            .url(parsed.hlsUrl)
                            .header("User-Agent", profile.userAgent)
                            .header("Origin", ORIGIN)
                            .header("Referer", "$ORIGIN/")
                            .build()
                        okHttpClient.newCall(hr).execute().use { it.isSuccessful }
                    }.getOrDefault(false)

                    if (profile.preferHls && hlsOk) {
                        resolved = parsed.copy(
                            muxedStreams = emptyList(),
                            videoOnlyStreams = emptyList(),
                            audioStreams = emptyList()
                        )
                        break
                    }

                    val probeUrl = (parsed.muxedStreams.firstOrNull()
                        ?: parsed.audioStreams.firstOrNull()
                        ?: parsed.videoOnlyStreams.firstOrNull())?.url

                    val directOk = probeUrl != null && runCatching {
                        val code = io.sadaftube.app.player.YouTubePlaybackHttp.probeStream(
                            okHttpClient,
                            probeUrl,
                            profile.userAgent
                        )
                        if (code !in 200..299) {
                            lastError = "InnerTube ${profile.label} stream HTTP $code"
                        }
                        code in 200..299
                    }.getOrDefault(false)

                    if (directOk) {
                        resolved = parsed
                        break
                    } else if (hlsOk) {
                        resolved = parsed.copy(
                            muxedStreams = emptyList(),
                            videoOnlyStreams = emptyList(),
                            audioStreams = emptyList()
                        )
                        break
                    } else if (firstUnverified == null) {
                        firstUnverified = parsed
                    }
                }
            }
            if (resolved == null) resolved = firstUnverified

            if (resolved == null) {
                return@coroutineScope Result.failure(IllegalStateException(lastError))
            }

            val watchNext = nextDeferred?.await()
            val merged = if (watchNext != null) {
                resolved.copy(
                    video = resolved.video.copy(
                        channelAvatarUrl = resolved.video.channelAvatarUrl ?: watchNext.channelAvatarUrl
                    ),
                    likeCount = if (resolved.likeCount >= 0) resolved.likeCount else watchNext.likeCount,
                    relatedVideos = watchNext.relatedVideos.filter { it.id != videoId }
                )
            } else {
                resolved
            }
            Result.success(merged)
        }
    }

    private fun fetchWatchNext(videoId: String, session: GoogleSession): WatchNextMeta {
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
              "videoId": "$videoId"
            }
        """.trimIndent()

        val req = Request.Builder()
            .url(NEXT_URL)
            .post(payload.toRequestBody(JSON_MEDIA))
            .header("User-Agent", OkHttpDownloader.USER_AGENT)
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/watch?v=$videoId")
            .header("Cookie", session.cookieHeader)
            .header("Authorization", buildFullAuthHeader(session.cookieHeader, session.sapisid))
            .header("X-Origin", ORIGIN)
            .header("X-Goog-AuthUser", "0")
            .header("X-Youtube-Client-Name", "1")
            .header("X-Youtube-Client-Version", WEB_CLIENT_VERSION)
            .build()

        return runCatching {
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use WatchNextMeta()
                val body = resp.body?.string().orEmpty()
                val videos = parseVideosFromBrowseJson(body)
                val root = runCatching { Json.parseToJsonElement(body) }.getOrNull()
                val ownerRenderer = root?.let { findObjectByKey(it, "videoOwnerRenderer") }
                val avatar = ownerRenderer?.get("thumbnail")?.jsonObject?.get("thumbnails")?.jsonArray
                    ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                WatchNextMeta(relatedVideos = videos, channelAvatarUrl = avatar)
            }
        }.getOrDefault(WatchNextMeta())
    }

    suspend fun setVideoLiked(videoId: String, liked: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        val current = sessionStore.session.value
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
                  "target": {
                    "videoId": "$videoId"
                  }
                }
            """.trimIndent()
            val req = Request.Builder()
                .url(if (liked) LIKE_URL else REMOVE_LIKE_URL)
                .post(payload.toRequestBody(JSON_MEDIA))
                .header("User-Agent", OkHttpDownloader.USER_AGENT)
                .header("Origin", ORIGIN)
                .header("Referer", "$ORIGIN/watch?v=$videoId")
                .header("Cookie", current.cookieHeader)
                .header("Authorization", buildFullAuthHeader(current.cookieHeader, current.sapisid))
                .header("X-Origin", ORIGIN)
                .header("X-Goog-AuthUser", "0")
                .header("X-Youtube-Client-Name", "1")
                .header("X-Youtube-Client-Version", WEB_CLIENT_VERSION)
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Like HTTP ${resp.code}")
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

            val authHeader = buildFullAuthHeader(currentSession.cookieHeader, currentSession.sapisid)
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
