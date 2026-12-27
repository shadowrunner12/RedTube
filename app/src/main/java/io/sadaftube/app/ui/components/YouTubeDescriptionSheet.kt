package io.sadaftube.app.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.sadaftube.app.R
import io.sadaftube.app.domain.model.ChapterParser
import io.sadaftube.app.domain.model.VideoChapter
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.ui.theme.BidiTitleText
import io.sadaftube.app.ui.theme.BidiUtils
import io.sadaftube.app.ui.theme.YouTubeRed

private val YouTubeLinkDark = Color(0xFF3EA6FF)
private val YouTubeLinkLight = Color(0xFF065FD4)

private val RICH_TOKEN_REGEX = Regex(
    pattern = """(https?://[^\s<>]+|www\.[^\s<>]+)|(?<![\w/:])(\d{1,2}:[0-5]\d(?::[0-5]\d)?)(?![\w:])|(#[\p{L}\p{N}_]+)|(@[\p{L}\p{N}._-]+)"""
)

private fun parseTimestampToMs(text: String): Long? {
    val parts = text.split(":").map { it.toLongOrNull() ?: return null }
    val seconds = when (parts.size) {
        2 -> parts[0] * 60L + parts[1]
        3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
        else -> return null
    }
    return seconds * 1000L
}

private fun extractHashtags(description: String, maxCount: Int = 2): List<String> {
    if (description.isBlank()) return emptyList()
    return Regex("""#[\p{L}\p{N}_]+""")
        .findAll(description)
        .map { it.value }
        .distinct()
        .take(maxCount)
        .toList()
}

private fun buildRichDescription(
    description: String,
    linkColor: Color,
    onTimestampClick: (Long) -> Unit,
    onUrlClick: (String) -> Unit
): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    val linkStyle = TextLinkStyles(
        style = SpanStyle(
            color = linkColor,
            fontWeight = FontWeight.Medium
        )
    )
    for (match in RICH_TOKEN_REGEX.findAll(description)) {
        if (match.range.first > cursor) {
            append(description.substring(cursor, match.range.first))
        }
        val rawUrl = match.groupValues[1]
        val rawTs = match.groupValues[2]
        val rawHash = match.groupValues[3]
        val rawMention = match.groupValues[4]

        when {
            rawUrl.isNotEmpty() -> {
                val trimmed = rawUrl.trimEnd('.', ',', ';', ')', ']', '!')
                val trailing = rawUrl.substring(trimmed.length)
                val fullUrl = if (trimmed.startsWith("http", ignoreCase = true)) trimmed else "https://$trimmed"
                val start = length
                append(trimmed)
                addLink(
                    LinkAnnotation.Clickable(
                        tag = "url",
                        styles = linkStyle,
                        linkInteractionListener = { onUrlClick(fullUrl) }
                    ),
                    start,
                    length
                )
                if (trailing.isNotEmpty()) append(trailing)
            }
            rawTs.isNotEmpty() -> {
                val ms = parseTimestampToMs(rawTs)
                if (ms != null) {
                    val start = length
                    append(rawTs)
                    addLink(
                        LinkAnnotation.Clickable(
                            tag = "ts",
                            styles = linkStyle,
                            linkInteractionListener = { onTimestampClick(ms) }
                        ),
                        start,
                        length
                    )
                } else {
                    append(rawTs)
                }
            }
            rawHash.isNotEmpty() || rawMention.isNotEmpty() -> {
                withStyle(SpanStyle(color = linkColor, fontWeight = FontWeight.Medium)) {
                    append(match.value)
                }
            }
            else -> append(match.value)
        }
        cursor = match.range.last + 1
    }
    if (cursor < description.length) {
        append(description.substring(cursor))
    }
}

/**
 * Compact rounded metadata + 2-line description preview card sitting right beneath
 * the video title, matching official YouTube Android. Tapping opens [YouTubeDescriptionSheet].
 */
