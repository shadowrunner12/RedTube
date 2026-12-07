package io.sadaftube.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.sadaftube.app.R
import io.sadaftube.app.data.extractor.ChannelDetails
import io.sadaftube.app.data.extractor.YouTubeExtractorService
import io.sadaftube.app.data.repository.LibraryRepository
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.ui.components.ExtractorErrorState
import io.sadaftube.app.ui.components.VideoCard
import io.sadaftube.app.ui.theme.BidiTitleText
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
                .onSuccess { details = it }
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
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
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
                                        .height(110.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (!ch.avatarUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = ch.avatarUrl,
                                        contentDescription = ch.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                    )
                                    Spacer(modifier = Modifier.width(14.dp))
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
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
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                if (isSubscribed) {
                                    OutlinedButton(onClick = {
                                        scope.launch { libraryRepository.unsubscribe(ch.id) }
                                    }) {
                                        Text(stringResource(R.string.subscribed))
                                    }
                                } else {
                                    Button(onClick = {
                                        scope.launch { libraryRepository.subscribe(ch) }
                                    }) {
                                        Text(stringResource(R.string.subscribe))
                                    }
                                }
                            }
                            ScrollableTabRow(
                                selectedTabIndex = selectedTab,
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
                            HorizontalDivider()
                        }
                    }

                    when (selectedTab) {
                        0 -> {
                            if (d.videos.isEmpty()) {
                                item(key = "empty_videos") { EmptyTabMessage() }
                            } else {
                                items(d.videos, key = { "v_${it.id}" }) { video ->
                                    VideoCard(video = video, onClick = { onVideoClick(video) })
                                }
                            }
                        }
                        1 -> {
                            if (d.shorts.isEmpty()) {
                                item(key = "empty_shorts") { EmptyTabMessage() }
                            } else {
                                items(d.shorts, key = { "s_${it.id}" }) { video ->
                                    VideoCard(video = video, onClick = { onVideoClick(video) })
                                }
                            }
                        }
                        2 -> {
                            if (d.livestreams.isEmpty()) {
                                item(key = "empty_live") { EmptyTabMessage() }
                            } else {
                                items(d.livestreams, key = { "l_${it.id}" }) { video ->
                                    VideoCard(video = video, onClick = { onVideoClick(video) })
                                }
                            }
                        }
                        3 -> {
                            if (d.playlists.isEmpty()) {
                                item(key = "empty_playlists") { EmptyTabMessage() }
                            } else {
                                items(d.playlists, key = { "p_${it.id}" }) { pl ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(136.dp)
                                                .aspectRatio(16f / 9f)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (pl.thumbnailUrl.isNotBlank()) {
                                                AsyncImage(
                                                    model = pl.thumbnailUrl,
                                                    contentDescription = pl.title,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            } else {
                                                Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null)
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            BidiTitleText(
                                                text = pl.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 2
                                            )
                                            if (pl.streamCount >= 0) {
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = "${pl.streamCount} ${stringResource(R.string.channel_videos)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
