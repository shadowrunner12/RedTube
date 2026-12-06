package io.sadaftube.app

import io.sadaftube.app.data.local.DownloadDao
import io.sadaftube.app.data.local.DownloadEntity
import io.sadaftube.app.data.local.PlaylistDao
import io.sadaftube.app.data.local.PlaylistEntity
import io.sadaftube.app.data.local.PlaylistItemEntity
import io.sadaftube.app.data.local.SubscriptionDao
import io.sadaftube.app.data.local.SubscriptionEntity
import io.sadaftube.app.data.local.WatchHistoryDao
import io.sadaftube.app.data.local.WatchHistoryEntity
import io.sadaftube.app.data.repository.LibraryRepository
import io.sadaftube.app.domain.model.ChannelItem
import io.sadaftube.app.domain.model.VideoItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRepositoryTest {

    private fun createRepo(): LibraryRepository = LibraryRepository(
        subscriptionDao = FakeSubscriptionDao(),
        watchHistoryDao = FakeWatchHistoryDao(),
        playlistDao = FakePlaylistDao(),
        downloadDao = FakeDownloadDao()
    )

    @Test
    fun `subscribe unsubscribe and batch import deduplicate properly`() = runTest {
        val repo = createRepo()
        val ch1 = ChannelItem(id = "UC111", name = "Alpha", url = "https://www.youtube.com/channel/UC111")
        val ch2 = ChannelItem(id = "UC222", name = "Beta", url = "https://www.youtube.com/channel/UC222")

        repo.subscribe(ch1)
        assertTrue(repo.observeIsSubscribed("UC111").first())

        val count = repo.importSubscriptions(listOf(ch1, ch2, ch2))
        assertEquals(2, count)
        assertEquals(2, repo.getSubscriptions().size)

        repo.unsubscribe("UC111")
        assertFalse(repo.observeIsSubscribed("UC111").first())
    }

    @Test
    fun `recordWatch skips database write when incognitoMode is true`() = runTest {
        val repo = createRepo()
        val video = VideoItem(id = "vid12345678", title = "Secret Video", channelName = "Ch", thumbnailUrl = "https://img/1")

        repo.recordWatch(video, incognitoMode = true)
        assertTrue(repo.observeHistory().first().isEmpty())

        repo.recordWatch(video, incognitoMode = false)
        val history = repo.observeHistory().first()
        assertEquals(1, history.size)
        assertEquals("vid12345678", history[0].id)

        repo.clearHistory()
        assertTrue(repo.observeHistory().first().isEmpty())
    }

    @Test
    fun `playlists support create add remove and delete`() = runTest {
        val repo = createRepo()
        val video = VideoItem(id = "vid12345678", title = "Song", channelName = "Artist", thumbnailUrl = "https://img/1")

        val plId = repo.createPlaylist("Favorites")
        repo.addToPlaylist(plId, video)
        assertEquals(1, repo.observePlaylistItems(plId).first().size)

        repo.removeFromPlaylist(plId, video.id)
        assertTrue(repo.observePlaylistItems(plId).first().isEmpty())

        repo.deletePlaylist(plId)
        assertTrue(repo.observePlaylists().first().isEmpty())
    }

    private class FakeSubscriptionDao : SubscriptionDao {
        private val state = MutableStateFlow<List<SubscriptionEntity>>(emptyList())
        override fun observeAll(): Flow<List<SubscriptionEntity>> = state
        override suspend fun getAll(): List<SubscriptionEntity> = state.value
        override fun observeIsSubscribed(channelId: String): Flow<Boolean> =
            state.map { list -> list.any { it.channelId == channelId } }
        override suspend fun upsert(subscription: SubscriptionEntity) {
            state.value = state.value.filterNot { it.channelId == subscription.channelId } + subscription
        }
        override suspend fun insertAll(subscriptions: List<SubscriptionEntity>) {
            val existingIds = state.value.map { it.channelId }.toSet()
            state.value = state.value + subscriptions.filterNot { it.channelId in existingIds }
        }
        override suspend fun deleteById(channelId: String) {
            state.value = state.value.filterNot { it.channelId == channelId }
        }
    }

    private class FakeWatchHistoryDao : WatchHistoryDao {
        private val state = MutableStateFlow<List<WatchHistoryEntity>>(emptyList())
        override fun observeAll(): Flow<List<WatchHistoryEntity>> = state
        override suspend fun upsert(entry: WatchHistoryEntity) {
            state.value = listOf(entry) + state.value.filterNot { it.videoId == entry.videoId }
        }
        override suspend fun deleteById(videoId: String) {
            state.value = state.value.filterNot { it.videoId == videoId }
        }
        override suspend fun clearAll() {
            state.value = emptyList()
        }
    }

    private class FakePlaylistDao : PlaylistDao {
        private var nextId = 1L
        private val playlists = MutableStateFlow<List<PlaylistEntity>>(emptyList())
        private val items = MutableStateFlow<List<PlaylistItemEntity>>(emptyList())
        override fun observePlaylists(): Flow<List<PlaylistEntity>> = playlists
        override suspend fun insertPlaylist(playlist: PlaylistEntity): Long {
            val id = if (playlist.id == 0L) nextId++ else playlist.id
            playlists.value = playlists.value.filterNot { it.id == id } + playlist.copy(id = id)
            return id
        }
        override suspend fun deletePlaylist(playlistId: Long) {
            playlists.value = playlists.value.filterNot { it.id == playlistId }
        }
        override fun observeItems(playlistId: Long): Flow<List<PlaylistItemEntity>> =
            items.map { list -> list.filter { it.playlistId == playlistId } }
        override suspend fun insertItem(item: PlaylistItemEntity) {
            items.value = items.value.filterNot { it.playlistId == item.playlistId && it.videoId == item.videoId } + item
        }
        override suspend fun removeItem(playlistId: Long, videoId: String) {
            items.value = items.value.filterNot { it.playlistId == playlistId && it.videoId == videoId }
        }
        override suspend fun clearItems(playlistId: Long) {
            items.value = items.value.filterNot { it.playlistId == playlistId }
        }
    }

    private class FakeDownloadDao : DownloadDao {
        private val state = MutableStateFlow<List<DownloadEntity>>(emptyList())
        override fun observeAll(): Flow<List<DownloadEntity>> = state
        override suspend fun getById(videoId: String): DownloadEntity? = state.value.firstOrNull { it.videoId == videoId }
        override suspend fun upsert(download: DownloadEntity) {
            state.value = state.value.filterNot { it.videoId == download.videoId } + download
        }
        override suspend fun updateProgress(videoId: String, status: String, progress: Int, filePath: String, sizeBytes: Long) {
            state.value = state.value.map {
                if (it.videoId == videoId) it.copy(status = status, progressPercent = progress, filePath = filePath, sizeBytes = sizeBytes) else it
            }
        }
        override suspend fun deleteById(videoId: String) {
            state.value = state.value.filterNot { it.videoId == videoId }
        }
    }
}
