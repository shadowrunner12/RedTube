package io.sadaftube.app.domain.model

data class VideoItem(
    val id: String,
    val title: String,
    val channelName: String,
    val channelId: String = "",
    val channelUrl: String = "",
    val channelAvatarUrl: String? = null,
    val thumbnailUrl: String,
    val durationSeconds: Long = -1L,
    val viewCount: Long = -1L,
    val uploadDate: String = "",
    val isShort: Boolean = false,
    val isLive: Boolean = false
) {
    val watchUrl: String
        get() = "https://www.youtube.com/watch?v=$id"

    /**
     * Returns a crisp 16:9 thumbnail URL (`hq720.jpg`, 1280x720) when the source URL is a low-res
     * YouTube sidebar thumbnail (`default`, `mqdefault`, or letterboxed `hqdefault`).
     */
    fun highResThumbnailUrl(): String {
        val raw = thumbnailUrl.trim()
        val isYtImg = raw.contains("i.ytimg.com/vi/") || raw.contains("i.ytimg.com/vi_webp/") || raw.isEmpty()
        val isLowRes = raw.isEmpty() ||
            raw.contains("/default.") ||
            raw.contains("/mqdefault.") ||
            raw.contains("/hqdefault.") ||
            raw.contains("hqdefault.jpg") ||
            raw.contains("mqdefault.jpg")
        return if (id.length == 11 && isYtImg && isLowRes) {
            "https://i.ytimg.com/vi/$id/hq720.jpg"
        } else {
            raw
        }
    }

    /** Secondary 640x480 fallback when `hq720.jpg` is unavailable on older videos. */
    fun fallbackThumbnailUrl(): String =
        if (id.length == 11) "https://i.ytimg.com/vi/$id/sddefault.jpg" else thumbnailUrl
}

data class ChannelItem(
    val id: String,
    val name: String,
    val url: String,
    val avatarUrl: String? = null,
    val bannerUrl: String? = null,
    val subscriberCount: Long = -1L,
    val description: String = ""
)

data class PlaylistSummary(
    val id: String,
    val title: String,
    val url: String,
    val thumbnailUrl: String,
    val uploaderName: String = "",
    val uploaderUrl: String = "",
    val streamCount: Long = -1L
)

data class StreamOption(
    val id: String,
    val label: String,
    val height: Int = 0,
    val fps: Int = 0,
    val bitrate: Int = 0,
    val mimeType: String = "",
    val url: String,
    val isVideoOnly: Boolean = false,
    val isAudioOnly: Boolean = false,
    val audioTrackId: String? = null,
    val audioTrackName: String? = null,
    val audioLocale: String? = null,
    val isOriginalAudio: Boolean = false,
    val dashManifest: String? = null,
    val userAgent: String? = null
)

data class VideoStreamDetails(
    val video: VideoItem,
    val description: String = "",
    val likeCount: Long = -1L,
    val dislikeCount: Long = -1L,
    val subscriberCount: Long = -1L,
    val muxedStreams: List<StreamOption> = emptyList(),
    val videoOnlyStreams: List<StreamOption> = emptyList(),
    val audioStreams: List<StreamOption> = emptyList(),
    val hlsUrl: String? = null,
    val dashUrl: String? = null,
    val relatedVideos: List<VideoItem> = emptyList(),
    val storyboard: StoryboardLevel? = null,
    val streamDiagnostic: String? = null,
    val extractedAtMs: Long = System.currentTimeMillis()
) {
    /**
     * All selectable video quality options (highest resolution first), combining
     * video-only adaptive streams (paired with best audio) and muxed streams.
     */
    fun qualityOptions(): List<StreamOption> {
        val byHeight = LinkedHashMap<Int, StreamOption>()
        (videoOnlyStreams + muxedStreams)
            .filter { it.height > 0 && it.url.isNotBlank() }
            .sortedWith(compareByDescending<StreamOption> { it.height }.thenByDescending { it.fps }.thenByDescending { it.bitrate })
            .forEach { option ->
                val existing = byHeight[option.height]
                if (existing == null || (existing.isVideoOnly && !option.isVideoOnly && existing.fps <= option.fps)) {
                    byHeight[option.height] = option
                }
            }
        return byHeight.values.toList()
    }

    /**
     * Picks the preferred audio stream, respecting original-audio lock when enabled.
     */
    fun bestAudioStream(preferOriginal: Boolean): StreamOption? {
        if (audioStreams.isEmpty()) return null
        val candidates = if (preferOriginal) {
            val originals = audioStreams.filter { it.isOriginalAudio }
            if (originals.isNotEmpty()) originals else audioStreams
        } else {
            audioStreams
        }
        return candidates.maxByOrNull { it.bitrate }
    }
}

enum class ThemeMode {
    SYSTEM, LIGHT, DARK, AMOLED
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val languageTag: String = "", // "" = system default, "en", "fa"
    val showShorts: Boolean = true,
    val showMusicMode: Boolean = true,
    val showDislikes: Boolean = true,
    val sponsorBlockEnabled: Boolean = true,
    val sponsorBlockCategories: Set<String> = setOf("sponsor", "selfpromo", "interaction", "intro", "outro"),
    val originalAudioLock: Boolean = true,
    val defaultQualityHeight: Int = 720,
    val defaultPlaybackSpeed: Float = 1.0f,
    val autoRotateFullscreen: Boolean = true,
    val doubleTapSeekSeconds: Int = 10,
    val keepScreenOn: Boolean = true,
    val textScale: Float = 1.0f,
    val autoplayNext: Boolean = false,
    val saveAccountForQuickSignIn: Boolean = true,
    val incognitoMode: Boolean = false,
    val musicModeActive: Boolean = false
)
