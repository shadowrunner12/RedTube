package io.sadaftube.app.data.auth

import io.sadaftube.app.data.extractor.OkHttpDownloader
import io.sadaftube.app.domain.model.ChannelItem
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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.security.MessageDigest

data class AccountProfile(
    val name: String? = null,
    val handle: String? = null,
    val avatarUrl: String? = null
)

data class WatchNextMeta(
    val relatedVideos: List<VideoItem> = emptyList(),
    val likeCount: Long = -1L,
    val channelId: String = "",
    val channelAvatarUrl: String? = null,
    val publishDate: String = "",
    val relativeDate: String = "",
    val subscriberCount: Long = -1L,
    val isSubscribed: Boolean? = null
)

data class PlaybackTrackingInfo(
    val videoId: String,
    val playbackUrl: String,
    val watchtimeUrl: String?,
    val cpn: String,
    val startedAtMs: Long = System.currentTimeMillis()
)

data class HomeFeedChip(
    val label: String,
    val continuationToken: String? = null,
    val isSelected: Boolean = false
)

data class AccountHomePage(
    val videos: List<VideoItem> = emptyList(),
    val chips: List<HomeFeedChip> = emptyList(),
    val continuationToken: String? = null
)

/**
 * Authenticated & non-POT YouTube InnerTube client for:
 * 1. Account profile (avatar, display name, @handle/email) via /youtubei/v1/account/account_menu
 * 2. Signed-in Account Home (`FEwhat_to_watch` + real chips + continuations), Subscriptions, and History feeds
 * 3. Video & Shorts stream extraction via /youtubei/v1/player + QuackJS cipher/n solver + BotGuard PO tokens + /youtubei/v1/next
 * 4. Like / Unlike video & Subscribe / Unsubscribe channel
 */
