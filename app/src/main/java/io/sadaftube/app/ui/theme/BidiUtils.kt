package io.sadaftube.app.ui.theme

import androidx.core.text.BidiFormatter
import java.util.Locale

/**
 * Utilities for clean BiDi (mixed RTL Persian + LTR English/numbers) rendering
 * and compact duration/count formatting.
 */
object BidiUtils {
    private const val FSI = "\u2068" // First Strong Isolate
    private const val PDI = "\u2069" // Pop Directional Isolate
    private const val LRI = "\u2066" // Left-to-Right Isolate

    /**
     * Wraps arbitrary user/YouTube text (video titles, channel names) in Unicode
     * First-Strong Isolate marks so mixed Persian + English titles render in
     * natural order without scrambling punctuation or numbers.
     */
    fun isolate(text: String): String {
        if (text.isEmpty()) return text
        return "$FSI$text$PDI"
    }

    /**
     * Wraps strictly LTR tokens (like timestamps "12:34", resolutions "1080p", URLs)
     * so they never invert inside an RTL Persian sentence.
     */
    fun ltr(text: String): String {
        if (text.isEmpty()) return text
        return "$LRI$text$PDI"
    }

    fun formatDuration(seconds: Long): String {
        if (seconds < 0) return ""
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        val raw = if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
        return ltr(raw)
    }

    fun formatCount(count: Long, locale: Locale = Locale.getDefault()): String {
        if (count < 0) return ""
        val isFa = locale.language == "fa"
        return when {
            count >= 1_000_000_000L -> {
                val value = String.format(Locale.US, "%.1f", count / 1_000_000_000.0).removeSuffix(".0")
                if (isFa) "$value میلیارد" else "${value}B"
            }
            count >= 1_000_000L -> {
                val value = String.format(Locale.US, "%.1f", count / 1_000_000.0).removeSuffix(".0")
                if (isFa) "$value میلیون" else "${value}M"
            }
            count >= 1_000L -> {
                val value = String.format(Locale.US, "%.1f", count / 1_000.0).removeSuffix(".0")
                if (isFa) "$value هزار" else "${value}K"
            }
            else -> count.toString()
        }
    }

    fun formatBidi(text: String, isRtl: Boolean): String {
        return BidiFormatter.getInstance(isRtl).unicodeWrap(text)
    }
}
