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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.sadaftube.app.R
import io.sadaftube.app.data.extractor.SearchFilter
import io.sadaftube.app.data.extractor.SearchResponse
import io.sadaftube.app.data.extractor.YouTubeExtractorService
import io.sadaftube.app.domain.model.ChannelItem
import io.sadaftube.app.domain.model.PlaylistSummary
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.ui.components.ChannelRowCard
import io.sadaftube.app.ui.components.ExtractorErrorState
import io.sadaftube.app.ui.components.PlaylistCard
import io.sadaftube.app.ui.components.VideoCard
import io.sadaftube.app.ui.components.VideoCardSkeleton
import io.sadaftube.app.ui.components.VideoFeedSkeletonList
import io.sadaftube.app.ui.theme.BidiUtils
import io.sadaftube.app.ui.theme.YouTubeRed
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    extractorService: YouTubeExtractorService,
    musicMode: Boolean,
    recentSearches: List<String> = emptyList(),
    onRecordSearch: (String) -> Unit = {},
    onRemoveSearch: (String) -> Unit = {},
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: (String) -> Unit = {},
    onPlaylistClick: (String) -> Unit = {},
    onPlayNext: ((VideoItem) -> Unit)? = null,
    onPlayAudioOnly: ((VideoItem) -> Unit)? = null,
    onDownloadVideo: ((VideoItem) -> Unit)? = null,
    onSaveToPlaylist: ((VideoItem) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var query by remember { mutableStateOf("") }
    var selectedFilter by remember {
        mutableStateOf(if (musicMode) SearchFilter.MUSIC else SearchFilter.ALL)
    }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var currentResponse by remember { mutableStateOf<SearchResponse?>(null) }
    var videos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var playlists by remember { mutableStateOf<List<PlaylistSummary>>(emptyList()) }
    var channels by remember { mutableStateOf<List<ChannelItem>>(emptyList()) }
    var hasSearched by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val filters = remember {
        listOf(
            SearchFilter.ALL to R.string.cat_all,
            SearchFilter.VIDEOS to R.string.channel_videos,
            SearchFilter.LIVE to R.string.cat_live,
            SearchFilter.PLAYLISTS to R.string.library_playlists,
            SearchFilter.CHANNELS to R.string.filter_channels,
            SearchFilter.MUSIC to R.string.nav_music_mode
        )
    }

    fun executeSearch(term: String, filter: SearchFilter = selectedFilter) {
        val trimmed = term.trim()
        if (trimmed.isEmpty()) return
        query = trimmed
        selectedFilter = filter
        suggestions = emptyList()
        hasSearched = true
        onRecordSearch(trimmed)
        scope.launch {
            isLoading = true
            errorMessage = null
            extractorService.search(trimmed, musicOnly = filter == SearchFilter.MUSIC, filter = filter)
                .onSuccess { response ->
                    currentResponse = response
                    videos = response.videos
                    playlists = response.playlists
                    channels = response.channels
                }
                .onFailure { err ->
                    errorMessage = err.localizedMessage ?: "Search failed"
                }
            isLoading = false
        }
    }

    fun loadMore() {
        val resp = currentResponse ?: return
        if (resp.nextPage == null || isLoadingMore || isLoading) return
        scope.launch {
            isLoadingMore = true
            extractorService.loadMoreSearch(resp)
                .onSuccess { more ->
                    currentResponse = more
                    val vIds = videos.map { it.id }.toHashSet()
                    val pIds = playlists.map { it.id }.toHashSet()
                    val cIds = channels.map { it.id }.toHashSet()
                    videos = videos + more.videos.filter { it.id !in vIds }
                    playlists = playlists + more.playlists.filter { it.id !in pIds }
                    channels = channels + more.channels.filter { it.id !in cIds }
                }
                .onFailure {
                    currentResponse = resp.copy(nextPage = null)
                }
            isLoadingMore = false
        }
    }

    LaunchedEffect(query) {
        if (!hasSearched && query.length >= 2) {
            delay(220L)
            suggestions = extractorService.getSuggestions(query)
        } else if (query.isEmpty()) {
            suggestions = emptyList()
        }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 4 && lastVisible >= total - 3
        }
    }

    LaunchedEffect(shouldLoadMore, currentResponse?.nextPage) {
        if (shouldLoadMore && hasSearched && currentResponse?.nextPage != null && !isLoadingMore && !isLoading) {
            loadMore()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    },
                    title = {
                        // Authentic YouTube rounded pill search input bar
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 8.dp)
                                .height(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(horizontal = 14.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) {
                                    Text(
                                        text = stringResource(
                                            if (musicMode) R.string.search_music_hint else R.string.search_hint
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                BasicTextField(
                                    value = query,
                                    onValueChange = {
                                        query = it
                                        hasSearched = false
                                    },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { executeSearch(query) }),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (query.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        query = ""
                                        videos = emptyList()
                                        playlists = emptyList()
                                        channels = emptyList()
                                        suggestions = emptyList()
                                        hasSearched = false
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Clear,
                                        contentDescription = stringResource(R.string.clear),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                )

                if (hasSearched) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filters, key = { it.first.name }) { (f, labelRes) ->
                            val isSelected = selectedFilter == f
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    if (selectedFilter != f) {
                                        executeSearch(query, f)
                                    }
                                },
                                label = { Text(stringResource(labelRes)) },
                                leadingIcon = if (f == SearchFilter.LIVE) {
                                    {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(YouTubeRed)
                                        )
                                    }
                                } else null,
                                shape = RoundedCornerShape(8.dp),
                                border = null,
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    labelColor = MaterialTheme.colorScheme.onSurface,
                                    selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                                    selectedLabelColor = MaterialTheme.colorScheme.background
                                )
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when {
                isLoading -> {
                    VideoFeedSkeletonList()
                }
                errorMessage != null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ExtractorErrorState(
                            errorDetail = errorMessage,
                            onRetry = { executeSearch(query) },
                            onOpenSettings = onOpenSettings
                        )
                    }
                }
                !hasSearched && query.isEmpty() && recentSearches.isNotEmpty() -> {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(recentSearches, key = { "hist_$it" }) { item ->
                            ListItem(
                                headlineContent = { Text(BidiUtils.isolate(item)) },
                                leadingContent = {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                trailingContent = {
                                    Row {
                                        IconButton(onClick = { query = item }) {
                                            Icon(
                                                imageVector = Icons.Rounded.NorthWest,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(onClick = { onRemoveSearch(item) }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = stringResource(R.string.delete),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.clickable { executeSearch(item) }
                            )
                        }
                    }
                }
                !hasSearched && suggestions.isNotEmpty() -> {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(suggestions, key = { it }) { suggestion ->
                            ListItem(
                                headlineContent = { Text(BidiUtils.isolate(suggestion)) },
                                leadingContent = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingContent = {
                                    IconButton(onClick = { query = suggestion }) {
                                        Icon(
                                            imageVector = Icons.Rounded.NorthWest,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                },
                                modifier = Modifier.clickable { executeSearch(suggestion) }
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        if (selectedFilter == SearchFilter.ALL || selectedFilter == SearchFilter.CHANNELS) {
                            items(channels, key = { "ch_${it.id}" }) { channel ->
                                ChannelRowCard(
                                    channel = channel,
                                    onClick = { onChannelClick(channel.id) }
                                )
                            }
                        }
                        if (selectedFilter == SearchFilter.ALL || selectedFilter == SearchFilter.PLAYLISTS) {
                            items(playlists, key = { "pl_${it.id}" }) { pl ->
                                PlaylistCard(
                                    playlist = pl,
                                    onClick = { onPlaylistClick(pl.id) }
                                )
                            }
                        }
                        if (selectedFilter != SearchFilter.CHANNELS && selectedFilter != SearchFilter.PLAYLISTS) {
                            items(videos, key = { "vid_${it.id}" }) { video ->
                                VideoCard(
                                    video = video,
                                    onClick = { onVideoClick(video) },
                                    onChannelClick = video.channelId.takeIf { it.isNotBlank() }?.let { chId ->
                                        { onChannelClick(chId) }
                                    },
                                    onPlayNext = onPlayNext,
                                    onPlayAudioOnly = onPlayAudioOnly,
                                    onDownloadClick = onDownloadVideo,
                                    onSaveToPlaylistClick = onSaveToPlaylist
                                )
                            }
                        }
                        if (isLoadingMore) {
                            item(key = "search_more_skeleton") {
                                VideoCardSkeleton()
                            }
                        }
                    }
                }
            }
        }
    }
}
