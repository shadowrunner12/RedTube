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
import io.sadaftube.app.domain.model.StreamOption
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.domain.model.VideoStreamDetails
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File

data class PlayerUiState(
    val currentVideo: VideoItem? = null,
    val streamDetails: VideoStreamDetails? = null,
    val selectedQuality: StreamOption? = null,
    val audioOnlyMode: Boolean = false,
    val originalAudioLocked: Boolean = true,
    val dislikeCount: Long = -1L,
    val sponsorSegments: List<SponsorSegment> = emptyList(),
    val lastSkippedCategory: String? = null,
    val isOfflinePlayback: Boolean = false,
    val isLoading: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isExpanded: Boolean = false,
    val isFullscreen: Boolean = false,
    val errorMessage: String? = null,
    val relatedLikes: Map<String, Long> = emptyMap(),
    val sleepTimerEndMs: Long = 0L
)

@OptIn(UnstableApi::class)
class PlayerController(
    context: Context,
    okHttpClient: OkHttpClient,
    private val extractorService: YouTubeExtractorService,
    private val sponsorBlockClient: SponsorBlockClient,
    private val dislikeClient: ReturnYouTubeDislikeClient,
    private val libraryRepository: LibraryRepository
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** googlevideo URLs are bound to the client that produced them (`c=` param); send the matching User-Agent. */
    private val playbackHttpClient: OkHttpClient = okHttpClient.newBuilder()
        .addInterceptor { chain ->
            val req = chain.request()
            val client = req.url.queryParameter("c")
            val isGoogleVideo = req.url.host.endsWith("googlevideo.com")
            val ua = when {
                isGoogleVideo && client == "TVHTML5" ->
                    "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
                isGoogleVideo && client == "ANDROID_VR" ->
                    "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
                isGoogleVideo && client == "ANDROID" ->
                    "com.google.android.youtube/19.09.37 (Linux; U; Android 14) gzip"
                isGoogleVideo && client == "IOS" ->
                    "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
                isGoogleVideo && client == "WEB_SAFARI" ->
                    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.6 Safari/605.1.15"
                else -> null
            }
            val b = req.newBuilder()
            if (ua != null) b.header("User-Agent", ua)
            if (isGoogleVideo && (client == null || client.startsWith("WEB") || client == "MWEB" || client == "TVHTML5")) {
                b.header("Origin", "https://www.youtube.com")
                b.header("Referer", "https://www.youtube.com/")
            }
            chain.proceed(b.build())
        }
        .build()
    private val failedUrls = mutableSetOf<String>()

    private val okHttpDataSourceFactory = OkHttpDataSource.Factory(playbackHttpClient)
        .setUserAgent(OkHttpDownloader.USER_AGENT)
    private val defaultDataSourceFactory = DefaultDataSource.Factory(appContext, okHttpDataSourceFactory)

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(appContext)
        .setMediaSourceFactory(DefaultMediaSourceFactory(defaultDataSourceFactory))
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

    private var loadJob: Job? = null
    private var progressJob: Job? = null
    private var skipToastJob: Job? = null
    private var currentSettings: AppSettings = AppSettings()

    init {
        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && currentSettings.autoplayNext) {
                    _uiState.value.streamDetails?.relatedVideos?.firstOrNull()?.let { playVideo(it) }
                }
                _uiState.update {
                    it.copy(
                        isBuffering = playbackState == Player.STATE_BUFFERING,
                        durationMs = exoPlayer.duration.coerceAtLeast(0L)
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val details = _uiState.value.streamDetails
                if (details != null) {
                    _uiState.value.selectedQuality?.let { failedUrls.add(it.url) }
                    val next = details.muxedStreams
                        .sortedByDescending { it.height }
                        .firstOrNull { it.url !in failedUrls }
                    if (next != null) {
                        failedUrls.add(next.url)
                        _uiState.update { it.copy(selectedQuality = next, errorMessage = null) }
                        prepareStreamOption(details, next, exoPlayer.currentPosition.coerceAtLeast(0L))
                        return
                    }
                    if (!details.hlsUrl.isNullOrBlank() && details.hlsUrl !in failedUrls) {
                        failedUrls.add(details.hlsUrl)
                        _uiState.update { it.copy(errorMessage = null) }
                        exoPlayer.setMediaItem(buildMediaItem(Uri.parse(details.hlsUrl), details.video))
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = true
                        return
                    }
                }
                val http = generateSequence(error.cause) { it.cause }
                    .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
                    .firstOrNull()?.responseCode
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isBuffering = false,
                        errorMessage = (error.localizedMessage ?: "Playback error") +
                            (http?.let { c -> " (HTTP $c)" } ?: "")
                    )
                }
            }
        })

        progressJob = scope.launch {
            while (isActive) {
                if (exoPlayer.isPlaying) {
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val dur = exoPlayer.duration.coerceAtLeast(0L)
                    _uiState.update { it.copy(positionMs = pos, durationMs = dur) }

                    // SponsorBlock auto-skip check
                    if (currentSettings.sponsorBlockEnabled) {
                        val skipAction = sponsorBlockHandler.checkPosition(pos)
                        if (skipAction != null) {
                            exoPlayer.seekTo(skipAction.toPositionMs)
                            showSkipToast(skipAction.segment.category)
                        }
                    }
                }
                delay(350L)
            }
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

    fun playVideo(video: VideoItem, audioOnly: Boolean = false, expand: Boolean = true) {
        loadJob?.cancel()
        sponsorBlockHandler.clear()
        _uiState.update {
            it.copy(
                currentVideo = video,
                streamDetails = null,
                relatedLikes = emptyMap(),
                selectedQuality = null,
                audioOnlyMode = audioOnly,
                dislikeCount = -1L,
                sponsorSegments = emptyList(),
                lastSkippedCategory = null,
                isOfflinePlayback = false,
                isLoading = true,
                isExpanded = expand,
                errorMessage = null,
                positionMs = 0L,
                durationMs = (video.durationSeconds.coerceAtLeast(0L)) * 1000L
            )
        }

        loadJob = scope.launch {
            // Record in local watch history unless Incognito is active
            launch(Dispatchers.IO) {
                libraryRepository.recordWatch(video, incognitoMode = currentSettings.incognitoMode)
            }

            // Fetch SponsorBlock segments in parallel
            if (currentSettings.sponsorBlockEnabled) {
                launch(Dispatchers.IO) {
                    val segs = sponsorBlockClient.getSegments(video.id, currentSettings.sponsorBlockCategories)
                    sponsorBlockHandler.setSegments(segs, currentSettings.sponsorBlockCategories)
                    _uiState.update { it.copy(sponsorSegments = segs) }
                }
            }

            // Fetch Return YouTube Dislike in parallel
            if (currentSettings.showDislikes) {
                launch(Dispatchers.IO) {
                    val ryd = dislikeClient.getDislikes(video.id)
                    if (ryd != null && ryd.dislikes >= 0) {
                        _uiState.update { it.copy(dislikeCount = ryd.dislikes) }
                    }
                }
            }

            val result = extractorService.getVideoDetails(video.id)
            result.onSuccess { details ->
                _uiState.update {
                    it.copy(
                        currentVideo = details.video,
                        streamDetails = details,
                        isLoading = false,
                        errorMessage = null
                    )
                }
                launch(Dispatchers.IO) {
                    libraryRepository.recordWatch(details.video, incognitoMode = currentSettings.incognitoMode)
                }
                startBestStream(details, audioOnly = audioOnly, seekPositionMs = 0L)
                if (currentSettings.showDislikes && !currentSettings.incognitoMode) {
                    launch(Dispatchers.IO) {
                        details.relatedVideos.take(12).forEach { rv ->
                            val r = dislikeClient.getDislikes(rv.id)
                            if (r != null && r.likes >= 0) {
                                _uiState.update { it.copy(relatedLikes = it.relatedLikes + (rv.id to r.likes)) }
                            }
                        }
                    }
                }
                // Prefetch next related video's metadata
                details.relatedVideos.firstOrNull()?.let { nextVideo ->
                    launch(Dispatchers.IO) {
                        extractorService.prefetchVideo(nextVideo.id)
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.localizedMessage ?: "Failed to extract video"
                    )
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
        _uiState.update {
            it.copy(
                currentVideo = video,
                streamDetails = null,
                selectedQuality = null,
                audioOnlyMode = audioOnly,
                isOfflinePlayback = true,
                isLoading = false,
                isExpanded = true,
                errorMessage = null,
                positionMs = 0L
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
        loadJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        loadJob = scope.launch {
            extractorService.getVideoDetails(current.id, forceRefresh = true)
                .onSuccess { details ->
                    _uiState.update { it.copy(currentVideo = details.video, streamDetails = details, isLoading = false) }
                    startBestStream(details, audioOnly = _uiState.value.audioOnlyMode, seekPositionMs = _uiState.value.positionMs)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = err.localizedMessage ?: "Retry failed") }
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
                val mediaSource = ProgressiveMediaSource.Factory(okHttpDataSourceFactory)
                    .createMediaSource(buildMediaItem(Uri.parse(audio.url), details.video))
                exoPlayer.setMediaSource(mediaSource, seekPositionMs)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
                return
            }
        }

        if (details.video.isLive && !details.hlsUrl.isNullOrBlank()) {
            exoPlayer.setMediaItem(buildMediaItem(Uri.parse(details.hlsUrl), details.video))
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
            exoPlayer.setMediaItem(buildMediaItem(Uri.parse(details.hlsUrl), details.video))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } else {
            _uiState.update { it.copy(errorMessage = "No playable streams found") }
        }
    }

    private fun prepareStreamOption(details: VideoStreamDetails, option: StreamOption, seekPositionMs: Long) {
        val progressiveFactory = ProgressiveMediaSource.Factory(okHttpDataSourceFactory)
        if (option.isVideoOnly) {
            val audio = details.bestAudioStream(currentSettings.originalAudioLock)
            if (audio != null) {
                val videoSource = progressiveFactory.createMediaSource(buildMediaItem(Uri.parse(option.url), details.video))
                val audioSource = progressiveFactory.createMediaSource(MediaItem.fromUri(audio.url))
                val merged = MergingMediaSource(videoSource, audioSource)
                exoPlayer.setMediaSource(merged, seekPositionMs)
            } else {
                val videoSource = progressiveFactory.createMediaSource(buildMediaItem(Uri.parse(option.url), details.video))
                exoPlayer.setMediaSource(videoSource, seekPositionMs)
            }
        } else {
            val mediaSource = progressiveFactory.createMediaSource(buildMediaItem(Uri.parse(option.url), details.video))
            exoPlayer.setMediaSource(mediaSource, seekPositionMs)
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

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    fun seekTo(positionMs: Long) {
        exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
        _uiState.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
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

    fun closePlayer() {
        loadJob?.cancel()
        skipToastJob?.cancel()
        sponsorBlockHandler.clear()
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        _uiState.value = PlayerUiState(originalAudioLocked = currentSettings.originalAudioLock)
    }

    fun release() {
        progressJob?.cancel()
        loadJob?.cancel()
        skipToastJob?.cancel()
        exoPlayer.release()
    }
}
