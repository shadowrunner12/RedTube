package io.sadaftube.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import io.sadaftube.app.R
import io.sadaftube.app.data.auth.AccountHomePage
import io.sadaftube.app.data.auth.HomeFeedChip
import io.sadaftube.app.data.extractor.FeedPage
import io.sadaftube.app.data.extractor.HomeCategory
import io.sadaftube.app.data.extractor.YouTubeExtractorService
import io.sadaftube.app.domain.model.AppSettings
import io.sadaftube.app.domain.model.PlaylistSummary
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.ui.components.ExtractorErrorState
import io.sadaftube.app.ui.components.PlaylistCard
import io.sadaftube.app.ui.components.VideoCard
import io.sadaftube.app.ui.components.VideoCardSkeleton
import io.sadaftube.app.ui.components.VideoFeedSkeletonList
import io.sadaftube.app.ui.theme.BidiUtils
import io.sadaftube.app.ui.theme.YouTubeRed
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
    onPlayAudioOnly: ((VideoItem) -> Unit)? = null,
    onPlayNext: ((VideoItem) -> Unit)? = null,
    onDownloadVideo: ((VideoItem) -> Unit)? = null,
    onSaveToPlaylist: ((VideoItem) -> Unit)? = null,
    onPlaylistClick: (String) -> Unit = {},
    onChannelClick: (String) -> Unit,
    accountHomeLoader: (suspend (continuationToken: String?) -> Result<AccountHomePage>)? = null,
    accountFeedLoader: (suspend () -> Result<List<VideoItem>>)? = null,
    watchedVideoIds: Set<String> = emptySet(),
    accountAvatarUrl: String? = null,
    isSignedIn: Boolean = false,
    modifier: Modifier = Modifier
) {
    var selectedCategory by rememberSaveable {
        mutableStateOf(if (settings.musicModeActive) HomeCategory.MUSIC else HomeCategory.ALL)
    }
    var videos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var playlists by remember { mutableStateOf<List<PlaylistSummary>>(emptyList()) }
    var currentPage by remember { mutableStateOf<FeedPage?>(null) }
    var accountChips by remember { mutableStateOf<List<HomeFeedChip>>(emptyList()) }
    var selectedAccountChipIndex by remember { mutableIntStateOf(0) }
    var accountContinuationToken by remember { mutableStateOf<String?>(null) }
    var usingAccountFeed by remember { mutableStateOf(false) }
    var refreshCount by remember { mutableIntStateOf(0) }
    var lastLoadedAtMs by remember { mutableLongStateOf(0L) }
    var isLoading by remember { mutableStateOf(true) }
    var isRefreshing by remember { mutableStateOf(false) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val useAccountHome = selectedCategory == HomeCategory.ALL &&
        isSignedIn &&
        !settings.incognitoMode &&
        (accountHomeLoader != null || accountFeedLoader != null)

    val categories = remember(settings.showMusicMode) {
        buildList {
            add(HomeCategory.ALL to R.string.cat_all)
            add(HomeCategory.LIVE to R.string.cat_live)
            if (settings.showMusicMode) {
                add(HomeCategory.MUSIC to R.string.nav_music_mode)
            }
            add(HomeCategory.GAMING to R.string.cat_gaming)
            add(HomeCategory.NEWS to R.string.cat_news)
            add(HomeCategory.PLAYLISTS to R.string.library_playlists)
            add(HomeCategory.TECH to R.string.cat_tech)
            add(HomeCategory.PODCASTS to R.string.cat_podcasts)
            add(HomeCategory.SCIENCE to R.string.cat_science)
            add(HomeCategory.SPORTS to R.string.cat_sports)
            add(HomeCategory.MOVIES to R.string.cat_movies)
        }
    }

    LaunchedEffect(settings.musicModeActive) {
        if (settings.musicModeActive && selectedCategory != HomeCategory.MUSIC) {
            selectedCategory = HomeCategory.MUSIC
        } else if (!settings.musicModeActive && selectedCategory == HomeCategory.MUSIC) {
            selectedCategory = HomeCategory.ALL
        }
    }

    fun filterWatched(incoming: List<VideoItem>, allowFallbackToUnfiltered: Boolean): List<VideoItem> {
        val unique = incoming.distinctBy { it.id }
        if (watchedVideoIds.isEmpty()) return unique
        val unwatched = unique.filter { it.id !in watchedVideoIds }
        return if (unwatched.isNotEmpty() || !allowFallbackToUnfiltered) unwatched else unique
    }

    fun loadFeed(refresh: Boolean = false, chipToken: String? = null, keepChips: Boolean = false) {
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

            if (useAccountHome) {
                usingAccountFeed = true
                val activeToken = chipToken ?: if (keepChips && selectedAccountChipIndex > 0) {
                    accountChips.getOrNull(selectedAccountChipIndex)?.continuationToken
                } else null

                if (accountHomeLoader != null) {
                    val res = accountHomeLoader.invoke(activeToken)
                    res.onSuccess { page ->
                        val filtered = filterWatched(page.videos, allowFallbackToUnfiltered = true)
                        videos = filtered
                        playlists = emptyList()
                        currentPage = null
                        accountContinuationToken = page.continuationToken
                        if (page.chips.isNotEmpty() && !keepChips) {
                            accountChips = page.chips
                            val serverSelected = page.chips.indexOfFirst { it.isSelected }
                            selectedAccountChipIndex = if (serverSelected >= 0) serverSelected else 0
                        }
                        lastLoadedAtMs = System.currentTimeMillis()
                        if (refresh) {
                            listState.scrollToItem(0)
                        }
                    }.onFailure { err ->
                        if (videos.isEmpty()) {
                            errorMessage = err.localizedMessage ?: "Failed to load YouTube Home feed"
                        }
                    }
                    isLoading = false
                    isRefreshing = false
                    return@launch
                } else if (accountFeedLoader != null) {
                    val accRes = accountFeedLoader.invoke()
                    accRes.onSuccess { accVideos ->
                        videos = filterWatched(accVideos, allowFallbackToUnfiltered = true)
                        playlists = emptyList()
                        currentPage = null
                        accountContinuationToken = null
                        lastLoadedAtMs = System.currentTimeMillis()
                        if (refresh) listState.scrollToItem(0)
                    }.onFailure { err ->
                        if (videos.isEmpty()) {
                            errorMessage = err.localizedMessage ?: "Failed to load YouTube Home feed"
                        }
                    }
                    isLoading = false
                    isRefreshing = false
                    return@launch
                }
            }

            usingAccountFeed = false
            accountContinuationToken = null
            extractorService.getHomeCategoryPage(
                category = selectedCategory,
                refreshCount = nextRefreshCount
            )
                .onSuccess { page ->
                    currentPage = page
                    videos = filterWatched(page.videos, allowFallbackToUnfiltered = true)
                    playlists = page.playlists
                    lastLoadedAtMs = System.currentTimeMillis()
                    if (refresh) {
                        listState.scrollToItem(0)
                    }
                }
                .onFailure { err ->
                    if (videos.isEmpty() && playlists.isEmpty()) {
                        errorMessage = err.localizedMessage ?: "Failed to load feed"
                    }
                }
            isLoading = false
            isRefreshing = false
        }
    }

    fun loadMore() {
        if (isLoadingMore || isLoading || isRefreshing) return
        if (usingAccountFeed) {
            val token = accountContinuationToken ?: return
            val loader = accountHomeLoader ?: return
            scope.launch {
                isLoadingMore = true
                loader.invoke(token)
                    .onSuccess { nextPage ->
                        accountContinuationToken = nextPage.continuationToken?.takeIf { it != token }
                        val existingIds = videos.map { it.id }.toHashSet()
                        val fresh = nextPage.videos
                            .distinctBy { it.id }
                            .filter { it.id !in existingIds && it.id !in watchedVideoIds }
                        if (fresh.isNotEmpty()) {
                            videos = videos + fresh
                        }
                    }
                isLoadingMore = false
            }
            return
        }
        val page = currentPage ?: return
        scope.launch {
            isLoadingMore = true
            extractorService.loadMoreHomeFeed(page)
                .onSuccess { nextPage ->
                    currentPage = nextPage
                    if (selectedCategory == HomeCategory.PLAYLISTS) {
                        val existingIds = playlists.map { it.id }.toHashSet()
                        val newPl = nextPage.playlists.filter { it.id !in existingIds }
                        if (newPl.isNotEmpty()) {
                            playlists = playlists + newPl
                        }
                    } else {
                        val existingIds = videos.map { it.id }.toHashSet()
                        val newOnes = nextPage.videos.filter { it.id !in existingIds && it.id !in watchedVideoIds }
                        if (newOnes.isNotEmpty()) {
                            videos = videos + newOnes
                        }
                    }
                }
            isLoadingMore = false
        }
    }

    LaunchedEffect(selectedCategory, isSignedIn, settings.incognitoMode) {
        videos = emptyList()
        playlists = emptyList()
        currentPage = null
        accountContinuationToken = null
        if (selectedCategory != HomeCategory.ALL || !isSignedIn || settings.incognitoMode) {
            accountChips = emptyList()
            selectedAccountChipIndex = 0
        }
        loadFeed(refresh = false)
    }

    // Remove newly watched videos immediately from Home so they stop repeating
    LaunchedEffect(watchedVideoIds.size) {
        if (watchedVideoIds.isNotEmpty() && videos.isNotEmpty()) {
            val filtered = videos.filter { it.id !in watchedVideoIds }
            if (filtered.isNotEmpty() && filtered.size != videos.size) {
                videos = filtered
            }
        }
    }

    // Auto-refresh Home when re-entering the app (like the official YouTube app) after >= 30s away
    DisposableEffect(lifecycleOwner, useAccountHome) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && lastLoadedAtMs > 0L && !isLoading && !isRefreshing) {
                val elapsed = System.currentTimeMillis() - lastLoadedAtMs
                if (elapsed >= 30_000L) {
                    loadFeed(refresh = true, keepChips = false)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 4 && lastVisible >= total - 3
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore && !isLoading && !isLoadingMore && (videos.isNotEmpty() || playlists.isNotEmpty())) {
            loadMore()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                        actionIconContentColor = MaterialTheme.colorScheme.onBackground
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.clickable {
                                if (selectedCategory != HomeCategory.ALL) {
                                    if (settings.musicModeActive) onToggleMusicMode(false)
                                    selectedCategory = HomeCategory.ALL
                                } else {
                                    scope.launch { listState.animateScrollToItem(0) }
                                }
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 30.dp, height = 21.dp)
                                    .background(
                                        color = YouTubeRed,
                                        shape = RoundedCornerShape(6.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.6).sp
                                )
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (settings.musicModeActive) onToggleMusicMode(false)
                            selectedCategory = if (selectedCategory == HomeCategory.LIVE) {
                                HomeCategory.ALL
                            } else {
                                HomeCategory.LIVE
                            }
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.Sensors,
                                contentDescription = stringResource(R.string.cat_live),
                                tint = if (selectedCategory == HomeCategory.LIVE) YouTubeRed
                                else MaterialTheme.colorScheme.onBackground
                            )
                        }
                        IconButton(onClick = { onToggleIncognito(!settings.incognitoMode) }) {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = stringResource(R.string.incognito_mode),
                                tint = if (settings.incognitoMode) YouTubeRed
                                else MaterialTheme.colorScheme.onBackground
                            )
                        }
                        IconButton(onClick = onOpenSearch) {
                            Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.search))
                        }
                        IconButton(onClick = onOpenSettings) {
                            if (!accountAvatarUrl.isNullOrBlank() && isSignedIn) {
                                AsyncImage(
                                    model = accountAvatarUrl,
                                    contentDescription = stringResource(R.string.settings),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                            } else {
                                Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.settings))
                            }
                        }
                    }
                )

                // Authentic YouTube horizontal scrollable Category / Personalized Topic Chips bar
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (useAccountHome && accountChips.isNotEmpty()) {
                        items(accountChips.indices.toList(), key = { idx -> "yt_chip_${idx}_${accountChips[idx].label}" }) { idx ->
                            val chip = accountChips[idx]
                            val isSelected = selectedAccountChipIndex == idx
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedAccountChipIndex = idx
                                    if (idx == 0 && chip.continuationToken.isNullOrBlank()) {
                                        loadFeed(refresh = true, chipToken = null, keepChips = true)
                                    } else {
                                        loadFeed(refresh = false, chipToken = chip.continuationToken, keepChips = true)
                                    }
                                },
                                label = {
                                    Text(
                                        text = BidiUtils.isolate(chip.label),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                },
                                shape = RoundedCornerShape(8.dp),
                                border = null,
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    labelColor = MaterialTheme.colorScheme.onSurface,
                                    iconColor = MaterialTheme.colorScheme.onSurface,
                                    selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                                    selectedLabelColor = MaterialTheme.colorScheme.background,
                                    selectedLeadingIconColor = MaterialTheme.colorScheme.background
                                )
                            )
                        }
                    } else {
                        items(categories, key = { it.first.name }) { (cat, labelRes) ->
                            val isSelected = selectedCategory == cat
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    if (cat == HomeCategory.MUSIC) {
                                        onToggleMusicMode(true)
                                    } else if (settings.musicModeActive) {
                                        onToggleMusicMode(false)
                                    }
                                    selectedCategory = cat
                                },
                                label = {
                                    Text(
                                        text = stringResource(labelRes),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                },
                                leadingIcon = when (cat) {
                                    HomeCategory.LIVE -> {
                                        {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(YouTubeRed)
                                            )
                                        }
                                    }
                                    HomeCategory.MUSIC -> {
                                        {
                                            Icon(
                                                imageVector = Icons.Rounded.MusicNote,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    else -> null
                                },
                                shape = RoundedCornerShape(8.dp),
                                border = null,
                                colors = FilterChipDefaults.filterChipColors(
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
                }

                HorizontalDivider(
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
                    isLoading && videos.isEmpty() && playlists.isEmpty() -> {
                        VideoFeedSkeletonList()
                    }
                    errorMessage != null && videos.isEmpty() && playlists.isEmpty() -> {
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
                            if (selectedCategory == HomeCategory.PLAYLISTS) {
                                items(playlists, key = { it.id }) { pl ->
                                    PlaylistCard(
                                        playlist = pl,
                                        onClick = { onPlaylistClick(pl.id) }
                                    )
                                }
                            } else {
                                items(videos, key = { it.id }) { video ->
                                    VideoCard(
                                        video = video,
                                        onClick = { onVideoClick(video) },
                                        onChannelClick = {
                                            if (video.channelId.isNotBlank()) onChannelClick(video.channelId)
                                        },
                                        onPlayNext = onPlayNext,
                                        onPlayAudioOnly = onPlayAudioOnly,
                                        onDownloadClick = onDownloadVideo,
                                        onSaveToPlaylistClick = onSaveToPlaylist
                                    )
                                }
                            }
                            if (isLoadingMore) {
                                item(key = "loading_more_skeleton") {
                                    VideoCardSkeleton()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
