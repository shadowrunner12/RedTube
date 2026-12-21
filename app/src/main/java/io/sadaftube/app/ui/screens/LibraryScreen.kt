package io.sadaftube.app.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.sadaftube.app.R
import io.sadaftube.app.data.local.PlaylistEntity
import io.sadaftube.app.data.repository.LibraryRepository
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.ui.components.ChannelAvatarCircle
import io.sadaftube.app.ui.components.CompactVideoRow
import io.sadaftube.app.ui.theme.BidiTitleText
import io.sadaftube.app.ui.theme.BidiUtils
import io.sadaftube.app.ui.theme.YouTubeRed
import kotlinx.coroutines.launch

private enum class YouSubSection {
    OVERVIEW,
    HISTORY,
    PLAYLISTS,
    DOWNLOADS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    libraryRepository: LibraryRepository,
    onVideoClick: (VideoItem) -> Unit,
    onPlayPlaylist: ((title: String, videos: List<VideoItem>, startIndex: Int, shuffle: Boolean) -> Unit)? = null,
    onOpenSearch: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    onSignInClick: (() -> Unit)? = null,
    incognitoMode: Boolean = false,
    onToggleIncognito: ((Boolean) -> Unit)? = null,
    accountName: String? = null,
    accountHandle: String? = null,
    accountAvatarUrl: String? = null,
    downloadsContent: @Composable (() -> Unit)? = null,
    isSignedIn: Boolean = false,
    accountHistoryLoader: (suspend () -> Result<List<VideoItem>>)? = null,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var section by remember { mutableStateOf(YouSubSection.OVERVIEW) }
    var selectedPlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var accountHistory by remember { mutableStateOf<List<VideoItem>>(emptyList()) }

    val localHistory by libraryRepository.observeHistory().collectAsState(initial = emptyList())
    val history = remember(localHistory, accountHistory) {
        (localHistory + accountHistory).distinctBy { it.id }
    }
    val playlists by libraryRepository.observePlaylists().collectAsState(initial = emptyList())

    BackHandler(enabled = selectedPlaylist != null || section != YouSubSection.OVERVIEW) {
        if (selectedPlaylist != null) {
            selectedPlaylist = null
        } else {
            section = YouSubSection.OVERVIEW
        }
    }

