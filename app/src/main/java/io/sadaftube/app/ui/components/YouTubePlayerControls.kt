package io.sadaftube.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size as CoilSize
import io.sadaftube.app.R
import io.sadaftube.app.data.network.SponsorSegment
import io.sadaftube.app.domain.model.StoryboardFrame
import io.sadaftube.app.domain.model.StoryboardLevel
import io.sadaftube.app.domain.model.VideoChapter
import io.sadaftube.app.ui.theme.BidiUtils
import io.sadaftube.app.ui.theme.YouTubeRed
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

private val SponsorGreen = Color(0xFF22C55E)
private val SponsorYellow = Color(0xFFEAB308)
private val SponsorPink = Color(0xFFEC4899)
private val SponsorCyan = Color(0xFF06B6D4)
private val SponsorBlue = Color(0xFF3B82F6)

private fun sponsorSegmentColor(category: String): Color = when (category.lowercase()) {
    "sponsor" -> SponsorGreen
    "selfpromo" -> SponsorYellow
    "interaction" -> SponsorPink
    "intro" -> SponsorCyan
    "outro" -> SponsorBlue
    else -> SponsorGreen
}

private fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, mins, secs)
    } else {
        "%d:%02d".format(mins, secs)
    }
}

private fun chapterAt(chapters: List<VideoChapter>, positionMs: Long): VideoChapter? {
    if (chapters.isEmpty()) return null
    return chapters.lastOrNull { it.startMs <= positionMs } ?: chapters.firstOrNull()
}

/**
 * Player controls overlay matching YouTube's official mobile Android player (2025/2026 redesign):
 * - Soft top & bottom gradient scrims only (no heavy full-screen dimming when paused)
 * - Clean top bar: minimize chevron (+ title/channel in landscape), Autoplay toggle, CC underline toggle, Settings gear
 * - Dead-center single translucent circular Play/Pause button (NO Next/Previous clutter on single videos;
 *   Previous/Next appear only when actively playing a playlist/queue)
 * - Bottom bar: `0:42 / 12:45` (or red `● LIVE`), clickable current chapter label, SponsorBlock undo pill,
 *   larger circular fullscreen toggle button, interactive red seekbar with chapter gap ticks,
 *   SponsorBlock colored segments, and floating 16:9 storyboard seek-preview thumbnail above the thumb
 * - Landscape quick-action pill bar below the seekbar (Like, Dislike, Comments, Save, Share) + Chapters shortcut
 */
