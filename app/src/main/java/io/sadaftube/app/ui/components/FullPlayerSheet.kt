package io.sadaftube.app.ui.components

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import io.sadaftube.app.R
import io.sadaftube.app.domain.model.StreamOption
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.player.PlayerUiState
import io.sadaftube.app.ui.theme.BidiUtils

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullPlayerOverlay(
    state: PlayerUiState,
    exoPlayer: ExoPlayer,
    onMinimize: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onSelectQuality: (StreamOption?) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onPlayRelated: (VideoItem) -> Unit,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val video = state.currentVideo ?: return
    var showQualitySheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (!state.isFullscreen) Modifier.statusBarsPadding() else Modifier)
        ) {
            // Video surface container
            Box(
                modifier = if (state.isFullscreen) {
                    Modifier.fillMaxSize().background(Color.Black)
                } else {
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)
                }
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
                                useController = true
                                setShowNextButton(false)
                                setShowPreviousButton(false)
                            }
                        },
                        update = { view ->
                            if (view.player !== exoPlayer) {
                                view.player = exoPlayer
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Top overlay controls (Minimize + Fullscreen)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopStart)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onMinimize) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.minimize),
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = onToggleFullscreen) {
                        Icon(
                            imageVector = if (state.isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                            contentDescription = stringResource(R.string.fullscreen),
                            tint = Color.White
                        )
                    }
                }

                if (state.isLoading || state.isBuffering) {
                    CircularProgressIndicator(
                        color = Color.White,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }

            if (!state.isFullscreen) {
                if (state.errorMessage != null && state.streamDetails == null) {
                    ExtractorErrorState(
                        errorDetail = state.errorMessage,
                        onRetry = onRetry,
                        onOpenSettings = onOpenSettings,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f)
                    ) {
                        item(key = "header") {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = BidiUtils.isolate(video.title),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                val viewsText = if (video.viewCount >= 0) {
                                    stringResource(R.string.views_format, BidiUtils.formatCount(video.viewCount))
                                } else ""
                                val meta = listOfNotNull(
                                    viewsText.takeIf { it.isNotBlank() },
                                    video.uploadDate.takeIf { it.isNotBlank() }?.let { BidiUtils.isolate(it) }
                                ).joinToString(" • ")
                                if (meta.isNotEmpty()) {
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                // Channel row
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (!video.channelAvatarUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = video.channelAvatarUrl,
                                            contentDescription = video.channelName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = BidiUtils.isolate(video.channelName),
                                            style = MaterialTheme.typography.titleSmall,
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

                                Spacer(modifier = Modifier.height(12.dp))

                                // Quick player controls row: Quality + Speed
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AssistChip(
                                        onClick = { showQualitySheet = true },
                                        label = {
                                            val label = when {
                                                state.audioOnlyMode -> stringResource(R.string.audio_only)
                                                state.selectedQuality != null -> BidiUtils.ltr(state.selectedQuality.label)
                                                else -> stringResource(R.string.quality)
                                            }
                                            Text(label)
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.HighQuality,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    )
                                    AssistChip(
                                        onClick = { showSpeedSheet = true },
                                        label = { Text(BidiUtils.ltr("${state.playbackSpeed}x")) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.Speed,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    )
                                }
                            }
                            HorizontalDivider()
                        }

                        val related = state.streamDetails?.relatedVideos.orEmpty()
                        if (related.isNotEmpty()) {
                            item(key = "up_next_label") {
                                Text(
                                    text = stringResource(R.string.up_next),
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                                )
                            }
                            items(related, key = { it.id }) { relatedVideo ->
                                CompactVideoRow(
                                    video = relatedVideo,
                                    onClick = { onPlayRelated(relatedVideo) }
                                )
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

    if (showSpeedSheet) {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f)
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
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
