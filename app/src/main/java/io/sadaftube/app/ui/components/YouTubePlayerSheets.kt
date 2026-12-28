package io.sadaftube.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.sadaftube.app.R
import io.sadaftube.app.domain.model.ChapterParser
import io.sadaftube.app.domain.model.StreamOption
import io.sadaftube.app.domain.model.VideoChapter
import io.sadaftube.app.player.SubtitleTrackOption
import io.sadaftube.app.ui.theme.BidiUtils
import io.sadaftube.app.ui.theme.YouTubeRed
import kotlin.math.roundToInt

/**
 * Shared YouTube-style rounded modal bottom sheet wrapper:
 * - Clean centered pill drag handle
 * - Crisp elevated container color in dark & light themes
 * - Always opens fully expanded so landscape screens never clip half the menu
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeModalSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f))
            )
        },
        modifier = modifier
    ) {
        content()
        Spacer(modifier = Modifier.height(14.dp))
    }
}

@Composable
private fun SheetHeaderRow(
    title: String,
    subtitle: String? = null,
    onClose: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = if (onClose != null) 8.dp else 20.dp, top = 4.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onClose != null) {
            IconButton(onClick = onClose, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.close),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SheetOptionRow(
    icon: ImageVector,
    label: String,
    trailingValue: String? = null,
    showChevron: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!trailingValue.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = trailingValue,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showChevron) {
            Spacer(modifier = Modifier.width(2.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SheetSwitchRow(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(start = 16.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = YouTubeRed
            )
        )
    }
}

@Composable
private fun GroupedSheetCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
    ) {
        Column(content = content)
    }
}

@Composable
private fun SheetGroupDivider() {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        modifier = Modifier.padding(start = 54.dp, end = 16.dp)
    )
}

@Composable
fun YouTubePlayerSettingsSheet(
    qualityLabel: String,
    playbackSpeed: Float,
    captionLabel: String,
    sleepTimerRemainingMin: Int,
    loopVideo: Boolean,
    originalAudioLocked: Boolean,
    audioOnlyMode: Boolean,
    canEnterPip: Boolean,
    onQualityClick: () -> Unit,
    onSpeedClick: () -> Unit,
    onCaptionsClick: () -> Unit,
    onSleepTimerClick: () -> Unit,
    onToggleLoop: () -> Unit,
    onToggleOriginalAudio: (Boolean) -> Unit,
    onToggleAudioOnly: (Boolean) -> Unit,
    onEnterPipClick: () -> Unit,
    onDismiss: () -> Unit
) {
    YouTubeModalSheet(onDismiss = onDismiss) {
        SheetHeaderRow(title = stringResource(R.string.player_settings), onClose = onDismiss)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GroupedSheetCard {
                SheetOptionRow(
                    icon = Icons.Rounded.HighQuality,
                    label = stringResource(R.string.quality),
                    trailingValue = BidiUtils.ltr(qualityLabel),
                    showChevron = true,
                    onClick = onQualityClick
                )
                SheetGroupDivider()
                SheetOptionRow(
                    icon = Icons.Rounded.Speed,
                    label = stringResource(R.string.playback_speed_label),
                    trailingValue = if (playbackSpeed == 1.0f) {
                        stringResource(R.string.normal_speed)
                    } else {
                        BidiUtils.ltr("${formatSpeedValue(playbackSpeed)}x")
                    },
                    showChevron = true,
                    onClick = onSpeedClick
                )
                SheetGroupDivider()
                SheetOptionRow(
                    icon = Icons.Rounded.ClosedCaption,
                    label = stringResource(R.string.captions_label),
                    trailingValue = captionLabel,
                    showChevron = true,
                    onClick = onCaptionsClick
                )
                SheetGroupDivider()
                SheetOptionRow(
                    icon = Icons.Rounded.Bedtime,
                    label = stringResource(R.string.sleep_timer),
                    trailingValue = if (sleepTimerRemainingMin > 0) {
                        stringResource(R.string.sleep_timer_minutes, sleepTimerRemainingMin)
                    } else {
                        stringResource(R.string.sleep_timer_off)
                    },
                    showChevron = true,
                    onClick = onSleepTimerClick
                )
                SheetGroupDivider()
                SheetSwitchRow(
                    icon = Icons.Rounded.Loop,
                    label = stringResource(R.string.loop_video),
                    checked = loopVideo,
                    onCheckedChange = { onToggleLoop() }
                )
            }

            GroupedSheetCard {
                SheetSwitchRow(
                    icon = Icons.Rounded.RecordVoiceOver,
                    label = stringResource(R.string.original_audio),
                    checked = originalAudioLocked,
                    onCheckedChange = onToggleOriginalAudio
                )
                SheetGroupDivider()
                SheetSwitchRow(
                    icon = Icons.Rounded.Headphones,
                    label = stringResource(R.string.audio_only),
                    checked = audioOnlyMode,
                    onCheckedChange = onToggleAudioOnly
                )
                if (canEnterPip) {
                    SheetGroupDivider()
                    SheetOptionRow(
                        icon = Icons.Rounded.PictureInPictureAlt,
                        label = stringResource(R.string.pip),
                        showChevron = true,
                        onClick = onEnterPipClick
                    )
                }
            }
        }
    }
}

@Composable
fun YouTubeQualitySheet(
    options: List<StreamOption>,
    selectedQualityId: String?,
    audioOnlyMode: Boolean,
    diagnostic: String? = null,
    onSelectQuality: (StreamOption?) -> Unit,
    onDismiss: () -> Unit
) {
    YouTubeModalSheet(onDismiss = onDismiss) {
        SheetHeaderRow(
            title = stringResource(R.string.quality),
            subtitle = stringResource(R.string.video_quality_subtitle),
            onClose = onDismiss
        )
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 380.dp)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 6.dp)
        ) {
            options.forEach { option ->
                val isSelected = !audioOnlyMode && selectedQualityId == option.id
                val badge = when {
                    option.height >= 1440 && option.fps >= 50 -> "2K/4K • ${option.fps}fps"
                    option.height >= 1080 && option.fps >= 50 -> "HD • ${option.fps}fps"
                    option.height >= 720 -> "HD"
                    option.fps >= 50 -> "${option.fps}fps"
                    else -> null
                }
                val displayLabel = if (option.height > 0 && option.fps >= 50) {
                    "${option.height}p${option.fps}"
                } else if (option.height > 0) {
                    "${option.height}p"
                } else {
                    option.label
                }
                CheckmarkSelectRow(
                    title = BidiUtils.ltr(displayLabel),
                    subtitle = badge?.let { BidiUtils.ltr(it) },
                    selected = isSelected,
                    onClick = {
                        onSelectQuality(option)
                        onDismiss()
                    }
                )
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
            CheckmarkSelectRow(
                title = stringResource(R.string.audio_only),
                icon = Icons.Rounded.Headphones,
                selected = audioOnlyMode,
                onClick = {
                    onSelectQuality(null)
                    onDismiss()
                }
            )
            val maxH = options.maxOfOrNull { it.height } ?: 0
            if (maxH in 1..360 && !diagnostic.isNullOrBlank()) {
                Text(
                    text = BidiUtils.ltr(diagnostic),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }
        }
    }
}

private fun formatSpeedValue(speed: Float): String {
    val rounded = (speed * 100f).roundToInt() / 100f
    return if (rounded % 1f == 0f) "%.1f".format(rounded)
    else rounded.toString().trimEnd('0').trimEnd('.')
}

@Composable
fun YouTubeSpeedSheet(
    currentSpeed: Float,
    sleepTimerEndMs: Long,
    onSelectSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var sliderSpeed by remember(currentSpeed) { mutableFloatStateOf(currentSpeed.coerceIn(0.25f, 3.0f)) }
    val presets = listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f)
    val remainingMin = remember(sleepTimerEndMs) {
        if (sleepTimerEndMs > System.currentTimeMillis()) {
            ((sleepTimerEndMs - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(1)
        } else 0
    }

    YouTubeModalSheet(onDismiss = onDismiss) {
        SheetHeaderRow(
            title = stringResource(R.string.playback_speed_label),
            onClose = onDismiss
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            // Large centered YouTube-style speed readout + circular - / + stepper buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .size(40.dp)
                        .clickable {
                            val next = (sliderSpeed - 0.05f).coerceIn(0.25f, 3.0f)
                            val snapped = (next * 20f).roundToInt() / 20f
                            sliderSpeed = snapped
                            onSelectSpeed(snapped)
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(24.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = BidiUtils.ltr("${formatSpeedValue(sliderSpeed)}x"),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (sliderSpeed == 1.0f) {
                        Text(
                            text = stringResource(R.string.normal_speed),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.width(24.dp))
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .size(40.dp)
                        .clickable {
                            val next = (sliderSpeed + 0.05f).coerceIn(0.25f, 3.0f)
                            val snapped = (next * 20f).roundToInt() / 20f
                            sliderSpeed = snapped
                            onSelectSpeed(snapped)
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Slider(
                value = sliderSpeed,
                onValueChange = { raw ->
                    sliderSpeed = (raw * 20f).roundToInt() / 20f
                },
                onValueChangeFinished = {
                    onSelectSpeed(sliderSpeed)
                },
                valueRange = 0.25f..3.0f,
                colors = SliderDefaults.colors(
                    thumbColor = YouTubeRed,
                    activeTrackColor = YouTubeRed
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Quick preset pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presets.forEach { preset ->
                    val selected = kotlin.math.abs(sliderSpeed - preset) < 0.02f
                    Surface(
                        shape = CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                sliderSpeed = preset
                                onSelectSpeed(preset)
                            }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            Text(
                                text = BidiUtils.ltr("${formatSpeedValue(preset)}x"),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (selected) MaterialTheme.colorScheme.surface
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )
            Spacer(modifier = Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Bedtime,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.sleep_timer),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (remainingMin > 0) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.sleep_timer_minutes, remainingMin),
                        style = MaterialTheme.typography.labelSmall,
                        color = YouTubeRed
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0, 15, 30, 60).forEach { minutes ->
                    val selected = (minutes == 0 && remainingMin == 0) ||
                        (minutes > 0 && remainingMin > 0 && kotlin.math.abs(remainingMin - minutes) <= 1)
                    Surface(
                        shape = CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                onSetSleepTimer(minutes)
                                onDismiss()
                            }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            Text(
                                text = if (minutes == 0) stringResource(R.string.sleep_timer_off)
                                else stringResource(R.string.sleep_timer_minutes, minutes),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = if (selected) MaterialTheme.colorScheme.surface
                                else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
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
fun YouTubeCaptionsSheet(
    tracks: List<SubtitleTrackOption>,
    ccEnabled: Boolean,
    selectedSubtitleId: String?,
    onSelectTrack: (SubtitleTrackOption?) -> Unit,
    onDismiss: () -> Unit
) {
    YouTubeModalSheet(onDismiss = onDismiss) {
        SheetHeaderRow(title = stringResource(R.string.captions_label), onClose = onDismiss)
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 6.dp)
        ) {
            CheckmarkSelectRow(
                title = stringResource(R.string.captions_off),
                selected = !ccEnabled,
                onClick = {
                    onSelectTrack(null)
                    onDismiss()
                }
            )
            tracks.forEach { track ->
                CheckmarkSelectRow(
                    title = BidiUtils.isolate(track.label),
                    selected = ccEnabled && selectedSubtitleId == track.id,
                    onClick = {
                        onSelectTrack(track)
                        onDismiss()
                    }
                )
            }
        }
    }
}

@Composable
fun YouTubeChaptersSheet(
    chapters: List<VideoChapter>,
    currentPositionMs: Long,
    onSeekTo: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val activeChapterStart = remember(chapters, currentPositionMs) {
        chapters.lastOrNull { it.startMs <= currentPositionMs }?.startMs ?: chapters.firstOrNull()?.startMs
    }
    YouTubeModalSheet(onDismiss = onDismiss) {
        SheetHeaderRow(
            title = stringResource(R.string.chapters_label, chapters.size),
            onClose = onDismiss
        )
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 380.dp),
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(chapters, key = { it.startMs }) { chapter ->
                val isActive = chapter.startMs == activeChapterStart
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isActive) MaterialTheme.colorScheme.surfaceContainerHighest
                            else Color.Transparent
                        )
                        .clickable {
                            onSeekTo(chapter.startMs)
                            onDismiss()
                        }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = BidiUtils.ltr(ChapterParser.format(chapter.startMs)),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (isActive) YouTubeRed else Color(0xFF3EA6FF),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (isActive) YouTubeRed.copy(alpha = 0.14f)
                                else Color(0xFF3EA6FF).copy(alpha = 0.12f)
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = BidiUtils.isolate(chapter.title),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun CheckmarkSelectRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(28.dp), contentAlignment = Alignment.CenterStart) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp)
                )
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                fontSize = 15.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
