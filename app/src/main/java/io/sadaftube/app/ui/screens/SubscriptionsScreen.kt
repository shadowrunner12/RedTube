package io.sadaftube.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.sadaftube.app.R
import io.sadaftube.app.data.importexport.SubscriptionImportParser
import io.sadaftube.app.data.network.RssFeedFetcher
import io.sadaftube.app.data.repository.LibraryRepository
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.ui.components.ChannelAvatarCircle
import io.sadaftube.app.ui.components.VideoCard
import io.sadaftube.app.ui.components.VideoCardSkeleton
import io.sadaftube.app.ui.theme.BidiUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(
    libraryRepository: LibraryRepository,
    rssFeedFetcher: RssFeedFetcher,
    onChannelClick: (String) -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onOpenSearch: (() -> Unit)? = null,
    onPlayNext: ((VideoItem) -> Unit)? = null,
    onPlayAudioOnly: ((VideoItem) -> Unit)? = null,
    onDownloadVideo: ((VideoItem) -> Unit)? = null,
    onSaveToPlaylist: ((VideoItem) -> Unit)? = null,
    isSignedIn: Boolean = false,
    accountSubsLoader: (suspend () -> Result<List<VideoItem>>)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val subscriptions by libraryRepository.observeSubscriptions().collectAsState(initial = emptyList())
    var feedVideos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val importedCount = withContext(Dispatchers.IO) {
                runCatching {
                    val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val parsed = SubscriptionImportParser.parse(content)
                    libraryRepository.importSubscriptions(parsed)
                }.getOrDefault(0)
            }
            val msg = if (importedCount > 0) {
                context.getString(R.string.imported_count, importedCount)
            } else {
                context.getString(R.string.import_failed)
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    fun loadRssFeed(refresh: Boolean = false) {
        scope.launch {
            if (refresh) isRefreshing = true else isLoading = true
            val accountVideos = if (isSignedIn && accountSubsLoader != null) {
                accountSubsLoader().getOrDefault(emptyList())
            } else emptyList()
            val localVideos = if (subscriptions.isNotEmpty()) {
                rssFeedFetcher.fetchFeed(subscriptions)
            } else emptyList()
            feedVideos = (accountVideos + localVideos).distinctBy { it.id }
            isLoading = false
            isRefreshing = false
        }
    }

    LaunchedEffect(subscriptions.size, isSignedIn) {
        loadRssFeed(refresh = false)
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = {
                    Text(
                        text = stringResource(R.string.nav_subscriptions),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                },
                actions = {
                    if (onOpenSearch != null) {
                        IconButton(onClick = onOpenSearch) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = stringResource(R.string.search_hint)
                            )
                        }
                    }
                    IconButton(onClick = {
                        importLauncher.launch(arrayOf("text/*", "application/json", "text/csv", "*/*"))
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.FileUpload,
                            contentDescription = stringResource(R.string.import_subscriptions)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        if (subscriptions.isEmpty() && !isSignedIn) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = stringResource(R.string.subscriptions_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = {
                    importLauncher.launch(arrayOf("text/*", "application/json", "text/csv", "*/*"))
                }) {
                    Text(stringResource(R.string.import_subscriptions))
                }
            }
        } else {
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = { loadRssFeed(refresh = true) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    if (subscriptions.isNotEmpty()) {
                        item(key = "channels_strip") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(subscriptions, key = { it.channelId }) { sub ->
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .width(68.dp)
                                            .clickable { onChannelClick(sub.channelId) }
                                    ) {
                                        ChannelAvatarCircle(
                                            avatarUrl = sub.avatarUrl,
                                            channelName = sub.name,
                                            sizeDp = 54
                                        )
                                        Spacer(modifier = Modifier.height(5.dp))
                                        Text(
                                            text = BidiUtils.isolate(sub.name),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center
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

                    if (isLoading && feedVideos.isEmpty()) {
                        items(4, key = { "sub_skel_$it" }) {
                            VideoCardSkeleton()
                        }
                    } else {
                        items(feedVideos, key = { it.id }) { video ->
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
                }
            }
        }
    }
}