class InnerTubeAccountClient(
    private val okHttpClient: OkHttpClient,
    private val sessionStore: EncryptedSessionStore,
    private val cipherSolver: io.sadaftube.app.data.extractor.YouTubeCipherSolver? = null,
    private val poTokenProvider: PoTokenProvider? = null
) {
    companion object {
        private const val ORIGIN = "https://www.youtube.com"
        private const val MUSIC_ORIGIN = "https://music.youtube.com"
        private const val BROWSE_URL = "https://www.youtube.com/youtubei/v1/browse?prettyPrint=false"
        private const val GUIDE_URL = "https://www.youtube.com/youtubei/v1/guide?prettyPrint=false"
        private const val PLAYER_URL = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        private const val MUSIC_PLAYER_URL = "https://music.youtube.com/youtubei/v1/player?prettyPrint=false"
        private const val GAPIS_PLAYER_URL = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false"
        private const val VISIONOS_CLIENT_VERSION = "1.04"
        private const val NEXT_URL = "https://www.youtube.com/youtubei/v1/next?prettyPrint=false"
        private const val ACCOUNT_MENU_URL = "https://www.youtube.com/youtubei/v1/account/account_menu?prettyPrint=false"
        private const val LIKE_URL = "https://www.youtube.com/youtubei/v1/like/like?prettyPrint=false"
        private const val REMOVE_LIKE_URL = "https://www.youtube.com/youtubei/v1/like/removelike?prettyPrint=false"
        private const val SUBSCRIBE_URL = "https://www.youtube.com/youtubei/v1/subscription/subscribe?prettyPrint=false"
        private const val UNSUBSCRIBE_URL = "https://www.youtube.com/youtubei/v1/subscription/unsubscribe?prettyPrint=false"
        private const val WEB_CLIENT_VERSION = "2.20260805.01.00"
        private const val WEB_REMIX_CLIENT_VERSION = "1.20260804.16.00"
        private const val WEB_CREATOR_CLIENT_VERSION = "1.20260708.06.00"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val DURATION_BADGE_REGEX = Regex("""^\d{1,2}:\d{2}(?::\d{2})?$""")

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

        fun buildSapisidHash(
            sapisid: String,
            timestampSec: Long = System.currentTimeMillis() / 1000L,
            origin: String = ORIGIN
        ): String {
            return "SAPISIDHASH ${timestampSec}_${sha1Hex("$timestampSec $sapisid $origin")}"
        }

        /**
         * Builds the full modern YouTube multi-hash Authorization header
         * (SAPISIDHASH + SAPISID1PHASH + SAPISID3PHASH) required by account_menu, browse, and player.
         */
        fun buildFullAuthHeader(
            cookieHeader: String,
            fallbackSapisid: String,
            timestampSec: Long = System.currentTimeMillis() / 1000L,
            origin: String = ORIGIN
        ): String {
            val map = parseCookies(cookieHeader)
            val sapisid = map["SAPISID"] ?: map["__Secure-3PAPISID"] ?: fallbackSapisid
            val sapisid1p = map["__Secure-1PAPISID"]
            val sapisid3p = map["__Secure-3PAPISID"] ?: sapisid
            val parts = mutableListOf<String>()
            if (sapisid.isNotBlank()) {
                parts.add("SAPISIDHASH ${timestampSec}_${sha1Hex("$timestampSec $sapisid $origin")}")
            }
            if (!sapisid1p.isNullOrBlank()) {
                parts.add("SAPISID1PHASH ${timestampSec}_${sha1Hex("$timestampSec $sapisid1p $origin")}")
            }
            if (sapisid3p.isNotBlank()) {
                parts.add("SAPISID3PHASH ${timestampSec}_${sha1Hex("$timestampSec $sapisid3p $origin")}")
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
            return parsePlayerResponseObject(root, videoId, urlResolver, userAgent)
        }

        internal fun parsePlayerResponseObject(
            root: JsonObject,
            videoId: String,
            urlResolver: (JsonObject) -> String? = { o -> o["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } },
            userAgent: String? = null
        ): VideoStreamDetails? {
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
            val hasStaticDashRanges = videoOnly.any { !it.dashManifest.isNullOrBlank() } ||
                audios.any { !it.dashManifest.isNullOrBlank() }
            val isLive = vd?.get("isLive")?.jsonPrimitive?.contentOrNull == "true" ||
                (vd?.get("isLiveContent")?.jsonPrimitive?.contentOrNull == "true" && !hasStaticDashRanges && hlsUrl != null)
            val description = vd?.get("shortDescription")?.jsonPrimitive?.contentOrNull.orEmpty()
            val thumb = vd?.get("thumbnail")?.jsonObject?.get("thumbnails")?.jsonArray
                ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            val microformat = (root["microformat"] as? JsonObject)
                ?.get("playerMicroformatRenderer") as? JsonObject
            val rawPublishDate = microformat?.get("publishDate")?.jsonPrimitive?.contentOrNull
                ?: microformat?.get("uploadDate")?.jsonPrimitive?.contentOrNull
            val formattedPublishDate = if (isLive) "" else formatIsoDate(rawPublishDate)

            val video = VideoItem(
                id = videoId,
                title = title,
                channelName = channelName,
                channelId = channelId,
                channelUrl = if (channelId.isNotBlank()) "https://www.youtube.com/channel/$channelId" else "",
                thumbnailUrl = thumb,
                durationSeconds = if (isLive) -1L else lengthSec,
                viewCount = viewCount,
                uploadDate = formattedPublishDate,
                isLive = isLive
            )

            val storyboard = runCatching {
                val spec = (root["storyboards"] as? JsonObject)
                    ?.get("playerStoryboardSpecRenderer")
                    ?.let { it as? JsonObject }
                    ?.get("spec")
                    ?.jsonPrimitive
                    ?.contentOrNull
                io.sadaftube.app.domain.model.StoryboardParser.parse(spec)
            }.getOrNull()

            return VideoStreamDetails(
                video = video,
                description = description,
                muxedStreams = muxed,
                videoOnlyStreams = videoOnly,
                audioStreams = audios,
                hlsUrl = hlsUrl,
                dashUrl = dashUrl,
                storyboard = storyboard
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

        private fun findDurationBadgeText(element: JsonElement?): String? {
            when (element) {
                is JsonObject -> {
                    element["text"]?.jsonPrimitive?.contentOrNull?.trim()?.let { txt ->
                        if (DURATION_BADGE_REGEX.matches(txt)) return txt
                    }
                    for ((_, value) in element) {
                        val found = findDurationBadgeText(value)
                        if (found != null) return found
                    }
                }
                is JsonArray -> {
                    for (item in element) {
                        val found = findDurationBadgeText(item)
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

            val contentImage = obj["contentImage"]?.jsonObject
            val thumbSources = contentImage
                ?.get("thumbnailViewModel")?.jsonObject
                ?.get("image")?.jsonObject
                ?.get("sources") as? JsonArray
            val thumbUrl = thumbSources?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
            val durationSec = findDurationBadgeText(contentImage)?.let { parseDurationSeconds(it) } ?: -1L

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
                durationSeconds = durationSec,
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
            val avatarUrl = obj["channelThumbnailSupportedRenderers"]?.jsonObject
                ?.get("channelThumbnailWithLinkRenderer")?.jsonObject
                ?.get("thumbnail")?.jsonObject
                ?.get("thumbnails")?.jsonArray
                ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
            val thumbs = obj["thumbnail"]?.jsonObject?.get("thumbnails")?.jsonArray
            val thumbUrl = thumbs?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
            val published = readText(obj["publishedTimeText"]).orEmpty()
            val lengthText = readText(obj["lengthText"]).orEmpty()
            val viewRaw = readText(obj["viewCountText"]) ?: readText(obj["shortViewCountText"])
            val badgesRaw = obj["badges"]?.toString().orEmpty()
            val overlaysRaw = obj["thumbnailOverlays"]?.toString().orEmpty()
            val isLive = badgesRaw.contains("BADGE_STYLE_TYPE_LIVE_NOW") ||
                overlaysRaw.contains("\"style\":\"LIVE\"") ||
                (lengthText.isBlank() && viewRaw?.contains("watching", ignoreCase = true) == true)
            return VideoItem(
                id = id,
                title = title,
                channelName = channelName,
                channelId = channelId,
                channelUrl = if (channelId.isNotBlank()) "https://www.youtube.com/channel/$channelId" else "",
                channelAvatarUrl = avatarUrl,
                thumbnailUrl = thumbUrl,
                durationSeconds = if (isLive) -1L else parseDurationSeconds(lengthText),
                uploadDate = published,
                viewCount = parseViewCount(viewRaw),
                isLive = isLive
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

        private val ISO_MONTH_NAMES = listOf(
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
        )

        /** Formats `"2026-12-14"` or ISO-8601 date strings into `"Dec 14, 2026"`; leaves human text untouched. */
        internal fun formatIsoDate(raw: String?): String {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return ""
            val m = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(text) ?: return text
            val year = m.groupValues[1]
            val month = m.groupValues[2].toIntOrNull() ?: return text
            val day = m.groupValues[3].toIntOrNull() ?: return text
            if (month !in 1..12 || day !in 1..31) return text
            return "${ISO_MONTH_NAMES[month - 1]} $day, $year"
        }

        /** Parses `"1.23M subscribers"` or `"420K subscribers"` into a raw count, or -1 if absent. */
        internal fun parseSubscriberCount(text: String?): Long {
            if (text.isNullOrBlank()) return -1L
            val m = Regex("""([\d.,]+)\s*([KMB])?""", RegexOption.IGNORE_CASE).find(text) ?: return -1L
            val num = m.groupValues[1]
            val mult = when (m.groupValues[2].uppercase()) {
                "K" -> 1_000.0
                "M" -> 1_000_000.0
                "B" -> 1_000_000_000.0
                else -> 1.0
            }
            val parsed = if (mult == 1.0) num.replace(",", "").replace(".", "").toDoubleOrNull()
            else num.replace(",", "").toDoubleOrNull()
            return parsed?.let { (it * mult).toLong() } ?: -1L
        }

        /**
         * Builds a YouTube videostats playback/watchtime URL without duplicating parameters already present in `baseUrl`.
         * Swaps `s.youtube.com` to `www.youtube.com` so the host matches `Origin` and `SAPISIDHASH` authentication.
         */
        internal fun buildVideostatsUrl(
            baseUrl: String,
            cpn: String,
            currentTimeSec: Long,
            elapsedRealSec: Long,
            durationSec: Long = 0L,
            isWatchtime: Boolean = false,
            isFinal: Boolean = false
        ): String? {
            val clean = baseUrl.trim()
            if (!clean.startsWith("https://") || !clean.contains("youtube.com/")) return null
            val parsed = clean.toHttpUrlOrNull() ?: return null
            val b = parsed.newBuilder()
            if (parsed.host.equals("s.youtube.com", ignoreCase = true)) {
                b.host("www.youtube.com")
            }
            b.setQueryParameter("ver", "2")
                .setQueryParameter("c", parsed.queryParameter("c") ?: "WEB")
                .setQueryParameter("cver", parsed.queryParameter("cver") ?: WEB_CLIENT_VERSION)
                .setQueryParameter("ns", parsed.queryParameter("ns") ?: "yt")
                .setQueryParameter("el", parsed.queryParameter("el") ?: "detailpage")
                .setQueryParameter("cpn", cpn)
                .setQueryParameter("cmt", currentTimeSec.coerceAtLeast(0L).toString())
                .setQueryParameter("rt", elapsedRealSec.coerceAtLeast(1L).toString())
                .setQueryParameter("fmt", parsed.queryParameter("fmt") ?: "18")
            if (durationSec > 0L) b.setQueryParameter("len", durationSec.toString())
            if (isWatchtime) {
                b.setQueryParameter("st", "0")
                    .setQueryParameter("et", currentTimeSec.coerceAtLeast(0L).toString())
                    .setQueryParameter("state", if (isFinal) "paused" else "playing")
                    .setQueryParameter("final", if (isFinal) "1" else "0")
            }
            return b.build().toString()
        }

        /**
         * Parses a signed-in `FEwhat_to_watch` (or chip/scroll continuation) InnerTube `/browse` JSON response
         * into real videos, real personalized topic chips, and the feed-level scroll continuation token.
         */
        internal fun parseAccountHomePageJson(rawJson: String): AccountHomePage {
            val root = runCatching { Json.parseToJsonElement(rawJson) }.getOrNull() ?: return AccountHomePage()
            val collected = LinkedHashMap<String, VideoItem>()
            traverseForVideos(root, collected)

            val chips = mutableListOf<HomeFeedChip>()
            val chipBar = findObjectByKey(root, "feedFilterChipBarRenderer")
            (chipBar?.get("contents") as? JsonArray)?.forEach { item ->
                val obj = item as? JsonObject ?: return@forEach
                val chipObj = obj["chipCloudChipRenderer"] as? JsonObject
                if (chipObj != null) {
                    val label = readText(chipObj["text"])?.trim().orEmpty()
                    if (label.isNotEmpty()) {
                        val token = extractContinuationTokenFromEndpoint(chipObj["navigationEndpoint"] as? JsonObject)
                        val selected = chipObj["isSelected"]?.jsonPrimitive?.contentOrNull == "true"
                        chips.add(HomeFeedChip(label = label, continuationToken = token, isSelected = selected))
                    }
                    return@forEach
                }
                val chipVm = obj["chipViewModel"] as? JsonObject
                if (chipVm != null) {
                    val label = chipVm["text"]?.jsonPrimitive?.contentOrNull?.trim()
                        ?: (chipVm["chipText"] as? JsonObject)?.get("content")?.jsonPrimitive?.contentOrNull?.trim()
                        ?: ""
                    if (label.isNotEmpty()) {
                        val onTap = chipVm["onTap"] as? JsonObject
                            ?: (chipVm["rendererContext"] as? JsonObject)
                                ?.get("commandContext")?.let { it as? JsonObject }
                                ?.get("onTap") as? JsonObject
                        val endpoint = (onTap?.get("innertubeCommand") as? JsonObject) ?: onTap
                        val token = extractContinuationTokenFromEndpoint(endpoint)
                        val selected = chipVm["selected"]?.jsonPrimitive?.contentOrNull == "true"
                        chips.add(HomeFeedChip(label = label, continuationToken = token, isSelected = selected))
                    }
                }
            }

            val continuationToken = extractFeedContinuationToken(root)
            return AccountHomePage(
                videos = collected.values.toList(),
                chips = chips,
                continuationToken = continuationToken
            )
        }

        /**
         * Parses live video-watch metadata from `/youtubei/v1/next` including related videos,
         * channel ID/avatar, publish date, subscriber count, and the signed-in account's exact
         * subscribed status (`subscribeButtonRenderer.subscribed` / `subscriptionStateEntity.subscribed`).
         */
        internal fun parseWatchNextMetaJson(rawJson: String, videoId: String): WatchNextMeta {
            val videos = parseVideosFromBrowseJson(rawJson).filter { it.id != videoId }
            val root = runCatching { Json.parseToJsonElement(rawJson) }.getOrNull() ?: return WatchNextMeta(relatedVideos = videos)
            val ownerRenderer = findObjectByKey(root, "videoOwnerRenderer")
            val avatar = ownerRenderer?.get("thumbnail")?.jsonObject?.get("thumbnails")?.jsonArray
                ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
            val subText = ownerRenderer?.get("subscriberCountText")?.let { readText(it) }
            val subscriberCount = parseSubscriberCount(subText)
            val ownerChannelId = ownerRenderer?.get("navigationEndpoint")?.jsonObject
                ?.get("browseEndpoint")?.jsonObject
                ?.get("browseId")?.jsonPrimitive?.contentOrNull.orEmpty()
            val primaryInfo = findObjectByKey(root, "videoPrimaryInfoRenderer")
            val publishDate = primaryInfo?.get("dateText")?.let { readText(it) }.orEmpty()
            val relativeDate = primaryInfo?.get("relativeDateText")?.let { readText(it) }.orEmpty()

            val secondaryInfo = findObjectByKey(root, "videoSecondaryInfoRenderer")
            val subBtn = secondaryInfo?.let { findObjectByKey(it, "subscribeButtonRenderer") }
                ?: findObjectByKey(root, "subscribeButtonRenderer")
            val subBtnChannelId = subBtn?.get("channelId")?.jsonPrimitive?.contentOrNull.orEmpty()
            val resolvedChannelId = subBtnChannelId.ifBlank { ownerChannelId }
            val isSubscribed = parseSubscribedStateFromJson(root, secondaryInfo)

            return WatchNextMeta(
                relatedVideos = videos,
                channelId = resolvedChannelId,
                channelAvatarUrl = avatar,
                publishDate = publishDate,
                relativeDate = relativeDate,
                subscriberCount = subscriberCount,
                isSubscribed = isSubscribed
            )
        }

        /**
         * Extracts the signed-in user's subscribed boolean (`true` / `false`) from a `/next` or channel `/browse` JSON.
         * Checks `subscribeButtonRenderer.subscribed`, `subscribeButtonViewModel`, and `subscriptionStateEntity.subscribed`.
         */
        internal fun parseSubscribedStateFromJson(root: JsonElement, scopedContainer: JsonElement? = null): Boolean? {
            val scope = scopedContainer ?: root
            val subBtn = findObjectByKey(scope, "subscribeButtonRenderer")
                ?: findObjectByKey(root, "subscribeButtonRenderer")
            subBtn?.get("subscribed")?.jsonPrimitive?.contentOrNull?.let { raw ->
                if (raw.equals("true", ignoreCase = true)) return true
                if (raw.equals("false", ignoreCase = true)) return false
            }

            // Modern YouTube entity store: frameworkUpdates.entityBatchUpdate.mutations[*].payload.subscriptionStateEntity
            val rootObj = root as? JsonObject
            val mutations = (rootObj?.get("frameworkUpdates") as? JsonObject)
                ?.get("entityBatchUpdate")?.let { it as? JsonObject }
                ?.get("mutations") as? JsonArray
            mutations?.forEach { mut ->
                val payload = (mut as? JsonObject)?.get("payload") as? JsonObject ?: return@forEach
                val subEntity = payload["subscriptionStateEntity"] as? JsonObject ?: return@forEach
                subEntity["subscribed"]?.jsonPrimitive?.contentOrNull?.let { raw ->
                    if (raw.equals("true", ignoreCase = true)) return true
                    if (raw.equals("false", ignoreCase = true)) return false
                }
            }

            // Fallback: subscribeButtonViewModel.isSubscribed (when present)
            val subVm = findObjectByKey(scope, "subscribeButtonViewModel")
                ?: findObjectByKey(root, "subscribeButtonViewModel")
            subVm?.get("isSubscribed")?.jsonPrimitive?.contentOrNull?.let { raw ->
                if (raw.equals("true", ignoreCase = true)) return true
                if (raw.equals("false", ignoreCase = true)) return false
            }
            return null
        }

        /**
         * Parses subscribed channels (`channelRenderer`, `gridChannelRenderer`, and `/guide` `guideEntryRenderer`
         * entries) and the next continuation token from a signed-in `FEchannels` or `/guide` JSON response.
         */
        internal fun parseChannelsFromBrowseJson(rawJson: String): Pair<List<ChannelItem>, String?> {
            val root = runCatching { Json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList<ChannelItem>() to null
            val collected = LinkedHashMap<String, ChannelItem>()
            traverseForChannels(root, collected)
            val token = extractFeedContinuationToken(root)
            return collected.values.toList() to token
        }

        private fun parseChannelRendererObj(r: JsonObject, out: MutableMap<String, ChannelItem>) {
            val id = r["channelId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: (r["navigationEndpoint"] as? JsonObject)
                    ?.get("browseEndpoint")?.let { it as? JsonObject }
                    ?.get("browseId")?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it.startsWith("UC") }
                ?: return
            val name = readText(r["title"]).orEmpty()
            val avatarRaw = r["thumbnail"]?.jsonObject?.get("thumbnails")?.jsonArray
                ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
            val avatar = when {
                avatarRaw.isNullOrBlank() -> null
                avatarRaw.startsWith("//") -> "https:$avatarRaw"
                else -> avatarRaw
            }
            val subText = readText(r["subscriberCountText"]) ?: readText(r["videoCountText"])
            out.putIfAbsent(
                id,
                ChannelItem(
                    id = id,
                    name = name.ifBlank { id },
                    url = "https://www.youtube.com/channel/$id",
                    avatarUrl = avatar,
                    subscriberCount = parseSubscriberCount(subText)
                )
            )
        }

        private fun traverseForChannels(element: JsonElement, out: MutableMap<String, ChannelItem>) {
            when (element) {
                is JsonObject -> {
                    (element["channelRenderer"] as? JsonObject)?.let { parseChannelRendererObj(it, out) }
                    (element["gridChannelRenderer"] as? JsonObject)?.let { parseChannelRendererObj(it, out) }
                    (element["guideEntryRenderer"] as? JsonObject)?.let { g ->
                        val browseId = (g["navigationEndpoint"] as? JsonObject)
                            ?.get("browseEndpoint")?.let { it as? JsonObject }
                            ?.get("browseId")?.jsonPrimitive?.contentOrNull
                        if (!browseId.isNullOrBlank() && browseId.startsWith("UC") && browseId.length >= 20) {
                            val name = readText(g["formattedTitle"]).orEmpty()
                            val avatarRaw = g["thumbnail"]?.jsonObject?.get("thumbnails")?.jsonArray
                                ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                            val avatar = when {
                                avatarRaw.isNullOrBlank() -> null
                                avatarRaw.startsWith("//") -> "https:$avatarRaw"
                                else -> avatarRaw
                            }
                            out.putIfAbsent(
                                browseId,
                                ChannelItem(
                                    id = browseId,
                                    name = name.ifBlank { browseId },
                                    url = "https://www.youtube.com/channel/$browseId",
                                    avatarUrl = avatar
                                )
                            )
                        }
                    }
                    for ((_, value) in element) {
                        traverseForChannels(value, out)
                    }
                }
                is JsonArray -> {
                    for (item in element) {
                        traverseForChannels(item, out)
                    }
                }
                else -> Unit
            }
        }

        private fun extractContinuationTokenFromEndpoint(endpoint: JsonObject?): String? {
            if (endpoint == null) return null
            (endpoint["continuationCommand"] as? JsonObject)
                ?.get("token")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?.let { return it }
            val commands = (endpoint["commandExecutorCommand"] as? JsonObject)
                ?.get("commands") as? JsonArray
            commands?.forEach { cmd ->
                val obj = cmd as? JsonObject ?: return@forEach
                (obj["continuationCommand"] as? JsonObject)
                    ?.get("token")?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
                    ?.let { return it }
            }
            return null
        }

        private fun extractContinuationTokenFromItems(items: JsonArray?): String? {
            if (items == null) return null
            for (i in items.size - 1 downTo 0) {
                val obj = items[i] as? JsonObject ?: continue
                val cont = obj["continuationItemRenderer"] as? JsonObject ?: continue
                val token = extractContinuationTokenFromEndpoint(cont["continuationEndpoint"] as? JsonObject)
                if (!token.isNullOrBlank()) return token
            }
            return null
        }

        /** Finds the main feed-level scroll continuation token (never nested comment/sidebar tokens). */
        private fun extractFeedContinuationToken(root: JsonElement): String? {
            val rootObj = root as? JsonObject ?: return null
            // 1. Continuation / chip responses use onResponseReceivedActions
            (rootObj["onResponseReceivedActions"] as? JsonArray)?.forEach { action ->
                val aObj = action as? JsonObject ?: return@forEach
                val appendItems = (aObj["appendContinuationItemsAction"] as? JsonObject)?.get("continuationItems") as? JsonArray
                extractContinuationTokenFromItems(appendItems)?.let { return it }
                val reloadItems = (aObj["reloadContinuationItemsCommand"] as? JsonObject)?.get("continuationItems") as? JsonArray
                extractContinuationTokenFromItems(reloadItems)?.let { return it }
            }
            // 2. Initial browse responses place feed items in richGridRenderer or sectionListRenderer
            val richGrid = findObjectByKey(rootObj, "richGridRenderer")
            extractContinuationTokenFromItems(richGrid?.get("contents") as? JsonArray)?.let { return it }
            val sectionList = findObjectByKey(rootObj, "sectionListRenderer")
            extractContinuationTokenFromItems(sectionList?.get("contents") as? JsonArray)?.let { return it }
            val grid = findObjectByKey(rootObj, "gridRenderer")
            extractContinuationTokenFromItems(grid?.get("items") as? JsonArray)?.let { return it }
            return null
        }

        /** Parses `#EXT-X-STREAM-INF` entries from a YouTube HLS master playlist into selectable [StreamOption]s. */
        internal fun parseHlsMasterVariants(masterText: String, userAgent: String?): List<StreamOption> {
            val lines = masterText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            val out = mutableListOf<StreamOption>()
            val resRegex = Regex("""RESOLUTION=(\d+)x(\d+)""")
            val fpsRegex = Regex("""FRAME-RATE=([\d.]+)""")
            val bwRegex = Regex("""BANDWIDTH=(\d+)""")
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (line.startsWith("#EXT-X-STREAM-INF")) {
                    val nextUrl = lines.getOrNull(i + 1)
                    if (nextUrl != null && (nextUrl.startsWith("https://") || nextUrl.startsWith("http://"))) {
                        val height = resRegex.find(line)?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
                        val fps = fpsRegex.find(line)?.groupValues?.getOrNull(1)?.toFloatOrNull()?.toInt() ?: 30
                        val bw = bwRegex.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                        if (height > 0) {
                            val fpsSuffix = if (fps >= 50) "$fps" else ""
                            out.add(
                                StreamOption(
                                    id = "hls_${height}_${fps}_$bw",
                                    label = "${height}p$fpsSuffix",
                                    height = height,
                                    fps = fps,
                                    bitrate = bw,
                                    mimeType = "application/x-mpegURL",
                                    url = nextUrl,
                                    isVideoOnly = false,
                                    userAgent = userAgent
                                )
                            )
                        }
                        i += 2
                        continue
                    }
                }
                i++
            }
            return out.sortedWith(compareByDescending<StreamOption> { it.height }.thenByDescending { it.fps }.thenByDescending { it.bitrate })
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

    @Volatile
    private var visionOsCooldownUntilMs: Long = 0L

    @Volatile
    private var unauthBotCheckCooldownUntilMs: Long = 0L

    // Per-client visitorData cache: never cross-contaminate VISIONOS visitor tokens into IOS or ANDROID_VR
    private val visitorDataByClient = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun randomNonce(length: Int): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val rnd = java.security.SecureRandom()
        return buildString(length) { repeat(length) { append(alphabet[rnd.nextInt(alphabet.length)]) } }
    }

    private fun clientVisitorData(profile: PlayerClientProfile): String? {
        visitorDataByClient[profile.clientName]?.let { return it }
        val body = """
            {"context":{"client":{"clientName":"${profile.clientName}","clientVersion":"${profile.clientVersion}"${profile.extraClientJson},"hl":"en","gl":"US","utcOffsetMinutes":0}}}
        """.trimIndent()
        val req = Request.Builder()
            .url("$ORIGIN/youtubei/v1/visitor_id?prettyPrint=false")
            .post(body.toRequestBody(JSON_MEDIA))
            .header("User-Agent", profile.userAgent)
            .header("X-Goog-Api-Format-Version", "2")
            .build()
        val fastClient = okHttpClient.newBuilder()
            .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val value = runCatching {
            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = Json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject
                ((root?.get("responseContext") as? JsonObject)?.get("visitorData"))?.jsonPrimitive?.contentOrNull
            }
        }.getOrNull()
        if (!value.isNullOrBlank()) visitorDataByClient[profile.clientName] = value
        return value
    }

    /**
     * Pre-warms `visitorData` and TLS connections in the background at app launch so the very first
     * video tap skips the `/visitor_id` round-trip and starts playing immediately.
     */
    suspend fun prewarm() = withContext(Dispatchers.IO) {
        coroutineScope {
            val visionOsUa = runCatching { YoutubeParsingHelper.getVisionOsUserAgent(null) }
                .getOrDefault("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15")
            val iosUa = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
            launchWarm(
                PlayerClientProfile(
                    label = "visionos",
                    clientName = "VISIONOS",
                    clientVersion = VISIONOS_CLIENT_VERSION,
                    clientId = "101",
                    userAgent = visionOsUa,
                    extraClientJson = ""","clientScreen":"WATCH","platform":"MOBILE","deviceMake":"Apple","deviceModel":"RealityDevice17,1","osName":"visionOS","osVersion":"26.6.0.23O770"""",
                    supportsCookies = false,
                    useGapis = true
                )
            )
            launchWarm(
                PlayerClientProfile(
                    label = "ios",
                    clientName = "IOS",
                    clientVersion = "20.10.4",
                    clientId = "5",
                    userAgent = iosUa,
                    extraClientJson = ""","deviceMake":"Apple","deviceModel":"iPhone16,2","osName":"iPhone","osVersion":"18.3.2.22D82"""",
                    supportsCookies = false,
                    useGapis = true
                )
            )
        }
    }

    private fun kotlinx.coroutines.CoroutineScope.launchWarm(profile: PlayerClientProfile) {
        async(Dispatchers.IO) {
            runCatching { clientVisitorData(profile) }
        }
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
        val preferHls: Boolean = false,
        val useGapis: Boolean = false,
        val useWebPoToken: Boolean = false,
        val endpointUrl: String = PLAYER_URL,
        val origin: String = ORIGIN
    )

    private suspend fun parsePlayerResponseWithCipher(
        rawJson: String,
        videoId: String,
        userAgent: String?,
        urlSuffix: String = "",
        poToken: String? = null,
        skipNTransform: Boolean = false
    ): VideoStreamDetails? {
        val root = runCatching { Json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull() ?: return null
        val playability = root["playabilityStatus"] as? JsonObject
        val status = playability?.get("status")?.jsonPrimitive?.contentOrNull.orEmpty()
        if (status != "OK" && status != "LIVE_STREAM_OFFLINE") {
            return null
        }
        val streamingData = root["streamingData"] as? JsonObject ?: return null
        val allFormats = ArrayList<JsonObject>(36)
        (streamingData["formats"] as? JsonArray)?.forEach { (it as? JsonObject)?.let(allFormats::add) }
        (streamingData["adaptiveFormats"] as? JsonArray)?.forEach { (it as? JsonObject)?.let(allFormats::add) }

        fun finalizeUrl(base: String?): String? {
            if (base.isNullOrBlank()) return null
            val withSuffix = if (urlSuffix.isNotEmpty()) base + urlSuffix else base
            return if (!poToken.isNullOrBlank()) {
                WebViewPoTokenProvider.appendPoTokenParam(withSuffix, poToken)
            } else {
                withSuffix
            }
        }

        val solver = cipherSolver
        if (solver == null || allFormats.isEmpty()) {
            return parsePlayerResponseObject(
                root = root,
                videoId = videoId,
                urlResolver = { o -> finalizeUrl(o["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }) },
                userAgent = userAgent
            )
        }
        val resolvedUrls = solver.resolveFormatUrls(allFormats, skipNTransform = skipNTransform)
        val urlMap = java.util.IdentityHashMap<JsonObject, String?>(allFormats.size)
        for (i in allFormats.indices) {
            urlMap[allFormats[i]] = finalizeUrl(resolvedUrls.getOrNull(i))
        }
        return parsePlayerResponseObject(
            root = root,
            videoId = videoId,
            urlResolver = { obj -> urlMap[obj] },
            userAgent = userAgent
        )
    }

    fun resetNetworkState() {
        visitorDataByClient.clear()
        visionOsCooldownUntilMs = 0L
        unauthBotCheckCooldownUntilMs = 0L
        poTokenProvider?.reset()
    }

    /**
     * Searches active live broadcasts using YouTube's official `Features: Live` filter (`EgJAAQ==`).
     */
    suspend fun searchLiveStreams(query: String): List<VideoItem> = withContext(Dispatchers.IO) {
        val effectiveQuery = query.trim().ifBlank { "live" }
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
              "query": ${Json.encodeToString(kotlinx.serialization.serializer<String>(), effectiveQuery)},
              "params": "EgJAAQ=="
            }
        """.trimIndent()
        val req = Request.Builder()
            .url("$ORIGIN/youtubei/v1/search?prettyPrint=false")
            .post(payload.toRequestBody(JSON_MEDIA))
            .header("User-Agent", OkHttpDownloader.USER_AGENT)
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/")
            .header("X-Youtube-Client-Name", "1")
            .header("X-Youtube-Client-Version", WEB_CLIENT_VERSION)
            .build()
        runCatching {
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string().orEmpty()
                parseVideosFromBrowseJson(body).map { it.copy(isLive = true, durationSeconds = -1L) }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Fast stream extraction using unauthenticated high-speed clients (`VISIONOS`, `IOS`, `ANDROID`,
     * `ANDROID_VR`, `TVHTML5` Tizen) and signed-in HD web clients (`WEB_REMIX`, `WEB_CREATOR`, `WEB` Safari HLS)
     * backed by QuackJS cipher/n solving and on-device WebView BotGuard PO Tokens.
     * Decoupled from `/youtubei/v1/next` so ExoPlayer begins buffering immediately.
     */
    suspend fun getSignedInVideoDetails(
        videoId: String,
        allowCookies: Boolean = true
    ): Result<VideoStreamDetails> = withContext(Dispatchers.IO) {
        val current = if (allowCookies) sessionStore.session.value else null

        coroutineScope {
            val visionOsUa = YoutubeParsingHelper.getVisionOsUserAgent(null)
            val iosUa =
                "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
            val androidVrUa =
                "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
            val tizenUa =
                "Mozilla/5.0 (SMART-TV; Linux; Tizen 2.4.0) AppleWebKit/538.1 (KHTML, like Gecko) Version/2.4.0 TV Safari/538.1"
            val cobaltUa = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
            val safariUa =
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.5 Safari/605.1.15,gzip(gfe)"
            val firefoxWebUa =
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

            val fastApiClient = okHttpClient.newBuilder()
                .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(7, java.util.concurrent.TimeUnit.SECONDS)
                .callTimeout(9, java.util.concurrent.TimeUnit.SECONDS)
                .build()

            val hlsProbeClient = okHttpClient.newBuilder()
                .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
                .callTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                .build()

            val now = System.currentTimeMillis()
            val skipUnauthForSignedIn = current != null && now < unauthBotCheckCooldownUntilMs
            val profiles = buildList {
                if (!skipUnauthForSignedIn) {
                    if (now >= visionOsCooldownUntilMs) {
                        add(
                            PlayerClientProfile(
                                label = "visionos",
                                clientName = "VISIONOS",
                                clientVersion = VISIONOS_CLIENT_VERSION,
                                clientId = "101",
                                userAgent = visionOsUa,
                                extraClientJson = ""","clientScreen":"WATCH","platform":"MOBILE","deviceMake":"Apple","deviceModel":"RealityDevice17,1","osName":"visionOS","osVersion":"26.6.0.23O770"""",
                                supportsCookies = false,
                                useGapis = true
                            )
                        )
                    }
                    add(
                        PlayerClientProfile(
                            label = "ios",
                            clientName = "IOS",
                            clientVersion = "20.10.4",
                            clientId = "5",
                            userAgent = iosUa,
                            extraClientJson = ""","deviceMake":"Apple","deviceModel":"iPhone16,2","osName":"iPhone","osVersion":"18.3.2.22D82"""",
                            supportsCookies = false,
                            useGapis = true
                        )
                    )
                    add(
                        PlayerClientProfile(
                            label = "android",
                            clientName = "ANDROID",
                            clientVersion = "20.10.38",
                            clientId = "3",
                            userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip",
                            extraClientJson = ""","androidSdkVersion":34,"osName":"Android","osVersion":"14"""",
                            supportsCookies = false,
                            useGapis = true
                        )
                    )
                    add(
                        PlayerClientProfile(
                            label = "android_vr",
                            clientName = "ANDROID_VR",
                            clientVersion = "1.60.19",
                            clientId = "28",
                            userAgent = androidVrUa,
                            extraClientJson = ""","deviceMake":"Oculus","deviceModel":"Quest 3","osName":"Android","osVersion":"12L","androidSdkVersion":32""",
                            supportsCookies = false,
                            useGapis = true
                        )
                    )
                    add(
                        PlayerClientProfile(
                            label = "tv_tizen",
                            clientName = "TVHTML5",
                            clientVersion = "5.20260707",
                            clientId = "7",
                            userAgent = tizenUa,
                            extraClientJson = ""","deviceMake":"Samsung","deviceModel":"SmartTV","osName":"Tizen","osVersion":"2.4.0","userAgent":"$tizenUa"""",
                            supportsCookies = false
                        )
                    )
                }
                if (current != null) {
                    // Primary signed-in HD clients: WEB_REMIX and WEB_CREATOR still serve full 144p..2160p
                    // adaptiveFormats with decipherable signatureCiphers (not SABR-only like desktop WEB,
                    // and not broken by YouTube's TVHTML5 reload error).
                    add(
                        PlayerClientProfile(
                            label = "web_remix",
                            clientName = "WEB_REMIX",
                            clientVersion = WEB_REMIX_CLIENT_VERSION,
                            clientId = "67",
                            userAgent = firefoxWebUa,
                            supportsCookies = true,
                            useWebPoToken = true,
                            endpointUrl = MUSIC_PLAYER_URL,
                            origin = MUSIC_ORIGIN
                        )
                    )
                    add(
                        PlayerClientProfile(
                            label = "web_creator",
                            clientName = "WEB_CREATOR",
                            clientVersion = WEB_CREATOR_CLIENT_VERSION,
                            clientId = "62",
                            userAgent = firefoxWebUa,
                            supportsCookies = true,
                            useWebPoToken = true,
                            endpointUrl = PLAYER_URL,
                            origin = ORIGIN
                        )
                    )
                    add(
                        PlayerClientProfile(
                            label = "web_safari",
                            clientName = "WEB",
                            clientVersion = "2.20260708.00.00",
                            clientId = "1",
                            userAgent = safariUa,
                            extraClientJson = ""","userAgent":"$safariUa"""",
                            supportsCookies = true,
                            preferHls = true,
                            useWebPoToken = true,
                            endpointUrl = PLAYER_URL,
                            origin = ORIGIN
                        )
                    )
                    add(
                        PlayerClientProfile(
                            label = "tv_downgraded",
                            clientName = "TVHTML5",
                            clientVersion = "5.20260707",
                            clientId = "7",
                            userAgent = cobaltUa,
                            supportsCookies = true,
                            useWebPoToken = true,
                            endpointUrl = PLAYER_URL,
                            origin = ORIGIN
                        )
                    )
                } else {
                    // Guest fallback when unauthenticated mobile clients are rate-limited
                    add(
                        PlayerClientProfile(
                            label = "web_remix_guest",
                            clientName = "WEB_REMIX",
                            clientVersion = WEB_REMIX_CLIENT_VERSION,
                            clientId = "67",
                            userAgent = firefoxWebUa,
                            supportsCookies = false,
                            useWebPoToken = true,
                            endpointUrl = MUSIC_PLAYER_URL,
                            origin = MUSIC_ORIGIN
                        )
                    )
                }
            }

            var sigTimestamp: Int? = null
            var sigTimestampLoaded = false
            var mintedPoToken: String? = null
            var poTokenAttempted = false
            var consecutiveUnauthLoginRequired = 0
            var lastError = "Could not extract playable streams"
            val probeTrace = mutableListOf<String>()
            var resolved: VideoStreamDetails? = null
            var fallbackHls: VideoStreamDetails? = null
            var fallbackMuxed: VideoStreamDetails? = null

            for (profile in profiles) {
                // On VPN/datacenter IPs where YouTube blocks all signed-out mobile clients with LOGIN_REQUIRED,
                // stop wasting round-trips after 2 consecutive LOGIN_REQUIRED responses and jump straight to signed-in HD.
                if (current != null && !profile.supportsCookies && consecutiveUnauthLoginRequired >= 2) {
                    unauthBotCheckCooldownUntilMs = System.currentTimeMillis() + 10L * 60L * 1000L
                    continue
                }

                if (!profile.useGapis && !sigTimestampLoaded) {
                    sigTimestamp = cipherSolver?.getSignatureTimestamp()
                    sigTimestampLoaded = true
                }
                if (profile.useWebPoToken && !poTokenAttempted && poTokenProvider != null) {
                    poTokenAttempted = true
                    mintedPoToken = runCatching {
                        poTokenProvider.mintPoToken(
                            identifier = videoId,
                            videoId = videoId,
                            cookieHeader = current?.cookieHeader
                        )
                    }.getOrNull()
                }

                val stsBlock = if (!profile.useGapis && sigTimestamp != null && sigTimestamp > 0) {
                    """"playbackContext":{"contentPlaybackContext":{"signatureTimestamp":$sigTimestamp}},"""
                } else {
                    ""
                }
                val potBlock = if (profile.useWebPoToken && !mintedPoToken.isNullOrBlank()) {
                    """"serviceIntegrityDimensions":{"poToken":"$mintedPoToken"},"""
                } else {
                    ""
                }
                val cpn = if (profile.useGapis) randomNonce(16) else null
                val visitorData = if (profile.useGapis) clientVisitorData(profile) else null
                val visitorBlock = if (visitorData != null) ""","visitorData":"$visitorData"""" else ""
                val cpnBlock = if (cpn != null) """"cpn":"$cpn",""" else ""
                val payload = """
                    {
                      "context": {
                        "client": {
                          "clientName": "${profile.clientName}",
                          "clientVersion": "${profile.clientVersion}"${profile.extraClientJson}$visitorBlock,
                          "hl": "en",
                          "gl": "US",
                          "utcOffsetMinutes": 0
                        }${profile.extraContextJson}
                      },
                      "videoId": "$videoId",
                      $cpnBlock
                      $stsBlock
                      $potBlock
                      "contentCheckOk": true,
                      "racyCheckOk": true
                    }
                """.trimIndent()

                val reqBuilder = Request.Builder()
                    .url(
                        if (profile.useGapis) {
                            "$GAPIS_PLAYER_URL&t=${randomNonce(12)}&id=$videoId"
                        } else {
                            profile.endpointUrl
                        }
                    )
                    .post(payload.toRequestBody(JSON_MEDIA))
                    .header("User-Agent", profile.userAgent)
                    .header("X-Goog-Api-Format-Version", "2")
                    .header("X-Youtube-Client-Name", profile.clientId)
                    .header("X-Youtube-Client-Version", profile.clientVersion)

                if (profile.supportsCookies && current != null && current.cookieHeader.isNotBlank()) {
                    reqBuilder
                        .header("Origin", profile.origin)
                        .header("Referer", "${profile.origin}/watch?v=$videoId")
                        .header("Cookie", current.cookieHeader)
                        .header("Authorization", buildFullAuthHeader(current.cookieHeader, current.sapisid, origin = profile.origin))
                        .header("X-Origin", profile.origin)
                        .header("X-Goog-AuthUser", "0")
                } else if (!profile.useGapis) {
                    reqBuilder
                        .header("Origin", profile.origin)
                        .header("Referer", "${profile.origin}/")
                }

                val rawBody = runCatching {
                    fastApiClient.newCall(reqBuilder.build()).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            lastError = "InnerTube ${profile.label} HTTP ${resp.code}"
                            probeTrace.add("${profile.label}: HTTP ${resp.code}")
                            return@use null
                        }
                        resp.body?.string().orEmpty()
                    }
                }.onFailure {
                    lastError = "InnerTube ${profile.label}: ${it.message}"
                    probeTrace.add("${profile.label}: ${it.javaClass.simpleName}")
                }.getOrNull()

                val activePoToken = if (profile.useWebPoToken) mintedPoToken else null
                val parsed = if (!rawBody.isNullOrBlank()) {
                    val parsedBody = runCatching {
                        parsePlayerResponseWithCipher(
                            rawJson = rawBody,
                            videoId = videoId,
                            userAgent = profile.userAgent,
                            urlSuffix = if (cpn != null) "&cpn=$cpn" else "",
                            poToken = activePoToken,
                            skipNTransform = profile.useGapis
                        )
                    }.onFailure { lastError = "InnerTube ${profile.label}: ${it.message}" }.getOrNull()
                    if (parsedBody == null) {
                        val st = Regex("\"(?:status|reason)\"\\s*:\\s*\"([^\"]*)\"")
                            .findAll(rawBody).take(2).joinToString(" / ") { it.groupValues[1] }
                        if (st.contains("LOGIN_REQUIRED", ignoreCase = true) && !profile.supportsCookies) {
                            consecutiveUnauthLoginRequired++
                            if (profile.label == "visionos") {
                                visionOsCooldownUntilMs = System.currentTimeMillis() + 10L * 60L * 1000L
                            }
                        }
                        lastError = "InnerTube ${profile.label}: ${st.ifBlank { "no playable streams" }}"
                        probeTrace.add("${profile.label}: ${st.ifBlank { "empty" }.take(24)}")
                    }
                    parsedBody
                } else null

                if (parsed != null) {
                    (parsed.muxedStreams + parsed.videoOnlyStreams + parsed.audioStreams).forEach { opt ->
                        io.sadaftube.app.player.YouTubePlaybackHttp.registerStreamUserAgent(opt.url, profile.userAgent)
                    }
                    val effectiveHlsUrl = parsed.hlsUrl?.takeIf { it.isNotBlank() }?.let { rawHls ->
                        if (!activePoToken.isNullOrBlank()) WebViewPoTokenProvider.appendPoTokenParam(rawHls, activePoToken)
                        else rawHls
                    }
                    effectiveHlsUrl?.let { hls ->
                        io.sadaftube.app.player.YouTubePlaybackHttp.registerStreamUserAgent(hls, profile.userAgent)
                    }

                    // Validate the FULL HLS chain (master.m3u8 -> variant.m3u8 -> real media segment chunk)
                    // and extract selectable HLS resolution variants so Quality sheet is never empty.
                    var lastHlsVariants: List<StreamOption> = emptyList()
                    fun probeHls(): Boolean {
                        val hls = effectiveHlsUrl ?: return false
                        fun fetchText(url: String): String? = runCatching {
                            val hb = Request.Builder().url(url).header("User-Agent", profile.userAgent)
                            if (!profile.useGapis) {
                                hb.header("Origin", profile.origin).header("Referer", "${profile.origin}/")
                            }
                            hlsProbeClient.newCall(hb.build()).execute().use { resp ->
                                if (!resp.isSuccessful) {
                                    lastError = "InnerTube ${profile.label} HLS HTTP ${resp.code}"
                                    return@use null
                                }
                                resp.body?.string()
                            }
                        }.getOrNull()

                        val master = fetchText(hls) ?: return false
                        val parsedVariants = parseHlsMasterVariants(master, profile.userAgent).map { v ->
                            if (!activePoToken.isNullOrBlank()) {
                                v.copy(url = WebViewPoTokenProvider.appendPoTokenParam(v.url, activePoToken))
                            } else v
                        }
                        val variantUrl = parsedVariants.firstOrNull { it.height in 360..720 }?.url
                            ?: parsedVariants.firstOrNull()?.url
                            ?: master.lineSequence()
                                .map { it.trim() }
                                .firstOrNull { it.startsWith("http://") || it.startsWith("https://") }
                            ?: return false
                        val variantText = fetchText(variantUrl) ?: return false
                        val rawChunkUrl = variantText.lineSequence()
                            .map { it.trim() }
                            .firstOrNull { it.startsWith("http://") || it.startsWith("https://") }
                            ?: return false
                        val chunkUrl = if (!activePoToken.isNullOrBlank()) {
                            WebViewPoTokenProvider.appendPoTokenParam(rawChunkUrl, activePoToken)
                        } else rawChunkUrl
                        io.sadaftube.app.player.YouTubePlaybackHttp.registerStreamUserAgent(chunkUrl, profile.userAgent)
                        parsedVariants.forEach { v ->
                            io.sadaftube.app.player.YouTubePlaybackHttp.registerStreamUserAgent(v.url, profile.userAgent)
                        }
                        val ok = runCatching {
                            val cb = Request.Builder().url(chunkUrl).header("User-Agent", profile.userAgent)
                            if (!profile.useGapis) {
                                cb.header("Origin", profile.origin).header("Referer", "${profile.origin}/")
                            }
                            hlsProbeClient.newCall(cb.build()).execute().use { resp ->
                                if (!resp.isSuccessful) {
                                    lastError = "InnerTube ${profile.label} HLS chunk HTTP ${resp.code}"
                                    return@use false
                                }
                                val ct = resp.header("Content-Type")?.lowercase().orEmpty()
                                if (ct.startsWith("text/html") || ct.startsWith("text/plain")) {
                                    lastError = "InnerTube ${profile.label} HLS chunk bad type"
                                    return@use false
                                }
                                resp.body?.source()?.request(1) == true
                            }
                        }.getOrDefault(false)
                        if (ok) lastHlsVariants = parsedVariants
                        return ok
                    }

                    // Active live streams and Safari HLS clients play directly via HLS m3u8
                    if ((profile.preferHls || parsed.video.isLive) && probeHls()) {
                        resolved = parsed.copy(
                            hlsUrl = effectiveHlsUrl,
                            muxedStreams = lastHlsVariants,
                            videoOnlyStreams = emptyList(),
                            audioStreams = emptyList()
                        )
                        break
                    }

                    fun probeDirect(url: String?): Int {
                        if (url.isNullOrBlank()) return -1
                        return runCatching {
                            val code = io.sadaftube.app.player.YouTubePlaybackHttp.probeStream(
                                okHttpClient,
                                url,
                                profile.userAgent
                            )
                            if (code !in 200..299) {
                                lastError = "InnerTube ${profile.label} stream HTTP $code"
                            }
                            code
                        }.onFailure {
                            lastError = "InnerTube ${profile.label} stream: ${it.javaClass.simpleName}"
                        }.getOrDefault(-1)
                    }

                    // 1. Verify an adaptive video + audio pair that ExoPlayer MergingMediaSource will play
                    val sortedVideoOnly = parsed.videoOnlyStreams.sortedWith(
                        compareByDescending<StreamOption> { it.mimeType.startsWith("video/mp4") }
                            .thenByDescending { it.height }
                            .thenByDescending { it.fps }
                    )
                    val candidateVideoOnly = sortedVideoOnly.firstOrNull { it.height in 480..720 }
                        ?: sortedVideoOnly.firstOrNull { it.height <= 720 }
                        ?: sortedVideoOnly.firstOrNull()
                    val altVideoOnly = sortedVideoOnly.firstOrNull {
                        it.url != candidateVideoOnly?.url && it.height >= 480
                    }
                    val candidateAudio = parsed.bestAudioStream(preferOriginal = true)

                    var vCode = -1
                    var aCode = -1
                    val adaptiveOk = if (!parsed.video.isLive && candidateVideoOnly != null && candidateAudio != null) {
                        val vDeferred = async { probeDirect(candidateVideoOnly.url) }
                        val aDeferred = async { probeDirect(candidateAudio.url) }
                        aCode = aDeferred.await()
                        vCode = vDeferred.await()
                        val audioOk = aCode in 200..299
                        val firstVideoOk = vCode in 200..299
                        audioOk && (firstVideoOk || (altVideoOnly != null && probeDirect(altVideoOnly.url) in 200..299))
                    } else {
                        false
                    }

                    if (adaptiveOk) {
                        resolved = parsed
                        break
                    } else if (parsed.videoOnlyStreams.isNotEmpty()) {
                        probeTrace.add("${profile.label}: v=$vCode a=$aCode pot=${!activePoToken.isNullOrBlank()}")
                    }

                    // 2. If adaptive DASH failed on this client, save muxed progressive MP4 (usually 360p)
                    //    as a fallback WITHOUT breaking early so remaining clients can supply HD adaptive streams.
                    val bestMuxed = parsed.muxedStreams.maxByOrNull { it.height }
                    if (!parsed.video.isLive && bestMuxed != null && fallbackMuxed == null && probeDirect(bestMuxed.url) in 200..299) {
                        fallbackMuxed = parsed.copy(videoOnlyStreams = emptyList())
                        if (bestMuxed.height >= 720) {
                            resolved = fallbackMuxed
                            break
                        }
                    }

                    // 3. Audio-only fallback if response only carried audio streams
                    if (!parsed.video.isLive && parsed.videoOnlyStreams.isEmpty() && parsed.muxedStreams.isEmpty() &&
                        candidateAudio != null && probeDirect(candidateAudio.url) in 200..299
                    ) {
                        resolved = parsed
                        break
                    }

                    // 4. HLS fallback (full adaptive quality with parsed variants) saved without blocking explicit DASH picker
                    if (fallbackHls == null && probeHls()) {
                        fallbackHls = parsed.copy(
                            hlsUrl = effectiveHlsUrl,
                            muxedStreams = lastHlsVariants,
                            videoOnlyStreams = emptyList(),
                            audioStreams = emptyList()
                        )
                    }
                }
            }

            resolved = resolved ?: fallbackHls ?: fallbackMuxed?.copy(
                streamDiagnostic = probeTrace.joinToString(" • ").takeIf { it.isNotBlank() }
            )
            if (resolved == null) {
                return@coroutineScope Result.failure(IllegalStateException(lastError))
            }

            Result.success(resolved)
        }
    }

    suspend fun getWatchNext(videoId: String, allowCookies: Boolean = true): WatchNextMeta =
        withContext(Dispatchers.IO) {
            val current = if (allowCookies) sessionStore.session.value else null
            fetchWatchNext(videoId, current)
        }

    private fun fetchWatchNext(videoId: String, session: GoogleSession?): WatchNextMeta {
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

        val reqBuilder = Request.Builder()
            .url(NEXT_URL)
            .post(payload.toRequestBody(JSON_MEDIA))
            .header("User-Agent", OkHttpDownloader.USER_AGENT)
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/watch?v=$videoId")
            .header("X-Origin", ORIGIN)
            .header("X-Youtube-Client-Name", "1")
            .header("X-Youtube-Client-Version", WEB_CLIENT_VERSION)

        if (session != null && session.cookieHeader.isNotBlank()) {
            reqBuilder
                .header("Cookie", session.cookieHeader)
                .header("Authorization", buildFullAuthHeader(session.cookieHeader, session.sapisid))
                .header("X-Goog-AuthUser", "0")
        }

        return runCatching {
            okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use WatchNextMeta()
                val body = resp.body?.string().orEmpty()
                parseWatchNextMetaJson(body, videoId)
            }
        }.getOrDefault(WatchNextMeta())
    }

    /**
     * Reports playback start to the signed-in YouTube account via `playbackTracking.videostatsPlaybackUrl`
     * so watched videos appear in the user's YouTube Watch History across devices.
     * Strictly isolated from stream extraction and playback; never called in Guest or Incognito mode.
     */
    suspend fun reportPlaybackStart(videoId: String): PlaybackTrackingInfo? = withContext(Dispatchers.IO) {
        val current = sessionStore.session.value ?: return@withContext null
        if (current.cookieHeader.isBlank()) return@withContext null

        val trackingClient = okHttpClient.newBuilder()
            .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
            .build()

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
                  "videoId": "$videoId"
                }
            """.trimIndent()
            val authHeader = buildFullAuthHeader(current.cookieHeader, current.sapisid)
            val playerReq = Request.Builder()
                .url(PLAYER_URL)
                .post(payload.toRequestBody(JSON_MEDIA))
                .header("User-Agent", OkHttpDownloader.USER_AGENT)
                .header("Origin", ORIGIN)
                .header("Referer", "$ORIGIN/watch?v=$videoId")
                .header("Cookie", current.cookieHeader)
                .header("Authorization", authHeader)
                .header("X-Origin", ORIGIN)
                .header("X-Goog-AuthUser", "0")
                .header("X-Youtube-Client-Name", "1")
                .header("X-Youtube-Client-Version", WEB_CLIENT_VERSION)
                .build()

            val body = trackingClient.newCall(playerReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            } ?: return@runCatching null

            val root = Json.parseToJsonElement(body) as? JsonObject ?: return@runCatching null
            val pt = root["playbackTracking"] as? JsonObject ?: return@runCatching null
            val playbackBase = (pt["videostatsPlaybackUrl"] as? JsonObject)
                ?.get("baseUrl")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val watchtimeBase = (pt["videostatsWatchtimeUrl"] as? JsonObject)
                ?.get("baseUrl")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
            val cpn = randomNonce(16)
            val startUrl = buildVideostatsUrl(
                baseUrl = playbackBase,
                cpn = cpn,
                currentTimeSec = 0L,
                elapsedRealSec = 1L,
                isWatchtime = false
            ) ?: return@runCatching null

            val pingReq = Request.Builder()
                .url(startUrl)
                .get()
                .header("User-Agent", OkHttpDownloader.USER_AGENT)
                .header("Origin", ORIGIN)
                .header("Referer", "$ORIGIN/watch?v=$videoId")
                .header("Cookie", current.cookieHeader)
                .header("Authorization", authHeader)
                .header("X-Origin", ORIGIN)
                .header("X-Goog-AuthUser", "0")
                .header("X-Goog-Api-Format-Version", "2")
                .header("X-Youtube-Client-Name", "1")
                .header("X-Youtube-Client-Version", WEB_CLIENT_VERSION)
                .build()
            trackingClient.newCall(pingReq).execute().close()

            PlaybackTrackingInfo(
                videoId = videoId,
                playbackUrl = playbackBase,
                watchtimeUrl = watchtimeBase,
                cpn = cpn
            )
        }.getOrNull()
    }

    /** Sends periodic or final watch-progress pings so YouTube updates the red resume bar & watch history. */
    suspend fun reportWatchProgress(
        tracking: PlaybackTrackingInfo,
        positionSec: Long,
        durationSec: Long,
        isFinal: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val current = sessionStore.session.value ?: return@withContext
        val watchtimeBase = tracking.watchtimeUrl?.takeIf { it.isNotBlank() } ?: return@withContext
        if (current.cookieHeader.isBlank()) return@withContext

        val elapsed = ((System.currentTimeMillis() - tracking.startedAtMs) / 1000L).coerceAtLeast(1L)
        val url = buildVideostatsUrl(
            baseUrl = watchtimeBase,
            cpn = tracking.cpn,
            currentTimeSec = positionSec,
            elapsedRealSec = elapsed,
            durationSec = durationSec,
            isWatchtime = true,
            isFinal = isFinal
        ) ?: return@withContext

        val trackingClient = okHttpClient.newBuilder()
            .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .build()

        runCatching {
            val req = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", OkHttpDownloader.USER_AGENT)
                .header("Origin", ORIGIN)
                .header("Referer", "$ORIGIN/watch?v=${tracking.videoId}")
                .header("Cookie", current.cookieHeader)
                .header("Authorization", buildFullAuthHeader(current.cookieHeader, current.sapisid))
                .header("X-Origin", ORIGIN)
                .header("X-Goog-AuthUser", "0")
                .header("X-Goog-Api-Format-Version", "2")
                .header("X-Youtube-Client-Name", "1")
                .header("X-Youtube-Client-Version", WEB_CLIENT_VERSION)
                .build()
            trackingClient.newCall(req).execute().close()
        }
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

    suspend fun getHomeFeed(): Result<List<VideoItem>> = getAccountHomePage().map { it.videos }

    /**
     * Fetches the real signed-in YouTube Home feed (`FEwhat_to_watch`), including personalized
     * topic chips (`feedFilterChipBarRenderer`) and the scroll `continuation` token.
     * Pass [continuationToken] for scroll pagination or when tapping a personalized chip.
     */
    suspend fun getAccountHomePage(continuationToken: String? = null): Result<AccountHomePage> =
        browseRaw(
            browseId = if (continuationToken.isNullOrBlank()) "FEwhat_to_watch" else null,
            continuationToken = continuationToken
        ).map { body -> parseAccountHomePageJson(body) }

    /**
     * Checks whether the signed-in Google account is currently subscribed to [channelId]
     * directly from YouTube's signed-in channel `/browse` response.
     */
    suspend fun isChannelSubscribed(channelId: String): Boolean? = withContext(Dispatchers.IO) {
        if (channelId.isBlank() || sessionStore.session.value == null) return@withContext null
        val cleanId = if (channelId.startsWith("http")) {
            Regex("""youtube\.com/channel/(UC[a-zA-Z0-9_-]+)""").find(channelId)?.groupValues?.get(1) ?: return@withContext null
        } else {
            channelId
        }
        if (!cleanId.startsWith("UC")) return@withContext null
        val body = browseRaw(browseId = cleanId, continuationToken = null).getOrNull() ?: return@withContext null
        val root = runCatching { Json.parseToJsonElement(body) }.getOrNull() ?: return@withContext null
        parseSubscribedStateFromJson(root)
    }

    /**
     * Fetches all channels the signed-in Google account is subscribed to via `FEchannels`
     * (following continuation pages) AND `/youtubei/v1/guide` so large subscription lists
     * and newer YouTube layouts stay completely in sync.
     */
    suspend fun getSubscribedChannels(): Result<List<ChannelItem>> = withContext(Dispatchers.IO) {
        val collected = LinkedHashMap<String, ChannelItem>()
        var nextToken: String? = null
        var firstError: Throwable? = null
        for (page in 0 until 10) {
            val res = browseRaw(
                browseId = if (page == 0) "FEchannels" else null,
                continuationToken = if (page == 0) null else nextToken
            )
            if (res.isFailure) {
                if (page == 0) firstError = res.exceptionOrNull()
                break
            }
            val (channels, token) = parseChannelsFromBrowseJson(res.getOrThrow())
            channels.forEach { collected.putIfAbsent(it.id, it) }
            if (token.isNullOrBlank() || token == nextToken) break
            nextToken = token
        }
        // Also merge the signed-in left-rail /guide subscriptions (handles accounts where FEchannels uses a different layout)
        fetchGuideRaw().onSuccess { guideBody ->
            val (guideChannels, _) = parseChannelsFromBrowseJson(guideBody)
            guideChannels.forEach { collected.putIfAbsent(it.id, it) }
        }
        if (collected.isEmpty() && firstError != null) {
            Result.failure(firstError)
        } else {
            Result.success(collected.values.toList())
        }
    }

    private suspend fun fetchGuideRaw(): Result<String> = withContext(Dispatchers.IO) {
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
                  }
                }
            """.trimIndent()
            val authHeader = buildFullAuthHeader(currentSession.cookieHeader, currentSession.sapisid)
            val request = Request.Builder()
                .url(GUIDE_URL)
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
                if (!resp.isSuccessful) error("Guide HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
        }
    }

    /** Subscribes or unsubscribes on the signed-in YouTube account via `/youtubei/v1/subscription/subscribe` and `unsubscribe`. */
    suspend fun setChannelSubscribed(channelId: String, subscribed: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            val current = sessionStore.session.value
                ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
            if (channelId.isBlank() || current.cookieHeader.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Invalid channel or session"))
            }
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
                      "channelIds": ["$channelId"]
                    }
                """.trimIndent()
                val req = Request.Builder()
                    .url(if (subscribed) SUBSCRIBE_URL else UNSUBSCRIBE_URL)
                    .post(payload.toRequestBody(JSON_MEDIA))
                    .header("User-Agent", OkHttpDownloader.USER_AGENT)
                    .header("Origin", ORIGIN)
                    .header("Referer", "$ORIGIN/channel/$channelId")
                    .header("Cookie", current.cookieHeader)
                    .header("Authorization", buildFullAuthHeader(current.cookieHeader, current.sapisid))
                    .header("X-Origin", ORIGIN)
                    .header("X-Goog-AuthUser", "0")
                    .header("X-Youtube-Client-Name", "1")
                    .header("X-Youtube-Client-Version", WEB_CLIENT_VERSION)
                    .build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Subscription HTTP ${resp.code}")
                }
            }
        }

    suspend fun getSubscriptionsFeed(): Result<List<VideoItem>> = browse("FEsubscriptions")
    suspend fun getHistoryFeed(): Result<List<VideoItem>> = browse("FEhistory")

    private suspend fun browse(browseId: String): Result<List<VideoItem>> =
        browseRaw(browseId = browseId, continuationToken = null).map { parseVideosFromBrowseJson(it) }

    private suspend fun browseRaw(
        browseId: String?,
        continuationToken: String?
    ): Result<String> = withContext(Dispatchers.IO) {
        val currentSession = sessionStore.session.value
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))

        runCatching {
            val targetField = if (!continuationToken.isNullOrBlank()) {
                val encoded = Json.encodeToString(kotlinx.serialization.serializer<String>(), continuationToken)
                """"continuation": $encoded"""
            } else {
                val id = browseId ?: error("Missing browseId and continuationToken")
                """"browseId": "$id""""
            }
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
                  $targetField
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
                resp.body?.string().orEmpty()
            }
        }
    }
}