@Composable
fun DescriptionPreviewCard(
    video: VideoItem,
    isLive: Boolean,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val linkColor = if (isDark) YouTubeLinkDark else YouTubeLinkLight
    val hashtags = remember(description) { extractHashtags(description, maxCount = 2) }
    val viewsText = if (video.viewCount >= 0) {
        if (isLive) stringResource(R.string.watching_live_format, BidiUtils.formatCount(video.viewCount))
        else stringResource(R.string.views_format, BidiUtils.formatCount(video.viewCount))
    } else ""
    val dateText = if (!isLive && video.uploadDate.isNotBlank()) BidiUtils.isolate(video.uploadDate) else ""
    val previewLine = remember(description) {
        description.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isLive) {
                    Text(
                        text = "● ${stringResource(R.string.live).uppercase()}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(YouTubeRed)
                            .padding(horizontal = 6.dp, vertical = 1.5.dp)
                    )
                }
                val metaText = listOfNotNull(
                    viewsText.takeIf { it.isNotBlank() },
                    dateText.takeIf { it.isNotBlank() }
                ).joinToString("  •  ")
                if (metaText.isNotEmpty()) {
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                if (hashtags.isNotEmpty() && !isLive) {
                    Text(
                        text = hashtags.joinToString(" "),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = linkColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }

            if (previewLine.isNotEmpty() || description.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = BidiUtils.isolate(previewLine.ifBlank { description }),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.show_more),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

/**
 * Full YouTube-style Description modal bottom sheet featuring:
 * - Video title & clickable channel row
 * - 3-column Stats Cards (Likes, Views, Published Date)
 * - Rich interactive description (clickable timestamps, clickable URLs, #hashtags, @mentions, selectable)
 * - Horizontal scrollable Chapters carousel when chapters exist
 */
@Composable
fun YouTubeDescriptionSheet(
    video: VideoItem,
    isLive: Boolean,
    description: String,
    likeCount: Long,
    subscriberCount: Long,
    chapters: List<VideoChapter>,
    onSeekTo: (Long) -> Unit,
    onChannelClick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val linkColor = if (isDark) YouTubeLinkDark else YouTubeLinkLight

    val richText = remember(description, linkColor) {
        buildRichDescription(
            description = description,
            linkColor = linkColor,
            onTimestampClick = { ms ->
                onSeekTo(ms)
                onDismiss()
            },
            onUrlClick = { url ->
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            }
        )
    }

    val (datePrimary, dateSecondary) = remember(video.uploadDate, isLive) {
        if (isLive) {
            "" to ""
        } else {
            val raw = video.uploadDate.trim()
            val commaIdx = raw.indexOf(',')
            if (commaIdx > 0 && commaIdx + 1 < raw.length) {
                raw.substring(0, commaIdx).trim() to raw.substring(commaIdx + 1).trim()
            } else {
                raw to ""
            }
        }
    }

    YouTubeModalSheet(onDismiss = onDismiss) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 2.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.description_label),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.close),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            BidiTitleText(
                text = video.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    lineHeight = 23.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 4
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Clickable Channel mini-row
            if (video.channelName.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = video.channelId.isNotBlank()) {
                            onDismiss()
                            onChannelClick(video.channelId)
                        }
                        .padding(vertical = 4.dp)
                ) {
                    ChannelAvatarCircle(
                        avatarUrl = video.channelAvatarUrl,
                        channelName = video.channelName,
                        sizeDp = 30
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = BidiUtils.isolate(video.channelName),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (subscriberCount >= 0L) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.subscribers_format, BidiUtils.formatCount(subscriberCount)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            // YouTube signature 3-column Stats Cards row (Likes | Views | Published Date)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (likeCount >= 0L) {
                    DescriptionStatCard(
                        primary = BidiUtils.formatCount(likeCount),
                        secondary = stringResource(R.string.likes_short_label),
                        modifier = Modifier.weight(1f)
                    )
                }
                if (video.viewCount >= 0L) {
                    DescriptionStatCard(
                        primary = BidiUtils.formatCount(video.viewCount),
                        secondary = stringResource(if (isLive) R.string.live else R.string.views_short_label),
                        modifier = Modifier.weight(1f)
                    )
                }
                if (datePrimary.isNotBlank()) {
                    DescriptionStatCard(
                        primary = BidiUtils.isolate(datePrimary),
                        secondary = dateSecondary.ifBlank { stringResource(R.string.published_label) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Chapters horizontal carousel inside Description sheet
            if (chapters.isNotEmpty()) {
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.chapters_label, chapters.size),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    chapters.forEach { chapter ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .width(156.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onSeekTo(chapter.startMs)
                                    onDismiss()
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = BidiUtils.ltr(ChapterParser.format(chapter.startMs)),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = linkColor,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(linkColor.copy(alpha = 0.14f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = BidiUtils.isolate(chapter.title),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = FontWeight.Medium,
                                        lineHeight = 17.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (description.isNotBlank()) {
                Spacer(modifier = Modifier.height(16.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectionContainer {
                        Text(
                            text = richText,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                lineHeight = 21.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            if (video.channelId.isNotBlank()) {
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = CircleShape,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                onDismiss()
                                onChannelClick(video.channelId)
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            ChannelAvatarCircle(
                                avatarUrl = video.channelAvatarUrl,
                                channelName = video.channelName,
                                sizeDp = 22
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.go_to_channel),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun DescriptionStatCard(
    primary: String,
    secondary: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = primary,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.5.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = secondary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}