@Composable
fun YouTubePlayerControlsOverlay(
    visible: Boolean,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isLive: Boolean,
    isFullscreen: Boolean,
    videoTitle: String,
    channelName: String,
    ccEnabled: Boolean,
    autoplayEnabled: Boolean,
    hasActiveQueue: Boolean,
    hasPreviousInQueue: Boolean,
    hasNextInQueue: Boolean,
    positionMsFlow: StateFlow<Long>,
    bufferedPositionMsFlow: StateFlow<Long>,
    durationMs: Long,
    storyboard: StoryboardLevel?,
    chapters: List<VideoChapter>,
    sponsorSegments: List<SponsorSegment>,
    lastSkippedCategory: String?,
    isLiked: Boolean,
    likeCount: Long,
    showDislikes: Boolean,
    dislikeCount: Long,
    onMinimize: () -> Unit,
    onToggleAutoplay: () -> Unit,
    onCaptionsClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPreviousInQueue: () -> Unit,
    onNextInQueue: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onUndoSponsorSkip: () -> Unit,
    onChaptersClick: () -> Unit,
    onLikeClick: () -> Unit,
    onCommentsClick: () -> Unit,
    onSaveClick: () -> Unit,
    onShareClick: () -> Unit,
    zoomToFill: Boolean = false,
    onToggleZoomToFill: () -> Unit = {},
    onScrubStateChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val positionMs by positionMsFlow.collectAsState()
    val bufferedMs by bufferedPositionMsFlow.collectAsState()
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val effectiveDuration = durationMs.coerceAtLeast(0L)
    val displayPosMs = if (isDragging && effectiveDuration > 0L) {
        (dragFraction * effectiveDuration).toLong()
    } else {
        positionMs
    }
    val currentChapter = remember(chapters, displayPosMs) { chapterAt(chapters, displayPosMs) }
    val showOverlay = visible || isDragging

    // Keep fetched storyboard sprite sheets cached in memory per video so scrubbing stays silky smooth.
    val sheetCache = remember(storyboard) { mutableStateMapOf<String, ImageBitmap>() }
    val previewFrame: StoryboardFrame? = remember(storyboard, displayPosMs, effectiveDuration, isDragging, isLive) {
        if (!isDragging || isLive || storyboard == null || effectiveDuration <= 0L) null
        else storyboard.frameAt(displayPosMs, effectiveDuration)
    }

    val context = LocalContext.current
    val previewSheetUrl = previewFrame?.sheetUrl
    LaunchedEffect(previewSheetUrl) {
        if (previewSheetUrl.isNullOrBlank() || sheetCache.containsKey(previewSheetUrl)) return@LaunchedEffect
        val loader = SingletonImageLoader.get(context)
        val request = ImageRequest.Builder(context)
            .data(previewSheetUrl)
            .size(CoilSize.ORIGINAL)
            .allowHardware(false)
            .build()
        val result = loader.execute(request)
        if (result is SuccessResult) {
            val bmp = (result.image as? BitmapImage)?.bitmap
            if (bmp != null) {
                sheetCache[previewSheetUrl] = bmp.asImageBitmap()
            }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(modifier = modifier.fillMaxSize()) {
            // Subtle bottom-edge red progress line while controls are hidden in portrait
            if (!showOverlay && !isLive && effectiveDuration > 0L && !isFullscreen) {
                val frac = (positionMs.toFloat() / effectiveDuration.toFloat()).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .align(Alignment.BottomCenter)
                        .background(Color.White.copy(alpha = 0.25f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(frac)
                            .height(2.5.dp)
                            .background(YouTubeRed)
                    )
                }
            }

            AnimatedVisibility(
                visible = showOverlay,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Soft top gradient scrim only (no full-screen dimming when paused — YouTube Oct 2025 style)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isFullscreen) 96.dp else 72.dp)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.58f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )

                    // Soft bottom gradient scrim only
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isFullscreen) 172.dp else 112.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.72f)
                                    )
                                )
                            )
                    )

                    val safeHorizontalModifier = if (isFullscreen) {
                        Modifier
                            .displayCutoutPadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp)
                    } else {
                        Modifier.padding(horizontal = 8.dp)
                    }

                    // TOP BAR: ∨  (title/channel in fullscreen)      [Autoplay] [CC] [⚙]
                    if (!isDragging) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .then(safeHorizontalModifier)
                                .padding(top = if (isFullscreen) 12.dp else 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = if (isFullscreen) onToggleFullscreen else onMinimize,
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = stringResource(
                                            if (isFullscreen) R.string.fullscreen else R.string.minimize
                                        ),
                                        tint = Color.White,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }

                                if (isFullscreen && videoTitle.isNotBlank()) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = BidiUtils.isolate(videoTitle),
                                            color = Color.White,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 15.sp
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (channelName.isNotBlank()) {
                                            Text(
                                                text = BidiUtils.isolate(channelName),
                                                color = Color.White.copy(alpha = 0.78f),
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                // YouTube-style Fit / Fill screen button in landscape (zero quality loss, preserves aspect ratio)
                                if (isFullscreen) {
                                    IconButton(onClick = onToggleZoomToFill, modifier = Modifier.size(38.dp)) {
                                        Icon(
                                            imageVector = androidx.compose.material.icons.Icons.Rounded.FitScreen,
                                            contentDescription = stringResource(R.string.toggle_zoom_fill),
                                            tint = if (zoomToFill) Color(0xFF3EA6FF) else Color.White,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }

                                // YouTube-style compact Autoplay switch pill
                                YouTubeAutoplayToggle(
                                    enabled = autoplayEnabled,
                                    onToggle = onToggleAutoplay,
                                    modifier = Modifier.padding(end = 6.dp)
                                )

                                // CC button with crisp white underline indicator when active
                                IconButton(onClick = onCaptionsClick, modifier = Modifier.size(38.dp)) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = if (ccEnabled) Icons.Rounded.ClosedCaption else Icons.Outlined.ClosedCaption,
                                            contentDescription = stringResource(R.string.captions_label),
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp)
                                        )
                                        if (ccEnabled) {
                                            Spacer(modifier = Modifier.height(1.dp))
                                            Box(
                                                modifier = Modifier
                                                    .width(18.dp)
                                                    .height(2.dp)
                                                    .background(Color.White, RoundedCornerShape(1.dp))
                                            )
                                        }
                                    }
                                }

                                // Settings gear button (Quality, Speed, Captions, Loop, Audio, Sleep Timer, PiP)
                                IconButton(onClick = onSettingsClick, modifier = Modifier.size(38.dp)) {
                                    Icon(
                                        imageVector = Icons.Outlined.Settings,
                                        contentDescription = stringResource(R.string.player_settings),
                                        tint = Color.White,
                                        modifier = Modifier.size(23.dp)
                                    )
                                }
                            }
                        }
                    }

                    // CENTER CONTROLS: Single clean Play/Pause circle (YouTube style).
                    // Previous/Next buttons appear ONLY when playing an active playlist/queue.
                    if (!isDragging) {
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isFullscreen) 44.dp else 32.dp)
                        ) {
                            if (hasActiveQueue) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = if (hasPreviousInQueue) 0.42f else 0.18f))
                                        .clickable(enabled = hasPreviousInQueue, onClick = onPreviousInQueue),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SkipPrevious,
                                        contentDescription = stringResource(R.string.previous_track),
                                        tint = if (hasPreviousInQueue) Color.White else Color.White.copy(alpha = 0.38f),
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .size(if (isFullscreen) 72.dp else 64.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.45f))
                                    .clickable(onClick = onTogglePlayPause),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isBuffering) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(32.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                                        tint = Color.White,
                                        modifier = Modifier.size(if (isFullscreen) 44.dp else 40.dp)
                                    )
                                }
                            }

                            if (hasActiveQueue) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = if (hasNextInQueue) 0.42f else 0.18f))
                                        .clickable(enabled = hasNextInQueue, onClick = onNextInQueue),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SkipNext,
                                        contentDescription = stringResource(R.string.next_track),
                                        tint = if (hasNextInQueue) Color.White else Color.White.copy(alpha = 0.38f),
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                        }
                    }

                    // BOTTOM BAR: floating scrub preview + timestamp/chapter + circular fullscreen + seekbar + landscape pill bar
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .then(safeHorizontalModifier)
                            .padding(
                                start = 4.dp,
                                end = 4.dp,
                                bottom = if (isFullscreen) 12.dp else 4.dp
                            )
                    ) {
                        // Floating storyboard thumbnail + timestamp bubble directly above scrubber thumb while dragging
                        if (isDragging && !isLive && effectiveDuration > 0L) {
                            SeekPreviewBubble(
                                dragFraction = dragFraction,
                                displayPosMs = displayPosMs,
                                chapterTitle = currentChapter?.title,
                                previewFrame = previewFrame,
                                sheetBitmap = previewSheetUrl?.let { sheetCache[it] },
                                isFullscreen = isFullscreen
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }

                        // Timestamp / LIVE badge / active chapter / SponsorBlock undo   +   circular Fullscreen toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (isLive) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(YouTubeRed)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(R.string.live).uppercase(),
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp
                                            )
                                        )
                                    }
                                } else {
                                    val timeText = buildAnnotatedString {
                                        withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold)) {
                                            append(formatTimeMs(displayPosMs))
                                        }
                                        withStyle(SpanStyle(color = Color.White.copy(alpha = 0.72f), fontWeight = FontWeight.Normal)) {
                                            append(" / ")
                                            append(formatTimeMs(effectiveDuration))
                                        }
                                    }
                                    Text(
                                        text = timeText,
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                                        maxLines = 1
                                    )
                                }

                                // Clickable current chapter title (classic YouTube inline chapter chip)
                                if (currentChapter != null && !isLive && !isDragging) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable(onClick = onChaptersClick)
                                            .padding(horizontal = 2.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "• ${BidiUtils.isolate(currentChapter.title)}",
                                            color = Color.White.copy(alpha = 0.92f),
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 12.5.sp
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = stringResource(R.string.chapters_short),
                                            tint = Color.White.copy(alpha = 0.9f),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }

                                // Inline SponsorBlock undo label
                                val skippedLabel = lastSkippedCategory?.replaceFirstChar { it.uppercaseChar() }
                                if (skippedLabel != null && !isDragging) {
                                    Text(
                                        text = stringResource(R.string.sponsor_skipped_inline, skippedLabel),
                                        color = SponsorGreen,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp
                                        ),
                                        maxLines = 1,
                                        modifier = Modifier.clickable(onClick = onUndoSponsorSkip)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            // Larger circular fullscreen toggle button (YouTube Oct 2025 redesign)
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.42f))
                                    .clickable(onClick = onToggleFullscreen),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                    contentDescription = stringResource(R.string.fullscreen),
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        if (!isLive) {
                            Spacer(modifier = Modifier.height(2.dp))
                            SponsorBlockSeekBar(
                                positionMs = displayPosMs,
                                bufferedMs = bufferedMs,
                                durationMs = effectiveDuration,
                                chapters = chapters,
                                segments = sponsorSegments,
                                activeCategory = lastSkippedCategory,
                                isDragging = isDragging,
                                onDragStart = { frac ->
                                    isDragging = true
                                    dragFraction = frac
                                    onScrubStateChange(true)
                                },
                                onDragChange = { frac ->
                                    dragFraction = frac
                                },
                                onDragEnd = { frac ->
                                    isDragging = false
                                    onScrubStateChange(false)
                                    if (effectiveDuration > 0L) {
                                        onSeekTo((frac * effectiveDuration).toLong())
                                    }
                                },
                                onTapSeek = { frac ->
                                    if (effectiveDuration > 0L) {
                                        onSeekTo((frac * effectiveDuration).toLong())
                                    }
                                }
                            )
                        } else {
                            Spacer(modifier = Modifier.height(8.dp))
                        }

                        // Landscape quick-action pill bar (YouTube Oct 2025 mobile redesign)
                        if (isFullscreen && !isDragging) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                // Bottom-left translucent pill bar: Like | Dislike | Comments | Save | Share
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.45f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    LandscapePillAction(
                                        icon = if (isLiked) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp,
                                        label = if (likeCount >= 0L) BidiUtils.formatCount(likeCount) else null,
                                        contentDescription = stringResource(R.string.like_action),
                                        tint = if (isLiked) YouTubeRed else Color.White,
                                        onClick = onLikeClick
                                    )
                                    if (showDislikes) {
                                        LandscapePillAction(
                                            icon = Icons.Outlined.ThumbDown,
                                            label = if (dislikeCount >= 0L) BidiUtils.formatCount(dislikeCount) else null,
                                            contentDescription = null,
                                            tint = Color.White,
                                            onClick = {}
                                        )
                                    }
                                    LandscapePillAction(
                                        icon = Icons.AutoMirrored.Rounded.Comment,
                                        label = null,
                                        contentDescription = stringResource(R.string.comments_label),
                                        tint = Color.White,
                                        onClick = onCommentsClick
                                    )
                                    LandscapePillAction(
                                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                        label = null,
                                        contentDescription = stringResource(R.string.add_to_playlist),
                                        tint = Color.White,
                                        onClick = onSaveClick
                                    )
                                    LandscapePillAction(
                                        icon = Icons.Rounded.Share,
                                        label = null,
                                        contentDescription = stringResource(R.string.share),
                                        tint = Color.White,
                                        onClick = onShareClick
                                    )
                                }

                                if (chapters.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.45f))
                                            .clickable(onClick = onChaptersClick)
                                            .padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ViewList,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.chapters_short),
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 12.5.sp
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YouTubeAutoplayToggle(
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val thumbOffset by animateDpAsState(
        targetValue = if (enabled) 14.dp else 0.dp,
        label = "autoplay_thumb_offset"
    )
    Box(
        modifier = modifier
            .width(34.dp)
            .height(20.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (enabled) 0.45f else 0.25f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggle
            )
            .padding(2.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(16.dp)
                .clip(CircleShape)
                .background(if (enabled) Color.White else Color.White.copy(alpha = 0.85f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (enabled) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                contentDescription = stringResource(R.string.autoplay_label),
                tint = Color.Black,
                modifier = Modifier.size(11.dp)
            )
        }
    }
}

@Composable
private fun LandscapePillAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String?,
    contentDescription: String?,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                color = Color.White,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp
                )
            )
        }
    }
}

