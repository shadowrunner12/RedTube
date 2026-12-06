package io.sadaftube.app.player

import io.sadaftube.app.data.network.SponsorSegment

data class SkipAction(
    val segment: SponsorSegment,
    val fromPositionMs: Long,
    val toPositionMs: Long
)

/**
 * Pure Kotlin SponsorBlock playback segment state machine.
 * Tracks already-skipped segments so pressing Undo never triggers an infinite re-skip loop.
 */
class SponsorBlockHandler {
    private var segments: List<SponsorSegment> = emptyList()
    private var enabledCategories: Set<String> = emptySet()
    private val skippedSegmentKeys = mutableSetOf<String>()
    private var lastSkip: SkipAction? = null

    fun setSegments(newSegments: List<SponsorSegment>, categories: Set<String>) {
        segments = newSegments.sortedBy { it.startMs }
        enabledCategories = categories
        skippedSegmentKeys.clear()
        lastSkip = null
    }

    fun updateCategories(categories: Set<String>) {
        enabledCategories = categories
    }

    fun clear() {
        segments = emptyList()
        skippedSegmentKeys.clear()
        lastSkip = null
    }

    fun getSegments(): List<SponsorSegment> = segments

    /**
     * Checks whether [positionMs] falls inside an unskipped segment matching [enabledCategories].
     * Returns a [SkipAction] if the player should jump to `segment.endMs`, or null otherwise.
     */
    fun checkPosition(positionMs: Long): SkipAction? {
        if (segments.isEmpty() || enabledCategories.isEmpty()) return null
        val match = segments.firstOrNull { seg ->
            seg.category in enabledCategories &&
                positionMs >= seg.startMs &&
                positionMs < seg.endMs - 300L &&
                segmentKey(seg) !in skippedSegmentKeys
        } ?: return null

        skippedSegmentKeys.add(segmentKey(match))
        val action = SkipAction(
            segment = match,
            fromPositionMs = positionMs,
            toPositionMs = match.endMs
        )
        lastSkip = action
        return action
    }

    /**
     * Returns the position to seek back to when the user clicks Undo on the last skip.
     * The segment remains marked as skipped so it won't immediately re-skip.
     */
    fun undoLastSkip(): Long? {
        val action = lastSkip ?: return null
        lastSkip = null
        return action.fromPositionMs
    }

    private fun segmentKey(seg: SponsorSegment): String =
        seg.uuid.ifBlank { "${seg.category}:${seg.startMs}-${seg.endMs}" }
}
