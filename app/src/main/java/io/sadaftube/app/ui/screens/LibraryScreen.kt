package io.sadaftube.app.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.sadaftube.app.R
import io.sadaftube.app.data.local.PlaylistEntity
import io.sadaftube.app.data.repository.LibraryRepository
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.ui.components.CompactVideoRow
import io.sadaftube.app.ui.theme.BidiUtils
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    libraryRepository: LibraryRepository,
    onVideoClick: (VideoItem) -> Unit,
    downloadsContent: @Composable (() -> Unit)? = null,
    isSignedIn: Boolean = false,
    accountHistoryLoader: (suspend () -> Result<List<VideoItem>>)? = null,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedPlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var accountHistory by remember { mutableStateOf<List<VideoItem>>(emptyList()) }

    val localHistory by libraryRepository.observeHistory().collectAsState(initial = emptyList())
    val history = remember(localHistory, accountHistory) {
        (localHistory + accountHistory).distinctBy { it.id }
    }
    val playlists by libraryRepository.observePlaylists().collectAsState(initial = emptyList())

    androidx.compose.runtime.LaunchedEffect(isSignedIn) {
        accountHistory = if (isSignedIn && accountHistoryLoader != null) {
            accountHistoryLoader().getOrDefault(emptyList())
        } else {
            emptyList()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = selectedPlaylist?.let { BidiUtils.isolate(it.name) }
                            ?: stringResource(R.string.nav_library)
                    )
                },
                actions = {
                    if (selectedPlaylist != null) {
                        TextButton(onClick = { selectedPlaylist = null }) {
                            Text(stringResource(R.string.back))
                        }
                    } else if (selectedTab == 0 && history.isNotEmpty()) {
                        IconButton(onClick = { scope.launch { libraryRepository.clearHistory() } }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = stringResource(R.string.clear_history))
                        }
                    } else if (selectedTab == 1) {
                        IconButton(onClick = { showCreatePlaylistDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.create_playlist))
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
                val items by libraryRepository.observePlaylistItems(selectedPlaylist!!.id)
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
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        items(items, key = { it.id }) { video ->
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
                                    scope.launch { libraryRepository.removeFromPlaylist(selectedPlaylist!!.id, video.id) }
                                }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.delete))
                                }
                            }
                        }
                    }
                }
            } else {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text(stringResource(R.string.library_history)) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text(stringResource(R.string.library_playlists)) }
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = { Text(stringResource(R.string.library_downloads)) }
                    )
                }

                when (selectedTab) {
                    0 -> {
                        if (history.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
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
                    1 -> {
                        if (playlists.isEmpty()) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(24.dp),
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
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                items(playlists, key = { it.id }) { playlist ->
                                    ListItem(
                                        headlineContent = { Text(BidiUtils.isolate(playlist.name)) },
                                        leadingContent = {
                                            Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null)
                                        },
                                        trailingContent = {
                                            IconButton(onClick = {
                                                scope.launch { libraryRepository.deletePlaylist(playlist.id) }
                                            }) {
                                                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.delete))
                                            }
                                        },
                                        modifier = Modifier.clickable { selectedPlaylist = playlist }
                                    )
                                }
                            }
                        }
                    }
                    2 -> {
                        if (downloadsContent != null) {
                            downloadsContent()
                        } else {
                            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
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
