package io.sadaftube.app.ui.screens

import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import io.sadaftube.app.R
import io.sadaftube.app.data.extractor.OkHttpDownloader
import io.sadaftube.app.data.extractor.YouTubeExtractorService
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.ui.components.ExtractorErrorState
import io.sadaftube.app.ui.theme.BidiUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Full-screen vertical Shorts feed with true inline auto-playing & looping ExoPlayer
 * inside the active pager page, just like YouTube Shorts.
 */
@OptIn(UnstableApi::class)
@Composable
fun ShortsScreen(
    extractorService: YouTubeExtractorService,
    okHttpClient: OkHttpClient,
    onOpenFullPlayer: (VideoItem) -> Unit,
    onChannelClick: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onSignIn: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var shorts by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var isLoadingFeed by remember { mutableStateOf(true) }
    var feedError by remember { mutableStateOf<String?>(null) }
    var activeShortError by remember { mutableStateOf<String?>(null) }
    var isBufferingShort by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val dashDataSourceFactory = remember(okHttpClient) {
        OkHttpDataSource.Factory(
            io.sadaftube.app.player.YouTubePlaybackHttp.buildClient(
                okHttpClient,
                rangeParameterEnabled = true,
                rnParameterEnabled = true
            )
        ).setUserAgent(OkHttpDownloader.USER_AGENT)
    }

    val dataSourceFactory = remember(okHttpClient) {
        OkHttpDataSource.Factory(
            io.sadaftube.app.player.YouTubePlaybackHttp.buildClient(
                okHttpClient,
                rangeParameterEnabled = false,
                rnParameterEnabled = true
            )
        ).setUserAgent(OkHttpDownloader.USER_AGENT)
    }

    val hlsDataSourceFactory = remember(okHttpClient) {
        OkHttpDataSource.Factory(
            io.sadaftube.app.player.YouTubePlaybackHttp.buildClient(
                okHttpClient,
                rangeParameterEnabled = false,
                rnParameterEnabled = false
            )
        ).setUserAgent(OkHttpDownloader.USER_AGENT)
    }

    val shortsPlayer = remember {
        ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
            }
    }

    DisposableEffect(shortsPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                isPaused = !isPlaying
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBufferingShort = playbackState == Player.STATE_BUFFERING
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                isBufferingShort = false
                activeShortError = error.localizedMessage ?: "Playback error"
            }
        }
        shortsPlayer.addListener(listener)
        onDispose {
            shortsPlayer.removeListener(listener)
            shortsPlayer.stop()
            shortsPlayer.release()
        }
    }

    fun loadShorts() {
        scope.launch {
            isLoadingFeed = true
            feedError = null
            extractorService.search("#shorts", musicOnly = false)
                .onSuccess { res ->
                    val filtered = res.videos.filter { it.isShort || it.durationSeconds in 1..90 }
                    shorts = if (filtered.isNotEmpty()) filtered else res.videos
                }
                .onFailure { err ->
                    feedError = err.localizedMessage ?: "Failed to load Shorts"
                }
            isLoadingFeed = false
        }
    }

    LaunchedEffect(Unit) {
        loadShorts()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        when {
            isLoadingFeed -> {
                io.sadaftube.app.ui.components.ShortsScreenSkeleton()
            }
            feedError != null && shorts.isEmpty() -> {
                ExtractorErrorState(
                    errorDetail = feedError,
                    onRetry = { loadShorts() },
                    onOpenSettings = onOpenSettings,
                    onSignIn = onSignIn,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            else -> {
                val pagerState = rememberPagerState(pageCount = { shorts.size })

                // Automatically extract and play whichever Short is currently visible
                LaunchedEffect(pagerState.currentPage, shorts) {
                    val current = shorts.getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
                    activeShortError = null
                    isBufferingShort = true
                    isPaused = false
                    shortsPlayer.stop()
                    shortsPlayer.clearMediaItems()

                    extractorService.getVideoDetails(current.id)
                        .onSuccess { details ->
                            val muxed = details.muxedStreams.maxByOrNull { it.height }
                            val videoOnly = details.videoOnlyStreams
                                .filter { it.height in 360..1080 }
                                .maxByOrNull { it.height }
                            val audio = details.bestAudioStream(preferOriginal = true)

                            when {
                                muxed != null -> {
                                    val src = io.sadaftube.app.player.YouTubePlaybackHttp.createStreamMediaSource(
                                        option = muxed,
                                        mediaItem = MediaItem.fromUri(Uri.parse(muxed.url)),
                                        dashDataSourceFactory = dashDataSourceFactory,
                                        progressiveDataSourceFactory = dataSourceFactory
                                    )
                                    shortsPlayer.setMediaSource(src)
                                }
                                videoOnly != null && audio != null -> {
                                    val vSrc = io.sadaftube.app.player.YouTubePlaybackHttp.createStreamMediaSource(
                                        option = videoOnly,
                                        mediaItem = MediaItem.fromUri(Uri.parse(videoOnly.url)),
                                        dashDataSourceFactory = dashDataSourceFactory,
                                        progressiveDataSourceFactory = dataSourceFactory
                                    )
                                    val aSrc = io.sadaftube.app.player.YouTubePlaybackHttp.createStreamMediaSource(
                                        option = audio,
                                        mediaItem = MediaItem.fromUri(Uri.parse(audio.url)),
                                        dashDataSourceFactory = dashDataSourceFactory,
                                        progressiveDataSourceFactory = dataSourceFactory
                                    )
                                    shortsPlayer.setMediaSource(MergingMediaSource(vSrc, aSrc))
                                }
                                !details.hlsUrl.isNullOrBlank() -> {
                                    val hlsSrc = io.sadaftube.app.player.YouTubePlaybackHttp.createHlsMediaSource(
                                        mediaItem = MediaItem.fromUri(details.hlsUrl),
                                        hlsDataSourceFactory = hlsDataSourceFactory
                                    )
                                    shortsPlayer.setMediaSource(hlsSrc)
                                }
                                else -> {
                                    activeShortError = "No playable stream found for Short"
                                    isBufferingShort = false
                                    return@onSuccess
                                }
                            }
                            shortsPlayer.prepare()
                            shortsPlayer.playWhenReady = true
                        }
                        .onFailure { err ->
                            isBufferingShort = false
                            activeShortError = err.localizedMessage ?: "Failed to play Short"
                        }
                }

                VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    val item = shorts[page]
                    val isActivePage = page == pagerState.currentPage
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (isActivePage && activeShortError == null) {
                                    Modifier.clickable {
                                        if (shortsPlayer.isPlaying) {
                                            shortsPlayer.pause()
                                        } else {
                                            shortsPlayer.play()
                                        }
                                    }
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        // Thumbnail backdrop while buffering or on adjacent pages
                        AsyncImage(
                            model = item.thumbnailUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )

                        if (isActivePage && activeShortError == null) {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        player = shortsPlayer
                                        useController = false
                                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        keepScreenOn = true
                                    }
                                },
                                update = { view ->
                                    if (view.player !== shortsPlayer) {
                                        view.player = shortsPlayer
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (isActivePage && activeShortError != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.72f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(24.dp)
                                ) {
                                    Text(
                                        text = activeShortError.orEmpty(),
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    androidx.compose.material3.Button(onClick = {
                                        activeShortError = null
                                        isBufferingShort = true
                                        scope.launch {
                                            extractorService.getVideoDetails(item.id, forceRefresh = true)
                                                .onSuccess { details ->
                                                    val muxed = details.muxedStreams.maxByOrNull { it.height }
                                                    if (muxed != null) {
                                                        val src = io.sadaftube.app.player.YouTubePlaybackHttp.createStreamMediaSource(
                                                            option = muxed,
                                                            mediaItem = MediaItem.fromUri(Uri.parse(muxed.url)),
                                                            dashDataSourceFactory = dashDataSourceFactory,
                                                            progressiveDataSourceFactory = dataSourceFactory
                                                        )
                                                        shortsPlayer.setMediaSource(src)
                                                        shortsPlayer.prepare()
                                                        shortsPlayer.playWhenReady = true
                                                    } else if (!details.hlsUrl.isNullOrBlank()) {
                                                        val hlsSrc = io.sadaftube.app.player.YouTubePlaybackHttp.createHlsMediaSource(
                                                            mediaItem = MediaItem.fromUri(details.hlsUrl),
                                                            hlsDataSourceFactory = hlsDataSourceFactory
                                                        )
                                                        shortsPlayer.setMediaSource(hlsSrc)
                                                        shortsPlayer.prepare()
                                                        shortsPlayer.playWhenReady = true
                                                    } else {
                                                        isBufferingShort = false
                                                        activeShortError = "No playable stream found"
                                                    }
                                                }
                                                .onFailure { err ->
                                                    isBufferingShort = false
                                                    activeShortError = err.localizedMessage ?: "Failed to play Short"
                                                }
                                        }
                                    }) {
                                        Text(stringResource(R.string.retry))
                                    }
                                }
                            }
                        }

                        // Subtle bottom gradient for text readability
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            Color.Black.copy(alpha = 0.78f)
                                        )
                                    )
                                )
                        )

                        if (isActivePage && activeShortError == null && isBufferingShort) {
                            CircularProgressIndicator(
                                color = Color.White,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        } else if (isActivePage && isPaused) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .align(Alignment.Center),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(R.string.play),
                                    tint = Color.White,
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                        }

                        // Bottom info overlay
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomStart)
                                .padding(16.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = BidiUtils.isolate(item.channelName),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                    modifier = Modifier.clickable(enabled = item.channelId.isNotBlank()) {
                                        shortsPlayer.pause()
                                        onChannelClick(item.channelId)
                                    }
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                io.sadaftube.app.ui.theme.BidiTitleText(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    maxLines = 3
                                )
                            }
                            IconButton(onClick = {
                                shortsPlayer.pause()
                                onOpenFullPlayer(item)
                            }) {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInFull,
                                    contentDescription = stringResource(R.string.fullscreen),
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
