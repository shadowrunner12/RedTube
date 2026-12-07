package io.sadaftube.app.data.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import io.sadaftube.app.R
import io.sadaftube.app.SadafTubeApp
import io.sadaftube.app.data.extractor.OkHttpDownloader
import io.sadaftube.app.data.local.DownloadEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

class DownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_VIDEO_ID = "video_id"
        const val KEY_TITLE = "title"
        const val KEY_CHANNEL = "channel"
        const val KEY_THUMB = "thumb"
        const val KEY_DURATION = "duration"
        const val KEY_AUDIO_ONLY = "audio_only"
        const val KEY_PREFERRED_HEIGHT = "preferred_height"
        private const val CHANNEL_ID = "sadaftube_downloads"
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val videoId = inputData.getString(KEY_VIDEO_ID) ?: return@withContext Result.failure()
        val title = inputData.getString(KEY_TITLE).orEmpty().ifBlank { videoId }
        val channel = inputData.getString(KEY_CHANNEL).orEmpty()
        val thumb = inputData.getString(KEY_THUMB).orEmpty()
        val duration = inputData.getLong(KEY_DURATION, -1L)
        val audioOnly = inputData.getBoolean(KEY_AUDIO_ONLY, false)
        val preferredHeight = inputData.getInt(KEY_PREFERRED_HEIGHT, 0)

        val app = applicationContext as SadafTubeApp
        val repo = app.container.libraryRepository
        val extractor = app.container.extractorService
        val client = app.container.okHttpClient

        val notifId = videoId.hashCode()
        createChannelIfNeeded()
        setForeground(createForegroundInfo(notifId, title, 0))

        repo.upsertDownload(
            DownloadEntity(
                videoId = videoId,
                title = title,
                channelName = channel,
                thumbnailUrl = thumb,
                durationSeconds = duration,
                isAudioOnly = audioOnly,
                status = "DOWNLOADING",
                progressPercent = 0
            )
        )

        val details = extractor.getVideoDetails(videoId, forceRefresh = true).getOrNull()
        if (details == null) {
            repo.updateDownloadProgress(videoId, "FAILED", 0, "", 0L)
            return@withContext Result.failure()
        }

        val stream = if (audioOnly) {
            details.bestAudioStream(preferOriginal = true)
        } else if (preferredHeight > 0) {
            details.muxedStreams
                .sortedByDescending { it.height }
                .firstOrNull { it.height <= preferredHeight }
                ?: details.muxedStreams.maxByOrNull { it.height }
                ?: details.bestAudioStream(preferOriginal = true)
        } else {
            details.muxedStreams.maxByOrNull { it.height } ?: details.bestAudioStream(preferOriginal = true)
        }

        if (stream == null || stream.url.isBlank()) {
            repo.updateDownloadProgress(videoId, "FAILED", 0, "", 0L)
            return@withContext Result.failure()
        }

        val isActuallyAudio = audioOnly || stream.isAudioOnly
        val dir = applicationContext.getExternalFilesDir(
            if (isActuallyAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
        ) ?: applicationContext.filesDir
        val ext = if (isActuallyAudio) "m4a" else "mp4"
        val outFile = File(dir, "sadaf_${videoId}.$ext")

        return@withContext runCatching {
            stream.userAgent?.let { io.sadaftube.app.player.YouTubePlaybackHttp.registerStreamUserAgent(stream.url, it) }
            val dlClient = io.sadaftube.app.player.YouTubePlaybackHttp.buildClient(
                client,
                rangeParameterEnabled = false,
                rnParameterEnabled = true
            )
            val req = Request.Builder()
                .url(stream.url)
                .build()

            dlClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body ?: error("Empty response body")
                val totalBytes = body.contentLength()
                var downloadedBytes = 0L
                var lastPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            if (totalBytes > 0) {
                                val pct = ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct && (pct - lastPct >= 5 || pct == 100)) {
                                    lastPct = pct
                                    repo.updateDownloadProgress(
                                        videoId = videoId,
                                        status = "DOWNLOADING",
                                        progress = pct,
                                        filePath = outFile.absolutePath,
                                        sizeBytes = downloadedBytes
                                    )
                                    setForeground(createForegroundInfo(notifId, title, pct))
                                }
                            }
                        }
                    }
                }
                repo.upsertDownload(
                    DownloadEntity(
                        videoId = videoId,
                        title = details.video.title.ifBlank { title },
                        channelName = details.video.channelName.ifBlank { channel },
                        thumbnailUrl = details.video.thumbnailUrl.ifBlank { thumb },
                        durationSeconds = details.video.durationSeconds,
                        filePath = outFile.absolutePath,
                        qualityLabel = stream.label,
                        isAudioOnly = isActuallyAudio,
                        status = "COMPLETED",
                        progressPercent = 100,
                        sizeBytes = outFile.length()
                    )
                )
            }
            Result.success()
        }.getOrElse {
            outFile.delete()
            repo.updateDownloadProgress(videoId, "FAILED", 0, "", 0L)
            Result.failure()
        }
    }

    private fun createChannelIfNeeded() {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            applicationContext.getString(R.string.library_downloads),
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)
    }

    private fun createForegroundInfo(notifId: Int, title: String, progress: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText("$progress%")
            .setProgress(100, progress, progress == 0)
            .setOngoing(true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, notification)
        }
    }
}
