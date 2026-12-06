package io.sadaftube.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.sadaftube.app.R
import io.sadaftube.app.data.download.OfflineDownloadManager
import io.sadaftube.app.data.local.DownloadEntity
import io.sadaftube.app.data.repository.LibraryRepository
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.ui.theme.BidiUtils
import kotlinx.coroutines.launch

@Composable
fun DownloadsTabContent(
    libraryRepository: LibraryRepository,
    downloadManager: OfflineDownloadManager,
    onPlayOffline: (VideoItem, String, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val downloads by libraryRepository.observeDownloads().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()

    if (downloads.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize().padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.downloads_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            items(downloads, key = { it.videoId }) { item ->
                DownloadRow(
                    item = item,
                    onClick = {
                        if (item.status == "COMPLETED" && item.filePath.isNotBlank()) {
                            onPlayOffline(
                                VideoItem(
                                    id = item.videoId,
                                    title = item.title,
                                    channelName = item.channelName,
                                    thumbnailUrl = item.thumbnailUrl,
                                    durationSeconds = item.durationSeconds
                                ),
                                item.filePath,
                                item.isAudioOnly
                            )
                        }
                    },
                    onDelete = {
                        scope.launch { downloadManager.deleteDownload(item.videoId) }
                    }
                )
            }
        }
    }
}

@Composable
private fun DownloadRow(
    item: DownloadEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = item.status == "COMPLETED", onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = item.thumbnailUrl,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(width = 112.dp, height = 64.dp)
                .clip(RoundedCornerShape(8.dp))
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = BidiUtils.isolate(item.title),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (item.isAudioOnly) Icons.Rounded.Headphones else Icons.Rounded.VideoFile,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(4.dp))
                val sizeMb = if (item.sizeBytes > 0) {
                    BidiUtils.ltr(String.format("%.1f MB", item.sizeBytes / (1024.0 * 1024.0)))
                } else ""
                val statusLabel = when (item.status) {
                    "COMPLETED" -> listOfNotNull(item.qualityLabel.takeIf { it.isNotBlank() }, sizeMb.takeIf { it.isNotBlank() }).joinToString(" • ")
                    "DOWNLOADING" -> "${item.progressPercent}%"
                    "FAILED" -> stringResource(R.string.download_failed)
                    else -> item.status
                }
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (item.status == "DOWNLOADING") {
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { (item.progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.delete))
        }
    }
}
