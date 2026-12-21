package io.sadaftube.app.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.sadaftube.app.R
import io.sadaftube.app.data.extractor.PlaylistDetails
import io.sadaftube.app.data.extractor.YouTubeExtractorService
import io.sadaftube.app.data.repository.LibraryRepository
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.ui.components.ChannelAvatarCircle
import io.sadaftube.app.ui.components.CompactVideoRow
import io.sadaftube.app.ui.components.ExtractorErrorState
import io.sadaftube.app.ui.components.PlaylistScreenSkeleton
import io.sadaftube.app.ui.theme.BidiTitleText
import io.sadaftube.app.ui.theme.BidiUtils
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(
    playlistIdOrUrl: String,
    extractorService: YouTubeExtractorService,
    libraryRepository: LibraryRepository,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onChannelClick: (String) -> Unit,
    onPlayPlaylist: (title: String, videos: List<VideoItem>, startIndex: Int, shuffle: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var details by remember { mutableStateOf<PlaylistDetails?>(null) }
    var videos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var nextPage by remember { mutableStateOf<Page?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun load() {
        scope.launch {
            isLoading = true
            errorMessage = null
            extractorService.getPlaylistDetails(playlistIdOrUrl)
                .onSuccess { pl ->
                    details = pl
                    videos = pl.videos
                    nextPage = pl.nextPage
                }
                .onFailure { err ->
                    errorMessage = err.localizedMessage ?: "Failed to load playlist"
                }
            isLoading = false
        }
    }

    fun loadMore() {
        val pl = details ?: return
        val page = nextPage ?: return
        if (isLoadingMore || isLoading) return
        scope.launch {
            isLoadingMore = true
            extractorService.loadMorePlaylistItems(pl.url, page)
                .onSuccess { (more, next) ->
                    val existing = videos.map { it.id }.toHashSet()
                    videos = videos + more.filter { it.id !in existing }
                    nextPage = next
                }
                .onFailure {
                    nextPage = null
                }
            isLoadingMore = false
        }
    }

    LaunchedEffect(playlistIdOrUrl) {
        load()
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 4 && lastVisible >= total - 3
        }
    }

    LaunchedEffect(shouldLoadMore, nextPage) {
        if (shouldLoadMore && nextPage != null && !isLoadingMore && !isLoading) {
            loadMore()
        }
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
                        text = BidiUtils.isolate(details?.title ?: stringResource(R.string.library_playlists)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    val pl = details
                    if (pl != null && videos.isNotEmpty()) {
                        IconButton(onClick = {
                            scope.launch {
                                libraryRepository.saveRemotePlaylist(pl.title, videos)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.playlist_saved),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                contentDescription = stringResource(R.string.save_playlist)
                            )
                        }
                        IconButton(onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, pl.url)
                            }
                            context.startActivity(Intent.createChooser(sendIntent, null))
                        }) {
                            Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.share))
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        when {
            isLoading -> {
                PlaylistScreenSkeleton(modifier = Modifier.padding(innerPadding))
            }
            errorMessage != null || details == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    ExtractorErrorState(
                        errorDetail = errorMessage,
                        onRetry = { load() },
                        onOpenSettings = onOpenSettings
                    )
                }
            }
            else -> {
                val pl = details!!
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    item(key = "playlist_hero") {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    AsyncImage(
                                        model = pl.thumbnailUrl,
                                        contentDescription = pl.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Spacer(modifier = Modifier.height(14.dp))
                                BidiTitleText(
                                    text = pl.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 3
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (pl.uploaderId.isNotBlank()) {
                                                Modifier.clickable { onChannelClick(pl.uploaderId) }
                                            } else Modifier
                                        )
                                ) {
                                    if (pl.uploaderName.isNotBlank()) {
                                        ChannelAvatarCircle(
                                            avatarUrl = pl.uploaderAvatarUrl,
                                            channelName = pl.uploaderName,
                                            sizeDp = 28
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = BidiUtils.isolate(pl.uploaderName),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    val count = if (pl.streamCount > 0) pl.streamCount else videos.size.toLong()
                                    Text(
                                        text = stringResource(R.string.videos_count_format, BidiUtils.formatCount(count)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (videos.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(14.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        // YouTube high-contrast Play All pill
                                        Surface(
                                            onClick = { onPlayPlaylist(pl.title, videos, 0, false) },
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center,
                                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 14.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PlayArrow,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.background,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = stringResource(R.string.play_all),
                                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.background
                                                )
                                            }
                                        }
                                        // YouTube Shuffle pill
                                        Surface(
                                            onClick = { onPlayPlaylist(pl.title, videos, 0, true) },
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center,
                                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 14.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Shuffle,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = stringResource(R.string.shuffle),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    itemsIndexed(videos, key = { idx, v -> "${idx}_${v.id}" }) { index, video ->
                        CompactVideoRow(
                            video = video,
                            trackIndex = index + 1,
                            onClick = { onPlayPlaylist(pl.title, videos, index, false) }
                        )
                    }

                    if (isLoadingMore) {
                        item(key = "loading_more_pl") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}
