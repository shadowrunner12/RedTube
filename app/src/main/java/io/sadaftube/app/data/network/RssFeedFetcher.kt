package io.sadaftube.app.data.network

import io.sadaftube.app.data.extractor.OkHttpDownloader
import io.sadaftube.app.data.local.SubscriptionEntity
import io.sadaftube.app.domain.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.time.Instant

data class RssFeedVideo(
    val video: VideoItem,
    val publishedEpochMs: Long
)

/**
 * Fetches latest uploads for locally subscribed channels via YouTube's public Atom RSS feed:
 * https://www.youtube.com/feeds/videos.xml?channel_id=<UC...>
 * Fast, lightweight, and works even when YouTube changes web/InnerTube layouts.
 */
class RssFeedFetcher(
    private val okHttpClient: OkHttpClient
) {
    private val concurrencyLimit = Semaphore(6)

    suspend fun fetchFeed(subscriptions: List<SubscriptionEntity>): List<VideoItem> = withContext(Dispatchers.IO) {
        if (subscriptions.isEmpty()) return@withContext emptyList()
        val allEntries = coroutineScope {
            subscriptions.map { sub ->
                async {
                    concurrencyLimit.withPermit {
                        fetchChannelRss(sub)
                    }
                }
            }.awaitAll().flatten()
        }
        allEntries
            .sortedByDescending { it.publishedEpochMs }
            .distinctBy { it.video.id }
            .map { it.video }
    }

    private fun fetchChannelRss(sub: SubscriptionEntity): List<RssFeedVideo> {
        if (!sub.channelId.startsWith("UC")) return emptyList()
        val url = "https://www.youtube.com/feeds/videos.xml?channel_id=${sub.channelId}"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", OkHttpDownloader.USER_AGENT)
            .build()
        return runCatching {
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val xml = resp.body?.string().orEmpty()
                parseAtomFeed(xml, sub)
            }
        }.getOrDefault(emptyList())
    }

    internal fun parseAtomFeed(xml: String, sub: SubscriptionEntity): List<RssFeedVideo> {
        if (xml.isBlank()) return emptyList()
        val results = mutableListOf<RssFeedVideo>()
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        var inEntry = false
        var videoId = ""
        var title = ""
        var published = ""
        var thumbnail = ""
        var currentTag = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name
                    if (currentTag == "entry") {
                        inEntry = true
                        videoId = ""
                        title = ""
                        published = ""
                        thumbnail = ""
                    } else if (inEntry && currentTag == "thumbnail") {
                        thumbnail = parser.getAttributeValue(null, "url").orEmpty()
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inEntry) {
                        val text = parser.text?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            when (currentTag) {
                                "videoId" -> videoId = text
                                "title" -> if (title.isEmpty()) title = text
                                "published" -> published = text
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "entry" && inEntry) {
                        if (videoId.isNotBlank() && title.isNotBlank()) {
                            val epochMs = runCatching { Instant.parse(published).toEpochMilli() }.getOrDefault(0L)
                            val dateLabel = published.take(10)
                            results.add(
                                RssFeedVideo(
                                    video = VideoItem(
                                        id = videoId,
                                        title = title,
                                        channelName = sub.name,
                                        channelId = sub.channelId,
                                        channelUrl = sub.url,
                                        channelAvatarUrl = sub.avatarUrl,
                                        thumbnailUrl = thumbnail.ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" },
                                        uploadDate = dateLabel
                                    ),
                                    publishedEpochMs = epochMs
                                )
                            )
                        }
                        inEntry = false
                    }
                    currentTag = ""
                }
            }
            eventType = parser.next()
        }
        return results
    }
}
