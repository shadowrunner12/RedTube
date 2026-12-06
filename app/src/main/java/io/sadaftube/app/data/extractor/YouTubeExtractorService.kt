package io.sadaftube.app.data.extractor

import io.sadaftube.app.domain.model.ChannelItem
import io.sadaftube.app.domain.model.StreamOption
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.domain.model.VideoStreamDetails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.util.Collections
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class SearchResponse(
    val videos: List<VideoItem>,
    val channels: List<ChannelItem>
)

data class ChannelDetails(
    val channel: ChannelItem,
    val videos: List<VideoItem>
)

class YouTubeExtractorService(
    okHttpClient: OkHttpClient
) {
    companion object {
        private val initialized = AtomicBoolean(false)
        private const val CACHE_MAX_ENTRIES = 32
        private const val CACHE_TTL_MS = 20 * 60 * 1000L // 20 minutes
    }

    private val streamCache: MutableMap<String, VideoStreamDetails> =
        Collections.synchronizedMap(object : LinkedHashMap<String, VideoStreamDetails>(CACHE_MAX_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VideoStreamDetails>?): Boolean {
                return size > CACHE_MAX_ENTRIES
            }
        })

    init {
        if (initialized.compareAndSet(false, true)) {
            val locale = Locale.getDefault()
            val localization = Localization(locale.language.ifBlank { "en" }, locale.country.ifBlank { "US" })
            val country = ContentCountry(locale.country.ifBlank { "US" })
            NewPipe.init(OkHttpDownloader(okHttpClient), localization, country)
        }
    }

    suspend fun getTrending(musicOnly: Boolean = false): Result<List<VideoItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val yt = ServiceList.YouTube
            val kioskList = yt.kioskList
            val extractor = if (musicOnly) {
                runCatching { kioskList.getExtractorById("trending_music", null) }
                    .getOrElse { kioskList.defaultKioskExtractor }
            } else {
                kioskList.defaultKioskExtractor
            }
            extractor.fetchPage()
            extractor.initialPage.items
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { it.toVideoItem() }
        }
    }

    suspend fun search(query: String, musicOnly: Boolean = false): Result<SearchResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val yt = ServiceList.YouTube
            val filters = if (musicOnly) {
                listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS)
            } else {
                emptyList()
            }
            val extractor = yt.getSearchExtractor(query, filters, "")
            extractor.fetchPage()
            val items = extractor.initialPage.items
            val videos = items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toVideoItem() }
            val channels = items.filterIsInstance<ChannelInfoItem>().map { it.toChannelItem() }
            SearchResponse(videos = videos, channels = channels)
        }
    }

    suspend fun getSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        runCatching {
            ServiceList.YouTube.suggestionExtractor.suggestionList(query)
        }.getOrDefault(emptyList())
    }

    suspend fun getVideoDetails(videoIdOrUrl: String, forceRefresh: Boolean = false): Result<VideoStreamDetails> =
        withContext(Dispatchers.IO) {
            val videoId = extractVideoId(videoIdOrUrl) ?: videoIdOrUrl
            if (!forceRefresh) {
                val cached = streamCache[videoId]
                if (cached != null && (System.currentTimeMillis() - cached.extractedAtMs) < CACHE_TTL_MS) {
                    return@withContext Result.success(cached)
                }
            }
            runCatching {
                val url = if (videoIdOrUrl.startsWith("http")) videoIdOrUrl else "https://www.youtube.com/watch?v=$videoId"
                val info = StreamInfo.getInfo(ServiceList.YouTube, url)
                val details = info.toVideoStreamDetails()
                streamCache[details.video.id] = details
                details
            }
        }

    suspend fun prefetchVideo(videoId: String) {
        val cached = streamCache[videoId]
        if (cached != null && (System.currentTimeMillis() - cached.extractedAtMs) < CACHE_TTL_MS) {
            return
        }
        getVideoDetails(videoId)
    }

    suspend fun getChannelDetails(channelUrlOrId: String): Result<ChannelDetails> = withContext(Dispatchers.IO) {
        runCatching {
            val url = if (channelUrlOrId.startsWith("http")) {
                channelUrlOrId
            } else {
                "https://www.youtube.com/channel/$channelUrlOrId"
            }
            val info = ChannelInfo.getInfo(ServiceList.YouTube, url)
            val channelItem = ChannelItem(
                id = extractChannelId(info.url) ?: info.id,
                name = info.name ?: "",
                url = info.url ?: url,
                avatarUrl = info.avatars.maxByOrNull { it.width }?.url,
                bannerUrl = info.banners.maxByOrNull { it.width }?.url,
                subscriberCount = info.subscriberCount,
                description = info.description ?: ""
            )
            val videosTab = info.tabs.firstOrNull { tab ->
                tab.contentFilters.any { it.equals("videos", ignoreCase = true) }
            } ?: info.tabs.firstOrNull()

            val videos = if (videosTab != null) {
                runCatching {
                    val tabInfo = ChannelTabInfo.getInfo(ServiceList.YouTube, videosTab)
                    tabInfo.relatedItems
                        .filterIsInstance<StreamInfoItem>()
                        .mapNotNull { it.toVideoItem() }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            ChannelDetails(channel = channelItem, videos = videos)
        }
    }

    fun clearCache() {
        streamCache.clear()
    }

    private fun StreamInfo.toVideoStreamDetails(): VideoStreamDetails {
        val id = extractVideoId(url) ?: id
        val bestThumb = thumbnails.maxByOrNull { it.width }?.url ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        val avatar = uploaderAvatars.maxByOrNull { it.width }?.url
        val videoItem = VideoItem(
            id = id,
            title = name ?: "",
            channelName = uploaderName ?: "",
            channelId = extractChannelId(uploaderUrl) ?: "",
            channelUrl = uploaderUrl ?: "",
            channelAvatarUrl = avatar,
            thumbnailUrl = bestThumb,
            durationSeconds = duration,
            viewCount = viewCount,
            uploadDate = textualUploadDate ?: "",
            isShort = isShortFormContent,
            isLive = streamType == StreamType.LIVE_STREAM || streamType == StreamType.AUDIO_LIVE_STREAM
        )

        val muxed = videoStreams
            .filter { !it.content.isNullOrBlank() }
            .mapIndexed { idx, s ->
                val resLabel = s.getResolution().ifBlank { "${s.height}p" }
                StreamOption(
                    id = "muxed_${idx}_$resLabel",
                    label = resLabel,
                    height = s.height,
                    fps = s.fps,
                    bitrate = s.bitrate,
                    mimeType = s.format?.mimeType ?: "video/mp4",
                    url = s.content,
                    isVideoOnly = false
                )
            }

        val videoOnly = videoOnlyStreams
            .filter { !it.content.isNullOrBlank() }
            .mapIndexed { idx, s ->
                val fpsSuffix = if (s.fps >= 50) "${s.fps}" else ""
                StreamOption(
                    id = "vo_${idx}_${s.height}_${s.fps}",
                    label = "${s.height}p$fpsSuffix",
                    height = s.height,
                    fps = s.fps,
                    bitrate = s.bitrate,
                    mimeType = s.format?.mimeType ?: "video/mp4",
                    url = s.content,
                    isVideoOnly = true
                )
            }

        val audios = audioStreams
            .filter { !it.content.isNullOrBlank() }
            .mapIndexed { idx, a ->
                StreamOption(
                    id = "audio_${idx}_${a.averageBitrate}",
                    label = "${a.averageBitrate} kbps",
                    bitrate = a.averageBitrate,
                    mimeType = a.format?.mimeType ?: "audio/mp4",
                    url = a.content,
                    isAudioOnly = true,
                    audioTrackId = a.audioTrackId,
                    audioTrackName = a.audioTrackName,
                    audioLocale = a.audioLocale?.language,
                    isOriginalAudio = a.audioTrackType == AudioTrackType.ORIGINAL || a.audioTrackType == null
                )
            }

        val related = relatedItems
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { it.toVideoItem() }

        return VideoStreamDetails(
            video = videoItem,
            description = description?.content ?: "",
            likeCount = likeCount,
            subscriberCount = uploaderSubscriberCount,
            muxedStreams = muxed,
            videoOnlyStreams = videoOnly,
            audioStreams = audios,
            hlsUrl = hlsUrl?.takeIf { it.isNotBlank() },
            dashUrl = dashMpdUrl?.takeIf { it.isNotBlank() },
            relatedVideos = related
        )
    }

    private fun StreamInfoItem.toVideoItem(): VideoItem? {
        val videoId = extractVideoId(url) ?: return null
        val thumb = thumbnails.maxByOrNull { it.width }?.url ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        val avatar = uploaderAvatars.maxByOrNull { it.width }?.url
        return VideoItem(
            id = videoId,
            title = name ?: "",
            channelName = uploaderName ?: "",
            channelId = extractChannelId(uploaderUrl) ?: "",
            channelUrl = uploaderUrl ?: "",
            channelAvatarUrl = avatar,
            thumbnailUrl = thumb,
            durationSeconds = duration,
            viewCount = viewCount,
            uploadDate = textualUploadDate ?: "",
            isShort = isShortFormContent,
            isLive = streamType == StreamType.LIVE_STREAM || streamType == StreamType.AUDIO_LIVE_STREAM
        )
    }

    private fun ChannelInfoItem.toChannelItem(): ChannelItem {
        return ChannelItem(
            id = extractChannelId(url) ?: url,
            name = name ?: "",
            url = url ?: "",
            avatarUrl = thumbnails.maxByOrNull { it.width }?.url,
            subscriberCount = subscriberCount,
            description = description ?: ""
        )
    }

    fun extractVideoId(urlOrId: String?): String? {
        if (urlOrId.isNullOrBlank()) return null
        if (urlOrId.length == 11 && urlOrId.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
            return urlOrId
        }
        val patterns = listOf(
            Regex("""[?&]v=([a-zA-Z0-9_-]{11})"""),
            Regex("""youtu\.be/([a-zA-Z0-9_-]{11})"""),
            Regex("""youtube\.com/shorts/([a-zA-Z0-9_-]{11})"""),
            Regex("""youtube\.com/live/([a-zA-Z0-9_-]{11})"""),
            Regex("""youtube\.com/embed/([a-zA-Z0-9_-]{11})""")
        )
        for (regex in patterns) {
            val match = regex.find(urlOrId)
            if (match != null) return match.groupValues[1]
        }
        return null
    }

    fun extractChannelId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val match = Regex("""youtube\.com/channel/(UC[a-zA-Z0-9_-]+)""").find(url)
        return match?.groupValues?.get(1)
    }
}
