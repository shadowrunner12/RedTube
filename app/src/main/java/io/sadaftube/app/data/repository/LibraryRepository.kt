package io.sadaftube.app.data.repository

import io.sadaftube.app.data.local.DownloadDao
import io.sadaftube.app.data.local.DownloadEntity
import io.sadaftube.app.data.local.PlaylistDao
import io.sadaftube.app.data.local.PlaylistEntity
import io.sadaftube.app.data.local.PlaylistItemEntity
import io.sadaftube.app.data.local.SubscriptionDao
import io.sadaftube.app.data.local.SubscriptionEntity
import io.sadaftube.app.data.local.WatchHistoryDao
import io.sadaftube.app.data.local.WatchHistoryEntity
import io.sadaftube.app.domain.model.ChannelItem
import io.sadaftube.app.domain.model.VideoItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class LibraryRepository(
    private val subscriptionDao: SubscriptionDao,
    private val watchHistoryDao: WatchHistoryDao,
    private val playlistDao: PlaylistDao,
    private val downloadDao: DownloadDao
) {
    // --- Subscriptions ---
    fun observeSubscriptions(): Flow<List<SubscriptionEntity>> = subscriptionDao.observeAll()

    suspend fun getSubscriptions(): List<SubscriptionEntity> = subscriptionDao.getAll()

    fun observeIsSubscribed(channelId: String): Flow<Boolean> = subscriptionDao.observeIsSubscribed(channelId)

    suspend fun subscribe(channel: ChannelItem) {
        if (channel.id.isBlank()) return
        subscriptionDao.upsert(
            SubscriptionEntity(
                channelId = channel.id,
                name = channel.name.ifBlank { channel.id },
                url = channel.url.ifBlank { "https://www.youtube.com/channel/${channel.id}" },
                avatarUrl = channel.avatarUrl,
                subscriberCount = channel.subscriberCount
            )
        )
    }

    suspend fun unsubscribe(channelId: String) {
        subscriptionDao.deleteById(channelId)
    }

    suspend fun importSubscriptions(channels: List<ChannelItem>): Int {
        val entities = channels
            .filter { it.id.isNotBlank() }
            .distinctBy { it.id }
            .map {
                SubscriptionEntity(
                    channelId = it.id,
                    name = it.name.ifBlank { it.id },
                    url = it.url.ifBlank { "https://www.youtube.com/channel/${it.id}" },
                    avatarUrl = it.avatarUrl
                )
            }
        if (entities.isEmpty()) return 0
        subscriptionDao.insertAll(entities)
        return entities.size
    }

    // --- Watch History ---
    fun observeHistory(): Flow<List<VideoItem>> = watchHistoryDao.observeAll().map { list ->
        list.map {
            VideoItem(
                id = it.videoId,
                title = it.title,
                channelName = it.channelName,
                channelId = it.channelId,
                channelUrl = it.channelUrl,
                thumbnailUrl = it.thumbnailUrl,
                durationSeconds = it.durationSeconds
            )
        }
    }

    suspend fun recordWatch(video: VideoItem, incognitoMode: Boolean, positionMs: Long = 0L) {
        if (incognitoMode || video.id.isBlank()) return
        watchHistoryDao.upsert(
            WatchHistoryEntity(
                videoId = video.id,
                title = video.title,
                channelName = video.channelName,
                channelId = video.channelId,
                channelUrl = video.channelUrl,
                thumbnailUrl = video.thumbnailUrl,
                durationSeconds = video.durationSeconds,
                positionMs = positionMs,
                watchedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun removeFromHistory(videoId: String) = watchHistoryDao.deleteById(videoId)

    suspend fun clearHistory() = watchHistoryDao.clearAll()

    // --- Playlists ---
    fun observePlaylists(): Flow<List<PlaylistEntity>> = playlistDao.observePlaylists()

    suspend fun createPlaylist(name: String): Long {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Playlist name cannot be empty" }
        return playlistDao.insertPlaylist(PlaylistEntity(name = trimmed))
    }

    suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.clearItems(playlistId)
        playlistDao.deletePlaylist(playlistId)
    }

    fun observePlaylistItems(playlistId: Long): Flow<List<VideoItem>> =
        playlistDao.observeItems(playlistId).map { items ->
            items.map {
                VideoItem(
                    id = it.videoId,
                    title = it.title,
                    channelName = it.channelName,
                    channelId = it.channelId,
                    thumbnailUrl = it.thumbnailUrl,
                    durationSeconds = it.durationSeconds
                )
            }
        }

    suspend fun addToPlaylist(playlistId: Long, video: VideoItem) {
        playlistDao.insertItem(
            PlaylistItemEntity(
                playlistId = playlistId,
                videoId = video.id,
                title = video.title,
                channelName = video.channelName,
                channelId = video.channelId,
                thumbnailUrl = video.thumbnailUrl,
                durationSeconds = video.durationSeconds
            )
        )
    }

    suspend fun removeFromPlaylist(playlistId: Long, videoId: String) {
        playlistDao.removeItem(playlistId, videoId)
    }

    suspend fun saveRemotePlaylist(title: String, videos: List<VideoItem>): Long {
        val cleanName = title.trim().ifBlank { "Playlist" }
        val playlistId = playlistDao.insertPlaylist(PlaylistEntity(name = cleanName))
        videos.forEach { video ->
            if (video.id.isNotBlank()) {
                addToPlaylist(playlistId, video)
            }
        }
        return playlistId
    }

    // --- Downloads ---
    fun observeDownloads(): Flow<List<DownloadEntity>> = downloadDao.observeAll()
    suspend fun getDownload(videoId: String): DownloadEntity? = downloadDao.getById(videoId)
    suspend fun upsertDownload(entity: DownloadEntity) = downloadDao.upsert(entity)
    suspend fun updateDownloadProgress(
        videoId: String,
        status: String,
        progress: Int,
        filePath: String,
        sizeBytes: Long
    ) = downloadDao.updateProgress(videoId, status, progress, filePath, sizeBytes)
    suspend fun deleteDownload(videoId: String) = downloadDao.deleteById(videoId)
}
