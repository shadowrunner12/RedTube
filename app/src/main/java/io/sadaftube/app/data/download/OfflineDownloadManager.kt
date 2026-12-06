package io.sadaftube.app.data.download

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import io.sadaftube.app.data.repository.LibraryRepository
import io.sadaftube.app.domain.model.VideoItem
import java.io.File

class OfflineDownloadManager(
    private val context: Context,
    private val libraryRepository: LibraryRepository
) {
    fun enqueueDownload(video: VideoItem, audioOnly: Boolean, preferredHeight: Int = 0) {
        val data = workDataOf(
            DownloadWorker.KEY_VIDEO_ID to video.id,
            DownloadWorker.KEY_TITLE to video.title,
            DownloadWorker.KEY_CHANNEL to video.channelName,
            DownloadWorker.KEY_THUMB to video.thumbnailUrl,
            DownloadWorker.KEY_DURATION to video.durationSeconds,
            DownloadWorker.KEY_AUDIO_ONLY to audioOnly,
            DownloadWorker.KEY_PREFERRED_HEIGHT to preferredHeight
        )
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(data)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            "download_${video.id}",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    suspend fun deleteDownload(videoId: String) {
        val existing = libraryRepository.getDownload(videoId)
        if (existing != null && existing.filePath.isNotBlank()) {
            runCatching { File(existing.filePath).delete() }
        }
        libraryRepository.deleteDownload(videoId)
    }
}
