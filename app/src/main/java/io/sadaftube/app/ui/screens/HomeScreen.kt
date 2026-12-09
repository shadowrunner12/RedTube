package io.sadaftube.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.sadaftube.app.R
import io.sadaftube.app.data.extractor.FeedPage
import io.sadaftube.app.data.extractor.YouTubeExtractorService
import io.sadaftube.app.domain.model.AppSettings
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.ui.components.ExtractorErrorState
import io.sadaftube.app.ui.components.VideoCard
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    extractorService: YouTubeExtractorService,
    settings: AppSettings,
    onToggleMusicMode: (Boolean) -> Unit,
    onToggleIncognito: (Boolean) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: (String) -> Unit,
    accountFeedLoader: (suspend () -> Result<List<VideoItem>>)? = null,
    isSignedIn: Boolean = false,
    modifier: Modifier = Modifier
) {
    var videos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var currentPage by remember { mutableStateOf<FeedPage?>(null) }
    var refreshCount by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var isRefreshing by remember { mutableStateOf(false) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    fun loadFeed(refresh: Boolean = false) {
        scope.launch {
            val nextRefreshCount = if (refresh) refreshCount + 1 else 0
            if (refresh) {
                isRefreshing = true
                refreshCount = nextRefreshCount
            } else {
                isLoading = true
                refreshCount = 0
            }
            errorMessage = null

            val useAccount = isSignedIn && !settings.incognitoMode && !settings.musicModeActive && accountFeedLoader != null
            if (useAccount) {
                val accRes = accountFeedLoader!!.invoke()
                val accVideos = accRes.getOrNull().orEmpty()
                if (accVideos.isNotEmpty()) {
                    videos = if (refresh) accVideos.shuffled() else accVideos
                    currentPage = FeedPage(videos = videos, musicOnly = false, fallbackIndex = nextRefreshCount)
                    isLoading = false
                    isRefreshing = false
                    return@launch
                }
            }

            extractorService.getHomeFeedPage(
                musicOnly = settings.musicModeActive,
                refreshCount = nextRefreshCount
            )
                .onSuccess { page ->
                    currentPage = page
                    videos = page.videos
                    if (refresh) {
                        listState.scrollToItem(0)
                    }
                }
                .onFailure { err ->
                    if (videos.isEmpty()) {
                        errorMessage = err.localizedMessage ?: "Failed to load feed"
                    }
                }
            isLoading = false
            isRefreshing = false
        }
    }

    fun loadMore() {
        val page = currentPage ?: return
        if (isLoadingMore || isLoading || isRefreshing) return
        scope.launch {
            isLoadingMore = true
            extractorService.loadMoreHomeFeed(page)
                .onSuccess { nextPage ->
                    currentPage = nextPage
                    val existingIds = videos.map { it.id }.toHashSet()
                    val newOnes = nextPage.videos.filter { it.id !in existingIds }
                    if (newOnes.isNotEmpty()) {
                        videos = videos + newOnes
                    }
                }
            isLoadingMore = false
        }
    }

    LaunchedEffect(settings.musicModeActive, isSignedIn, settings.incognitoMode) {
        videos = emptyList()
        currentPage = null
        loadFeed(refresh = false)
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 4 && lastVisible >= total - 3
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore && !isLoading && !isLoadingMore && videos.isNotEmpty()) {
            loadMore()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
                TopAppBar(
                    colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                        actionIconContentColor = MaterialTheme.colorScheme.onBackground
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 30.dp, height = 21.dp)
                                    .background(
                                        color = io.sadaftube.app.ui.theme.YouTubeRed,
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = androidx.compose.material.icons.Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = androidx.compose.ui.graphics.Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    letterSpacing = (-0.5).sp
                                )
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { onToggleIncognito(!settings.incognitoMode) }) {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = stringResource(R.string.incognito_mode),
                                tint = if (settings.incognitoMode) {
                                    io.sadaftube.app.ui.theme.YouTubeRed
                                } else {
                                    MaterialTheme.colorScheme.onBackground
                                }
                            )
                        }
                        IconButton(onClick = onOpenSearch) {
                            Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.search))
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.settings))
                        }
                    }
                )
                if (settings.showMusicMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = !settings.musicModeActive,
                            onClick = { if (settings.musicModeActive) onToggleMusicMode(false) },
                            label = { Text(stringResource(R.string.nav_home)) },
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                            border = null,
                            colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                                selectedLabelColor = MaterialTheme.colorScheme.background
                            )
                        )
                        FilterChip(
                            selected = settings.musicModeActive,
                            onClick = { onToggleMusicMode(!settings.musicModeActive) },
                            label = { Text(stringResource(R.string.nav_music_mode)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                            border = null,
                            colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                iconColor = MaterialTheme.colorScheme.onSurface,
                                selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                                selectedLabelColor = MaterialTheme.colorScheme.background,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.background
                            )
                        )
                    }
                }
                androidx.compose.material3.HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (settings.incognitoMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VisibilityOff,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = stringResource(R.string.incognito_banner),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = { loadFeed(refresh = true) },
                modifier = Modifier.fillMaxSize()
            ) {
                when {
                    isLoading && videos.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    errorMessage != null && videos.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            ExtractorErrorState(
                                errorDetail = errorMessage,
                                onRetry = { loadFeed(refresh = false) },
                                onOpenSettings = onOpenSettings
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {
                            item(key = "section_title") {
                                Text(
                                    text = stringResource(
                                        if (settings.musicModeActive) R.string.music_trending else R.string.trending
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                            }
                            items(videos, key = { it.id }) { video ->
                                VideoCard(
                                    video = video,
                                    onClick = { onVideoClick(video) },
                                    onChannelClick = {
                                        if (video.channelId.isNotBlank()) onChannelClick(video.channelId)
                                    }
                                )
                            }
                            if (isLoadingMore) {
                                item(key = "loading_more") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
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
