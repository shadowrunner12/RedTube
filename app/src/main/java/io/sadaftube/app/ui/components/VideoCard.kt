package io.sadaftube.app.ui.components

import android.content.Intent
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.sadaftube.app.R
import io.sadaftube.app.domain.model.ChannelItem
import io.sadaftube.app.domain.model.PlaylistSummary
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.ui.theme.BidiTitleText
import io.sadaftube.app.ui.theme.BidiUtils
import io.sadaftube.app.ui.theme.YouTubeRed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoCard(
    video: VideoItem,
    onClick: () -> Unit,
    onChannelClick: (() -> Unit)? = null,
    onPlayNext: ((VideoItem) -> Unit)? = null,
    onPlayAudioOnly: ((VideoItem) -> Unit)? = null,
    onDownloadClick: ((VideoItem) -> Unit)? = null,
    onSaveToPlaylistClick: ((VideoItem) -> Unit)? = null,
    likeCount: Long = -1L,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showMenuSheet by remember { mutableStateOf(false) }
    var thumbFallbackStep by remember(video.id, video.thumbnailUrl) { androidx.compose.runtime.mutableIntStateOf(0) }
    val activeThumbUrl = remember(video.id, video.thumbnailUrl, thumbFallbackStep) {
        when (thumbFallbackStep) {
            0 -> video.highResThumbnailUrl()
            1 -> video.fallbackThumbnailUrl()
            else -> video.thumbnailUrl
        }
    }
    val isolatedChannel = remember(video.channelName) { BidiUtils.isolate(video.channelName) }
    val durationText = remember(video.durationSeconds, video.isLive) {
        if (video.isLive) "" else BidiUtils.formatDuration(video.durationSeconds)
    }
    val viewsText = if (video.viewCount >= 0) {
        if (video.isLive) {
            stringResource(R.string.watching_live_format, BidiUtils.formatCount(video.viewCount))
        } else {
            stringResource(R.string.views_format, BidiUtils.formatCount(video.viewCount))
        }
    } else ""
    val likesText = if (!video.isLive && likeCount >= 0L) {
        stringResource(R.string.likes_format, BidiUtils.formatCount(likeCount))
    } else ""

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(bottom = 16.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            AsyncImage(
                model = activeThumbUrl,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                onError = {
                    if (thumbFallbackStep == 0 && activeThumbUrl != video.thumbnailUrl) {
                        thumbFallbackStep = 1
                    } else if (thumbFallbackStep == 1 && activeThumbUrl != video.thumbnailUrl) {
                        thumbFallbackStep = 2
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            if (video.isLive) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(YouTubeRed)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                    )
                    Text(
                        text = stringResource(R.string.live).uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                }
            } else if (durationText.isNotEmpty()) {
                Text(
                    text = durationText,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.84f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 4.dp),
            verticalAlignment = Alignment.Top
        ) {
            // Always render 36dp circular avatar (photo or YouTube-style initial fallback)
            ChannelAvatarCircle(
                avatarUrl = video.channelAvatarUrl,
                channelName = video.channelName,
                sizeDp = 36,
                onClick = onChannelClick
            )
            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                BidiTitleText(
                    text = video.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2
                )

                val metaParts = buildList {
                    if (isolatedChannel.isNotBlank()) add(isolatedChannel)
                    if (viewsText.isNotBlank()) add(viewsText)
                    if (likesText.isNotBlank()) add(likesText)
                    if (!video.isLive && video.uploadDate.isNotBlank()) add(BidiUtils.isolate(video.uploadDate))
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = { showMenuSheet = true },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.more_options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    if (showMenuSheet) {
        ModalBottomSheet(onDismissRequest = { showMenuSheet = false }) {
            Text(
                text = BidiUtils.isolate(video.title),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            if (onPlayNext != null) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.play_next_in_queue)) },
                    leadingContent = { Icon(Icons.Rounded.QueuePlayNext, contentDescription = null) },
                    modifier = Modifier.clickable {
                        showMenuSheet = false
                        onPlayNext(video)
                    }
                )
            }
            if (onPlayAudioOnly != null) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.audio_only)) },
                    leadingContent = { Icon(Icons.Rounded.Headphones, contentDescription = null) },
                    modifier = Modifier.clickable {
                        showMenuSheet = false
                        onPlayAudioOnly(video)
                    }
                )
            }
            if (onSaveToPlaylistClick != null) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.add_to_playlist)) },
                    leadingContent = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                    modifier = Modifier.clickable {
                        showMenuSheet = false
                        onSaveToPlaylistClick(video)
                    }
                )
            }
            if (onDownloadClick != null && !video.isLive) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.download)) },
                    leadingContent = { Icon(Icons.Rounded.Download, contentDescription = null) },
                    modifier = Modifier.clickable {
                        showMenuSheet = false
                        onDownloadClick(video)
                    }
                )
            }
            if (onChannelClick != null && video.channelId.isNotBlank()) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.go_to_channel)) },
                    leadingContent = { Icon(Icons.Rounded.Person, contentDescription = null) },
                    modifier = Modifier.clickable {
                        showMenuSheet = false
                        onChannelClick()
                    }
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.share)) },
                leadingContent = { Icon(Icons.Rounded.Share, contentDescription = null) },
                modifier = Modifier.clickable {
                    showMenuSheet = false
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, video.watchUrl)
                    }
                    context.startActivity(Intent.createChooser(sendIntent, null))
                }
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun ChannelAvatarCircle(
    avatarUrl: String?,
    channelName: String,
    sizeDp: Int = 36,
    onClick: (() -> Unit)? = null
) {
    val initial = remember(channelName) {
        channelName.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "▶"
    }
    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    if (!avatarUrl.isNullOrBlank()) {
        AsyncImage(
            model = avatarUrl,
            contentDescription = channelName,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .then(clickMod)
        )
    } else {
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .then(clickMod),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initial,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * YouTube-style stacked Playlist card for Home Playlists category, Search results, and Channel Playlists tab.
 */
@Composable
fun PlaylistCard(
    playlist: PlaylistSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        // Stacked top layer bar mimicking YouTube's playlist card stack
        Box(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .height(6.dp)
                .align(Alignment.CenterHorizontally)
                .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (playlist.thumbnailUrl.isNotBlank()) {
                AsyncImage(
                    model = playlist.thumbnailUrl,
                    contentDescription = playlist.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(48.dp)
                        .align(Alignment.Center)
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.84f))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                if (playlist.streamCount >= 0) {
                    Text(
                        text = stringResource(R.string.videos_count_format, BidiUtils.formatCount(playlist.streamCount)),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        BidiTitleText(
            text = playlist.title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2
        )
        val sub = buildList {
            if (playlist.uploaderName.isNotBlank()) add(BidiUtils.isolate(playlist.uploaderName))
            add(stringResource(R.string.view_full_playlist))
        }.joinToString(" • ")
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = sub,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * YouTube-style Channel result row for Search.
 */
@Composable
fun ChannelRowCard(
    channel: ChannelItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ChannelAvatarCircle(
            avatarUrl = channel.avatarUrl,
            channelName = channel.name,
            sizeDp = 56
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = BidiUtils.isolate(channel.name),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (channel.subscriberCount >= 0) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.subscribers_format, BidiUtils.formatCount(channel.subscriberCount)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (channel.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = BidiUtils.isolate(channel.description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun CompactVideoRow(
    video: VideoItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    likeCount: Long = -1L,
    trackIndex: Int? = null,
    isCurrentInQueue: Boolean = false
) {
    val durationText = remember(video.durationSeconds, video.isLive) {
        if (video.isLive) "" else BidiUtils.formatDuration(video.durationSeconds)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                if (isCurrentInQueue) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (trackIndex != null) {
            Text(
                text = if (isCurrentInQueue) "▶" else BidiUtils.ltr("$trackIndex"),
                style = MaterialTheme.typography.labelMedium,
                color = if (isCurrentInQueue) YouTubeRed else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(26.dp)
            )
        }
        Box(
            modifier = Modifier
                .width(152.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (video.isLive) {
                Text(
                    text = stringResource(R.string.live).uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(YouTubeRed)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
            } else if (durationText.isNotEmpty()) {
                Text(
                    text = durationText,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.84f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            BidiTitleText(
                text = video.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = BidiUtils.isolate(video.channelName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val stats = buildList {
                if (video.viewCount >= 0) {
                    add(
                        if (video.isLive) stringResource(R.string.watching_live_format, BidiUtils.formatCount(video.viewCount))
                        else stringResource(R.string.views_format, BidiUtils.formatCount(video.viewCount))
                    )
                }
                if (likeCount >= 0) add(stringResource(R.string.likes_format, BidiUtils.formatCount(likeCount)))
                if (!video.isLive && video.uploadDate.isNotBlank()) add(BidiUtils.isolate(video.uploadDate))
            }
            if (stats.isNotEmpty()) {
                Text(
                    text = stats.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
