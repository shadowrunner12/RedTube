package io.sadaftube.app

import io.sadaftube.app.domain.model.StoryboardParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryboardParserTest {

    private val sampleSpec =
        "https://i.ytimg.com/sb/dQw4w9WgXcQ/storyboard3_L\$L/\$N.jpg?sqp=-oaymwENSDfyq4qpAwVwAcABBqLzl_8DBgjh|" +
            "48#27#100#10#10#0#default#rs\$AOn4CL_0|" +
            "80#45#102#10#10#2000#M\$M#rs\$AOn4CL_1|" +
            "160#90#102#5#5#2000#M\$M#rs\$AOn4CL_2"

    @Test
    fun parseSelectsMobileCrispLevelAndBuildsTemplate() {
        val level = StoryboardParser.parse(sampleSpec)
        assertNotNull(level)
        level!!
        assertEquals(160, level.frameWidth)
        assertEquals(90, level.frameHeight)
        assertEquals(102, level.totalCount)
        assertEquals(5, level.columns)
        assertEquals(5, level.rows)
        assertEquals(2000L, level.intervalMs)
        assertTrue(level.urlTemplate.contains("storyboard3_L2/M\$M.jpg"))
        assertTrue(level.urlTemplate.contains("&sigh=rs\$AOn4CL_2"))
    }

    @Test
    fun frameAtComputesSheetIndexAndCellCoordinates() {
        val level = StoryboardParser.parse(sampleSpec)!!

        // 0s -> page 0, col 0, row 0
        val start = level.frameAt(0L)!!
        assertTrue(start.sheetUrl.contains("M0.jpg"))
        assertEquals(0, start.x)
        assertEquals(0, start.y)
        assertEquals(160, start.width)
        assertEquals(90, start.height)

        // 54s / 2s = index 27 -> page 1 (25 per page), indexInPage 2 -> col 2, row 0
        val mid = level.frameAt(54_000L)!!
        assertTrue(mid.sheetUrl.contains("M1.jpg"))
        assertEquals(320, mid.x)
        assertEquals(0, mid.y)

        // 66s / 2s = index 33 -> page 1, indexInPage 8 -> col 3, row 1
        val midRow = level.frameAt(66_000L)!!
        assertTrue(midRow.sheetUrl.contains("M1.jpg"))
        assertEquals(480, midRow.x)
        assertEquals(90, midRow.y)

        // Beyond end clamps safely to last frame (index 101 -> page 4, indexInPage 1 -> col 1, row 0)
        val end = level.frameAt(999_000L)!!
        assertTrue(end.sheetUrl.contains("M4.jpg"))
        assertEquals(160, end.x)
        assertEquals(0, end.y)
    }

    @Test
    fun parseHandlesProtocolRelativeAndMalformedSpecs() {
        assertNull(StoryboardParser.parse(null))
        assertNull(StoryboardParser.parse(""))
        assertNull(StoryboardParser.parse("not-a-storyboard"))
        assertNull(StoryboardParser.parse("https://i.ytimg.com/sb/id|bad#data"))

        val protoRel = "//i.ytimg.com/sb/abc/storyboard3_L\$L/\$N.jpg|" +
            "160#90#25#5#5#0#M\$M#abc"
        val parsed = StoryboardParser.parse(protoRel)
        assertNotNull(parsed)
        assertTrue(parsed!!.urlTemplate.startsWith("https://i.ytimg.com/"))
        assertTrue(parsed.urlTemplate.contains("?sigh=abc"))

        // Zero intervalMs derives interval from durationMs
        val frame = parsed.frameAt(positionMs = 20_000L, durationMs = 50_000L)
        assertNotNull(frame)
        assertEquals(0, frame!!.x)
        assertEquals(180, frame.y) // index 10 -> col 0, row 2
    }

    @Test
    fun fromFramesetDataMapsExplicitUrlsSafely() {
        val level = StoryboardParser.fromFramesetData(
            urls = listOf("//i.ytimg.com/sb/x/M0.jpg", "https://i.ytimg.com/sb/x/M1.jpg"),
            frameWidth = 160,
            frameHeight = 90,
            totalCount = 40,
            framesPerPageX = 5,
            framesPerPageY = 5,
            durationPerFrameMs = 3000L
        )
        assertNotNull(level)
        val frame = level!!.frameAt(84_000L) // index 28 -> page 1, inPage 3 -> col 3, row 0
        assertNotNull(frame)
        assertEquals("https://i.ytimg.com/sb/x/M1.jpg", frame!!.sheetUrl)
        assertEquals(480, frame.x)
        assertEquals(0, frame.y)
    }
}