@Composable
private fun SeekPreviewBubble(
    dragFraction: Float,
    displayPosMs: Long,
    chapterTitle: String?,
    previewFrame: StoryboardFrame?,
    sheetBitmap: ImageBitmap?,
    isFullscreen: Boolean
) {
    val thumbW = if (isFullscreen) 176.dp else 136.dp
    val thumbH = if (isFullscreen) 99.dp else 76.dp
    val hasImage = previewFrame != null && sheetBitmap != null
    val density = LocalDensity.current

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val containerPx = with(density) { maxWidth.toPx() }
        val bubbleW = if (hasImage) thumbW else 110.dp
        val bubblePx = with(density) { bubbleW.toPx() }
        val centerX = (containerPx * dragFraction.coerceIn(0f, 1f))
        val clampedLeftPx = (centerX - bubblePx / 2f)
            .coerceIn(0f, (containerPx - bubblePx).coerceAtLeast(0f))

        Column(
            modifier = Modifier
                .offset { IntOffset(clampedLeftPx.roundToInt(), 0) }
                .width(bubbleW),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (hasImage && previewFrame != null && sheetBitmap != null) {
                Box(
                    modifier = Modifier
                        .size(width = thumbW, height = thumbH)
                        .shadow(8.dp, RoundedCornerShape(8.dp))
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black)
                        .border(1.5.dp, Color.White, RoundedCornerShape(8.dp))
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        // Clamp source bounds to actual bitmap dimensions (YouTube occasionally returns
                        // sprite sheets a few pixels narrower than cols * frameWidth).
                        val maxW = sheetBitmap.width
                        val maxH = sheetBitmap.height
                        if (maxW > 0 && maxH > 0) {
                            val srcX = previewFrame.x.coerceIn(0, maxW - 1)
                            val srcY = previewFrame.y.coerceIn(0, maxH - 1)
                            val srcW = previewFrame.width.coerceIn(1, maxW - srcX)
                            val srcH = previewFrame.height.coerceIn(1, maxH - srcY)
                            drawImage(
                                image = sheetBitmap,
                                srcOffset = IntOffset(srcX, srcY),
                                srcSize = IntSize(srcW, srcH),
                                dstOffset = IntOffset.Zero,
                                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(5.dp))
            }

            if (!chapterTitle.isNullOrBlank()) {
                Text(
                    text = BidiUtils.isolate(chapterTitle),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                Spacer(modifier = Modifier.height(3.dp))
            }

            Text(
                text = BidiUtils.ltr(formatTimeMs(displayPosMs)),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun SponsorBlockSeekBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    chapters: List<VideoChapter>,
    segments: List<SponsorSegment>,
    activeCategory: String?,
    isDragging: Boolean,
    onDragStart: (Float) -> Unit,
    onDragChange: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
    onTapSeek: (Float) -> Unit
) {
    val safeDur = durationMs.coerceAtLeast(1L).toFloat()
    val playedFrac = (positionMs.toFloat() / safeDur).coerceIn(0f, 1f)
    val bufferedFrac = (bufferedMs.toFloat() / safeDur).coerceIn(playedFrac, 1f)

    var lastFrac by remember { mutableFloatStateOf(playedFrac) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onTapSeek(frac)
                }
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        lastFrac = frac
                        onDragStart(frac)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val frac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        lastFrac = frac
                        onDragChange(frac)
                    },
                    onDragEnd = { onDragEnd(lastFrac) },
                    onDragCancel = { onDragEnd(lastFrac) }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
        ) {
            val trackH = if (isDragging) 5.dp.toPx() else 3.dp.toPx()
            val centerY = size.height / 2f + 2.dp.toPx()
            val topY = centerY - trackH / 2f
            val corner = CornerRadius(trackH / 2f, trackH / 2f)

            // 1. Unplayed background track
            drawRoundRect(
                color = Color.White.copy(alpha = 0.34f),
                topLeft = Offset(0f, topY),
                size = Size(size.width, trackH),
                cornerRadius = corner
            )

            // 2. Buffered track
            if (bufferedFrac > 0f) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.56f),
                    topLeft = Offset(0f, topY),
                    size = Size(size.width * bufferedFrac, trackH),
                    cornerRadius = corner
                )
            }

            // 3. Played track (YouTube Red)
            if (playedFrac > 0f) {
                drawRoundRect(
                    color = YouTubeRed,
                    topLeft = Offset(0f, topY),
                    size = Size(size.width * playedFrac, trackH),
                    cornerRadius = corner
                )
            }

            // 4. Chapter boundary gap markers (classic YouTube timeline segments)
            if (chapters.size > 1 && durationMs > 0L) {
                val gapW = 2.dp.toPx()
                chapters.drop(1).forEach { ch ->
                    val frac = (ch.startMs.toFloat() / safeDur).coerceIn(0.01f, 0.99f)
                    drawRect(
                        color = Color.Black.copy(alpha = 0.72f),
                        topLeft = Offset(size.width * frac - gapW / 2f, topY - 0.5.dp.toPx()),
                        size = Size(gapW, trackH + 1.dp.toPx())
                    )
                }
            }

            // 5. SponsorBlock segment bars + vertical edge tick marks + triangle marker
            segments.forEach { seg ->
                val startFrac = (seg.startMs.toFloat() / safeDur).coerceIn(0f, 1f)
                val endFrac = (seg.endMs.toFloat() / safeDur).coerceIn(startFrac, 1f)
                if (endFrac <= startFrac) return@forEach

                val segColor = sponsorSegmentColor(seg.category)
                val sx = size.width * startFrac
                val ex = size.width * endFrac
                drawRect(
                    color = segColor,
                    topLeft = Offset(sx, topY),
                    size = Size((ex - sx).coerceAtLeast(2.dp.toPx()), trackH)
                )
                val tickH = 10.dp.toPx()
                val tickW = 2.dp.toPx()
                drawRect(
                    color = segColor,
                    topLeft = Offset(sx - tickW / 2f, centerY - tickH / 2f),
                    size = Size(tickW, tickH)
                )
                drawRect(
                    color = segColor,
                    topLeft = Offset(ex - tickW / 2f, centerY - tickH / 2f),
                    size = Size(tickW, tickH)
                )
                if (activeCategory != null && seg.category.equals(activeCategory, ignoreCase = true)) {
                    val midX = (sx + ex) / 2f
                    val triBottomY = topY - 2.dp.toPx()
                    val triTopY = triBottomY - 5.dp.toPx()
                    val triHalfW = 4.5.dp.toPx()
                    val path = Path().apply {
                        moveTo(midX, triBottomY)
                        lineTo(midX - triHalfW, triTopY)
                        lineTo(midX + triHalfW, triTopY)
                        close()
                    }
                    drawPath(path = path, color = segColor)
                }
            }

            // 6. Draggable YouTube Red scrubber thumb
            val thumbRadius = if (isDragging) 9.5.dp.toPx() else 6.5.dp.toPx()
            val thumbX = (size.width * playedFrac).coerceIn(thumbRadius, (size.width - thumbRadius).coerceAtLeast(thumbRadius))
            drawCircle(
                color = YouTubeRed,
                radius = thumbRadius,
                center = Offset(thumbX, centerY)
            )
        }
    }
}
