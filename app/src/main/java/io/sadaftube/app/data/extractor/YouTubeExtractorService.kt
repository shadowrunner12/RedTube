package io.sadaftube.app.data.extractor

import io.sadaftube.app.domain.model.ChannelItem
import io.sadaftube.app.domain.model.CommentItem
import io.sadaftube.app.domain.model.StreamOption
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.domain.model.VideoStreamDetails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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

enum class HomeCategory {
    ALL,
    LIVE,
    MUSIC,
    GAMING,
    NEWS,
    PLAYLISTS,
    TECH,
    PODCASTS,
    SCIENCE,
    SPORTS,
    MOVIES
}

enum class SearchFilter {
    ALL,
    VIDEOS,
    LIVE,
    PLAYLISTS,
    CHANNELS,
    MUSIC
}

data class SearchResponse(
    val videos: List<VideoItem>,
    val channels: List<ChannelItem> = emptyList(),
    val playlists: List<io.sadaftube.app.domain.model.PlaylistSummary> = emptyList(),
    val nextPage: Page? = null,
    val query: String = "",
    val filter: SearchFilter = SearchFilter.ALL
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

data class PlaylistDetails(
    val id: String,
    val title: String,
    val url: String,
    val thumbnailUrl: String,
    val uploaderName: String,
    val uploaderId: String = "",
    val uploaderUrl: String = "",
    val uploaderAvatarUrl: String? = null,
    val description: String = "",
    val streamCount: Long = -1L,
    val videos: List<VideoItem> = emptyList(),
    val nextPage: Page? = null
)

data class CommentsPage(
    val comments: List<CommentItem>,
    val nextPage: Page? = null,
    val disabled: Boolean = false
)

data class FeedPage(
    val videos: List<VideoItem>,
    val playlists: List<io.sadaftube.app.domain.model.PlaylistSummary> = emptyList(),
    val nextPage: Page? = null,
    val sourceQuery: String? = null,
    val musicOnly: Boolean = false,
    val category: HomeCategory = HomeCategory.ALL,
    val fallbackIndex: Int = 0
)

class YouTubeExtractorService(
    okHttpClient: OkHttpClient,
    private val sessionProvider: () -> io.sadaftube.app.data.auth.GoogleSession? = { null },
    private val isIncognitoProvider: () -> Boolean = { false },
    private val signedInStreamFallback: (suspend (String) -> Result<VideoStreamDetails>)? = null,
    private val liveSearchFallback: (suspend (String) -> List<VideoItem>)? = null
) {
    companion object {
        private val initialized = AtomicBoolean(false)
        private const val CACHE_MAX_ENTRIES = 48
        private const val CACHE_TTL_MS = 20 * 60 * 1000L // 20 minutes
        private const val FEED_CACHE_TTL_MS = 10 * 60 * 1000L // 10 minutes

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

        private val LIVE_DISCOVERY_QUERIES = listOf(
            "live",
            "news live",
            "gaming live",
            "lofi live radio 24/7",
            "sports live"
        )

        private val PLAYLIST_DISCOVERY_QUERIES = listOf(
            "top music playlist 2026",
            "chill lofi study playlist",
            "persian hits playlist",
            "programming full course playlist",
            "documentary series playlist",
            "gaming soundtrack playlist"
        )

        private val CATEGORY_QUERIES: Map<HomeCategory, List<String>> = mapOf(
            HomeCategory.ALL to VIDEO_DISCOVERY_QUERIES,
            HomeCategory.LIVE to LIVE_DISCOVERY_QUERIES,
            HomeCategory.MUSIC to MUSIC_DISCOVERY_QUERIES,
            HomeCategory.GAMING to listOf("gaming gameplay 2026", "esports highlights", "walkthrough 4k"),
            HomeCategory.NEWS to listOf("world breaking news today", "international news analysis", "tech news today"),
            HomeCategory.PLAYLISTS to PLAYLIST_DISCOVERY_QUERIES,
            HomeCategory.TECH to listOf("technology review 2026", "software engineering", "ai & gadgets review"),
            HomeCategory.PODCASTS to listOf("full podcast episode", "tech science podcast", "interview podcast"),
            HomeCategory.SCIENCE to listOf("science documentary", "space astronomy documentary", "physics explained"),
            HomeCategory.SPORTS to listOf("sports highlights today", "football match highlights", "champions league highlights"),
            HomeCategory.MOVIES to listOf("official movie trailer 4k", "film analysis essay", "new cinema trailers")
        )
    }

    private data class TimedValue<T>(val value: T, val cachedAtMs: Long = System.currentTimeMillis())

    private val streamCache: MutableMap<String, VideoStreamDetails> =
        Collections.synchronizedMap(object : LinkedHashMap<String, VideoStreamDetails>(CACHE_MAX_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VideoStreamDetails>?): Boolean =
                size > CACHE_MAX_ENTRIES
        })

    private val feedCache = java.util.concurrent.ConcurrentHashMap<HomeCategory, TimedValue<FeedPage>>()
    private val playlistCache = java.util.concurrent.ConcurrentHashMap<String, TimedValue<PlaylistDetails>>()
    private val channelCache = java.util.concurrent.ConcurrentHashMap<String, TimedValue<ChannelDetails>>()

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

    suspend fun getHomeFeedPage(
        musicOnly: Boolean = false,
        refreshCount: Int = 0
    ): Result<FeedPage> = getHomeCategoryPage(
        category = if (musicOnly) HomeCategory.MUSIC else HomeCategory.ALL,
        refreshCount = refreshCount
    )

    /**
     * Loads any YouTube Home category chip (`All`, `Live`, `Music`, `Gaming`, `News`, `Playlists`, etc.)
     * with instant in-memory caching on initial visits and rotating fresh results on pull-to-refresh.
     */
    suspend fun getHomeCategoryPage(
        category: HomeCategory,
        refreshCount: Int = 0
    ): Result<FeedPage> = withContext(Dispatchers.IO) {
        if (refreshCount == 0) {
            feedCache[category]?.takeIf { System.currentTimeMillis() - it.cachedAtMs < FEED_CACHE_TTL_MS }?.let {
                return@withContext Result.success(it.value)
            }
        }
        runCatching {
            val yt = ServiceList.YouTube
            val queries = CATEGORY_QUERIES[category] ?: VIDEO_DISCOVERY_QUERIES
            val idx = refreshCount % queries.size

            val page: FeedPage = when (category) {
                HomeCategory.LIVE -> {
                    val liveQuery = queries[idx]
                    val fromInnerTube = runCatching { liveSearchFallback?.invoke(liveQuery).orEmpty() }.getOrDefault(emptyList())
                    val fromKiosk = if (fromInnerTube.isEmpty() && refreshCount == 0) {
                        fetchKioskVideos(yt, "live").map { it.copy(isLive = true, durationSeconds = -1L) }
                    } else emptyList()
                    val combined = (fromInnerTube + fromKiosk).distinctBy { it.id }
                    if (combined.isNotEmpty()) {
                        FeedPage(
                            videos = combined,
                            sourceQuery = liveQuery,
                            category = category,
                            fallbackIndex = idx
                        )
                    } else {
                        val fb = fetchSearchPage("$liveQuery live stream", musicOnly = false, category = category, fallbackIndex = idx)
                        fb.copy(videos = fb.videos.sortedByDescending { it.isLive })
                    }
                }

                HomeCategory.PLAYLISTS -> {
                    val plQuery = queries[idx]
                    val extractor = yt.getSearchExtractor(plQuery, listOf(YoutubeSearchQueryHandlerFactory.PLAYLISTS), "")
                    extractor.fetchPage()
                    val initial = extractor.initialPage
                    val playlists = initial.items
                        .filterIsInstance<org.schabi.newpipe.extractor.playlist.PlaylistInfoItem>()
                        .mapNotNull { it.toPlaylistSummary() }
                    FeedPage(
                        videos = emptyList(),
                        playlists = playlists,
                        nextPage = initial.nextPage,
                        sourceQuery = plQuery,
                        category = category,
                        fallbackIndex = idx
                    )
                }

                HomeCategory.ALL -> {
                    val kioskVideos = if (refreshCount == 0) {
                        runCatching {
                            val ext = yt.kioskList.defaultKioskExtractor
                            ext.fetchPage()
                            val p = ext.initialPage
                            val vids = p.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toVideoItem() }
                            if (vids.isNotEmpty()) FeedPage(videos = vids, nextPage = p.nextPage, category = category) else null
                        }.getOrNull()
                    } else null
                    kioskVideos ?: fetchSearchPage(queries[idx], musicOnly = false, category = category, fallbackIndex = idx)
                }

                HomeCategory.MUSIC -> {
                    val kioskMusic = if (refreshCount == 0) fetchKioskFeedPage(yt, "music", category, musicOnly = true) else null
                    kioskMusic ?: fetchSearchPage(queries[idx], musicOnly = true, category = category, fallbackIndex = idx)
                }

                HomeCategory.GAMING -> {
                    val kioskGaming = if (refreshCount == 0) fetchKioskFeedPage(yt, "gaming", category) else null
                    kioskGaming ?: fetchSearchPage(queries[idx], musicOnly = false, category = category, fallbackIndex = idx)
                }

                HomeCategory.PODCASTS -> {
                    val kioskPod = if (refreshCount == 0) fetchKioskFeedPage(yt, "podcast", category) else null
                    kioskPod ?: fetchSearchPage(queries[idx], musicOnly = false, category = category, fallbackIndex = idx)
                }

                HomeCategory.MOVIES -> {
                    val kioskMov = if (refreshCount == 0) fetchKioskFeedPage(yt, "movie", category) else null
                    kioskMov ?: fetchSearchPage(queries[idx], musicOnly = false, category = category, fallbackIndex = idx)
                }

                else -> fetchSearchPage(queries[idx], musicOnly = false, category = category, fallbackIndex = idx)
            }

            if (refreshCount == 0 && (page.videos.isNotEmpty() || page.playlists.isNotEmpty())) {
                feedCache[category] = TimedValue(page)
            }
            page
        }
    }

    private fun fetchKioskVideos(yt: org.schabi.newpipe.extractor.StreamingService, keyword: String): List<VideoItem> {
        return runCatching {
            val kioskId = yt.kioskList.availableKiosks.firstOrNull { it.contains(keyword, ignoreCase = true) }
                ?: return emptyList()
            val extractor = yt.kioskList.getExtractorById(kioskId, null)
            extractor.fetchPage()
            extractor.initialPage.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toVideoItem() }
        }.getOrDefault(emptyList())
    }

    private fun fetchKioskFeedPage(
        yt: org.schabi.newpipe.extractor.StreamingService,
        keyword: String,
        category: HomeCategory,
        musicOnly: Boolean = false
    ): FeedPage? {
        return runCatching {
            val kioskId = yt.kioskList.availableKiosks.firstOrNull { it.contains(keyword, ignoreCase = true) }
                ?: return null
            val extractor = yt.kioskList.getExtractorById(kioskId, null)
            extractor.fetchPage()
            val page = extractor.initialPage
            val videos = page.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toVideoItem() }
            if (videos.isNotEmpty()) {
                FeedPage(
                    videos = videos,
                    nextPage = page.nextPage,
                    musicOnly = musicOnly,
                    category = category
                )
            } else null
        }.getOrNull()
    }

    /**
     * Loads the next page for infinite scrolling on any Home category feed.
     */
    suspend fun loadMoreHomeFeed(current: FeedPage): Result<FeedPage> = withContext(Dispatchers.IO) {
        runCatching {
            val yt = ServiceList.YouTube
            val queries = CATEGORY_QUERIES[current.category] ?: VIDEO_DISCOVERY_QUERIES
            val nextIdx = (current.fallbackIndex + 1) % queries.size

            if (current.category == HomeCategory.LIVE) {
                val nextQuery = queries[nextIdx]
                val live = runCatching { liveSearchFallback?.invoke(nextQuery).orEmpty() }.getOrDefault(emptyList())
                if (live.isNotEmpty()) {
                    return@runCatching FeedPage(
                        videos = live,
                        sourceQuery = nextQuery,
                        category = HomeCategory.LIVE,
                        fallbackIndex = nextIdx
                    )
                }
            }

            if (current.category == HomeCategory.PLAYLISTS) {
                if (current.nextPage != null && current.sourceQuery != null) {
                    val ext = yt.getSearchExtractor(current.sourceQuery, listOf(YoutubeSearchQueryHandlerFactory.PLAYLISTS), "")
                    val next = ext.getPage(current.nextPage)
                    val morePl = next.items
                        .filterIsInstance<org.schabi.newpipe.extractor.playlist.PlaylistInfoItem>()
                        .mapNotNull { it.toPlaylistSummary() }
                    if (morePl.isNotEmpty()) {
                        return@runCatching current.copy(playlists = morePl, nextPage = next.nextPage)
                    }
                }
                val q = queries[nextIdx]
                val ext = yt.getSearchExtractor(q, listOf(YoutubeSearchQueryHandlerFactory.PLAYLISTS), "")
                ext.fetchPage()
                val p = ext.initialPage
                return@runCatching FeedPage(
                    videos = emptyList(),
                    playlists = p.items
                        .filterIsInstance<org.schabi.newpipe.extractor.playlist.PlaylistInfoItem>()
                        .mapNotNull { it.toPlaylistSummary() },
                    nextPage = p.nextPage,
                    sourceQuery = q,
                    category = HomeCategory.PLAYLISTS,
                    fallbackIndex = nextIdx
                )
            }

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
                        category = current.category,
                        fallbackIndex = current.fallbackIndex
                    )
                }
            }

            fetchSearchPage(queries[nextIdx], musicOnly = current.musicOnly, category = current.category, fallbackIndex = nextIdx)
        }
    }

    private fun fetchSearchPage(
        query: String,
        musicOnly: Boolean,
        category: HomeCategory = HomeCategory.ALL,
        fallbackIndex: Int = 0
    ): FeedPage {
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
                    category = category,
                    fallbackIndex = fallbackIndex
                )
            } else null
        }.getOrNull()

        if (primary != null) return primary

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
            category = category,
            fallbackIndex = fallbackIndex
        )
    }

    suspend fun getTrending(musicOnly: Boolean = false): Result<List<VideoItem>> =
        getHomeFeedPage(musicOnly = musicOnly, refreshCount = 0).map { it.videos }

    suspend fun search(
        query: String,
        musicOnly: Boolean = false,
        filter: SearchFilter = if (musicOnly) SearchFilter.MUSIC else SearchFilter.ALL
    ): Result<SearchResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val yt = ServiceList.YouTube
            if (filter == SearchFilter.LIVE) {
                val liveVideos = runCatching { liveSearchFallback?.invoke(query).orEmpty() }.getOrDefault(emptyList())
                if (liveVideos.isNotEmpty()) {
                    return@runCatching SearchResponse(
                        videos = liveVideos,
                        query = query,
                        filter = filter
                    )
                }
            }

            val contentFilters = when (filter) {
                SearchFilter.ALL -> emptyList()
                SearchFilter.VIDEOS -> listOf(YoutubeSearchQueryHandlerFactory.VIDEOS)
                SearchFilter.LIVE -> listOf(YoutubeSearchQueryHandlerFactory.VIDEOS)
                SearchFilter.PLAYLISTS -> listOf(YoutubeSearchQueryHandlerFactory.PLAYLISTS)
                SearchFilter.CHANNELS -> listOf(YoutubeSearchQueryHandlerFactory.CHANNELS)
                SearchFilter.MUSIC -> listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS)
            }
            val effectiveQuery = if (filter == SearchFilter.LIVE) "$query live" else query
            val extractor = yt.getSearchExtractor(effectiveQuery, contentFilters, "")
            extractor.fetchPage()
            val page = extractor.initialPage
            val items = page.items
            val videos = items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toVideoItem() }
                .let { list -> if (filter == SearchFilter.LIVE) list.sortedByDescending { it.isLive } else list }
            val channels = items.filterIsInstance<ChannelInfoItem>().map { it.toChannelItem() }
            val playlists = items
                .filterIsInstance<org.schabi.newpipe.extractor.playlist.PlaylistInfoItem>()
                .mapNotNull { it.toPlaylistSummary() }

            if (videos.isEmpty() && filter == SearchFilter.MUSIC) {
                val fallback = yt.getSearchExtractor("$query music", emptyList(), "")
                fallback.fetchPage()
                val fbPage = fallback.initialPage
                SearchResponse(
                    videos = fbPage.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toVideoItem() },
                    channels = fbPage.items.filterIsInstance<ChannelInfoItem>().map { it.toChannelItem() },
                    playlists = fbPage.items
                        .filterIsInstance<org.schabi.newpipe.extractor.playlist.PlaylistInfoItem>()
                        .mapNotNull { it.toPlaylistSummary() },
                    nextPage = fbPage.nextPage,
                    query = query,
                    filter = SearchFilter.ALL
                )
            } else {
                SearchResponse(
                    videos = videos,
                    channels = channels,
                    playlists = playlists,
                    nextPage = page.nextPage,
                    query = effectiveQuery,
                    filter = filter
                )
            }
        }
    }

    suspend fun loadMoreSearch(current: SearchResponse): Result<SearchResponse> = withContext(Dispatchers.IO) {
        val nextPage = current.nextPage ?: return@withContext Result.success(current.copy(nextPage = null))
        if (current.query.isBlank() || current.filter == SearchFilter.LIVE) {
            return@withContext Result.success(current.copy(nextPage = null))
        }
        runCatching {
            val yt = ServiceList.YouTube
            val contentFilters = when (current.filter) {
                SearchFilter.ALL -> emptyList()
                SearchFilter.VIDEOS -> listOf(YoutubeSearchQueryHandlerFactory.VIDEOS)
                SearchFilter.LIVE -> listOf(YoutubeSearchQueryHandlerFactory.VIDEOS)
                SearchFilter.PLAYLISTS -> listOf(YoutubeSearchQueryHandlerFactory.PLAYLISTS)
                SearchFilter.CHANNELS -> listOf(YoutubeSearchQueryHandlerFactory.CHANNELS)
                SearchFilter.MUSIC -> listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS)
            }
            val extractor = yt.getSearchExtractor(current.query, contentFilters, "")
            val more = extractor.getPage(nextPage)
            SearchResponse(
                videos = more.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toVideoItem() },
                channels = more.items.filterIsInstance<ChannelInfoItem>().map { it.toChannelItem() },
                playlists = more.items
                    .filterIsInstance<org.schabi.newpipe.extractor.playlist.PlaylistInfoItem>()
                    .mapNotNull { it.toPlaylistSummary() },
                nextPage = more.nextPage,
                query = current.query,
                filter = current.filter
            )
        }
    }

    suspend fun getPlaylistDetails(
        playlistIdOrUrl: String,
        forceRefresh: Boolean = false
    ): Result<PlaylistDetails> = withContext(Dispatchers.IO) {
        val plId = extractPlaylistId(playlistIdOrUrl) ?: playlistIdOrUrl.trim()
        val url = if (playlistIdOrUrl.startsWith("http")) {
            playlistIdOrUrl
        } else {
            "https://www.youtube.com/playlist?list=$plId"
        }
        if (!forceRefresh) {
            playlistCache[plId]?.takeIf { System.currentTimeMillis() - it.cachedAtMs < FEED_CACHE_TTL_MS }?.let {
                return@withContext Result.success(it.value)
            }
        }
        runCatching {
            val info = org.schabi.newpipe.extractor.playlist.PlaylistInfo.getInfo(ServiceList.YouTube, url)
            val videos = info.relatedItems
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { it.toVideoItem() }
            val thumb = info.thumbnails.maxByOrNull { it.width }?.url
                ?: videos.firstOrNull()?.thumbnailUrl.orEmpty()
            val details = PlaylistDetails(
                id = extractPlaylistId(info.url) ?: info.id ?: plId,
                title = info.name.orEmpty(),
                url = info.url ?: url,
                thumbnailUrl = thumb,
                uploaderName = info.uploaderName.orEmpty(),
                uploaderId = extractChannelId(info.uploaderUrl).orEmpty(),
                uploaderUrl = info.uploaderUrl.orEmpty(),
                uploaderAvatarUrl = info.uploaderAvatars.maxByOrNull { it.width }?.url,
                description = info.description?.content.orEmpty(),
                streamCount = if (info.streamCount > 0) info.streamCount else videos.size.toLong(),
                videos = videos,
                nextPage = info.nextPage
            )
            playlistCache[plId] = TimedValue(details)
            details
        }
    }

    suspend fun loadMorePlaylistItems(
        playlistUrl: String,
        nextPage: Page
    ): Result<Pair<List<VideoItem>, Page?>> = withContext(Dispatchers.IO) {
        runCatching {
            val more = org.schabi.newpipe.extractor.playlist.PlaylistInfo.getMoreItems(
                ServiceList.YouTube,
                playlistUrl,
                nextPage
            )
            val videos = more.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toVideoItem() }
            videos to more.nextPage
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

            // Fast pure-Kotlin InnerTube path (avoids Mozilla Rhino CPU heat and 3x HTML/player round-trips)
            var fastError: Throwable? = null
            var lowResFallback: VideoStreamDetails? = null
            if (signedInStreamFallback != null) {
                val fastResult = signedInStreamFallback.invoke(videoId)
                if (fastResult.isSuccess) {
                    val details = fastResult.getOrThrow()
                    val maxHeight = details.qualityOptions().maxOfOrNull { it.height } ?: 0
                    val hasHdOrHls = maxHeight >= 480 || details.videoOnlyStreams.isNotEmpty() || !details.hlsUrl.isNullOrBlank()
                    if (hasHdOrHls || details.video.isLive) {
                        streamCache[details.video.id] = details
                        return@withContext Result.success(details)
                    }
                    // Keep working 360p muxed fallback while checking NewPipeExtractor for HD formats
                    lowResFallback = details
                } else {
                    fastError = fastResult.exceptionOrNull()
                }
            }

            val primaryResult = runCatching {
                val url = if (videoIdOrUrl.startsWith("http")) videoIdOrUrl else "https://www.youtube.com/watch?v=$videoId"
                val info = StreamInfo.getInfo(ServiceList.YouTube, url)
                val details = info.toVideoStreamDetails()
                details
            }
            if (primaryResult.isSuccess) {
                val npDetails = primaryResult.getOrThrow()
                val npMaxHeight = npDetails.qualityOptions().maxOfOrNull { it.height } ?: 0
                val lowMaxHeight = lowResFallback?.qualityOptions()?.maxOfOrNull { it.height } ?: 0
                if (lowResFallback == null || npMaxHeight > lowMaxHeight || npDetails.videoOnlyStreams.isNotEmpty()) {
                    streamCache[npDetails.video.id] = npDetails
                    return@withContext Result.success(npDetails)
                }
            }

            if (lowResFallback != null) {
                streamCache[lowResFallback.video.id] = lowResFallback
                return@withContext Result.success(lowResFallback)
            }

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
        val raw = body.content.orEmpty()
        val text = if (body.type == Description.Type.HTML) {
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

    suspend fun getChannelDetails(channelUrlOrId: String, forceRefresh: Boolean = false): Result<ChannelDetails> =
        withContext(Dispatchers.IO) {
            val cacheKey = channelUrlOrId.trim()
            if (!forceRefresh) {
                channelCache[cacheKey]?.takeIf { System.currentTimeMillis() - it.cachedAtMs < FEED_CACHE_TTL_MS }?.let {
                    return@withContext Result.success(it.value)
                }
            }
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

                fun fetchTabVideos(filterKeyword: String, markLive: Boolean = false): List<VideoItem> {
                    val tab = info.tabs.firstOrNull { t ->
                        t.contentFilters.any { it.contains(filterKeyword, ignoreCase = true) }
                    } ?: return emptyList()
                    return runCatching {
                        ChannelTabInfo.getInfo(ServiceList.YouTube, tab)
                            .relatedItems
                            .filterIsInstance<StreamInfoItem>()
                            .mapNotNull { it.toVideoItem() }
                            .map { if (markLive && it.durationSeconds <= 0L) it.copy(isLive = true) else it }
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
                                val plUrl = pl.url.orEmpty()
                                ChannelPlaylistItem(
                                    id = extractPlaylistId(plUrl) ?: plUrl.ifBlank { pl.name.orEmpty() },
                                    title = pl.name.orEmpty(),
                                    url = plUrl,
                                    thumbnailUrl = pl.thumbnails.maxByOrNull { it.width }?.url.orEmpty(),
                                    streamCount = pl.streamCount
                                )
                            }
                    }.getOrDefault(emptyList())
                }

                // Fetch all 4 channel tabs concurrently (4x faster channel screen load)
                kotlinx.coroutines.coroutineScope {
                    val videosDef = async {
                        fetchTabVideos("video").ifEmpty {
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
                    }
                    val shortsDef = async { fetchTabVideos("short") }
                    val liveDef = async { fetchTabVideos("live", markLive = true) }
                    val playlistsDef = async { fetchTabPlaylists() }

                    val details = ChannelDetails(
                        channel = channelItem,
                        videos = videosDef.await(),
                        shorts = shortsDef.await(),
                        livestreams = liveDef.await(),
                        playlists = playlistsDef.await()
                    )
                    channelCache[cacheKey] = TimedValue(details)
                    channelCache[channelItem.id] = TimedValue(details)
                    details
                }
            }
        }

    fun clearCache() {
        streamCache.clear()
        feedCache.clear()
        playlistCache.clear()
        channelCache.clear()
    }

    private fun StreamInfo.toVideoStreamDetails(): VideoStreamDetails {
        val id = extractVideoId(url) ?: id
        val bestThumb = thumbnails.maxByOrNull { it.width }?.url ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        val avatar = uploaderAvatars.maxByOrNull { it.width }?.url
        val resolvedUploadDate = textualUploadDate?.takeIf { it.isNotBlank() }
            ?: runCatching {
                val odt = uploadDate?.offsetDateTime() ?: return@runCatching ""
                java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", java.util.Locale.ENGLISH)
                    .format(odt)
            }.getOrDefault("")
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
            uploadDate = resolvedUploadDate,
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

        val storyboard = runCatching {
            val framesets = previewFrames.filter { it.urls.isNotEmpty() && it.frameWidth > 0 && it.frameHeight > 0 }
            val chosen = framesets
                .filter { it.frameWidth in 120..360 }
                .maxByOrNull { it.frameWidth * it.frameHeight }
                ?: framesets.maxByOrNull { it.frameWidth * it.frameHeight }
            chosen?.let { fs ->
                io.sadaftube.app.domain.model.StoryboardParser.fromFramesetData(
                    urls = fs.urls,
                    frameWidth = fs.frameWidth,
                    frameHeight = fs.frameHeight,
                    totalCount = fs.totalCount,
                    framesPerPageX = fs.framesPerPageX,
                    framesPerPageY = fs.framesPerPageY,
                    durationPerFrameMs = fs.durationPerFrame.toLong()
                )
            }
        }.getOrNull()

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
            relatedVideos = related,
            storyboard = storyboard
        )
    }

    private fun StreamInfoItem.toVideoItem(): VideoItem? {
        val videoId = extractVideoId(url) ?: return null
        val thumb = thumbnails.maxByOrNull { it.width }?.url ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        val avatar = uploaderAvatars.maxByOrNull { it.width }?.url
        val live = streamType == StreamType.LIVE_STREAM || streamType == StreamType.AUDIO_LIVE_STREAM
        return VideoItem(
            id = videoId,
            title = name ?: "",
            channelName = uploaderName ?: "",
            channelId = extractChannelId(uploaderUrl) ?: "",
            channelUrl = uploaderUrl ?: "",
            channelAvatarUrl = avatar,
            thumbnailUrl = thumb,
            durationSeconds = if (live) -1L else duration,
            viewCount = viewCount,
            uploadDate = textualUploadDate ?: "",
            isShort = isShortFormContent,
            isLive = live
        )
    }

    private fun org.schabi.newpipe.extractor.playlist.PlaylistInfoItem.toPlaylistSummary():
        io.sadaftube.app.domain.model.PlaylistSummary? {
        val plUrl = url.orEmpty()
        val plId = extractPlaylistId(plUrl) ?: plUrl.takeIf { it.isNotBlank() } ?: return null
        val thumb = thumbnails.maxByOrNull { it.width }?.url.orEmpty()
        return io.sadaftube.app.domain.model.PlaylistSummary(
            id = plId,
            title = name.orEmpty(),
            url = if (plUrl.isNotBlank()) plUrl else "https://www.youtube.com/playlist?list=$plId",
            thumbnailUrl = thumb,
            uploaderName = uploaderName.orEmpty(),
            uploaderUrl = uploaderUrl.orEmpty(),
            streamCount = streamCount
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

    fun extractPlaylistId(urlOrId: String?): String? {
        if (urlOrId.isNullOrBlank()) return null
        val trimmed = urlOrId.trim()
        val match = Regex("""[?&]list=([a-zA-Z0-9_-]+)""").find(trimmed)
        if (match != null) return match.groupValues[1]
        if (!trimmed.contains("/") && !trimmed.contains("?") && trimmed.length >= 12 &&
            trimmed.all { it.isLetterOrDigit() || it == '-' || it == '_' }
        ) {
            return trimmed
        }
        return null
    }

    fun extractChannelId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val match = Regex("""youtube\.com/channel/(UC[a-zA-Z0-9_-]+)""").find(url)
        return match?.groupValues?.get(1)
    }
}
