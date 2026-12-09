package io.sadaftube.app.data.extractor

import io.sadaftube.app.domain.model.ChannelItem
import io.sadaftube.app.domain.model.CommentItem
import io.sadaftube.app.domain.model.StreamOption
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.domain.model.VideoStreamDetails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.Description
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

data class ChannelPlaylistItem(
    val id: String,
    val title: String,
    val url: String,
    val thumbnailUrl: String,
    val streamCount: Long = -1L
)

data class ChannelDetails(
    val channel: ChannelItem,
    val videos: List<VideoItem>,
    val shorts: List<VideoItem> = emptyList(),
    val livestreams: List<VideoItem> = emptyList(),
    val playlists: List<ChannelPlaylistItem> = emptyList()
)

data class CommentsPage(
    val comments: List<CommentItem>,
    val nextPage: Page? = null,
    val disabled: Boolean = false
)

data class FeedPage(
    val videos: List<VideoItem>,
    val nextPage: Page? = null,
    val sourceQuery: String? = null,
    val musicOnly: Boolean = false,
    val fallbackIndex: Int = 0
)

class YouTubeExtractorService(
    okHttpClient: OkHttpClient,
    private val sessionProvider: () -> io.sadaftube.app.data.auth.GoogleSession? = { null },
    private val isIncognitoProvider: () -> Boolean = { false },
    private val signedInStreamFallback: (suspend (String) -> Result<VideoStreamDetails>)? = null
) {
    companion object {
        private val initialized = AtomicBoolean(false)
        private const val CACHE_MAX_ENTRIES = 32
        private const val CACHE_TTL_MS = 20 * 60 * 1000L // 20 minutes

        private val VIDEO_DISCOVERY_QUERIES = listOf(
            "trending videos",
            "science technology documentary",
            "gaming highlights",
            "world news today",
            "cinema trailers 4k",
            "programming engineering"
        )

        private val MUSIC_DISCOVERY_QUERIES = listOf(
            "top hits music 2026",
            "official music video",
            "chill lofi beats",
            "persian music",
            "live acoustic session",
            "electronic dance music"
        )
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
            NewPipe.init(
                OkHttpDownloader(okHttpClient, sessionProvider, isIncognitoProvider),
                localization,
                country
            )
        }
    }

    /**
     * Loads Home or Music feed with reliable fallback and refresh rotation.
     * - When [musicOnly] is true, tries the music kiosk first and seamlessly falls back
     *   to YouTube Music search so the Music feed is never empty.
     * - When [refreshCount] > 0, rotates to fresh discovery queries so pull-to-refresh
     *   visibly delivers new videos.
     */
    suspend fun getHomeFeedPage(
        musicOnly: Boolean = false,
        refreshCount: Int = 0
    ): Result<FeedPage> = withContext(Dispatchers.IO) {
        runCatching {
            val yt = ServiceList.YouTube
            if (refreshCount == 0 && !musicOnly) {
                val kioskResult = runCatching {
                    val extractor = yt.kioskList.defaultKioskExtractor
                    extractor.fetchPage()
                    val page = extractor.initialPage
                    val videos = page.items
                        .filterIsInstance<StreamInfoItem>()
                        .mapNotNull { it.toVideoItem() }
                    if (videos.isNotEmpty()) {
                        FeedPage(
                            videos = videos,
                            nextPage = page.nextPage,
                            sourceQuery = null,
                            musicOnly = false,
                            fallbackIndex = 0
                        )
                    } else null
                }.getOrNull()
                if (kioskResult != null) return@runCatching kioskResult
            }

            if (refreshCount == 0 && musicOnly) {
                val musicKiosk = runCatching {
                    val kioskId = yt.kioskList.availableKiosks.firstOrNull {
                        it.contains("music", ignoreCase = true)
                    } ?: "trending_music"
                    val extractor = yt.kioskList.getExtractorById(kioskId, null)
                    extractor.fetchPage()
                    val page = extractor.initialPage
                    val videos = page.items
                        .filterIsInstance<StreamInfoItem>()
                        .mapNotNull { it.toVideoItem() }
                    if (videos.isNotEmpty()) {
                        FeedPage(
                            videos = videos,
                            nextPage = page.nextPage,
                            sourceQuery = null,
                            musicOnly = true,
                            fallbackIndex = 0
                        )
                    } else null
                }.getOrNull()
                if (musicKiosk != null) return@runCatching musicKiosk
            }

            val queries = if (musicOnly) MUSIC_DISCOVERY_QUERIES else VIDEO_DISCOVERY_QUERIES
            val idx = refreshCount % queries.size
            fetchSearchPage(queries[idx], musicOnly = musicOnly, fallbackIndex = idx)
        }
    }

    /**
     * Loads the next page for infinite scrolling on Home / Music feed.
     */
    suspend fun loadMoreHomeFeed(current: FeedPage): Result<FeedPage> = withContext(Dispatchers.IO) {
        runCatching {
            val yt = ServiceList.YouTube
            if (current.nextPage != null && current.sourceQuery != null) {
                val filters = if (current.musicOnly) {
                    listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS)
                } else {
                    emptyList()
                }
                val extractor = yt.getSearchExtractor(current.sourceQuery, filters, "")
                val next = extractor.getPage(current.nextPage)
                val videos = next.items
                    .filterIsInstance<StreamInfoItem>()
                    .mapNotNull { it.toVideoItem() }
                if (videos.isNotEmpty()) {
                    return@runCatching FeedPage(
                        videos = videos,
                        nextPage = next.nextPage,
                        sourceQuery = current.sourceQuery,
                        musicOnly = current.musicOnly,
                        fallbackIndex = current.fallbackIndex
                    )
                }
            }

            // Kiosk ended or had only 1 page -> seamlessly continue with next discovery query
            val queries = if (current.musicOnly) MUSIC_DISCOVERY_QUERIES else VIDEO_DISCOVERY_QUERIES
            val nextIdx = (current.fallbackIndex + 1) % queries.size
            fetchSearchPage(queries[nextIdx], musicOnly = current.musicOnly, fallbackIndex = nextIdx)
        }
    }

    private fun fetchSearchPage(query: String, musicOnly: Boolean, fallbackIndex: Int): FeedPage {
        val yt = ServiceList.YouTube
        val filters = if (musicOnly) {
            listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS)
        } else {
            emptyList()
        }
        val primary = runCatching {
            val extractor = yt.getSearchExtractor(query, filters, "")
            extractor.fetchPage()
            val page = extractor.initialPage
            val videos = page.items
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { it.toVideoItem() }
            if (videos.isNotEmpty()) {
                FeedPage(
                    videos = videos,
                    nextPage = page.nextPage,
                    sourceQuery = query,
                    musicOnly = musicOnly,
                    fallbackIndex = fallbackIndex
                )
            } else null
        }.getOrNull()

        if (primary != null) return primary

        // If YouTube Music filter returned empty, fall back to standard YouTube music search
        val fallbackExtractor = yt.getSearchExtractor(query, emptyList(), "")
        fallbackExtractor.fetchPage()
        val page = fallbackExtractor.initialPage
        val videos = page.items
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { it.toVideoItem() }
        return FeedPage(
            videos = videos,
            nextPage = page.nextPage,
            sourceQuery = query,
            musicOnly = false,
            fallbackIndex = fallbackIndex
        )
    }

    suspend fun getTrending(musicOnly: Boolean = false): Result<List<VideoItem>> =
        getHomeFeedPage(musicOnly = musicOnly, refreshCount = 0).map { it.videos }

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
            if (videos.isEmpty() && musicOnly) {
                val fallback = yt.getSearchExtractor("$query music", emptyList(), "")
                fallback.fetchPage()
                val fbItems = fallback.initialPage.items
                SearchResponse(
                    videos = fbItems.filterIsInstance<StreamInfoItem>().mapNotNull { it.toVideoItem() },
                    channels = fbItems.filterIsInstance<ChannelInfoItem>().map { it.toChannelItem() }
                )
            } else {
                SearchResponse(videos = videos, channels = channels)
            }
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

            // Fast pure-Kotlin QuackJS + InnerTube path (avoids Mozilla Rhino CPU heat and 3x HTML/player round-trips)
            var fastError: Throwable? = null
            if (signedInStreamFallback != null) {
                val fastResult = signedInStreamFallback.invoke(videoId)
                if (fastResult.isSuccess) {
                    val details = fastResult.getOrThrow()
                    streamCache[details.video.id] = details
                    return@withContext Result.success(details)
                }
                fastError = fastResult.exceptionOrNull()
            }

            val primaryResult = runCatching {
                val url = if (videoIdOrUrl.startsWith("http")) videoIdOrUrl else "https://www.youtube.com/watch?v=$videoId"
                val info = StreamInfo.getInfo(ServiceList.YouTube, url)
                val details = info.toVideoStreamDetails()
                streamCache[details.video.id] = details
                details
            }
            if (primaryResult.isSuccess) return@withContext primaryResult

            if (fastError != null) {
                val primaryMsg = primaryResult.exceptionOrNull()?.message.orEmpty()
                return@withContext Result.failure(
                    Exception("${fastError.message}\n[Extractor: $primaryMsg]", fastError)
                )
            }
            primaryResult
        }

    suspend fun getComments(videoId: String): Result<CommentsPage> = withContext(Dispatchers.IO) {
        runCatching {
            val info = CommentsInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
            CommentsPage(
                comments = info.relatedItems.map { it.toCommentItem() },
                nextPage = info.nextPage,
                disabled = info.isCommentsDisabled
            )
        }
    }

    suspend fun getMoreComments(videoId: String, page: Page): Result<CommentsPage> = withContext(Dispatchers.IO) {
        runCatching {
            val next = CommentsInfo.getMoreItems(
                ServiceList.YouTube,
                "https://www.youtube.com/watch?v=$videoId",
                page
            )
            CommentsPage(comments = next.items.map { it.toCommentItem() }, nextPage = next.nextPage)
        }
    }

    private fun CommentsInfoItem.toCommentItem(): CommentItem {
        val body = commentText
        val raw = body?.content.orEmpty()
        val text = if (body != null && body.type == Description.Type.HTML) {
            androidx.core.text.HtmlCompat.fromHtml(raw, androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY)
                .toString().trim()
        } else raw
        return CommentItem(
            id = commentId.orEmpty(),
            author = uploaderName.orEmpty(),
            avatarUrl = uploaderAvatars.maxByOrNull { it.width }?.url,
            text = text,
            likes = likeCount,
            date = textualUploadDate.orEmpty(),
            replyCount = replyCount,
            pinned = isPinned,
            byUploader = isChannelOwner,
            repliesPage = replies
        )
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
            fun fetchTabVideos(filterKeyword: String): List<VideoItem> {
                val tab = info.tabs.firstOrNull { t ->
                    t.contentFilters.any { it.contains(filterKeyword, ignoreCase = true) }
                } ?: return emptyList()
                return runCatching {
                    ChannelTabInfo.getInfo(ServiceList.YouTube, tab)
                        .relatedItems
                        .filterIsInstance<StreamInfoItem>()
                        .mapNotNull { it.toVideoItem() }
                }.getOrDefault(emptyList())
            }

            fun fetchTabPlaylists(): List<ChannelPlaylistItem> {
                val tab = info.tabs.firstOrNull { t ->
                    t.contentFilters.any { it.contains("playlist", ignoreCase = true) }
                } ?: return emptyList()
                return runCatching {
                    ChannelTabInfo.getInfo(ServiceList.YouTube, tab)
                        .relatedItems
                        .filterIsInstance<org.schabi.newpipe.extractor.playlist.PlaylistInfoItem>()
                        .map { pl ->
                            ChannelPlaylistItem(
                                id = pl.url ?: pl.name.orEmpty(),
                                title = pl.name.orEmpty(),
                                url = pl.url.orEmpty(),
                                thumbnailUrl = pl.thumbnails.maxByOrNull { it.width }?.url.orEmpty(),
                                streamCount = pl.streamCount
                            )
                        }
                }.getOrDefault(emptyList())
            }

            val videos = fetchTabVideos("video").ifEmpty {
                val firstTab = info.tabs.firstOrNull()
                if (firstTab != null) {
                    runCatching {
                        ChannelTabInfo.getInfo(ServiceList.YouTube, firstTab)
                            .relatedItems
                            .filterIsInstance<StreamInfoItem>()
                            .mapNotNull { it.toVideoItem() }
                    }.getOrDefault(emptyList())
                } else emptyList()
            }
            val shorts = fetchTabVideos("short")
            val livestreams = fetchTabVideos("live")
            val playlists = fetchTabPlaylists()

            ChannelDetails(
                channel = channelItem,
                videos = videos,
                shorts = shorts,
                livestreams = livestreams,
                playlists = playlists
            )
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

        val safeDur = duration.coerceAtLeast(1L)
        val videoOnly = videoOnlyStreams
            .filter { !it.content.isNullOrBlank() }
            .mapIndexed { idx, s ->
                val fpsSuffix = if (s.fps >= 50) "${s.fps}" else ""
                val dashXml = s.itagItem?.let { itag ->
                    runCatching {
                        org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
                            .fromProgressiveStreamingUrl(s.content, itag, safeDur)
                    }.getOrNull()
                }
                StreamOption(
                    id = "vo_${idx}_${s.height}_${s.fps}",
                    label = "${s.height}p$fpsSuffix",
                    height = s.height,
                    fps = s.fps,
                    bitrate = s.bitrate,
                    mimeType = s.format?.mimeType ?: "video/mp4",
                    url = s.content,
                    isVideoOnly = true,
                    dashManifest = dashXml
                )
            }

        val audios = audioStreams
            .filter { !it.content.isNullOrBlank() }
            .mapIndexed { idx, a ->
                val dashXml = a.itagItem?.let { itag ->
                    runCatching {
                        org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
                            .fromProgressiveStreamingUrl(a.content, itag, safeDur)
                    }.getOrNull()
                }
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
                    isOriginalAudio = a.audioTrackType == AudioTrackType.ORIGINAL || a.audioTrackType == null,
                    dashManifest = dashXml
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
