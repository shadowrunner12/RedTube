package io.sadaftube.app

import io.sadaftube.app.data.network.SponsorBlockClient
import io.sadaftube.app.data.network.SponsorSegment
import io.sadaftube.app.player.SponsorBlockHandler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SponsorBlockHandlerTest {

    @Test
    fun `skips matching enabled category segment and prevents re-skip after undo`() {
        val handler = SponsorBlockHandler()
        val segments = listOf(
            SponsorSegment(uuid = "seg-1", category = "sponsor", segment = listOf(10.0, 25.0)),
            SponsorSegment(uuid = "seg-2", category = "outro", segment = listOf(100.0, 120.0))
        )
        handler.setSegments(segments, setOf("sponsor"))

        // Before segment -> no skip
        assertNull(handler.checkPosition(5_000L))

        // Inside sponsor segment -> skip to 25_000ms
        val action = handler.checkPosition(12_000L)
        assertNotNull(action)
        assertEquals(25_000L, action!!.toPositionMs)
        assertEquals("sponsor", action.segment.category)

        // Disabled category ("outro") -> no skip
        assertNull(handler.checkPosition(105_000L))

        // Undo returns original position and does NOT re-skip the same segment
        val undoPos = handler.undoLastSkip()
        assertEquals(12_000L, undoPos)
        assertNull(handler.checkPosition(12_500L))
    }

    @Test
    fun `sha256Prefix produces deterministic 4-char lowercase hex`() {
        val prefix = SponsorBlockClient.sha256Prefix("dQw4w9WgXcQ")
        assertEquals(4, prefix.length)
        assertEquals(prefix, SponsorBlockClient.sha256Prefix("dQw4w9WgXcQ"))
        assertEquals("5f6b", prefix)
    }
}
