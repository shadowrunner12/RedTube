package io.sadaftube.app.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import io.sadaftube.app.data.extractor.OkHttpDownloader
import io.sadaftube.app.data.extractor.YouTubeExtractorService
import io.sadaftube.app.data.network.ReturnYouTubeDislikeClient
import io.sadaftube.app.data.network.SponsorBlockClient
import io.sadaftube.app.data.network.SponsorSegment
import io.sadaftube.app.data.repository.LibraryRepository
import io.sadaftube.app.domain.model.AppSettings
import io.sadaftube.app.domain.model.CommentItem
import io.sadaftube.app.domain.model.StreamOption
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.domain.model.VideoStreamDetails
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.Page
import java.io.File
import java.util.Locale

data class SubtitleTrackOption(
    val id: String,
    val label: String,
    val language: String?,
    val groupIndex: Int,
    val trackIndex: Int
)

data class PlayerUiState(
    val currentVideo: VideoItem? = null,
    val streamDetails: VideoStreamDetails? = null,
    val relatedVideos: List<VideoItem> = emptyList(),
    val relatedLoading: Boolean = false,
    val queueTitle: String? = null,
    val queueVideos: List<VideoItem> = emptyList(),
    val queueIndex: Int = -1,
    val selectedQuality: StreamOption? = null,
    val audioOnlyMode: Boolean = false,
    val originalAudioLocked: Boolean = true,
    val loopVideo: Boolean = false,
    val subtitleTracks: List<SubtitleTrackOption> = emptyList(),
    val ccEnabled: Boolean = false,
    val selectedSubtitleId: String? = null,
    val dislikeCount: Long = -1L,
    val rydLikes: Long = -1L,
    val comments: List<CommentItem> = emptyList(),
    val commentsNextPage: Page? = null,
    val commentsLoading: Boolean = false,
    val commentsLoaded: Boolean = false,
    val commentsDisabled: Boolean = false,
    val commentsError: Boolean = false,
    val replies: Map<String, List<CommentItem>> = emptyMap(),
    val repliesNext: Map<String, Page> = emptyMap(),
    val expandedReplies: Set<String> = emptySet(),
    val repliesLoading: Set<String> = emptySet(),
    val likedComments: Set<String> = emptySet(),
    val likeableComments: Set<String> = emptySet(),
    val canComment: Boolean = false,
    val commentPosting: Boolean = false,
    val commentPostResult: Boolean? = null,
    val sponsorSegments: List<SponsorSegment> = emptyList(),
    val lastSkippedCategory: String? = null,
    val isOfflinePlayback: Boolean = false,
    val isLoading: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isExpanded: Boolean = false,
    val isFullscreen: Boolean = false,
    val errorMessage: String? = null,
    val relatedLikes: Map<String, Long> = emptyMap(),
    val sleepTimerEndMs: Long = 0L,
    val isSubscribedFromAccount: Boolean? = null
) {
    val hasActiveQueue: Boolean
        get() = queueVideos.isNotEmpty()
    val hasNextInQueue: Boolean
        get() = queueVideos.isNotEmpty() && queueIndex in 0 until (queueVideos.size - 1)
    val hasPreviousInQueue: Boolean
        get() = queueVideos.isNotEmpty() && queueIndex > 0
}

