package io.sadaftube.app.domain.model

data class VideoChapter(val startMs: Long, val title: String)

data class CommentItem(
    val id: String,
    val author: String,
    val avatarUrl: String?,
    val text: String,
    val likes: Int,
    val date: String,
    val replyCount: Int,
    val pinned: Boolean,
    val byUploader: Boolean,
    val repliesPage: org.schabi.newpipe.extractor.Page? = null
)

/** Reads chapter timestamps ("0:00 Intro") out of a video description, same rules YouTube uses. */
object ChapterParser {
    private val timestampLine =
        Regex("""^[\s\-–—•·▶►▸*\[(]*((?:\d{1,2}:)?\d{1,2}:\d{2})[\])]?[\s\-–—:|.)]*(.*\S)\s*$""")

    fun parse(description: String, durationSec: Long = -1L): List<VideoChapter> {
        val found = description.lineSequence().mapNotNull { raw ->
            val match = timestampLine.find(raw.trim()) ?: return@mapNotNull null
            val ms = toMillis(match.groupValues[1]) ?: return@mapNotNull null
            VideoChapter(ms, match.groupValues[2].trim())
        }.toList()

        if (found.size < 3 || found.first().startMs != 0L) return emptyList()
        for (i in 1 until found.size) {
            if (found[i].startMs <= found[i - 1].startMs) return emptyList()
        }
        if (durationSec > 0 && found.last().startMs >= durationSec * 1000L) return emptyList()
        return found
    }

    private fun toMillis(text: String): Long? {
        val parts = text.split(":").map { it.toLongOrNull() ?: return null }
        val seconds = when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> return null
        }
        if (parts.last() >= 60) return null
        return seconds * 1000L
    }

    fun format(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}
