package io.sadaftube.app

import io.sadaftube.app.domain.model.StreamOption
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.domain.model.VideoStreamDetails
import io.sadaftube.app.ui.theme.BidiUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class BidiUtilsAndModelTest {

    @Test
    fun `formatDuration formats minutes and hours with LTR isolate`() {
        val shortDur = BidiUtils.formatDuration(65)
        assertTrue(shortDur.contains("1:05"))
        assertTrue(shortDur.startsWith("\u2066") && shortDur.endsWith("\u2069"))

        val longDur = BidiUtils.formatDuration(3661)
        assertTrue(longDur.contains("1:01:01"))
    }

    @Test
    fun `formatCount supports English and Persian locales`() {
        assertEquals("1.5K", BidiUtils.formatCount(1500, Locale.US))
        assertEquals("2M", BidiUtils.formatCount(2_000_000, Locale.US))
        assertEquals("1.5 هزار", BidiUtils.formatCount(1500, Locale("fa")))
        assertEquals("2 میلیون", BidiUtils.formatCount(2_000_000, Locale("fa")))
    }

    @Test
    fun `bestAudioStream respects originalAudioLock`() {
        val video = VideoItem(id = "abc12345678", title = "Test", channelName = "Ch", thumbnailUrl = "https://example.com/t.jpg")
        val dubbed = StreamOption(id = "a1", label = "160 kbps", bitrate = 160, url = "https://a/dub", isAudioOnly = true, isOriginalAudio = false)
        val original = StreamOption(id = "a2", label = "128 kbps", bitrate = 128, url = "https://a/orig", isAudioOnly = true, isOriginalAudio = true)
        val details = VideoStreamDetails(video = video, audioStreams = listOf(dubbed, original))

        assertEquals("a2", details.bestAudioStream(preferOriginal = true)?.id)
        assertEquals("a1", details.bestAudioStream(preferOriginal = false)?.id)
    }

    @Test
    fun `qualityOptions deduplicates by height and sorts descending`() {
        val video = VideoItem(id = "abc12345678", title = "Test", channelName = "Ch", thumbnailUrl = "https://example.com/t.jpg")
        val s360 = StreamOption(id = "m360", label = "360p", height = 360, bitrate = 500, url = "https://v/360", isVideoOnly = false)
        val s1080 = StreamOption(id = "v1080", label = "1080p", height = 1080, bitrate = 4000, url = "https://v/1080", isVideoOnly = true)
        val s720vo = StreamOption(id = "v720", label = "720p", height = 720, bitrate = 2000, url = "https://v/720", isVideoOnly = true)
        val s720m = StreamOption(id = "m720", label = "720p", height = 720, bitrate = 1800, url = "https://v/720m", isVideoOnly = false)

        val details = VideoStreamDetails(
            video = video,
            muxedStreams = listOf(s360, s720m),
            videoOnlyStreams = listOf(s1080, s720vo)
        )
        val options = details.qualityOptions()
        assertEquals(listOf(1080, 720, 360), options.map { it.height })
        assertEquals("m720", options[1].id) // prefers muxed over video-only at same height & fps
    }

    @Test
    fun `isRtlText detects Farsi and mixed Farsi titles as RTL and English as LTR`() {
        assertTrue(BidiUtils.isRtlText("آموزش کامل برنامه‌نویسی اندروید"))
        assertTrue(BidiUtils.isRtlText("iPhone 17 بررسی کامل گوشی جدید"))
        org.junit.Assert.assertFalse(BidiUtils.isRtlText("Android Jetpack Compose Tutorial 2026"))
        org.junit.Assert.assertFalse(BidiUtils.isRtlText("100% Pure English Title"))
    }

    @Test
    fun `highResThumbnailUrl upgrades low-res ytimg thumbnails to hq720`() {
        val lowRes = io.sadaftube.app.domain.model.VideoItem(
            id = "dQw4w9WgXcQ",
            title = "Test",
            channelName = "Ch",
            thumbnailUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg?sqp=-oaymwE"
        )
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hq720.jpg", lowRes.highResThumbnailUrl())
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/sddefault.jpg", lowRes.fallbackThumbnailUrl())

        val alreadyHd = lowRes.copy(thumbnailUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hq720.jpg")
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hq720.jpg", alreadyHd.highResThumbnailUrl())

        val customHost = lowRes.copy(thumbnailUrl = "https://lh3.googleusercontent.com/custom-thumb")
        assertEquals("https://lh3.googleusercontent.com/custom-thumb", customHost.highResThumbnailUrl())
    }
}
