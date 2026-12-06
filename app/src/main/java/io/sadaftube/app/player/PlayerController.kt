package io.sadaftube.app.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import io.sadaftube.app.data.extractor.OkHttpDownloader
import io.sadaftube.app.data.extractor.YouTubeExtractorService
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

data class PlayerUiState(
    val currentVideo: VideoItem? = null,
    val streamDetails: VideoStreamDetails? = null,
    val selectedQuality: StreamOption? = null,
    val audioOnlyMode: Boolean = false,
    val isLoading: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isExpanded: Boolean = false,
    val isFullscreen: Boolean = false,
    val errorMessage: String? = null
)

@OptIn(UnstableApi::class)
class PlayerController(
    context: Context,
    private val okHttpClient: OkHttpClient,
    private val extractorService: YouTubeExtractorService
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
        .setUserAgent(OkHttpDownloader.USER_AGENT)

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(appContext)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var progressJob: Job? = null
    private var preferOriginalAudio: Boolean = true
    private var preferredQualityHeight: Int = 720

    init {
        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _uiState.update {
                    it.copy(
                        isBuffering = playbackState == Player.STATE_BUFFERING,
                        durationMs = exoPlayer.duration.coerceAtLeast(0L)
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isBuffering = false,
                        errorMessage = error.localizedMessage ?: "Playback error"
                    )
                }
            }
        })

        progressJob = scope.launch {
            while (isActive) {
                if (exoPlayer.isPlaying) {
                    _uiState.update {
                        it.copy(
                            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                            durationMs = exoPlayer.duration.coerceAtLeast(0L)
                        )
                    }
                }
                delay(500L)
            }
        }
    }

    fun updatePreferences(originalAudioLock: Boolean, defaultQualityHeight: Int, defaultSpeed: Float) {
        preferOriginalAudio = originalAudioLock
        preferredQualityHeight = defaultQualityHeight
        if (_uiState.value.currentVideo == null) {
            setPlaybackSpeed(defaultSpeed)
        }
    }

    fun playVideo(video: VideoItem, audioOnly: Boolean = false, expand: Boolean = true) {
        loadJob?.cancel()
        _uiState.update {
            it.copy(
                currentVideo = video,
                streamDetails = null,
                selectedQuality = null,
                audioOnlyMode = audioOnly,
                isLoading = true,
                isExpanded = expand,
                errorMessage = null,
                positionMs = 0L,
                durationMs = (video.durationSeconds.coerceAtLeast(0L)) * 1000L
            )
        }

        loadJob = scope.launch {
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
                startBestStream(details, audioOnly = audioOnly, seekPositionMs = 0L)
                // Prefetch next related video's metadata in background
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
            // Audio-only mode
            _uiState.update { it.copy(audioOnlyMode = true, selectedQuality = null) }
            startBestStream(details, audioOnly = true, seekPositionMs = pos)
        } else {
            _uiState.update { it.copy(audioOnlyMode = false, selectedQuality = option) }
            prepareStreamOption(details, option, pos)
        }
    }

    private fun startBestStream(details: VideoStreamDetails, audioOnly: Boolean, seekPositionMs: Long) {
        if (audioOnly) {
            val audio = details.bestAudioStream(preferOriginalAudio)
            if (audio != null) {
                val mediaSource = ProgressiveMediaSource.Factory(dataSourceFactory)
                    .createMediaSource(MediaItem.fromUri(audio.url))
                exoPlayer.setMediaSource(mediaSource, seekPositionMs)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
                return
            }
        }

        if (details.video.isLive && !details.hlsUrl.isNullOrBlank()) {
            exoPlayer.setMediaItem(MediaItem.fromUri(details.hlsUrl))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            return
        }

        val options = details.qualityOptions()
        val chosen = options.firstOrNull { it.height <= preferredQualityHeight } ?: options.lastOrNull()
        if (chosen != null) {
            _uiState.update { it.copy(selectedQuality = chosen) }
            prepareStreamOption(details, chosen, seekPositionMs)
        } else if (!details.hlsUrl.isNullOrBlank()) {
            exoPlayer.setMediaItem(MediaItem.fromUri(details.hlsUrl))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } else {
            _uiState.update { it.copy(errorMessage = "No playable streams found") }
        }
    }

    private fun prepareStreamOption(details: VideoStreamDetails, option: StreamOption, seekPositionMs: Long) {
        val progressiveFactory = ProgressiveMediaSource.Factory(dataSourceFactory)
        if (option.isVideoOnly) {
            val audio = details.bestAudioStream(preferOriginalAudio)
            if (audio != null) {
                val videoSource = progressiveFactory.createMediaSource(MediaItem.fromUri(option.url))
                val audioSource = progressiveFactory.createMediaSource(MediaItem.fromUri(audio.url))
                val merged = MergingMediaSource(videoSource, audioSource)
                exoPlayer.setMediaSource(merged, seekPositionMs)
            } else {
                val videoSource = progressiveFactory.createMediaSource(MediaItem.fromUri(option.url))
                exoPlayer.setMediaSource(videoSource, seekPositionMs)
            }
        } else {
            val mediaSource = progressiveFactory.createMediaSource(MediaItem.fromUri(option.url))
            exoPlayer.setMediaSource(mediaSource, seekPositionMs)
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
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
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        _uiState.value = PlayerUiState()
    }

    fun release() {
        progressJob?.cancel()
        loadJob?.cancel()
        exoPlayer.release()
    }
}
