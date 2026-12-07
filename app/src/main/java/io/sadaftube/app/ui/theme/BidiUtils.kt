package io.sadaftube.app.ui.theme

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.text.BidiFormatter
import java.util.Locale

/**
 * Utilities for clean BiDi (mixed RTL Persian + LTR English/numbers) rendering,
 * automatic RTL detection for Farsi video titles, and compact count/duration formatting.
 */
object BidiUtils {
    private const val FSI = "\u2068" // First Strong Isolate
    private const val PDI = "\u2069" // Pop Directional Isolate
    private const val LRI = "\u2066" // Left-to-Right Isolate

    /**
     * Detects whether [text] should be rendered Right-to-Left (e.g. Persian/Farsi, Arabic, Hebrew).
     * Checks the first strong directional character, and also falls back to checking whether
     * Persian/Arabic characters make up a meaningful portion of mixed titles (e.g. "10 نکته مهم...").
     */
    fun isRtlText(text: String): Boolean {
        if (text.isBlank()) return false
        var rtlCount = 0
        var ltrCount = 0
        var firstStrongRtl: Boolean? = null

        for (ch in text) {
            val dir = Character.getDirectionality(ch)
            when (dir) {
                Character.DIRECTIONALITY_RIGHT_TO_LEFT,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> {
                    rtlCount++
                    if (firstStrongRtl == null) firstStrongRtl = true
                }
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> {
                    ltrCount++
                    if (firstStrongRtl == null) firstStrongRtl = false
                }
            }
        }
        if (rtlCount == 0) return false
        if (firstStrongRtl == true) return true
        // Mixed title starting with English brand/number followed by Persian text (e.g. "iPhone 17 بررسی کامل")
        return rtlCount >= ltrCount
    }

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

/**
 * Renders video titles with automatic per-title text direction and alignment:
 * Farsi/RTL titles always render Right-to-Left & right-aligned, even in English UI mode.
 */
@Composable
fun BidiTitleText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLines: Int = 2,
    overflow: TextOverflow = TextOverflow.Ellipsis
) {
    val isRtl = remember(text) { BidiUtils.isRtlText(text) }
    val resolvedStyle = remember(style, isRtl) {
        style.copy(
            textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Ltr
        )
    }
    Text(
        text = text,
        style = resolvedStyle,
        color = color,
        textAlign = if (isRtl) TextAlign.Right else TextAlign.Left,
        maxLines = maxLines,
        overflow = overflow,
        modifier = modifier.fillMaxWidth()
    )
}
