package io.sadaftube.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.sadaftube.app.R
import io.sadaftube.app.data.network.SponsorSegment
import io.sadaftube.app.ui.theme.BidiUtils
import io.sadaftube.app.ui.theme.YouTubeRed
import kotlinx.coroutines.flow.StateFlow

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
        "%02d:%02d".format(mins, secs)
    }
}

/**
 * Custom YouTube-style on-screen controls overlay featuring:
 * - Top bar: minimize chevron, resolution pill (`1080p60`), speed pill (`1.0x`), CC toggle, gear settings, fullscreen
 * - Center row: Previous / `-10s`, large translucent Play/Pause circle, Next button
 * - Bottom bar: `04:12 / 12:45` timestamp (or red `● LIVE`), inline green `Sponsor (Skipped)` undo label,
 *   fullscreen toggle, and interactive red seekbar with colored SponsorBlock timeline segments & tick markers.
 */
@Composable
fun YouTubePlayerControlsOverlay(
    visible: Boolean,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isLive: Boolean,
    isFullscreen: Boolean,
    qualityLabel: String,
    speedLabel: String,
    ccEnabled: Boolean,
    hasPreviousInQueue: Boolean,
    hasNextAction: Boolean,
    positionMsFlow: StateFlow<Long>,
    bufferedPositionMsFlow: StateFlow<Long>,
    durationMs: Long,
    sponsorSegments: List<SponsorSegment>,
    lastSkippedCategory: String?,
    onMinimize: () -> Unit,
    onQualityClick: () -> Unit,
    onSpeedClick: () -> Unit,
    onCaptionsClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPreviousOrRewind: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onUndoSponsorSkip: () -> Unit,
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

    Box(modifier = modifier.fillMaxSize()) {
        // Always show a subtle bottom red progress line when controls are hidden (YouTube feel)
        if (!visible && !isLive && effectiveDuration > 0L) {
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
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.62f),
                                Color.Black.copy(alpha = 0.16f),
                                Color.Black.copy(alpha = 0.68f)
                            )
                        )
                    )
            ) {
                // TOP BAR: ∨   [1080p60] [1.0x] [CC] [⚙] [⛶]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onMinimize, modifier = Modifier.size(38.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.minimize),
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Resolution Pill (e.g. 1080p60)
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.35f))
                                .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                                .clickable(onClick = onQualityClick)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = BidiUtils.ltr(qualityLabel),
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp
                                )
                            )
                        }

                        // Speed Pill (e.g. 1.0x)
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.35f))
                                .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                                .clickable(onClick = onSpeedClick)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = BidiUtils.ltr(speedLabel),
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp
                                )
                            )
                        }

                        // CC Captions button
                        IconButton(onClick = onCaptionsClick, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = if (ccEnabled) Icons.Rounded.ClosedCaption else Icons.Outlined.ClosedCaption,
                                contentDescription = stringResource(R.string.captions_label),
                                tint = if (ccEnabled) Color.White else Color.White.copy(alpha = 0.9f),
                                modifier = Modifier.size(23.dp)
                            )
                        }

                        // Settings Gear button
                        IconButton(onClick = onSettingsClick, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = stringResource(R.string.player_settings),
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        // Fullscreen toggle
                        IconButton(onClick = onToggleFullscreen, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                contentDescription = stringResource(R.string.fullscreen),
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                // CENTER CONTROLS: Previous/-10s   Play/Pause   Next
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 18.dp)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Left circle: Previous in queue or Replay 10s
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.32f))
                            .clickable(onClick = onPreviousOrRewind),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (hasPreviousInQueue) Icons.Rounded.SkipPrevious else Icons.Rounded.Replay10,
                            contentDescription = stringResource(
                                if (hasPreviousInQueue) R.string.previous_track else R.string.seek_backward
                            ),
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    // Center large Play/Pause translucent circle
                    Box(
                        modifier = Modifier
                            .size(62.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.44f))
                            .clickable(onClick = onTogglePlayPause),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isBuffering) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(30.dp)
                            )
                        } else {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                                tint = Color.White,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }

                    // Right circle: Next track / video
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(
                                if (hasNextAction) Color.Black.copy(alpha = 0.32f)
                                else Color.Black.copy(alpha = 0.14f)
                            )
                            .clickable(enabled = hasNextAction, onClick = onNext),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.next_track),
                            tint = if (hasNextAction) Color.White else Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                // BOTTOM BAR: Timestamp + inline green SponsorBlock status + fullscreen + custom red seekbar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                            } else {
                                Text(
                                    text = BidiUtils.ltr("${formatTimeMs(displayPosMs)} / ${formatTimeMs(effectiveDuration)}"),
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp
                                    )
                                )
                            }

                            // Inline green SponsorBlock label (exact match to screenshot) — tap to Undo!
                            val skippedLabel = lastSkippedCategory?.replaceFirstChar { it.uppercaseChar() }
                            if (skippedLabel != null) {
                                Text(
                                    text = stringResource(R.string.sponsor_skipped_inline, skippedLabel),
                                    color = SponsorGreen,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    ),
                                    modifier = Modifier.clickable(onClick = onUndoSponsorSkip)
                                )
                            }
                        }

                        IconButton(onClick = onToggleFullscreen, modifier = Modifier.size(30.dp)) {
                            Icon(
                                imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                contentDescription = stringResource(R.string.fullscreen),
                                tint = Color.White,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }

                    if (!isLive) {
                        Spacer(modifier = Modifier.height(2.dp))
                        SponsorBlockSeekBar(
                            positionMs = displayPosMs,
                            bufferedMs = bufferedMs,
                            durationMs = effectiveDuration,
                            segments = sponsorSegments,
                            activeCategory = lastSkippedCategory,
                            isDragging = isDragging,
                            onDragStart = { frac ->
                                isDragging = true
                                dragFraction = frac
                            },
                            onDragChange = { frac ->
                                dragFraction = frac
                            },
                            onDragEnd = { frac ->
                                isDragging = false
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
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SponsorBlockSeekBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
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
            val trackH = if (isDragging) 6.dp.toPx() else 4.dp.toPx()
            val centerY = size.height / 2f + 2.dp.toPx()
            val topY = centerY - trackH / 2f
            val corner = CornerRadius(trackH / 2f, trackH / 2f)

            // 1. Unplayed background track
            drawRoundRect(
                color = Color.White.copy(alpha = 0.36f),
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

            // 4. SponsorBlock segment bars + vertical edge tick marks + triangle marker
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
                // Crisp vertical start & end tick markers matching the screenshot
                val tickH = 12.dp.toPx()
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
                // Downward triangle marker above active/skipped segment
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

            // 5. Draggable YouTube Red scrubber thumb
            val thumbRadius = if (isDragging) 9.dp.toPx() else 7.dp.toPx()
            val thumbX = (size.width * playedFrac).coerceIn(thumbRadius, (size.width - thumbRadius).coerceAtLeast(thumbRadius))
            drawCircle(
                color = YouTubeRed,
                radius = thumbRadius,
                center = Offset(thumbX, centerY)
            )
        }
    }
}
