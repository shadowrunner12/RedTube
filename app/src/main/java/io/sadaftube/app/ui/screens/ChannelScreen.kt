package io.sadaftube.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.sadaftube.app.R
import io.sadaftube.app.data.extractor.ChannelDetails
import io.sadaftube.app.data.extractor.YouTubeExtractorService
import io.sadaftube.app.data.repository.LibraryRepository
import io.sadaftube.app.domain.model.PlaylistSummary
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.ui.components.ChannelAvatarCircle
import io.sadaftube.app.ui.components.ChannelScreenSkeleton
import io.sadaftube.app.ui.components.ExtractorErrorState
import io.sadaftube.app.ui.components.PlaylistCard
import io.sadaftube.app.ui.components.VideoCard
import io.sadaftube.app.ui.theme.BidiUtils
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelScreen(
    channelIdOrUrl: String,
    extractorService: YouTubeExtractorService,
    libraryRepository: LibraryRepository,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onPlaylistClick: (String) -> Unit = {},
    onPlayNext: ((VideoItem) -> Unit)? = null,
    onPlayAudioOnly: ((VideoItem) -> Unit)? = null,
    onDownloadVideo: ((VideoItem) -> Unit)? = null,
    onSaveToPlaylist: ((VideoItem) -> Unit)? = null,
    onToggleSubscribe: ((String, Boolean) -> Unit)? = null,
    accountChannelSubscribedLoader: (suspend (String) -> Boolean?)? = null,
    modifier: Modifier = Modifier
) {
    var details by remember { mutableStateOf<ChannelDetails?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    val resolvedChannelId = details?.channel?.id ?: channelIdOrUrl
    val isSubscribed by libraryRepository.observeIsSubscribed(resolvedChannelId).collectAsState(initial = false)

    fun load() {
        scope.launch {
            isLoading = true
            errorMessage = null
            extractorService.getChannelDetails(channelIdOrUrl)
                .onSuccess { d ->
                    details = d
                    if (accountChannelSubscribedLoader != null && d.channel.id.isNotBlank()) {
                        launch {
                            val remoteSub = runCatching { accountChannelSubscribedLoader.invoke(d.channel.id) }.getOrNull()
                            if (remoteSub == true) {
                                libraryRepository.subscribe(d.channel)
                            } else if (remoteSub == false) {
                                libraryRepository.unsubscribe(d.channel.id)
                            }
                        }
                    }
                }
                .onFailure { errorMessage = it.localizedMessage ?: "Could not load channel" }
            isLoading = false
        }
    }

    LaunchedEffect(channelIdOrUrl) {
        load()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                title = {
                    Text(
                        text = BidiUtils.isolate(details?.channel?.name.orEmpty()),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    ) { innerPadding ->
        when {
            isLoading -> {
                ChannelScreenSkeleton(modifier = Modifier.padding(innerPadding))
            }
            errorMessage != null || details == null -> {
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                    ExtractorErrorState(
                        errorDetail = errorMessage,
                        onRetry = { load() },
                        onOpenSettings = onOpenSettings
                    )
                }
            }
            else -> {
                val d = details!!
                val ch = d.channel
                val tabTitles = listOf(
                    stringResource(R.string.channel_videos),
                    stringResource(R.string.nav_shorts),
                    stringResource(R.string.channel_live),
                    stringResource(R.string.library_playlists)
                )

                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    item(key = "channel_header") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (!ch.bannerUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = ch.bannerUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(104.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ChannelAvatarCircle(
                                    avatarUrl = ch.avatarUrl,
                                    channelName = ch.name,
                                    sizeDp = 72
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = BidiUtils.isolate(ch.name),
                                        style = MaterialTheme.typography.titleLarge,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (ch.subscriberCount >= 0) {
                                        Text(
                                            text = stringResource(
                                                R.string.subscribers_format,
                                                BidiUtils.formatCount(ch.subscriberCount)
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (ch.description.isNotBlank()) {
                                        Text(
                                            text = BidiUtils.isolate(ch.description),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // Full-width YouTube-style high-contrast Subscribe pill
                            Surface(
                                onClick = {
                                    scope.launch {
                                        if (isSubscribed) {
                                            libraryRepository.unsubscribe(ch.id)
                                            onToggleSubscribe?.invoke(ch.id, false)
                                        } else {
                                            libraryRepository.subscribe(ch)
                                            onToggleSubscribe?.invoke(ch.id, true)
                                        }
                                    }
                                },
                                shape = CircleShape,
                                color = if (isSubscribed) {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                } else {
                                    MaterialTheme.colorScheme.onBackground
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 10.dp)
                                ) {
                                    Text(
                                        text = stringResource(if (isSubscribed) R.string.subscribed else R.string.subscribe),
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = if (isSubscribed) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.background
                                        }
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            ScrollableTabRow(
                                selectedTabIndex = selectedTab,
                                containerColor = MaterialTheme.colorScheme.background,
                                contentColor = MaterialTheme.colorScheme.onBackground,
                                edgePadding = 12.dp
                            ) {
                                tabTitles.forEachIndexed { idx, label ->
                                    Tab(
                                        selected = selectedTab == idx,
                                        onClick = { selectedTab = idx },
                                        text = { Text(label) }
                                    )
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }

                    when (selectedTab) {
                        0 -> {
                            if (d.videos.isEmpty()) {
                                item(key = "empty_videos") { EmptyTabMessage() }
                            } else {
                                items(d.videos, key = { "v_${it.id}" }) { video ->
                                    VideoCard(
                                        video = video,
                                        onClick = { onVideoClick(video) },
                                        onPlayNext = onPlayNext,
                                        onPlayAudioOnly = onPlayAudioOnly,
                                        onDownloadClick = onDownloadVideo,
                                        onSaveToPlaylistClick = onSaveToPlaylist
                                    )
                                }
                            }
                        }
                        1 -> {
                            if (d.shorts.isEmpty()) {
                                item(key = "empty_shorts") { EmptyTabMessage() }
                            } else {
                                items(d.shorts, key = { "s_${it.id}" }) { video ->
                                    VideoCard(
                                        video = video,
                                        onClick = { onVideoClick(video) },
                                        onPlayNext = onPlayNext,
                                        onPlayAudioOnly = onPlayAudioOnly,
                                        onDownloadClick = onDownloadVideo,
                                        onSaveToPlaylistClick = onSaveToPlaylist
                                    )
                                }
                            }
                        }
                        2 -> {
                            if (d.livestreams.isEmpty()) {
                                item(key = "empty_live") { EmptyTabMessage() }
                            } else {
                                items(d.livestreams, key = { "l_${it.id}" }) { video ->
                                    VideoCard(
                                        video = video,
                                        onClick = { onVideoClick(video) },
                                        onPlayNext = onPlayNext,
                                        onPlayAudioOnly = onPlayAudioOnly,
                                        onSaveToPlaylistClick = onSaveToPlaylist
                                    )
                                }
                            }
                        }
                        3 -> {
                            if (d.playlists.isEmpty()) {
                                item(key = "empty_playlists") { EmptyTabMessage() }
                            } else {
                                items(d.playlists, key = { "p_${it.id}" }) { pl ->
                                    PlaylistCard(
                                        playlist = PlaylistSummary(
                                            id = pl.id,
                                            title = pl.title,
                                            url = pl.url,
                                            thumbnailUrl = pl.thumbnailUrl,
                                            uploaderName = ch.name,
                                            streamCount = pl.streamCount
                                        ),
                                        onClick = {
                                            val target = pl.url.ifBlank { pl.id }
                                            if (target.isNotBlank()) onPlaylistClick(target)
                                        }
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

@Composable
private fun EmptyTabMessage() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = stringResource(R.string.empty_feed),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