@OptIn(UnstableApi::class)
class PlayerController(
    context: Context,
    private val okHttpClient: OkHttpClient,
    private val extractorService: YouTubeExtractorService,
    private val sponsorBlockClient: SponsorBlockClient,
    private val dislikeClient: ReturnYouTubeDislikeClient,
    private val libraryRepository: LibraryRepository,
    private val watchNextFallback: (suspend (String) -> List<VideoItem>)? = null,
    private val watchNextMetaFallback: (suspend (String) -> io.sadaftube.app.data.auth.WatchNextMeta)? = null,
    private val commentClient: io.sadaftube.app.data.auth.InnerTubeCommentClient? = null,
    private val isSignedIn: () -> Boolean = { false },
    private val onReportWatchStart: (suspend (String) -> io.sadaftube.app.data.auth.PlaybackTrackingInfo?)? = null,
    private val onReportWatchProgress: (suspend (io.sadaftube.app.data.auth.PlaybackTrackingInfo, Long, Long, Boolean) -> Unit)? = null,
    private val onResetNetworkState: (() -> Unit)? = null,
    private val onRotateNetworkFamily: (() -> String)? = null
) {
    private var commentToolkit: io.sadaftube.app.data.auth.CommentToolkit? = null
    private var activeWatchTracking: io.sadaftube.app.data.auth.PlaybackTrackingInfo? = null
    private var watchTrackingVideoId: String? = null
    private var lastWatchtimePingPosSec: Long = -1L
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val dashDataSourceFactory = OkHttpDataSource.Factory(
        YouTubePlaybackHttp.buildClient(okHttpClient, rangeParameterEnabled = true, rnParameterEnabled = true)
    ).setUserAgent(OkHttpDownloader.USER_AGENT)

    private val okHttpDataSourceFactory = OkHttpDataSource.Factory(
        YouTubePlaybackHttp.buildClient(okHttpClient, rangeParameterEnabled = false, rnParameterEnabled = true)
    ).setUserAgent(OkHttpDownloader.USER_AGENT)

    private val hlsDataSourceFactory = OkHttpDataSource.Factory(
        YouTubePlaybackHttp.buildClient(okHttpClient, rangeParameterEnabled = false, rnParameterEnabled = false)
    ).setUserAgent(OkHttpDownloader.USER_AGENT)

    private val defaultDataSourceFactory = DefaultDataSource.Factory(appContext, okHttpDataSourceFactory)
    private val failedUrls = mutableSetOf<String>()
    private var autoRefreshedVideoId: String? = null
    private var familyVideoId: String? = null
    private var familyAttempts = 0

    private val fastLoadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            /* minBufferMs = */ 15_000,
            /* maxBufferMs = */ 50_000,
            /* bufferForPlaybackMs = */ 1_000,
            /* bufferForPlaybackAfterRebufferMs = */ 2_500
        )
        .build()

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(appContext)
        .setMediaSourceFactory(DefaultMediaSourceFactory(defaultDataSourceFactory))
        .setLoadControl(fastLoadControl)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    private val sponsorBlockHandler = SponsorBlockHandler()

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    // Dedicated playback position & buffer flows so only MiniPlayerBar/seekbar observe ticks (zero root recomposition storm)
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _bufferedPositionMs = MutableStateFlow(0L)
    val bufferedPositionMs: StateFlow<Long> = _bufferedPositionMs.asStateFlow()

    private var loadJob: Job? = null
    private var commentsJob: Job? = null
    private var progressJob: Job? = null
    private var skipToastJob: Job? = null
    private var currentSettings: AppSettings = AppSettings()

    init {
        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onTracksChanged(tracks: Tracks) {
                val found = mutableListOf<SubtitleTrackOption>()
                var activeId: String? = null
                tracks.groups.forEachIndexed { gIdx, group ->
                    if (group.type == C.TRACK_TYPE_TEXT) {
                        for (tIdx in 0 until group.length) {
                            if (!group.isTrackSupported(tIdx)) continue
                            val fmt = group.getTrackFormat(tIdx)
                            val langCode = fmt.language
                            val langDisplay = langCode?.takeIf { it.isNotBlank() && it != "und" }?.let { code ->
                                runCatching { Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()) }
                                    .getOrNull()?.takeIf { it.isNotBlank() } ?: code.uppercase()
                            }
                            val label = fmt.label?.takeIf { it.isNotBlank() }
                                ?: langDisplay
                                ?: "Track ${found.size + 1}"
                            val optId = "${gIdx}_$tIdx"
                            found.add(
                                SubtitleTrackOption(
                                    id = optId,
                                    label = label,
                                    language = langCode,
                                    groupIndex = gIdx,
                                    trackIndex = tIdx
                                )
                            )
                            if (group.isTrackSelected(tIdx)) {
                                activeId = optId
                            }
                        }
                    }
                }
                _uiState.update {
                    it.copy(
                        subtitleTracks = found,
                        selectedSubtitleId = activeId,
                        ccEnabled = activeId != null && !exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
                    )
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    flushFinalWatchProgress()
                    val state = _uiState.value
                    if (state.loopVideo) {
                        exoPlayer.seekTo(0L)
                        exoPlayer.playWhenReady = true
                        return
                    }
                    if (state.hasNextInQueue) {
                        playQueueIndex(state.queueIndex + 1)
                        return
                    } else if (currentSettings.autoplayNext) {
                        val nextRel = state.relatedVideos.firstOrNull()
                            ?: state.streamDetails?.relatedVideos?.firstOrNull()
                        nextRel?.let { playVideo(it, keepQueue = false) }
                        return
                    }
                }
                val dur = exoPlayer.duration.coerceAtLeast(0L)
                _uiState.update {
                    it.copy(
                        isBuffering = playbackState == Player.STATE_BUFFERING,
                        durationMs = if (dur > 0L) dur else it.durationMs
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val activeVideoId = _uiState.value.currentVideo?.id ?: return
                val playerMediaId = exoPlayer.currentMediaItem?.mediaId
                // Ignore stale errors emitted by an old MediaSource after the user already tapped a new video
                if (_uiState.value.isLoading || (playerMediaId != null && playerMediaId != activeVideoId)) {
                    return
                }
                val details = _uiState.value.streamDetails
                val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
                if (details != null) {
                    // 1. Immediately try already-extracted progressive muxed or HLS streams before full re-extraction
                    _uiState.value.selectedQuality?.let { failedUrls.add(it.url) }
                    val next = details.muxedStreams
                        .sortedByDescending { it.height }
                        .firstOrNull { it.url !in failedUrls }
                    if (next != null) {
                        failedUrls.add(next.url)
                        _uiState.update { it.copy(selectedQuality = next, errorMessage = null) }
                        prepareStreamOption(details, next, resumePos)
                        return
                    }
                    if (!details.hlsUrl.isNullOrBlank() && details.hlsUrl !in failedUrls) {
                        failedUrls.add(details.hlsUrl)
                        _uiState.update { it.copy(errorMessage = null) }
                        val hlsItem = buildMediaItem(Uri.parse(details.hlsUrl), details.video)
                        exoPlayer.setMediaSource(YouTubePlaybackHttp.createHlsMediaSource(hlsItem, hlsDataSourceFactory), resumePos)
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = true
                        return
                    }
                    // 2. Network-level failures: rotate address family / flush connection pool at most once
                    if (onRotateNetworkFamily != null && error.errorCode in 2000..2999) {
                        if (familyVideoId != details.video.id) {
                            familyVideoId = details.video.id
                            familyAttempts = 0
                        }
                        if (familyAttempts < 1) {
                            familyAttempts++
                            autoRefreshedVideoId = details.video.id
                            val reason = io.sadaftube.app.data.network.NetDiag.lastFailure ?: error.errorCodeName
                            val label = onRotateNetworkFamily.invoke()
                            android.widget.Toast.makeText(
                                appContext,
                                "Network: $reason\nTrying $label",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                            retryCurrent()
                            return
                        }
                    }
                    if (autoRefreshedVideoId != details.video.id) {
                        autoRefreshedVideoId = details.video.id
                        retryCurrent()
                        return
                    }
                }
                io.sadaftube.app.data.network.NetDiag.lastFailure?.let { d ->
                    android.widget.Toast.makeText(appContext, "Network: $d", android.widget.Toast.LENGTH_LONG).show()
                }
                val http = generateSequence(error.cause) { it.cause }
                    .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
                    .firstOrNull()?.responseCode
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isBuffering = false,
                        errorMessage = (error.localizedMessage ?: "Playback error") +
                            (http?.let { c -> " (HTTP $c)" } ?: "") +
                            (io.sadaftube.app.data.network.NetDiag.lastFailure?.let { d -> "\n$d" } ?: "")
                    )
                }
            }
        })

        progressJob = scope.launch {
            var initialStallTicks = 0
            while (isActive) {
                if (exoPlayer.isPlaying) {
                    initialStallTicks = 0
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val buf = exoPlayer.bufferedPosition.coerceAtLeast(pos)
                    _positionMs.value = pos
                    _bufferedPositionMs.value = buf
                    val dur = exoPlayer.duration.coerceAtLeast(0L)
                    if (dur > 0L && _uiState.value.durationMs != dur) {
                        _uiState.update { it.copy(durationMs = dur) }
                    }

                    // SponsorBlock auto-skip check (only when segments exist)
                    if (currentSettings.sponsorBlockEnabled && _uiState.value.sponsorSegments.isNotEmpty()) {
                        val skipAction = sponsorBlockHandler.checkPosition(pos)
                        if (skipAction != null) {
                            exoPlayer.seekTo(skipAction.toPositionMs)
                            _positionMs.value = skipAction.toPositionMs
                            showSkipToast(skipAction.segment.category)
                        }
                    }

                    // Sync watch history & progress to signed-in YouTube account (skipped in Guest/Incognito/offline)
                    val curState = _uiState.value
                    val curVid = curState.currentVideo
                    if (curVid != null && !curState.isOfflinePlayback && !currentSettings.incognitoMode && isSignedIn()) {
                        if (watchTrackingVideoId != curVid.id && onReportWatchStart != null) {
                            watchTrackingVideoId = curVid.id
                            activeWatchTracking = null
                            lastWatchtimePingPosSec = -1L
                            val vidId = curVid.id
                            launch(Dispatchers.IO) {
                                val info = runCatching { onReportWatchStart.invoke(vidId) }.getOrNull()
                                if (info != null && watchTrackingVideoId == vidId) {
                                    activeWatchTracking = info
                                }
                            }
                        } else {
                            val tracking = activeWatchTracking
                            val posSec = pos / 1000L
                            if (tracking != null && tracking.videoId == curVid.id && onReportWatchProgress != null &&
                                posSec >= 10L && (lastWatchtimePingPosSec < 0L || kotlin.math.abs(posSec - lastWatchtimePingPosSec) >= 25L)
                            ) {
                                lastWatchtimePingPosSec = posSec
                                val durSec = (dur / 1000L).coerceAtLeast(curVid.durationSeconds.coerceAtLeast(0L))
                                launch(Dispatchers.IO) {
                                    runCatching { onReportWatchProgress.invoke(tracking, posSec, durSec, false) }
                                }
                            }
                        }
                    }
                    delay(250L)
                } else {
                    val st = _uiState.value
                    val stuckAtStart = !st.isOfflinePlayback &&
                        st.streamDetails != null &&
                        st.errorMessage == null &&
                        exoPlayer.playWhenReady &&
                        exoPlayer.playbackState == Player.STATE_BUFFERING &&
                        exoPlayer.currentPosition <= 0L
                    if (stuckAtStart) {
                        initialStallTicks++
                        if (initialStallTicks >= 16) {
                            initialStallTicks = 0
                            handleInitialBufferingStall()
                        }
                    } else {
                        initialStallTicks = 0
                    }
                    delay(1000L)
                }
            }
        }
    }

    private fun handleInitialBufferingStall() {
        val details = _uiState.value.streamDetails ?: return
        _uiState.value.selectedQuality?.let { failedUrls.add(it.url) }
        val nextMuxed = details.muxedStreams
            .sortedByDescending { it.height }
            .firstOrNull { it.url !in failedUrls }
        if (nextMuxed != null) {
            failedUrls.add(nextMuxed.url)
            _uiState.update { it.copy(selectedQuality = nextMuxed, errorMessage = null) }
            prepareStreamOption(details, nextMuxed, 0L)
            return
        }
        if (!details.hlsUrl.isNullOrBlank() && details.hlsUrl !in failedUrls) {
            failedUrls.add(details.hlsUrl)
            _uiState.update { it.copy(errorMessage = null) }
            val hlsItem = buildMediaItem(Uri.parse(details.hlsUrl), details.video)
            exoPlayer.setMediaSource(YouTubePlaybackHttp.createHlsMediaSource(hlsItem, hlsDataSourceFactory), 0L)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            return
        }
        exoPlayer.stop()
        _uiState.update {
            it.copy(
                isLoading = false,
                isBuffering = false,
                errorMessage = "Stream connection timed out" +
                    (io.sadaftube.app.data.network.NetDiag.lastFailure?.let { d -> "\n$d" } ?: "")
            )
        }
    }

    fun updateSettings(settings: AppSettings) {
        val oldOriginalLock = currentSettings.originalAudioLock
        currentSettings = settings
        sponsorBlockHandler.updateCategories(
            if (settings.sponsorBlockEnabled) settings.sponsorBlockCategories else emptySet()
        )
        _uiState.update { it.copy(originalAudioLocked = settings.originalAudioLock) }
        if (_uiState.value.currentVideo == null) {
            setPlaybackSpeed(settings.defaultPlaybackSpeed)
        } else if (oldOriginalLock != settings.originalAudioLock && _uiState.value.streamDetails != null) {
            // Re-apply stream with updated audio track lock
            val details = _uiState.value.streamDetails!!
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val currentQ = _uiState.value.selectedQuality
            if (_uiState.value.audioOnlyMode || currentQ == null) {
                startBestStream(details, audioOnly = _uiState.value.audioOnlyMode, seekPositionMs = pos)
            } else {
                prepareStreamOption(details, currentQ, pos)
            }
        }
    }

    private suspend fun populateRelatedLikesOnce(items: List<VideoItem>) {
        if (!currentSettings.showDislikes || currentSettings.incognitoMode || items.isEmpty()) return
        val existingLikes = _uiState.value.relatedLikes
        val targets = items.take(12).filter { it.id !in existingLikes }
        if (targets.isEmpty()) return
        val map = coroutineScope {
            targets.map { rv ->
                async(Dispatchers.IO) {
                    val r = dislikeClient.getDislikes(rv.id)
                    if (r != null && r.likes >= 0) rv.id to r.likes else null
                }
            }.awaitAll().filterNotNull().toMap()
        }
        if (map.isNotEmpty()) {
            _uiState.update { it.copy(relatedLikes = it.relatedLikes + map) }
        }
    }

    private suspend fun ensureRelatedVideosLoaded(video: VideoItem, existing: List<VideoItem>) {
        if (existing.isNotEmpty()) {
            _uiState.update { it.copy(relatedVideos = existing, relatedLoading = false) }
            populateRelatedLikesOnce(existing)
            return
        }
        _uiState.update { state ->
            if (state.currentVideo?.id == video.id) state.copy(relatedLoading = true) else state
        }
        val meta = runCatching { watchNextMetaFallback?.invoke(video.id) }.getOrNull()
        val fromWatchNext = (meta?.relatedVideos ?: runCatching { watchNextFallback?.invoke(video.id) }.getOrNull())
            .orEmpty()
            .filter { it.id != video.id }

        val resolvedList = if (fromWatchNext.isNotEmpty()) {
            fromWatchNext
        } else {
            val query = video.channelName.ifBlank { video.title }.takeIf { it.isNotBlank() }
            if (query != null) {
                extractorService.search(query, musicOnly = false)
                    .getOrNull()?.videos?.filter { it.id != video.id }.orEmpty()
            } else emptyList()
        }

        var syncChannelId = ""
        var syncChannelName = ""
        var syncChannelAvatar: String? = null
        var syncSubCount = -1L
        val remoteSubscribed = if (isSignedIn()) meta?.isSubscribed else null

        _uiState.update { state ->
            if (state.currentVideo?.id != video.id) return@update state
            val metaDate = meta?.publishDate?.takeIf { it.isNotBlank() } ?: meta?.relativeDate.orEmpty()
            val resolvedChId = state.currentVideo.channelId.ifBlank { meta?.channelId.orEmpty() }
            val resolvedChUrl = state.currentVideo.channelUrl.ifBlank {
                if (resolvedChId.isNotBlank()) "https://www.youtube.com/channel/$resolvedChId" else ""
            }
            val enrichedVideo = state.currentVideo.copy(
                channelId = resolvedChId,
                channelUrl = resolvedChUrl,
                channelAvatarUrl = state.currentVideo.channelAvatarUrl?.takeIf { it.isNotBlank() } ?: meta?.channelAvatarUrl,
                uploadDate = state.currentVideo.uploadDate.ifBlank { metaDate }
            )
            val resolvedSubCount = (state.streamDetails?.subscriberCount ?: -1L).takeIf { it >= 0 } ?: (meta?.subscriberCount ?: -1L)
            syncChannelId = enrichedVideo.channelId
            syncChannelName = enrichedVideo.channelName
            syncChannelAvatar = enrichedVideo.channelAvatarUrl
            syncSubCount = resolvedSubCount
            val enrichedDetails = state.streamDetails?.let { det ->
                det.copy(
                    video = enrichedVideo,
                    likeCount = if (det.likeCount >= 0) det.likeCount else (meta?.likeCount ?: -1L),
                    subscriberCount = resolvedSubCount
                )
            }
            state.copy(
                currentVideo = enrichedVideo,
                streamDetails = enrichedDetails,
                relatedVideos = if (state.relatedVideos.isEmpty()) resolvedList else state.relatedVideos,
                relatedLoading = false,
                isSubscribedFromAccount = state.isSubscribedFromAccount ?: remoteSubscribed
            )
        }
        if (remoteSubscribed != null && syncChannelId.isNotBlank()) {
            runCatching {
                if (remoteSubscribed) {
                    libraryRepository.subscribe(
                        io.sadaftube.app.domain.model.ChannelItem(
                            id = syncChannelId,
                            name = syncChannelName.ifBlank { syncChannelId },
                            url = "https://www.youtube.com/channel/$syncChannelId",
                            avatarUrl = syncChannelAvatar,
                            subscriberCount = syncSubCount
                        )
                    )
                } else {
                    libraryRepository.unsubscribe(syncChannelId)
                }
            }
        }
        if (resolvedList.isNotEmpty()) {
            populateRelatedLikesOnce(resolvedList)
        }
    }

    fun playPlaylist(
        title: String,
        videos: List<VideoItem>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        audioOnly: Boolean = false
    ) {
        if (videos.isEmpty()) return
        val ordered = if (shuffle) {
            val safeIdx = startIndex.coerceIn(videos.indices)
            if (startIndex > 0) {
                val first = videos[safeIdx]
                listOf(first) + (videos.filterIndexed { i, _ -> i != safeIdx }.shuffled())
            } else {
                videos.shuffled()
            }
        } else {
            videos
        }
        val targetIndex = if (shuffle) 0 else startIndex.coerceIn(ordered.indices)
        _uiState.update {
            it.copy(
                queueTitle = title.ifBlank { "Playlist" },
                queueVideos = ordered,
                queueIndex = targetIndex
            )
        }
        playVideo(
            video = ordered[targetIndex],
            audioOnly = audioOnly,
            expand = true,
            keepQueue = true
        )
    }

    fun playQueueIndex(index: Int) {
        val state = _uiState.value
        val target = state.queueVideos.getOrNull(index) ?: return
        _uiState.update { it.copy(queueIndex = index) }
        playVideo(
            video = target,
            audioOnly = state.audioOnlyMode,
            expand = state.isExpanded,
            keepQueue = true
        )
    }

    fun playNext() {
        val state = _uiState.value
        if (state.hasNextInQueue) {
            playQueueIndex(state.queueIndex + 1)
        } else {
            val nextRel = state.relatedVideos.firstOrNull()
                ?: state.streamDetails?.relatedVideos?.firstOrNull()
            if (nextRel != null) {
                playVideo(nextRel, audioOnly = state.audioOnlyMode, expand = state.isExpanded, keepQueue = false)
            }
        }
    }

    fun playPrevious() {
        val state = _uiState.value
        if (exoPlayer.currentPosition > 4_000L) {
            seekTo(0L)
        } else if (state.hasPreviousInQueue) {
            playQueueIndex(state.queueIndex - 1)
        } else {
            seekTo(0L)
        }
    }

    fun enqueueNext(video: VideoItem) {
        val state = _uiState.value
        if (state.currentVideo == null) {
            playVideo(video)
            return
        }
        val baseQueue = if (state.queueVideos.isEmpty()) {
            listOf(state.currentVideo)
        } else {
            state.queueVideos
        }
        val currentIdx = if (state.queueIndex in baseQueue.indices) state.queueIndex else 0
        val mutable = baseQueue.toMutableList()
        val insertAt = (currentIdx + 1).coerceAtMost(mutable.size)
        mutable.add(insertAt, video)
        _uiState.update {
            it.copy(
                queueTitle = it.queueTitle ?: "Queue",
                queueVideos = mutable,
                queueIndex = currentIdx
            )
        }
    }

    fun clearQueue() {
        _uiState.update {
            it.copy(queueTitle = null, queueVideos = emptyList(), queueIndex = -1)
        }
    }

    fun playVideo(
        video: VideoItem,
        audioOnly: Boolean = false,
        expand: Boolean = true,
        keepQueue: Boolean = false
    ) {
        loadJob?.cancel()
        commentsJob?.cancel()
        flushFinalWatchProgress()
        // Immediately stop any previous MediaSource so stale errors never trigger WebPlayer fallback on the new video
        exoPlayer.playWhenReady = false
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        commentToolkit = null
        autoRefreshedVideoId = null
        familyVideoId = video.id
        familyAttempts = 0
        watchTrackingVideoId = null
        activeWatchTracking = null
        lastWatchtimePingPosSec = -1L
        sponsorBlockHandler.clear()
        _positionMs.value = 0L
        _bufferedPositionMs.value = 0L
        _uiState.update { prev ->
            val updatedQueueIndex = if (keepQueue && prev.queueVideos.isNotEmpty()) {
                val idx = prev.queueVideos.getOrNull(prev.queueIndex)?.takeIf { it.id == video.id }?.let { prev.queueIndex }
                    ?: prev.queueVideos.indexOfFirst { it.id == video.id }
                if (idx >= 0) idx else prev.queueIndex
            } else -1
            prev.copy(
                currentVideo = video,
                streamDetails = null,
                relatedVideos = emptyList(),
                relatedLoading = true,
                queueTitle = if (keepQueue) prev.queueTitle else null,
                queueVideos = if (keepQueue) prev.queueVideos else emptyList(),
                queueIndex = updatedQueueIndex,
                relatedLikes = emptyMap(),
                selectedQuality = null,
                audioOnlyMode = audioOnly,
                subtitleTracks = emptyList(),
                ccEnabled = false,
                selectedSubtitleId = null,
                dislikeCount = -1L,
                rydLikes = -1L,
                comments = emptyList(),
                commentsNextPage = null,
                commentsLoading = false,
                commentsLoaded = false,
                commentsDisabled = false,
                commentsError = false,
                replies = emptyMap(),
                repliesNext = emptyMap(),
                expandedReplies = emptySet(),
                repliesLoading = emptySet(),
                likedComments = emptySet(),
                likeableComments = emptySet(),
                canComment = false,
                commentPosting = false,
                commentPostResult = null,
                sponsorSegments = emptyList(),
                lastSkippedCategory = null,
                isOfflinePlayback = false,
                isLoading = true,
                isBuffering = false,
                isPlaying = false,
                isExpanded = expand,
                errorMessage = null,
                durationMs = (video.durationSeconds.coerceAtLeast(0L)) * 1000L,
                isSubscribedFromAccount = null
            )
        }

        loadJob = scope.launch {
            launch(Dispatchers.IO) {
                libraryRepository.recordWatch(video, incognitoMode = currentSettings.incognitoMode)
            }

            if (currentSettings.sponsorBlockEnabled && !video.isLive) {
                launch(Dispatchers.IO) {
                    val segs = sponsorBlockClient.getSegments(video.id, currentSettings.sponsorBlockCategories)
                    sponsorBlockHandler.setSegments(segs, currentSettings.sponsorBlockCategories)
                    _uiState.update { it.copy(sponsorSegments = segs) }
                }
            }

            if (currentSettings.showDislikes) {
                launch(Dispatchers.IO) {
                    val ryd = dislikeClient.getDislikes(video.id)
                    if (ryd != null) {
                        _uiState.update {
                            it.copy(
                                dislikeCount = if (ryd.dislikes >= 0) ryd.dislikes else it.dislikeCount,
                                rydLikes = ryd.likes
                            )
                        }
                    }
                }
            }

            // Start fetching WatchNext recommendations IN PARALLEL with stream extraction so Up Next renders fast too!
            launch(Dispatchers.IO) {
                ensureRelatedVideosLoaded(video, emptyList())
            }

            val result = extractorService.getVideoDetails(video.id)
            result.onSuccess { details ->
                val cur = _uiState.value.currentVideo
                val mergedVideo = details.video.copy(
                    channelId = details.video.channelId.ifBlank { cur?.channelId.orEmpty() },
                    channelUrl = details.video.channelUrl.ifBlank { cur?.channelUrl.orEmpty() },
                    channelAvatarUrl = details.video.channelAvatarUrl ?: cur?.channelAvatarUrl,
                    uploadDate = details.video.uploadDate.ifBlank { cur?.uploadDate.orEmpty() }
                )
                val mergedDetails = details.copy(video = mergedVideo)
                _uiState.update {
                    it.copy(
                        currentVideo = mergedVideo,
                        streamDetails = mergedDetails,
                        relatedVideos = details.relatedVideos.ifEmpty { it.relatedVideos },
                        isLoading = false,
                        errorMessage = null
                    )
                }
                launch(Dispatchers.IO) {
                    libraryRepository.recordWatch(mergedVideo, incognitoMode = currentSettings.incognitoMode)
                }
                startBestStream(mergedDetails, audioOnly = audioOnly, seekPositionMs = 0L)
                // Prefetch the next track in active playlist queue in the background for zero-wait transitions
                val nextQueueItem = _uiState.value.let { st ->
                    if (st.hasNextInQueue) st.queueVideos.getOrNull(st.queueIndex + 1) else null
                }
                if (nextQueueItem != null) {
                    launch(Dispatchers.IO) {
                        delay(2500L)
                        runCatching { extractorService.prefetchVideo(nextQueueItem.id) }
                    }
                }
            }.onFailure { err ->
                if (onRotateNetworkFamily != null && familyAttempts < 1) {
                    familyAttempts++
                    val label = onRotateNetworkFamily.invoke()
                    android.widget.Toast.makeText(
                        appContext,
                        "Retrying with $label",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                    retryCurrent()
                    return@onFailure
                }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.localizedMessage ?: "Failed to extract video"
                    )
                }
            }
        }
    }

    fun loadComments() {
        val video = _uiState.value.currentVideo ?: return
        val now = _uiState.value
        if (now.commentsLoading || (now.commentsLoaded && !now.commentsError)) return
        commentsJob?.cancel()
        _uiState.update { it.copy(commentsLoading = true, commentsError = false) }
        commentsJob = scope.launch {
            extractorService.getComments(video.id)
                .onSuccess { page ->
                    _uiState.update { s ->
                        if (s.currentVideo?.id != video.id) s else s.copy(
                            comments = page.comments,
                            commentsNextPage = page.nextPage,
                            commentsDisabled = page.disabled,
                            commentsLoading = false,
                            commentsLoaded = true
                        )
                    }
                    loadCommentToolkit(video.id)
                }
                .onFailure {
                    _uiState.update { s ->
                        if (s.currentVideo?.id != video.id) s else s.copy(
                            commentsLoading = false,
                            commentsLoaded = true,
                            commentsError = true
                        )
                    }
                }
        }
    }

    private fun loadCommentToolkit(videoId: String) {
        val client = commentClient ?: return
        if (!isSignedIn()) return
        scope.launch {
            client.loadToolkit(videoId).onSuccess { kit ->
                commentToolkit = kit
                _uiState.update { s ->
                    if (s.currentVideo?.id != videoId) s else s.copy(
                        canComment = kit.createParams != null,
                        likeableComments = kit.likeActions.keys
                    )
                }
            }
        }
    }

    fun toggleReplies(comment: CommentItem) {
        val id = comment.id
        val state = _uiState.value
        if (id in state.expandedReplies) {
            _uiState.update { it.copy(expandedReplies = it.expandedReplies - id) }
            return
        }
        _uiState.update { it.copy(expandedReplies = it.expandedReplies + id) }
        if (state.replies.containsKey(id)) return
        val page = comment.repliesPage ?: return
        fetchReplies(id, page)
    }

    fun loadMoreReplies(commentId: String) {
        val page = _uiState.value.repliesNext[commentId] ?: return
        fetchReplies(commentId, page)
    }

    private fun fetchReplies(commentId: String, page: Page) {
        val video = _uiState.value.currentVideo ?: return
        if (commentId in _uiState.value.repliesLoading) return
        _uiState.update { it.copy(repliesLoading = it.repliesLoading + commentId) }
        scope.launch {
            extractorService.getMoreComments(video.id, page)
                .onSuccess { more ->
                    _uiState.update { s ->
                        if (s.currentVideo?.id != video.id) s else s.copy(
                            replies = s.replies + (commentId to (s.replies[commentId].orEmpty() + more.comments)),
                            repliesNext = if (more.nextPage != null) s.repliesNext + (commentId to more.nextPage)
                                else s.repliesNext - commentId,
                            repliesLoading = s.repliesLoading - commentId
                        )
                    }
                }
                .onFailure {
                    _uiState.update { s -> s.copy(repliesLoading = s.repliesLoading - commentId) }
                }
        }
    }

    fun toggleCommentLike(commentId: String) {
        val action = commentToolkit?.likeActions?.get(commentId) ?: return
        val client = commentClient ?: return
        val wasLiked = commentId in _uiState.value.likedComments
        if (wasLiked) {
            // un-liking needs a different token we do not have; keep the UI honest
            return
        }
        _uiState.update { it.copy(likedComments = it.likedComments + commentId) }
        scope.launch {
            client.performAction(action).onFailure {
                _uiState.update { s -> s.copy(likedComments = s.likedComments - commentId) }
            }
        }
    }

    fun postComment(text: String) {
        val params = commentToolkit?.createParams ?: return
        val client = commentClient ?: return
        val body = text.trim()
        if (body.isEmpty() || _uiState.value.commentPosting) return
        _uiState.update { it.copy(commentPosting = true, commentPostResult = null) }
        scope.launch {
            val ok = client.postComment(params, body).isSuccess
            _uiState.update { it.copy(commentPosting = false, commentPostResult = ok) }
            if (ok) {
                // reload so the new comment shows up on top
                _uiState.update { it.copy(commentsLoaded = false, comments = emptyList()) }
                loadComments()
            }
        }
    }

    fun clearCommentPostResult() {
        _uiState.update { it.copy(commentPostResult = null) }
    }

    fun loadMoreComments() {
        val video = _uiState.value.currentVideo ?: return
        val page = _uiState.value.commentsNextPage ?: return
        if (_uiState.value.commentsLoading) return
        _uiState.update { it.copy(commentsLoading = true) }
        commentsJob = scope.launch {
            extractorService.getMoreComments(video.id, page)
                .onSuccess { more ->
                    _uiState.update { s ->
                        if (s.currentVideo?.id != video.id) s else s.copy(
                            comments = s.comments + more.comments,
                            commentsNextPage = more.nextPage,
                            commentsLoading = false
                        )
                    }
                }
                .onFailure {
                    _uiState.update { s ->
                        if (s.currentVideo?.id != video.id) s else s.copy(commentsLoading = false, commentsNextPage = null)
                    }
                }
        }
    }

    fun playLocalFile(video: VideoItem, filePath: String, audioOnly: Boolean) {
        loadJob?.cancel()
        sponsorBlockHandler.clear()
        val file = File(filePath)
        if (!file.exists()) {
            _uiState.update { it.copy(errorMessage = "Downloaded file not found") }
            return
        }
        _positionMs.value = 0L
        _uiState.update {
            it.copy(
                currentVideo = video,
                streamDetails = null,
                relatedVideos = emptyList(),
                selectedQuality = null,
                audioOnlyMode = audioOnly,
                isOfflinePlayback = true,
                isLoading = false,
                isExpanded = true,
                errorMessage = null
            )
        }
        val mediaItem = buildMediaItem(Uri.fromFile(file), video)
        val source = ProgressiveMediaSource.Factory(defaultDataSourceFactory).createMediaSource(mediaItem)
        exoPlayer.setMediaSource(source, 0L)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    fun retryCurrent() {
        val current = _uiState.value.currentVideo ?: return
        val resumePos = exoPlayer.currentPosition.coerceAtLeast(_positionMs.value)
        loadJob?.cancel()
        onResetNetworkState?.invoke()
        extractorService.clearCache()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        loadJob = scope.launch {
            // Closing idle TLS sockets can send close_notify over the network; never run on Main thread
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                runCatching { okHttpClient.connectionPool.evictAll() }
            }
            extractorService.getVideoDetails(current.id, forceRefresh = true)
                .onSuccess { details ->
                    _uiState.update {
                        it.copy(
                            currentVideo = details.video,
                            streamDetails = details,
                            relatedVideos = details.relatedVideos.ifEmpty { it.relatedVideos },
                            isLoading = false
                        )
                    }
                    startBestStream(details, audioOnly = _uiState.value.audioOnlyMode, seekPositionMs = resumePos)
                    launch(Dispatchers.IO) {
                        ensureRelatedVideosLoaded(details.video, details.relatedVideos)
                    }
                }
                .onFailure { err ->
                    if (onRotateNetworkFamily != null && familyAttempts < 1) {
                        familyAttempts++
                        val label = onRotateNetworkFamily.invoke()
                        android.widget.Toast.makeText(
                            appContext,
                            "Retrying with $label",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                        retryCurrent()
                        return@onFailure
                    }
                    _uiState.update { it.copy(isLoading = false, errorMessage = err.localizedMessage ?: "Retry failed") }
                    launch(Dispatchers.IO) {
                        ensureRelatedVideosLoaded(current, _uiState.value.relatedVideos)
                    }
                }
        }
    }

    fun selectQuality(option: StreamOption?) {
        val details = _uiState.value.streamDetails ?: return
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        if (option == null) {
            _uiState.update { it.copy(audioOnlyMode = true, selectedQuality = null) }
            startBestStream(details, audioOnly = true, seekPositionMs = pos)
        } else {
            _uiState.update { it.copy(audioOnlyMode = false, selectedQuality = option) }
            prepareStreamOption(details, option, pos)
        }
    }

    fun undoSponsorSkip() {
        val prevPos = sponsorBlockHandler.undoLastSkip() ?: return
        skipToastJob?.cancel()
        _uiState.update { it.copy(lastSkippedCategory = null) }
        seekTo(prevPos)
    }

    private fun showSkipToast(category: String) {
        skipToastJob?.cancel()
        _uiState.update { it.copy(lastSkippedCategory = category) }
        skipToastJob = scope.launch {
            delay(4500L)
            _uiState.update { it.copy(lastSkippedCategory = null) }
        }
    }

    private fun buildMediaItem(uri: Uri, video: VideoItem): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(video.title)
            .setArtist(video.channelName)
            .setArtworkUri(Uri.parse(video.thumbnailUrl))
            .build()
        return MediaItem.Builder()
            .setUri(uri)
            .setMediaId(video.id)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun startBestStream(details: VideoStreamDetails, audioOnly: Boolean, seekPositionMs: Long) {
        failedUrls.clear()
        val preferOriginal = currentSettings.originalAudioLock
        if (audioOnly) {
            val audio = details.bestAudioStream(preferOriginal)
            if (audio != null) {
                val mediaSource = YouTubePlaybackHttp.createStreamMediaSource(
                    option = audio,
                    mediaItem = buildMediaItem(Uri.parse(audio.url), details.video),
                    dashDataSourceFactory = dashDataSourceFactory,
                    progressiveDataSourceFactory = okHttpDataSourceFactory
                )
                exoPlayer.setMediaSource(mediaSource, seekPositionMs)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
                return
            }
        }

        if (details.video.isLive && !details.hlsUrl.isNullOrBlank()) {
            val hlsItem = buildMediaItem(Uri.parse(details.hlsUrl), details.video)
            exoPlayer.setMediaSource(YouTubePlaybackHttp.createHlsMediaSource(hlsItem, hlsDataSourceFactory))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            return
        }

        val options = details.qualityOptions()
        val chosen = options.firstOrNull { it.height <= currentSettings.defaultQualityHeight } ?: options.lastOrNull()
        if (chosen != null) {
            _uiState.update { it.copy(selectedQuality = chosen) }
            prepareStreamOption(details, chosen, seekPositionMs)
        } else if (!details.hlsUrl.isNullOrBlank()) {
            val hlsItem = buildMediaItem(Uri.parse(details.hlsUrl), details.video)
            exoPlayer.setMediaSource(YouTubePlaybackHttp.createHlsMediaSource(hlsItem, hlsDataSourceFactory), seekPositionMs)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } else {
            _uiState.update { it.copy(errorMessage = "No playable streams found") }
        }
    }

    private fun prepareStreamOption(details: VideoStreamDetails, option: StreamOption, seekPositionMs: Long) {
        val videoItem = buildMediaItem(Uri.parse(option.url), details.video)
        if (option.mimeType.equals("application/x-mpegURL", ignoreCase = true)) {
            exoPlayer.setMediaSource(
                YouTubePlaybackHttp.createHlsMediaSource(videoItem, hlsDataSourceFactory),
                seekPositionMs
            )
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            return
        }
        val videoSource = YouTubePlaybackHttp.createStreamMediaSource(
            option = option,
            mediaItem = videoItem,
            dashDataSourceFactory = dashDataSourceFactory,
            progressiveDataSourceFactory = okHttpDataSourceFactory
        )
        if (option.isVideoOnly) {
            val audio = details.bestAudioStream(currentSettings.originalAudioLock)
            if (audio != null) {
                val audioSource = YouTubePlaybackHttp.createStreamMediaSource(
                    option = audio,
                    mediaItem = buildMediaItem(Uri.parse(audio.url), details.video),
                    dashDataSourceFactory = dashDataSourceFactory,
                    progressiveDataSourceFactory = okHttpDataSourceFactory
                )
                val merged = MergingMediaSource(videoSource, audioSource)
                exoPlayer.setMediaSource(merged, seekPositionMs)
            } else {
                exoPlayer.setMediaSource(videoSource, seekPositionMs)
            }
        } else {
            exoPlayer.setMediaSource(videoSource, seekPositionMs)
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    private var sleepJob: Job? = null

    /** Pauses playback after [minutes]; 0 cancels the timer. */
    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _uiState.update { it.copy(sleepTimerEndMs = 0L) }
            return
        }
        val end = System.currentTimeMillis() + minutes * 60_000L
        _uiState.update { it.copy(sleepTimerEndMs = end) }
        sleepJob = scope.launch {
            delay(minutes * 60_000L)
            exoPlayer.pause()
            _uiState.update { it.copy(sleepTimerEndMs = 0L) }
        }
    }

    fun toggleLoopVideo() {
        _uiState.update { it.copy(loopVideo = !it.loopVideo) }
    }

    fun selectSubtitleTrack(option: SubtitleTrackOption?) {
        val paramsBuilder = exoPlayer.trackSelectionParameters.buildUpon()
        if (option == null) {
            paramsBuilder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            exoPlayer.trackSelectionParameters = paramsBuilder.build()
            _uiState.update { it.copy(ccEnabled = false, selectedSubtitleId = null) }
            return
        }
        val group = exoPlayer.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        paramsBuilder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
        exoPlayer.trackSelectionParameters = paramsBuilder.build()
        _uiState.update { it.copy(ccEnabled = true, selectedSubtitleId = option.id) }
    }

    fun toggleCaptions(): Boolean {
        val state = _uiState.value
        if (state.ccEnabled) {
            selectSubtitleTrack(null)
            return false
        }
        val preferred = state.subtitleTracks.firstOrNull {
            it.language?.startsWith(Locale.getDefault().language, ignoreCase = true) == true
        } ?: state.subtitleTracks.firstOrNull()
        return if (preferred != null) {
            selectSubtitleTrack(preferred)
            true
        } else {
            false
        }
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        exoPlayer.seekTo(clamped)
        _positionMs.value = clamped
    }

    fun seekBy(deltaMs: Long) {
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, exoPlayer.duration.coerceAtLeast(0L))
        seekTo(target)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        exoPlayer.playbackParameters = PlaybackParameters(clamped)
        _uiState.update { it.copy(playbackSpeed = clamped) }
    }

    fun expandPlayer() {
        _uiState.update { it.copy(isExpanded = true) }
    }

    fun minimizePlayer() {
        _uiState.update { it.copy(isExpanded = false, isFullscreen = false) }
    }

    fun toggleFullscreen() {
        _uiState.update { it.copy(isFullscreen = !it.isFullscreen) }
    }

    fun setFullscreen(enabled: Boolean) {
        _uiState.update { if (it.isFullscreen == enabled) it else it.copy(isFullscreen = enabled) }
    }

    fun setSubscribedState(subscribed: Boolean) {
        _uiState.update { it.copy(isSubscribedFromAccount = subscribed) }
    }

    private fun flushFinalWatchProgress() {
        val tracking = activeWatchTracking ?: return
        val report = onReportWatchProgress ?: return
        val curVid = _uiState.value.currentVideo
        if (_uiState.value.isOfflinePlayback || currentSettings.incognitoMode || !isSignedIn()) return
        val posSec = (exoPlayer.currentPosition.coerceAtLeast(0L) / 1000L)
        if (posSec < 2L) return
        val durSec = (exoPlayer.duration.coerceAtLeast(0L) / 1000L)
            .coerceAtLeast(curVid?.durationSeconds?.coerceAtLeast(0L) ?: 0L)
        activeWatchTracking = null
        scope.launch(Dispatchers.IO) {
            runCatching { report.invoke(tracking, posSec, durSec, true) }
        }
    }

    fun closePlayer() {
        flushFinalWatchProgress()
        loadJob?.cancel()
        commentsJob?.cancel()
        skipToastJob?.cancel()
        sponsorBlockHandler.clear()
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        _positionMs.value = 0L
        _bufferedPositionMs.value = 0L
        _uiState.value = PlayerUiState(originalAudioLocked = currentSettings.originalAudioLock)
    }

    /** Called when the app task is swiped away: stop playback and every in-flight load. */
    fun shutdown() {
        loadJob?.cancel()
        commentsJob?.cancel()
        progressJob?.cancel()
        skipToastJob?.cancel()
        sponsorBlockHandler.clear()
        exoPlayer.playWhenReady = false
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        okHttpClient.dispatcher.cancelAll()
        _positionMs.value = 0L
        _bufferedPositionMs.value = 0L
        _uiState.value = PlayerUiState(originalAudioLocked = currentSettings.originalAudioLock)
    }

    fun release() {
        progressJob?.cancel()
        loadJob?.cancel()
        skipToastJob?.cancel()
        exoPlayer.release()
    }
}
