package io.sadaftube.app

import io.sadaftube.app.domain.model.ChapterParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterParserTest {

    @Test
    fun `parses chapters that start at zero`() {
        val text = "intro text\n0:00 Intro\n1:05 - Setup\n(2:30) Demo\nthanks"
        val chapters = ChapterParser.parse(text)
        assertEquals(3, chapters.size)
        assertEquals(65_000L, chapters[1].startMs)
        assertEquals("Demo", chapters[2].title)
    }

    @Test
    fun `ignores lists that do not start at zero or are too short`() {
        assertTrue(ChapterParser.parse("0:10 a\n1:00 b\n2:00 c").isEmpty())
        assertTrue(ChapterParser.parse("0:00 a\n1:00 b").isEmpty())
    }

    @Test
    fun `ignores timestamps that go backwards`() {
        assertTrue(ChapterParser.parse("0:00 a\n5:00 b\n2:00 c").isEmpty())
    }

    @Test
    fun `formats times`() {
        assertEquals("1:05", ChapterParser.format(65_000L))
        assertEquals("1:02:03", ChapterParser.format(3_723_000L))
    }
}
