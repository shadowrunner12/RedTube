package io.sadaftube.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey val channelId: String,
    val name: String,
    val url: String,
    val avatarUrl: String? = null,
    val subscriberCount: Long = -1L,
    val subscribedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "watch_history")
data class WatchHistoryEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val channelName: String,
    val channelId: String = "",
    val channelUrl: String = "",
    val thumbnailUrl: String,
    val durationSeconds: Long = -1L,
    val positionMs: Long = 0L,
    val watchedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playlist_items",
    primaryKeys = ["playlistId", "videoId"]
)
data class PlaylistItemEntity(
    val playlistId: Long,
    val videoId: String,
    val title: String,
    val channelName: String,
    val channelId: String = "",
    val thumbnailUrl: String,
    val durationSeconds: Long = -1L,
    val addedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String,
    val durationSeconds: Long = -1L,
    val filePath: String = "",
    val qualityLabel: String = "",
    val isAudioOnly: Boolean = false,
    val status: String = "QUEUED", // QUEUED, DOWNLOADING, COMPLETED, FAILED
    val progressPercent: Int = 0,
    val sizeBytes: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis()
)
