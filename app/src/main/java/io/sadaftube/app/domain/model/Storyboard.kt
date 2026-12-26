package io.sadaftube.app.domain.model

data class StoryboardFrame(
    val sheetUrl: String,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)

/**
 * Describes a YouTube seek-preview storyboard sprite sheet series.
 * Supports both InnerTube `playerStoryboardSpecRenderer.spec` templates (`$M` page token)
 * and explicit page URL lists (from NewPipeExtractor `Frameset.urls`).
 */
data class StoryboardLevel(
    val urlTemplate: String = "",
    val urls: List<String> = emptyList(),
    val frameWidth: Int,
    val frameHeight: Int,
    val totalCount: Int,
    val columns: Int,
    val rows: Int,
    val intervalMs: Long
) {
    val framesPerPage: Int
        get() = (columns * rows).coerceAtLeast(1)

    fun isValid(): Boolean {
        val hasSource = urls.isNotEmpty() || urlTemplate.isNotBlank()
        return hasSource && frameWidth > 0 && frameHeight > 0 &&
            totalCount > 0 && columns > 0 && rows > 0
    }

    fun frameAt(positionMs: Long, durationMs: Long = 0L): StoryboardFrame? {
        if (!isValid()) return null
        val stepMs = when {
            intervalMs > 0L -> intervalMs
            durationMs > 0L -> (durationMs.toDouble() / totalCount.toDouble()).toLong().coerceAtLeast(1L)
            else -> return null
        }
        val frameIndex = (positionMs.coerceAtLeast(0L) / stepMs)
            .toInt()
            .coerceIn(0, totalCount - 1)
        val pageIndex = frameIndex / framesPerPage
        val indexInPage = frameIndex % framesPerPage
        val col = indexInPage % columns
        val row = indexInPage / columns

        val sheetUrl = if (urls.isNotEmpty()) {
            urls.getOrNull(pageIndex) ?: urls.last()
        } else {
            urlTemplate.replace("\$M", pageIndex.toString())
        }.takeIf { it.isNotBlank() } ?: return null

        return StoryboardFrame(
            sheetUrl = sheetUrl,
            x = col * frameWidth,
            y = row * frameHeight,
            width = frameWidth,
            height = frameHeight
        )
    }
}

object StoryboardParser {
    /**
     * Parses YouTube's `storyboards.playerStoryboardSpecRenderer.spec` string:
     * `baseUrl|w#h#totalCount#cols#rows#intervalMs#name#sigh|...`
     *
     * Picks the crispest level suited for mobile seek previews (prefers 120–360px wide
     * tiled sprite sheets so preview loads remain fast and sharp).
     */
    fun parse(spec: String?): StoryboardLevel? {
        if (spec.isNullOrBlank()) return null
        val parts = spec.split('|')
        if (parts.size < 2) return null

        val rawBase = parts[0].trim()
        val baseUrl = when {
            rawBase.startsWith("https://") || rawBase.startsWith("http://") -> rawBase
            rawBase.startsWith("//") -> "https:$rawBase"
            else -> return null
        }

        val levels = mutableListOf<Pair<Int, StoryboardLevel>>()
        for (segmentIdx in 1 until parts.size) {
            val fields = parts[segmentIdx].split('#')
            if (fields.size < 8) continue

            val w = fields[0].toIntOrNull() ?: continue
            val h = fields[1].toIntOrNull() ?: continue
            val totalCount = fields[2].toIntOrNull() ?: continue
            val cols = fields[3].toIntOrNull() ?: continue
            val rows = fields[4].toIntOrNull() ?: continue
            val intervalMs = fields[5].toLongOrNull() ?: 0L
            val name = fields[6].trim()
            val sigh = fields[7].trim()

            if (w <= 0 || h <= 0 || totalCount <= 0 || cols <= 0 || rows <= 0 || name.isBlank()) {
                continue
            }

            val levelIndex = segmentIdx - 1
            var template = baseUrl
                .replace("\$L", levelIndex.toString())
                .replace("\$N", name)
            if (sigh.isNotEmpty()) {
                val sep = if (template.contains('?')) "&" else "?"
                template = "$template${sep}sigh=$sigh"
            }

            val candidate = StoryboardLevel(
                urlTemplate = template,
                frameWidth = w,
                frameHeight = h,
                totalCount = totalCount,
                columns = cols,
                rows = rows,
                intervalMs = intervalMs
            )
            if (candidate.isValid()) {
                levels.add(levelIndex to candidate)
            }
        }

        if (levels.isEmpty()) return null

        val mobilePreferred = levels
            .map { it.second }
            .filter { it.frameWidth in 120..360 }
        if (mobilePreferred.isNotEmpty()) {
            // Prefer highest crispness inside 120..360px (e.g. 160x90 or 320x180)
            return mobilePreferred.maxByOrNull { it.frameWidth * it.frameHeight }
        }

        // Fall back to the largest valid storyboard level available
        return levels.map { it.second }.maxByOrNull { it.frameWidth * it.frameHeight }
    }

    /**
     * Converts raw NewPipeExtractor `Frameset` fields into a [StoryboardLevel].
     */
    fun fromFramesetData(
        urls: List<String>,
        frameWidth: Int,
        frameHeight: Int,
        totalCount: Int,
        framesPerPageX: Int,
        framesPerPageY: Int,
        durationPerFrameMs: Long
    ): StoryboardLevel? {
        val cleanUrls = urls
            .map { url -> if (url.startsWith("//")) "https:$url" else url.trim() }
            .filter { it.startsWith("https://") || it.startsWith("http://") }
        if (cleanUrls.isEmpty()) return null
        val level = StoryboardLevel(
            urls = cleanUrls,
            frameWidth = frameWidth,
            frameHeight = frameHeight,
            totalCount = totalCount,
            columns = framesPerPageX,
            rows = framesPerPageY,
            intervalMs = durationPerFrameMs
        )
        return level.takeIf { it.isValid() }
    }
}