    LaunchedEffect(isSignedIn) {
        accountHistory = if (isSignedIn && accountHistoryLoader != null) {
            accountHistoryLoader().getOrDefault(emptyList())
        } else {
            emptyList()
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    if (selectedPlaylist != null || section != YouSubSection.OVERVIEW) {
                        IconButton(onClick = {
                            if (selectedPlaylist != null) selectedPlaylist = null
                            else section = YouSubSection.OVERVIEW
                        }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.back)
                            )
                        }
                    }
                },
                title = {
                    val titleText = when {
                        selectedPlaylist != null -> BidiUtils.isolate(selectedPlaylist!!.name)
                        section == YouSubSection.HISTORY -> stringResource(R.string.library_history)
                        section == YouSubSection.PLAYLISTS -> stringResource(R.string.library_playlists)
                        section == YouSubSection.DOWNLOADS -> stringResource(R.string.library_downloads)
                        else -> ""
                    }
                    if (titleText.isNotEmpty()) {
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    if (selectedPlaylist == null && (section == YouSubSection.HISTORY) && history.isNotEmpty()) {
                        IconButton(onClick = { scope.launch { libraryRepository.clearHistory() } }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = stringResource(R.string.clear_history))
                        }
                    }
                    if (selectedPlaylist == null && (section == YouSubSection.PLAYLISTS || section == YouSubSection.OVERVIEW)) {
                        IconButton(onClick = { showCreatePlaylistDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.create_playlist))
                        }
                    }
                    if (onOpenSearch != null) {
                        IconButton(onClick = onOpenSearch) {
                            Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.search_hint))
                        }
                    }
                    if (onOpenSettings != null) {
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.settings))
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (selectedPlaylist != null) {
                val activePlaylist = selectedPlaylist!!
                val items by libraryRepository.observePlaylistItems(activePlaylist.id)
                    .collectAsState(initial = emptyList())
                if (items.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.empty_feed),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 18.dp)
                    ) {
                        item(key = "local_pl_header") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                val cover = items.firstOrNull()?.thumbnailUrl.orEmpty()
                                if (cover.isNotBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(16f / 9f)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                    ) {
                                        AsyncImage(
                                            model = cover,
                                            contentDescription = activePlaylist.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(12.dp))
                                }
                                Text(
                                    text = BidiUtils.isolate(activePlaylist.name),
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.videos_count_format, BidiUtils.formatCount(items.size.toLong())),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Surface(
                                        onClick = {
                                            if (onPlayPlaylist != null) {
                                                onPlayPlaylist(activePlaylist.name, items, 0, false)
                                            } else {
                                                items.firstOrNull()?.let(onVideoClick)
                                            }
                                        },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(vertical = 10.dp)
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
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.background
                                            )
                                        }
                                    }
                                    Surface(
                                        onClick = {
                                            if (onPlayPlaylist != null) {
                                                onPlayPlaylist(activePlaylist.name, items, 0, true)
                                            } else {
                                                items.randomOrNull()?.let(onVideoClick)
                                            }
                                        },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(vertical = 10.dp)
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
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        itemsIndexed(items, key = { idx, v -> "${v.id}_$idx" }) { index, video ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CompactVideoRow(
                                    video = video,
                                    trackIndex = index + 1,
                                    onClick = {
                                        if (onPlayPlaylist != null) {
                                            onPlayPlaylist(activePlaylist.name, items, index, false)
                                        } else {
                                            onVideoClick(video)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = {
                                    scope.launch { libraryRepository.removeFromPlaylist(activePlaylist.id, video.id) }
                                }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.delete))
                                }
                            }
                        }
                    }
                }
            } else {
                when (section) {
                    YouSubSection.OVERVIEW -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            // YouTube "You" Profile Header
                            item(key = "you_profile_header") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        if (incognitoMode) {
                                            Box(
                                                modifier = Modifier
                                                    .size(64.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.VisibilityOff,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.size(30.dp)
                                                )
                                            }
                                        } else if (isSignedIn) {
                                            ChannelAvatarCircle(
                                                avatarUrl = accountAvatarUrl,
                                                channelName = accountName ?: "You",
                                                sizeDp = 64
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .size(64.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Person,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.size(32.dp)
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            val displayTitle = when {
                                                incognitoMode -> stringResource(R.string.incognito_mode)
                                                isSignedIn && !accountName.isNullOrBlank() -> BidiUtils.isolate(accountName)
                                                else -> stringResource(R.string.nav_you)
                                            }
                                            Text(
                                                text = displayTitle,
                                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onBackground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val subtitle = when {
                                                incognitoMode -> stringResource(R.string.incognito_banner)
                                                isSignedIn && !accountHandle.isNullOrBlank() -> BidiUtils.isolate(accountHandle)
                                                else -> stringResource(R.string.google_sign_in)
                                            }
                                            Text(
                                                text = subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(14.dp))

                                    // Quick YouTube "You" action chips (Account / Incognito / Downloads / History)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (!isSignedIn && onSignInClick != null) {
                                            item {
                                                FilterChip(
                                                    selected = false,
                                                    onClick = onSignInClick,
                                                    leadingIcon = {
                                                        Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    },
                                                    label = { Text(stringResource(R.string.google_sign_in)) },
                                                    shape = RoundedCornerShape(8.dp)
                                                )
                                            }
                                        }
                                        if (onToggleIncognito != null) {
                                            item {
                                                FilterChip(
                                                    selected = incognitoMode,
                                                    onClick = { onToggleIncognito(!incognitoMode) },
                                                    leadingIcon = {
                                                        Icon(Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    },
                                                    label = { Text(stringResource(R.string.incognito_mode)) },
                                                    shape = RoundedCornerShape(8.dp),
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                                                        selectedLabelColor = MaterialTheme.colorScheme.background,
                                                        selectedLeadingIconColor = MaterialTheme.colorScheme.background
                                                    )
                                                )
                                            }
                                        }
                                        item {
                                            FilterChip(
                                                selected = false,
                                                onClick = { section = YouSubSection.HISTORY },
                                                leadingIcon = {
                                                    Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp))
                                                },
                                                label = { Text(stringResource(R.string.library_history)) },
                                                shape = RoundedCornerShape(8.dp)
                                            )
                                        }
                                        item {
                                            FilterChip(
                                                selected = false,
                                                onClick = { section = YouSubSection.DOWNLOADS },
                                                leadingIcon = {
                                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                },
                                                label = { Text(stringResource(R.string.library_downloads)) },
                                                shape = RoundedCornerShape(8.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // History Horizontal Shelf (just like YouTube "You" tab)
                            item(key = "history_shelf") {
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = stringResource(R.string.library_history),
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Surface(
                                        onClick = { section = YouSubSection.HISTORY },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ) {
                                        Text(
                                            text = stringResource(R.string.view_all),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }

                                if (history.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.history_empty),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                    )
                                } else {
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        items(history.take(16), key = { "hist_card_${it.id}" }) { video ->
                                            HistoryShelfCard(
                                                video = video,
                                                onClick = { onVideoClick(video) }
                                            )
                                        }
                                    }
                                }
                            }

                            // Playlists Shelf / List
                            item(key = "playlists_header") {
                                Spacer(modifier = Modifier.height(14.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = stringResource(R.string.library_playlists),
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { showCreatePlaylistDialog = true }) {
                                            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.create_playlist))
                                        }
                                        if (playlists.isNotEmpty()) {
                                            Surface(
                                                onClick = { section = YouSubSection.PLAYLISTS },
                                                shape = CircleShape,
                                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.view_all),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (playlists.isEmpty()) {
                                item(key = "playlists_empty_card") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { showCreatePlaylistDialog = true }
                                            .padding(horizontal = 16.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.Add, contentDescription = null)
                                        }
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Column {
                                            Text(
                                                text = stringResource(R.string.create_playlist),
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = stringResource(R.string.playlists_empty),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            } else {
                                items(playlists, key = { "you_pl_${it.id}" }) { playlist ->
                                    LocalPlaylistRow(
                                        playlist = playlist,
                                        libraryRepository = libraryRepository,
                                        onOpen = { selectedPlaylist = playlist },
                                        onPlayAll = { items ->
                                            if (items.isNotEmpty()) {
                                                if (onPlayPlaylist != null) onPlayPlaylist(playlist.name, items, 0, false)
                                                else onVideoClick(items.first())
                                            }
                                        },
                                        onDelete = {
                                            scope.launch { libraryRepository.deletePlaylist(playlist.id) }
                                        }
                                    )
                                }
                            }

                            // Downloads Entry Row (YouTube style menu item)
                            item(key = "downloads_menu_row") {
                                Spacer(modifier = Modifier.height(12.dp))
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { section = YouSubSection.DOWNLOADS }
                                        .padding(horizontal = 16.dp, vertical = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(modifier = Modifier.width(16.dp))
                                    Text(
                                        text = stringResource(R.string.library_downloads),
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    YouSubSection.HISTORY -> {
                        if (history.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.history_empty),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(vertical = 8.dp)
                            ) {
                                items(history, key = { it.id }) { video ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CompactVideoRow(
                                            video = video,
                                            onClick = { onVideoClick(video) },
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = {
                                            scope.launch { libraryRepository.removeFromHistory(video.id) }
                                        }) {
                                            Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.delete))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    YouSubSection.PLAYLISTS -> {
                        if (playlists.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.playlists_empty),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                TextButton(onClick = { showCreatePlaylistDialog = true }) {
                                    Text(stringResource(R.string.create_playlist))
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(vertical = 8.dp)
                            ) {
                                items(playlists, key = { it.id }) { playlist ->
                                    LocalPlaylistRow(
                                        playlist = playlist,
                                        libraryRepository = libraryRepository,
                                        onOpen = { selectedPlaylist = playlist },
                                        onPlayAll = { items ->
                                            if (items.isNotEmpty()) {
                                                if (onPlayPlaylist != null) onPlayPlaylist(playlist.name, items, 0, false)
                                                else onVideoClick(items.first())
                                            }
                                        },
                                        onDelete = {
                                            scope.launch { libraryRepository.deletePlaylist(playlist.id) }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    YouSubSection.DOWNLOADS -> {
                        if (downloadsContent != null) {
                            downloadsContent()
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.library_downloads),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text(stringResource(R.string.create_playlist)) },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text(stringResource(R.string.playlist_name_hint)) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = newPlaylistName.trim()
                        if (trimmed.isNotEmpty()) {
                            scope.launch { libraryRepository.createPlaylist(trimmed) }
                            newPlaylistName = ""
                            showCreatePlaylistDialog = false
                        }
                    }
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun HistoryShelfCard(
    video: VideoItem,
    onClick: () -> Unit
) {
    val durationText = remember(video.durationSeconds, video.isLive) {
        if (video.isLive) "" else BidiUtils.formatDuration(video.durationSeconds)
    }
    Column(
        modifier = Modifier
            .width(156.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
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
                        .padding(5.dp)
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
                        .padding(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.84f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        BidiTitleText(
            text = video.title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2
        )
        if (video.channelName.isNotBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = BidiUtils.isolate(video.channelName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LocalPlaylistRow(
    playlist: PlaylistEntity,
    libraryRepository: LibraryRepository,
    onOpen: () -> Unit,
    onPlayAll: (List<VideoItem>) -> Unit,
    onDelete: () -> Unit
) {
    val items by libraryRepository.observePlaylistItems(playlist.id).collectAsState(initial = emptyList())
    val coverUrl = items.firstOrNull()?.thumbnailUrl.orEmpty()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(128.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            if (coverUrl.isNotBlank()) {
                AsyncImage(
                    model = coverUrl,
                    contentDescription = playlist.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp)
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.82f))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = BidiUtils.ltr("${items.size}"),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = BidiUtils.isolate(playlist.name),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = stringResource(R.string.videos_count_format, BidiUtils.formatCount(items.size.toLong())),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (items.isNotEmpty()) {
            IconButton(onClick = { onPlayAll(items) }) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.play_all),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Rounded.Delete,
                contentDescription = stringResource(R.string.delete),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
