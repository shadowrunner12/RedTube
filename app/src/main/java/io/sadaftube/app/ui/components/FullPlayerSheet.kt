package io.sadaftube.app.ui.components

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import io.sadaftube.app.R
import io.sadaftube.app.data.repository.LibraryRepository
import io.sadaftube.app.domain.model.AppSettings
import io.sadaftube.app.domain.model.ChannelItem
import io.sadaftube.app.domain.model.ChapterParser
import io.sadaftube.app.domain.model.CommentItem
import io.sadaftube.app.domain.model.StreamOption
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.player.PlayerUiState
import io.sadaftube.app.player.SubtitleTrackOption
import io.sadaftube.app.ui.theme.BidiUtils
import io.sadaftube.app.ui.theme.YouTubeRed
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullPlayerOverlay(
    state: PlayerUiState,
    settings: AppSettings,
    exoPlayer: ExoPlayer,
    libraryRepository: LibraryRepository,
    positionMsFlow: StateFlow<Long> = remember { MutableStateFlow(0L) },
    bufferedPositionMsFlow: StateFlow<Long> = remember { MutableStateFlow(0L) },
    onMinimize: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onEnterPip: (() -> Unit)? = null,
    onTogglePlayPause: () -> Unit = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() },
    onSelectQuality: (StreamOption?) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit = {},
    onToggleLoopVideo: () -> Unit = {},
    onToggleCaptions: () -> Boolean = { false },
    onSelectSubtitleTrack: (SubtitleTrackOption?) -> Unit = {},
    onSeekBy: (Long) -> Unit,
    onToggleOriginalAudio: (Boolean) -> Unit,
    onUndoSponsorSkip: () -> Unit,
    onDownloadClick: ((VideoItem) -> Unit)? = null,
    onChannelClick: (String) -> Unit,
    onPlayRelated: (VideoItem) -> Unit,
    onPlayNextInQueue: ((VideoItem) -> Unit)? = null,
    onPlayAudioOnlyRelated: ((VideoItem) -> Unit)? = null,
    onSaveRelatedToPlaylist: ((VideoItem) -> Unit)? = null,
    onPlayQueueIndex: (Int) -> Unit = {},
    onNextTrack: () -> Unit = {},
    onPreviousTrack: () -> Unit = {},
    onClearQueue: () -> Unit = {},
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    onSignIn: (() -> Unit)? = null,
    onToggleLike: ((String, Boolean) -> Unit)? = null,
    onToggleAutoplay: (Boolean) -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    onLoadComments: () -> Unit = {},
    onLoadMoreComments: () -> Unit = {},
    onToggleReplies: (CommentItem) -> Unit = {},
    onLoadMoreReplies: (String) -> Unit = {},
    onLikeComment: (String) -> Unit = {},
    onPostComment: (String) -> Unit = {},
    onClearPostResult: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val video = state.currentVideo ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showQualitySheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showCaptionsSheet by remember { mutableStateOf(false) }
    var showPlayerSettingsSheet by remember { mutableStateOf(false) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var showLandscapeCommentsSheet by remember { mutableStateOf(false) }
    var showPlaylistSheet by remember { mutableStateOf(false) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var gestureFeedback by remember { mutableStateOf<String?>(null) }
    var holdSpeedLabel by remember { mutableStateOf<String?>(null) }
    var doubleTapSide by remember { mutableStateOf<Int?>(null) }
    var doubleTapTotalSeconds by remember { mutableIntStateOf(0) }
    var isScrubbing by remember { mutableStateOf(false) }
    var isLiked by remember(video.id) { mutableStateOf(false) }
    var controlsVisible by remember(video.id) { mutableStateOf(true) }
    var controlsInteractionTick by remember { mutableIntStateOf(0) }

    val description = state.streamDetails?.description.orEmpty().trim()
    val chapters = remember(description, video.id, state.streamDetails?.video?.durationSeconds) {
        ChapterParser.parse(description, state.streamDetails?.video?.durationSeconds ?: -1L)
    }
    val baseLikes = (state.streamDetails?.likeCount ?: -1L).takeIf { it >= 0 } ?: state.rydLikes
    val displayLikes = if (baseLikes >= 0) baseLikes + if (isLiked) 1 else 0 else -1L

    fun shareCurrentVideo() {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, video.watchUrl)
        }
        context.startActivity(Intent.createChooser(sendIntent, null))
    }

    // Auto-hide controls 3.5s after last interaction while actively playing (never while scrubbing)
    androidx.compose.runtime.LaunchedEffect(
        controlsVisible,
        state.isPlaying,
        state.isBuffering,
        state.isLoading,
        isScrubbing,
        controlsInteractionTick
    ) {
        if (controlsVisible && state.isPlaying && !state.isBuffering && !state.isLoading && !isScrubbing) {
            delay(3500L)
            controlsVisible = false
        }
    }

    // Auto-clear double-tap seek indicator after 750ms
    androidx.compose.runtime.LaunchedEffect(doubleTapSide, doubleTapTotalSeconds) {
        if (doubleTapSide != null) {
            delay(750L)
            doubleTapSide = null
            doubleTapTotalSeconds = 0
        }
    }

    val isSubscribed by libraryRepository.observeIsSubscribed(video.channelId).collectAsState(initial = false)
    val playlists by libraryRepository.observePlaylists().collectAsState(initial = emptyList())

    val activeQualityPillLabel = when {
        state.audioOnlyMode -> stringResource(R.string.audio_only)
        state.selectedQuality != null -> {
            val q = state.selectedQuality
            if (q.height > 0 && q.fps >= 50) "${q.height}p${q.fps}"
            else if (q.height > 0) "${q.height}p"
            else q.label
        }
        else -> stringResource(R.string.auto_quality)
    }

    fun showTransientGesture(label: String) {
        gestureFeedback = label
        scope.launch {
            delay(900L)
            if (gestureFeedback == label) gestureFeedback = null
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (!state.isFullscreen) Modifier.statusBarsPadding() else Modifier)
        ) {
            // Native video surface + gestures + custom YouTube-style overlay controls
            Box(
                modifier = (if (state.isFullscreen) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                })
                    .background(Color.Black)
            ) {
                if (state.audioOnlyMode) {
                    AsyncImage(
                        model = video.thumbnailUrl,
                        contentDescription = video.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.Headphones,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.audio_only),
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                } else {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = false
                                keepScreenOn = settings.keepScreenOn
                            }
                        },
                        update = { view ->
                            if (view.player !== exoPlayer) {
                                view.player = exoPlayer
                            }
                            view.keepScreenOn = settings.keepScreenOn
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Gesture layer (tap toggles controls, double-tap seeks, hold = 2x speed/rewind,
                // portrait swipe up/down = fullscreen/minimize, fullscreen side drag = brightness/volume)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(video.id, settings.doubleTapSeekSeconds) {
                            detectTapGestures(
                                onPress = { offset ->
                                    val rightSide = offset.x >= size.width / 2f
                                    var holding = false
                                    var prevSpeed = 1f
                                    var wasPlaying = true
                                    val holdJob = scope.launch {
                                        delay(450L)
                                        holding = true
                                        prevSpeed = exoPlayer.playbackParameters.speed
                                        wasPlaying = exoPlayer.playWhenReady
                                        if (rightSide) {
                                            exoPlayer.setPlaybackSpeed(2f)
                                            holdSpeedLabel = "2x \u25B6\u25B6"
                                        } else {
                                            exoPlayer.playWhenReady = false
                                            holdSpeedLabel = "\u25C0\u25C0 2x"
                                            while (true) {
                                                val target = (exoPlayer.currentPosition - 500L).coerceAtLeast(0L)
                                                exoPlayer.seekTo(target)
                                                if (target == 0L) break
                                                delay(250L)
                                            }
                                        }
                                    }
                                    tryAwaitRelease()
                                    holdJob.cancel()
                                    if (holding) {
                                        if (rightSide) exoPlayer.setPlaybackSpeed(prevSpeed)
                                        else exoPlayer.playWhenReady = wasPlaying
                                        holdSpeedLabel = null
                                    }
                                },
                                onTap = {
                                    controlsVisible = !controlsVisible
                                    controlsInteractionTick++
                                },
                                onDoubleTap = { offset ->
                                    val seekSec = settings.doubleTapSeekSeconds
                                    val isRightHalf = offset.x >= size.width / 2f
                                    val side = if (isRightHalf) 1 else -1
                                    if (doubleTapSide == side) {
                                        doubleTapTotalSeconds += seekSec
                                    } else {
                                        doubleTapSide = side
                                        doubleTapTotalSeconds = seekSec
                                    }
                                    if (isRightHalf) {
                                        onSeekBy(seekSec * 1000L)
                                    } else {
                                        onSeekBy(-seekSec * 1000L)
                                    }
                                    controlsInteractionTick++
                                }
                            )
                        }
                        .pointerInput(video.id, state.isFullscreen) {
                            var dragX = 0f
                            var totalDragY = 0f
                            var swipeHandled = false
                            detectVerticalDragGestures(
                                onDragStart = { offset ->
                                    dragX = offset.x
                                    totalDragY = 0f
                                    swipeHandled = false
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    totalDragY += dragAmount
                                    val thresholdPx = 110f
                                    if (!state.isFullscreen) {
                                        // Classic YouTube portrait gestures: swipe up -> fullscreen, swipe down -> minimize
                                        if (!swipeHandled && totalDragY < -thresholdPx) {
                                            swipeHandled = true
                                            onToggleFullscreen()
                                        } else if (!swipeHandled && totalDragY > thresholdPx) {
                                            swipeHandled = true
                                            onMinimize()
                                        }
                                        return@detectVerticalDragGestures
                                    }

                                    // Fullscreen center band: swipe down exits fullscreen back to portrait
                                    val widthF = size.width.coerceAtLeast(1).toFloat()
                                    val inCenterBand = dragX > widthF * 0.30f && dragX < widthF * 0.70f
                                    if (inCenterBand) {
                                        if (!swipeHandled && totalDragY > thresholdPx) {
                                            swipeHandled = true
                                            onToggleFullscreen()
                                        }
                                        return@detectVerticalDragGestures
                                    }

                                    val deltaFraction = -dragAmount / size.height.coerceAtLeast(1)
                                    if (dragX < widthF / 2f) {
                                        val activity = context as? Activity
                                        val window = activity?.window
                                        if (window != null) {
                                            val lp = window.attributes
                                            val current = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                                            val next = (current + deltaFraction).coerceIn(0.05f, 1.0f)
                                            lp.screenBrightness = next
                                            window.attributes = lp
                                            showTransientGesture(
                                                context.getString(R.string.brightness_label, (next * 100).toInt())
                                            )
                                        }
                                    } else {
                                        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                                        if (am != null) {
                                            val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                            val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                                            val step = if (deltaFraction > 0.03f) 1 else if (deltaFraction < -0.03f) -1 else 0
                                            if (step != 0) {
                                                val nextVol = (curVol + step).coerceIn(0, maxVol)
                                                am.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                                showTransientGesture(
                                                    context.getString(R.string.volume_label, (nextVol * 100 / maxVol))
                                                )
                                            }
                                        }
                                    }
                                }
                            )
                        }
                )

                // Compact side double-tap seek indicator (YouTube Android style)
                androidx.compose.animation.AnimatedVisibility(
                    visible = doubleTapSide != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(if (doubleTapSide == -1) Alignment.CenterStart else Alignment.CenterEnd)
                        .padding(horizontal = if (state.isFullscreen) 48.dp else 20.dp)
                ) {
                    val label = if (doubleTapSide == -1) {
                        "\u00AB ${stringResource(R.string.double_tap_seconds, doubleTapTotalSeconds)}"
                    } else {
                        "${stringResource(R.string.double_tap_seconds, doubleTapTotalSeconds)} \u00BB"
                    }
                    Text(
                        text = label,
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color.Black.copy(alpha = 0.58f))
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }

                // Custom YouTube-style overlay controls
                YouTubePlayerControlsOverlay(
                    visible = controlsVisible,
                    isPlaying = state.isPlaying,
                    isBuffering = state.isLoading || state.isBuffering,
                    isLive = video.isLive || state.streamDetails?.video?.isLive == true,
                    isFullscreen = state.isFullscreen,
                    videoTitle = video.title,
                    channelName = video.channelName,
                    ccEnabled = state.ccEnabled,
                    autoplayEnabled = settings.autoplayNext,
                    hasActiveQueue = state.hasActiveQueue,
                    hasPreviousInQueue = state.hasPreviousInQueue,
                    hasNextInQueue = state.hasNextInQueue,
                    positionMsFlow = positionMsFlow,
                    bufferedPositionMsFlow = bufferedPositionMsFlow,
                    durationMs = state.durationMs,
                    storyboard = state.streamDetails?.storyboard,
                    chapters = chapters,
                    sponsorSegments = state.sponsorSegments,
                    lastSkippedCategory = state.lastSkippedCategory,
                    isLiked = isLiked,
                    likeCount = displayLikes,
                    showDislikes = settings.showDislikes,
                    dislikeCount = state.dislikeCount,
                    onMinimize = onMinimize,
                    onToggleAutoplay = {
                        controlsInteractionTick++
                        onToggleAutoplay(!settings.autoplayNext)
                    },
                    onCaptionsClick = {
                        controlsInteractionTick++
                        if (state.subtitleTracks.size > 1) {
                            showCaptionsSheet = true
                        } else if (state.subtitleTracks.size == 1) {
                            onToggleCaptions()
                        } else {
                            Toast.makeText(
                                context,
                                context.getString(R.string.no_captions_available),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onSettingsClick = {
                        controlsInteractionTick++
                        showPlayerSettingsSheet = true
                    },
                    onToggleFullscreen = {
                        controlsInteractionTick++
                        onToggleFullscreen()
                    },
                    onTogglePlayPause = {
                        controlsInteractionTick++
                        onTogglePlayPause()
                    },
                    onPreviousInQueue = {
                        controlsInteractionTick++
                        onPreviousTrack()
                    },
                    onNextInQueue = {
                        controlsInteractionTick++
                        onNextTrack()
                    },
                    onSeekTo = { target ->
                        controlsInteractionTick++
                        onSeekTo(target)
                    },
                    onUndoSponsorSkip = {
                        controlsInteractionTick++
                        onUndoSponsorSkip()
                    },
                    onChaptersClick = {
                        controlsInteractionTick++
                        showChaptersSheet = true
                    },
                    onLikeClick = {
                        controlsInteractionTick++
                        isLiked = !isLiked
                        onToggleLike?.invoke(video.id, isLiked)
                    },
                    onCommentsClick = {
                        controlsInteractionTick++
                        if (!state.commentsLoaded) onLoadComments()
                        showLandscapeCommentsSheet = true
                    },
                    onSaveClick = {
                        controlsInteractionTick++
                        showPlaylistSheet = true
                    },
                    onShareClick = {
                        controlsInteractionTick++
                        shareCurrentVideo()
                    },
                    onScrubStateChange = { scrubbing ->
                        isScrubbing = scrubbing
                        if (scrubbing) controlsVisible = true
                        controlsInteractionTick++
                    }
                )

                // Top-center compact "2x ▶▶" speed-hold pill (YouTube style, never blocks center frame)
                androidx.compose.animation.AnimatedVisibility(
                    visible = holdSpeedLabel != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = if (state.isFullscreen) 18.dp else 10.dp)
                ) {
                    Text(
                        text = holdSpeedLabel.orEmpty(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.76f))
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                // Brightness / Volume gesture feedback HUD
                androidx.compose.animation.AnimatedVisibility(
                    visible = gestureFeedback != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Text(
                        text = gestureFeedback.orEmpty(),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.Black.copy(alpha = 0.72f))
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            if (!state.isFullscreen) {
                if (state.errorMessage != null && !state.isOfflinePlayback) {
                    ExtractorErrorState(
                        errorDetail = state.errorMessage,
                        onRetry = onRetry,
                        onOpenSettings = onOpenSettings,
                        onSignIn = onSignIn,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    var descriptionExpanded by remember(video.id) { mutableStateOf(false) }
                    var commentsExpanded by remember(video.id) { mutableStateOf(false) }
                    var queueExpanded by remember { mutableStateOf(false) }

                    androidx.compose.runtime.LaunchedEffect(video.id, state.streamDetails != null) {
                        if (state.streamDetails != null) onLoadComments()
                    }

                    LazyColumn(modifier = Modifier.weight(1f)) {
                        // YouTube-style Collapsible Playlist Queue Bar when playing from a Playlist or Queue
                        if (state.hasActiveQueue) {
                            item(key = "playlist_queue_card") {
                                val nextInQueue = state.queueVideos.getOrNull(state.queueIndex + 1)
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 2.dp)
                                ) {
                                    Column {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { queueExpanded = !queueExpanded }
                                                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurface
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                val qTitle = state.queueTitle?.takeIf { it.isNotBlank() }
                                                    ?: stringResource(R.string.queue_label)
                                                Text(
                                                    text = "${BidiUtils.isolate(qTitle)} • ${BidiUtils.ltr("${state.queueIndex + 1}/${state.queueVideos.size}")}",
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (nextInQueue != null && !queueExpanded) {
                                                    Text(
                                                        text = "${stringResource(R.string.next_track)}: ${BidiUtils.isolate(nextInQueue.title)}",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            IconButton(
                                                onClick = onPreviousTrack,
                                                enabled = state.hasPreviousInQueue,
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.SkipPrevious,
                                                    contentDescription = stringResource(R.string.previous_track)
                                                )
                                            }
                                            IconButton(
                                                onClick = onNextTrack,
                                                enabled = state.hasNextInQueue,
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.SkipNext,
                                                    contentDescription = stringResource(R.string.next_track)
                                                )
                                            }
                                            IconButton(
                                                onClick = { queueExpanded = !queueExpanded },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (queueExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                                    contentDescription = null
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    queueExpanded = false
                                                    onClearQueue()
                                                },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = stringResource(R.string.close)
                                                )
                                            }
                                        }
                                        if (queueExpanded) {
                                            HorizontalDivider(
                                                thickness = 0.5.dp,
                                                color = MaterialTheme.colorScheme.outlineVariant
                                            )
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 4.dp)
                                            ) {
                                                state.queueVideos.forEachIndexed { idx, qVideo ->
                                                    CompactVideoRow(
                                                        video = qVideo,
                                                        trackIndex = idx + 1,
                                                        isCurrentInQueue = idx == state.queueIndex,
                                                        onClick = { onPlayQueueIndex(idx) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "header") {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                                io.sadaftube.app.ui.theme.BidiTitleText(
                                    text = video.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 3
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                val isLiveBroadcast = video.isLive || state.streamDetails?.video?.isLive == true
                                val viewsText = if (video.viewCount >= 0) {
                                    if (isLiveBroadcast) {
                                        stringResource(R.string.watching_live_format, BidiUtils.formatCount(video.viewCount))
                                    } else {
                                        stringResource(R.string.views_format, BidiUtils.formatCount(video.viewCount))
                                    }
                                } else ""
                                val meta = listOfNotNull(
                                    viewsText.takeIf { it.isNotBlank() },
                                    if (isLiveBroadcast) null else video.uploadDate.takeIf { it.isNotBlank() }?.let { BidiUtils.isolate(it) }
                                ).joinToString("  ")
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (isLiveBroadcast) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(YouTubeRed)
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "● ${stringResource(R.string.live).uppercase()}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = Color.White
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    if (meta.isNotEmpty()) {
                                        Text(
                                            text = meta,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (description.isNotEmpty()) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                        }
                                    }
                                    if (description.isNotEmpty()) {
                                        Text(
                                            text = stringResource(if (descriptionExpanded) R.string.show_less else R.string.show_more),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            modifier = Modifier.clickable { descriptionExpanded = !descriptionExpanded }
                                        )
                                    }
                                }

                                if (description.isNotEmpty() && descriptionExpanded) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(
                                                text = stringResource(R.string.description_label),
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))
                                            // Selectable so any part can be highlighted and copied
                                            androidx.compose.foundation.text.selection.SelectionContainer {
                                                Text(
                                                    text = description,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            Text(
                                                text = stringResource(R.string.show_less),
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier
                                                    .clickable { descriptionExpanded = false }
                                                    .padding(top = 8.dp, bottom = 2.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                // Channel row + YouTube-style high-contrast Subscribe pill
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable(enabled = video.channelId.isNotBlank()) {
                                                onMinimize()
                                                onChannelClick(video.channelId)
                                            }
                                    ) {
                                        if (video.channelName.isNotBlank() || !video.channelAvatarUrl.isNullOrBlank()) {
                                            ChannelAvatarCircle(
                                                avatarUrl = video.channelAvatarUrl,
                                                channelName = video.channelName,
                                                sizeDp = 36
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                        }
                                        Column {
                                            Text(
                                                text = BidiUtils.isolate(video.channelName),
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onBackground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val subCount = state.streamDetails?.subscriberCount ?: -1L
                                            if (subCount >= 0) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.subscribers_format,
                                                        BidiUtils.formatCount(subCount)
                                                    ),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }

                                    if (video.channelId.isNotBlank()) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        if (isSubscribed) {
                                            Surface(
                                                onClick = { scope.launch { libraryRepository.unsubscribe(video.channelId) } },
                                                shape = CircleShape,
                                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.subscribed),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                                )
                                            }
                                        } else {
                                            Surface(
                                                onClick = {
                                                    scope.launch {
                                                        libraryRepository.subscribe(
                                                            ChannelItem(
                                                                id = video.channelId,
                                                                name = video.channelName,
                                                                url = video.channelUrl,
                                                                avatarUrl = video.channelAvatarUrl,
                                                                subscriberCount = state.streamDetails?.subscriberCount ?: -1L
                                                            )
                                                        )
                                                    }
                                                },
                                                shape = CircleShape,
                                                color = MaterialTheme.colorScheme.onBackground
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.subscribe),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.background,
                                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                // YouTube-style pill action bar (Segmented Like|Dislike, Share, Download, Save, Quality, Speed, Audio, Loop, PiP)
                                val pillBg = MaterialTheme.colorScheme.surfaceContainerHigh
                                val pillFg = MaterialTheme.colorScheme.onSurface
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.horizontalScroll(rememberScrollState())
                                ) {
                                    // Segmented Like | Dislike pill
                                    Surface(
                                        shape = CircleShape,
                                        color = pillBg
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .clickable {
                                                        isLiked = !isLiked
                                                        onToggleLike?.invoke(video.id, isLiked)
                                                    }
                                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.ThumbUp,
                                                    contentDescription = stringResource(R.string.like_action),
                                                    tint = if (isLiked) io.sadaftube.app.ui.theme.YouTubeRed else pillFg,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = if (displayLikes >= 0) BidiUtils.formatCount(displayLikes)
                                                    else stringResource(R.string.like_action),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = pillFg
                                                )
                                            }
                                            if (settings.showDislikes) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(1.dp)
                                                        .height(18.dp)
                                                        .background(MaterialTheme.colorScheme.outline)
                                                )
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.ThumbDown,
                                                        contentDescription = null,
                                                        tint = pillFg,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    if (state.dislikeCount >= 0) {
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Text(
                                                            text = BidiUtils.formatCount(state.dislikeCount),
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = pillFg
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    YouTubeActionPill(
                                        icon = Icons.Rounded.Share,
                                        label = stringResource(R.string.share),
                                        onClick = {
                                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, video.watchUrl)
                                            }
                                            context.startActivity(Intent.createChooser(sendIntent, null))
                                        }
                                    )
                                    if (onDownloadClick != null && !state.isOfflinePlayback) {
                                        YouTubeActionPill(
                                            icon = Icons.Rounded.Download,
                                            label = stringResource(R.string.download),
                                            onClick = { onDownloadClick(video) }
                                        )
                                    }
                                    YouTubeActionPill(
                                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                        label = stringResource(R.string.add_to_playlist),
                                        onClick = { showPlaylistSheet = true }
                                    )
                                    YouTubeActionPill(
                                        icon = Icons.Rounded.HighQuality,
                                        label = when {
                                            state.audioOnlyMode -> stringResource(R.string.audio_only)
                                            state.selectedQuality != null -> BidiUtils.ltr(state.selectedQuality.label)
                                            else -> stringResource(R.string.quality)
                                        },
                                        onClick = { showQualitySheet = true }
                                    )
                                    YouTubeActionPill(
                                        icon = Icons.Rounded.Speed,
                                        label = BidiUtils.ltr("${state.playbackSpeed}x"),
                                        onClick = { showSpeedSheet = true }
                                    )
                                    YouTubeActionPill(
                                        icon = Icons.Rounded.RecordVoiceOver,
                                        label = stringResource(R.string.original_audio),
                                        selected = state.originalAudioLocked,
                                        onClick = { onToggleOriginalAudio(!state.originalAudioLocked) }
                                    )
                                    YouTubeActionPill(
                                        icon = Icons.Rounded.Loop,
                                        label = stringResource(R.string.loop_video),
                                        selected = state.loopVideo,
                                        onClick = onToggleLoopVideo
                                    )
                                    if (onEnterPip != null) {
                                        YouTubeActionPill(
                                            icon = Icons.Rounded.PictureInPictureAlt,
                                            label = stringResource(R.string.pip),
                                            onClick = onEnterPip
                                        )
                                    }
                                }
                            }
                        }

                        if (state.isLoading && state.streamDetails == null) {
                            item(key = "player_details_skeleton") {
                                PlayerDetailsSkeletonSection()
                            }
                        } else {
                            if (chapters.isNotEmpty()) {
                                item(key = "chapters") {
                                    var open by remember(video.id) { mutableStateOf(false) }
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 4.dp)
                                    ) {
                                        Column {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { open = !open }
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.chapters_label, chapters.size),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Icon(
                                                    imageVector = if (open) androidx.compose.material.icons.Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (open) {
                                                chapters.forEach { chapter ->
                                                    ListItem(
                                                        headlineContent = { Text(chapter.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                                        leadingContent = { Text(BidiUtils.ltr(ChapterParser.format(chapter.startMs))) },
                                                        modifier = Modifier.clickable { onSeekTo(chapter.startMs) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // YouTube-style collapsible Comments card with explicit Show / Collapse button
                            item(key = "comments_header") {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    commentsExpanded = !commentsExpanded
                                                    if (commentsExpanded && !state.commentsLoaded) onLoadComments()
                                                },
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = stringResource(R.string.comments_label),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                if (state.comments.isNotEmpty()) {
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = "${state.comments.size}" + if (state.commentsNextPage != null) "+" else "",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = stringResource(
                                                        if (commentsExpanded) R.string.collapse_comments else R.string.show_comments
                                                    ),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Icon(
                                                    imageVector = if (commentsExpanded) androidx.compose.material.icons.Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                                    contentDescription = stringResource(
                                                        if (commentsExpanded) R.string.collapse_comments else R.string.show_comments
                                                    ),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }

                                        // Collapsed preview (1st comment snippet, YouTube style)
                                        if (!commentsExpanded) {
                                            val firstComment = state.comments.firstOrNull()
                                            if (firstComment != null) {
                                                Spacer(modifier = Modifier.height(8.dp))
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable { commentsExpanded = true }
                                                ) {
                                                    if (!firstComment.avatarUrl.isNullOrBlank()) {
                                                        AsyncImage(
                                                            model = firstComment.avatarUrl,
                                                            contentDescription = null,
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier
                                                                .size(24.dp)
                                                                .clip(CircleShape)
                                                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                                        )
                                                        Spacer(modifier = Modifier.width(8.dp))
                                                    }
                                                    Text(
                                                        text = firstComment.text,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            } else if (state.commentsLoading) {
                                                Spacer(modifier = Modifier.height(8.dp))
                                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                            } else if (state.commentsDisabled) {
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Text(
                                                    text = stringResource(R.string.comments_disabled),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        } else {
                                            // Expanded header: composer + status
                                            if (state.canComment) {
                                                var draft by remember(video.id) { mutableStateOf("") }
                                                androidx.compose.runtime.LaunchedEffect(state.commentPostResult) {
                                                    if (state.commentPostResult == true) draft = ""
                                                    if (state.commentPostResult != null) {
                                                        Toast.makeText(
                                                            context,
                                                            context.getString(
                                                                if (state.commentPostResult == true) R.string.comment_posted
                                                                else R.string.comment_post_failed
                                                            ),
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                        onClearPostResult()
                                                    }
                                                }
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                                                ) {
                                                    OutlinedTextField(
                                                        value = draft,
                                                        onValueChange = { draft = it },
                                                        placeholder = { Text(stringResource(R.string.add_comment_hint)) },
                                                        modifier = Modifier.weight(1f),
                                                        shape = RoundedCornerShape(24.dp),
                                                        maxLines = 4
                                                    )
                                                    TextButton(
                                                        onClick = { onPostComment(draft) },
                                                        enabled = draft.isNotBlank() && !state.commentPosting
                                                    ) { Text(stringResource(R.string.post_comment)) }
                                                }
                                            } else if (onSignIn != null && !state.commentsDisabled) {
                                                TextButton(onClick = onSignIn) { Text(stringResource(R.string.sign_in_to_comment)) }
                                            }

                                            when {
                                                state.commentsLoading && state.comments.isEmpty() -> {
                                                    CircularProgressIndicator(modifier = Modifier.padding(vertical = 12.dp).size(24.dp))
                                                }
                                                state.commentsDisabled -> {
                                                    Text(
                                                        text = stringResource(R.string.comments_disabled),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                state.commentsError -> {
                                                    Text(
                                                        text = stringResource(R.string.comments_failed),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                    TextButton(onClick = onLoadComments) { Text(stringResource(R.string.retry)) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (commentsExpanded) {
                                itemsIndexed(state.comments, key = { index, comment -> "c$index-${comment.id}" }) { _, comment ->
                                    CommentRow(
                                        comment = comment,
                                        liked = comment.id in state.likedComments,
                                        canLike = comment.id in state.likeableComments,
                                        onLike = { onLikeComment(comment.id) }
                                    )
                                    if (comment.replyCount > 0 && comment.repliesPage != null) {
                                        val expandedReplies = comment.id in state.expandedReplies
                                        TextButton(
                                            onClick = { onToggleReplies(comment) },
                                            modifier = Modifier.padding(start = 52.dp)
                                        ) {
                                            Text(
                                                if (expandedReplies) stringResource(R.string.hide_replies)
                                                else stringResource(R.string.view_replies, comment.replyCount)
                                            )
                                        }
                                        if (expandedReplies) {
                                            Column(modifier = Modifier.padding(start = 40.dp)) {
                                                state.replies[comment.id].orEmpty().forEach { reply ->
                                                    CommentRow(comment = reply, liked = false, canLike = false, onLike = {})
                                                }
                                                if (comment.id in state.repliesLoading) {
                                                    CircularProgressIndicator(modifier = Modifier.padding(12.dp).size(20.dp))
                                                } else if (state.repliesNext.containsKey(comment.id)) {
                                                    TextButton(onClick = { onLoadMoreReplies(comment.id) }) {
                                                        Text(stringResource(R.string.load_more_replies))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                if (state.commentsNextPage != null && state.comments.isNotEmpty()) {
                                    item(key = "comments_more") {
                                        if (state.commentsLoading) {
                                            CircularProgressIndicator(modifier = Modifier.padding(16.dp).size(24.dp))
                                        } else {
                                            TextButton(
                                                onClick = onLoadMoreComments,
                                                modifier = Modifier.padding(horizontal = 8.dp)
                                            ) { Text(stringResource(R.string.load_more_comments)) }
                                        }
                                    }
                                }
                            }

                            val related = state.relatedVideos.ifEmpty { state.streamDetails?.relatedVideos.orEmpty() }
                            if (related.isNotEmpty()) {
                                item(key = "up_next_spacer") {
                                    Spacer(modifier = Modifier.height(8.dp))
                                }
                                items(related, key = { it.id }) { relatedVideo ->
                                    VideoCard(
                                        video = relatedVideo,
                                        onClick = { onPlayRelated(relatedVideo) },
                                        onChannelClick = relatedVideo.channelId.takeIf { it.isNotBlank() }?.let { chId ->
                                            {
                                                onMinimize()
                                                onChannelClick(chId)
                                            }
                                        },
                                        onPlayNext = onPlayNextInQueue,
                                        onPlayAudioOnly = onPlayAudioOnlyRelated,
                                        onDownloadClick = onDownloadClick,
                                        onSaveToPlaylistClick = onSaveRelatedToPlaylist
                                    )
                                }
                            } else if (state.relatedLoading) {
                                item(key = "up_next_skel_spacer") {
                                    Spacer(modifier = Modifier.height(8.dp))
                                }
                                items(3, key = { "up_next_skel_$it" }) {
                                    VideoCardSkeleton()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showQualitySheet) {
        val options = state.streamDetails?.qualityOptions().orEmpty()
        ModalBottomSheet(onDismissRequest = { showQualitySheet = false }) {
            Text(
                text = stringResource(R.string.quality),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            options.forEach { option ->
                ListItem(
                    headlineContent = { Text(BidiUtils.ltr(option.label)) },
                    leadingContent = {
                        RadioButton(
                            selected = !state.audioOnlyMode && state.selectedQuality?.id == option.id,
                            onClick = null
                        )
                    },
                    modifier = Modifier.clickable {
                        onSelectQuality(option)
                        showQualitySheet = false
                    }
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.audio_only)) },
                leadingContent = {
                    RadioButton(selected = state.audioOnlyMode, onClick = null)
                },
                modifier = Modifier.clickable {
                    onSelectQuality(null)
                    showQualitySheet = false
                }
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showCaptionsSheet) {
        ModalBottomSheet(onDismissRequest = { showCaptionsSheet = false }) {
            Text(
                text = stringResource(R.string.captions_label),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.captions_off)) },
                leadingContent = {
                    RadioButton(selected = !state.ccEnabled, onClick = null)
                },
                modifier = Modifier.clickable {
                    onSelectSubtitleTrack(null)
                    showCaptionsSheet = false
                }
            )
            state.subtitleTracks.forEach { track ->
                ListItem(
                    headlineContent = { Text(BidiUtils.isolate(track.label)) },
                    leadingContent = {
                        RadioButton(
                            selected = state.ccEnabled && state.selectedSubtitleId == track.id,
                            onClick = null
                        )
                    },
                    modifier = Modifier.clickable {
                        onSelectSubtitleTrack(track)
                        showCaptionsSheet = false
                    }
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showPlayerSettingsSheet) {
        ModalBottomSheet(onDismissRequest = { showPlayerSettingsSheet = false }) {
            Text(
                text = stringResource(R.string.player_settings),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.quality)) },
                supportingContent = { Text(BidiUtils.ltr(activeQualityPillLabel)) },
                leadingContent = { Icon(Icons.Rounded.HighQuality, contentDescription = null) },
                modifier = Modifier.clickable {
                    showPlayerSettingsSheet = false
                    showQualitySheet = true
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.speed)) },
                supportingContent = { Text(BidiUtils.ltr("${state.playbackSpeed}x")) },
                leadingContent = { Icon(Icons.Rounded.Speed, contentDescription = null) },
                modifier = Modifier.clickable {
                    showPlayerSettingsSheet = false
                    showSpeedSheet = true
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.captions_label)) },
                supportingContent = {
                    val activeCaption = state.subtitleTracks.firstOrNull { it.id == state.selectedSubtitleId }?.label
                    Text(
                        when {
                            state.subtitleTracks.isEmpty() -> stringResource(R.string.no_captions_available)
                            state.ccEnabled && activeCaption != null -> BidiUtils.isolate(activeCaption)
                            else -> stringResource(R.string.captions_off)
                        }
                    )
                },
                leadingContent = { Icon(Icons.Rounded.ClosedCaption, contentDescription = null) },
                modifier = Modifier.clickable {
                    showPlayerSettingsSheet = false
                    if (state.subtitleTracks.isNotEmpty()) {
                        showCaptionsSheet = true
                    } else {
                        Toast.makeText(
                            context,
                            context.getString(R.string.no_captions_available),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.loop_video)) },
                leadingContent = { Icon(Icons.Rounded.Loop, contentDescription = null) },
                trailingContent = {
                    Switch(checked = state.loopVideo, onCheckedChange = { onToggleLoopVideo() })
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.original_audio)) },
                leadingContent = { Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null) },
                trailingContent = {
                    Switch(
                        checked = state.originalAudioLocked,
                        onCheckedChange = { onToggleOriginalAudio(it) }
                    )
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.audio_only)) },
                leadingContent = { Icon(Icons.Rounded.Headphones, contentDescription = null) },
                trailingContent = {
                    Switch(
                        checked = state.audioOnlyMode,
                        onCheckedChange = { enabled ->
                            if (enabled) onSelectQuality(null)
                            else {
                                state.streamDetails?.qualityOptions()?.firstOrNull()?.let(onSelectQuality)
                            }
                        }
                    )
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.sleep_timer)) },
                supportingContent = {
                    val remainingMin = if (state.sleepTimerEndMs > System.currentTimeMillis()) {
                        ((state.sleepTimerEndMs - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(1)
                    } else 0
                    Text(
                        if (remainingMin > 0) stringResource(R.string.sleep_timer_minutes, remainingMin)
                        else stringResource(R.string.sleep_timer_off)
                    )
                },
                leadingContent = { Icon(Icons.Rounded.Speed, contentDescription = null) },
                modifier = Modifier.clickable {
                    showPlayerSettingsSheet = false
                    showSpeedSheet = true
                }
            )
            if (onEnterPip != null) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.pip)) },
                    leadingContent = { Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = null) },
                    modifier = Modifier.clickable {
                        showPlayerSettingsSheet = false
                        onEnterPip()
                    }
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showSpeedSheet) {
        val speeds = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f)
        ModalBottomSheet(onDismissRequest = { showSpeedSheet = false }) {
            Text(
                text = stringResource(R.string.speed),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            speeds.forEach { speed ->
                ListItem(
                    headlineContent = { Text(BidiUtils.ltr("${speed}x")) },
                    leadingContent = {
                        RadioButton(selected = state.playbackSpeed == speed, onClick = null)
                    },
                    modifier = Modifier.clickable {
                        onSelectSpeed(speed)
                        showSpeedSheet = false
                    }
                )
            }
            Text(
                text = stringResource(R.string.sleep_timer),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            androidx.compose.foundation.layout.Row(
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 20.dp)
            ) {
                listOf(0, 15, 30, 60).forEach { m ->
                    FilterChip(
                        selected = (m == 0 && state.sleepTimerEndMs == 0L),
                        onClick = { onSetSleepTimer(m); showSpeedSheet = false },
                        label = {
                            Text(if (m == 0) stringResource(R.string.sleep_timer_off)
                                 else stringResource(R.string.sleep_timer_minutes, m))
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showPlaylistSheet) {
        ModalBottomSheet(onDismissRequest = { showPlaylistSheet = false }) {
            Text(
                text = stringResource(R.string.add_to_playlist),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.create_playlist)) },
                leadingContent = { Icon(Icons.Rounded.Add, contentDescription = null) },
                modifier = Modifier.clickable {
                    showPlaylistSheet = false
                    showCreatePlaylistDialog = true
                }
            )
            playlists.forEach { pl ->
                ListItem(
                    headlineContent = { Text(BidiUtils.isolate(pl.name)) },
                    leadingContent = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null) },
                    modifier = Modifier.clickable {
                        scope.launch {
                            libraryRepository.addToPlaylist(pl.id, video)
                            Toast.makeText(
                                context,
                                context.getString(R.string.added_to_playlist, pl.name),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        showPlaylistSheet = false
                    }
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showChaptersSheet && chapters.isNotEmpty()) {
        ModalBottomSheet(onDismissRequest = { showChaptersSheet = false }) {
            Text(
                text = stringResource(R.string.chapters_label, chapters.size),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)
            ) {
                items(chapters, key = { it.startMs }) { chapter ->
                    ListItem(
                        headlineContent = {
                            Text(
                                text = BidiUtils.isolate(chapter.title),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingContent = {
                            Text(
                                text = BidiUtils.ltr(ChapterParser.format(chapter.startMs)),
                                color = YouTubeRed,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        modifier = Modifier.clickable {
                            onSeekTo(chapter.startMs)
                            showChaptersSheet = false
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showLandscapeCommentsSheet) {
        ModalBottomSheet(onDismissRequest = { showLandscapeCommentsSheet = false }) {
            Text(
                text = stringResource(R.string.comments_label),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            when {
                state.commentsLoading && state.comments.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                }
                state.commentsDisabled -> {
                    Text(
                        text = stringResource(R.string.comments_disabled),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp)
                    )
                }
                state.commentsError -> {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                        Text(
                            text = stringResource(R.string.comments_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = onLoadComments) { Text(stringResource(R.string.retry)) }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp)
                    ) {
                        itemsIndexed(state.comments, key = { idx, c -> "ls-$idx-${c.id}" }) { _, comment ->
                            CommentRow(
                                comment = comment,
                                liked = comment.id in state.likedComments,
                                canLike = comment.id in state.likeableComments,
                                onLike = { onLikeComment(comment.id) }
                            )
                        }
                        if (state.commentsNextPage != null && state.comments.isNotEmpty()) {
                            item(key = "ls_comments_more") {
                                if (state.commentsLoading) {
                                    CircularProgressIndicator(modifier = Modifier.padding(16.dp).size(24.dp))
                                } else {
                                    TextButton(
                                        onClick = onLoadMoreComments,
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    ) { Text(stringResource(R.string.load_more_comments)) }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showCreatePlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text(stringResource(R.string.create_playlist)) },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text(stringResource(R.string.playlist_name_hint)) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = newPlaylistName.trim()
                        if (trimmed.isNotEmpty()) {
                            scope.launch {
                                val id = libraryRepository.createPlaylist(trimmed)
                                libraryRepository.addToPlaylist(id, video)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.added_to_playlist, trimmed),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            newPlaylistName = ""
                            showCreatePlaylistDialog = false
                        }
                    }
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun YouTubeActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    val bg = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.surfaceContainerHigh
    val fg = if (selected) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = bg
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CommentRow(comment: CommentItem, liked: Boolean, canLike: Boolean, onLike: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        if (!comment.avatarUrl.isNullOrBlank()) {
            AsyncImage(
                model = comment.avatarUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
        } else {
            Spacer(modifier = Modifier.size(32.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            val header = listOfNotNull(
                BidiUtils.isolate(comment.author).takeIf { comment.author.isNotBlank() },
                comment.date.takeIf { it.isNotBlank() }
            ).joinToString(" • ")
            Text(
                text = header,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(text = comment.text, style = MaterialTheme.typography.bodyMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val likeCount = comment.likes + if (liked) 1 else 0
                IconButton(onClick = onLike, enabled = canLike && !liked, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.ThumbUp,
                        contentDescription = stringResource(R.string.like),
                        modifier = Modifier.size(18.dp),
                        tint = if (liked) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (likeCount > 0) {
                    Text(
                        text = BidiUtils.formatCount(likeCount.toLong()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
