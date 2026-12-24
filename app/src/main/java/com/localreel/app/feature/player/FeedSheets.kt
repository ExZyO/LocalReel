package com.localreel.app.feature.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.BookmarkItem
import com.localreel.app.core.model.MediaTechInfo
import com.localreel.app.core.model.TrackChoice
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TracksPickerSheet(
    audioTracks: List<TrackChoice>,
    subtitleTracks: List<TrackChoice>,
    onSelectAudio: (TrackChoice) -> Unit,
    onSelectSubtitle: (TrackChoice?) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text("Audio & Subtitles", color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            Text("Audio Tracks", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (audioTracks.isEmpty()) {
                Text("Default audio track", color = ReelColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
            } else {
                audioTracks.forEach { track -> TrackRow(track.label, track.selected) { onSelectAudio(track); onDismiss() } }
            }
            HorizontalDivider(color = ReelColors.PlaceholderWave, modifier = Modifier.padding(vertical = 10.dp))
            Text("Subtitles", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            TrackRow("Off", subtitleTracks.none { it.selected }) { onSelectSubtitle(null); onDismiss() }
            subtitleTracks.forEach { track -> TrackRow(track.label, track.selected) { onSelectSubtitle(track); onDismiss() } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpeedSelectorSheet(
    currentSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val presets = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f, 4.0f)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Playback Speed", color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(String.format(Locale.US, "%.2fx", currentSpeed), color = ReelColors.Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            ReelScrubberBar(
                fraction = ((currentSpeed - 0.25f) / 3.75f).coerceIn(0f, 1f),
                isDragging = true,
                onScrubStart = { f -> onSelectSpeed((0.25f + f * 3.75f).coerceIn(0.25f, 4f)) },
                onScrubMove = { f -> onSelectSpeed((0.25f + f * 3.75f).coerceIn(0.25f, 4f)) },
                onScrubEnd = {}
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { sp ->
                    FilterChip(
                        selected = kotlin.math.abs(currentSpeed - sp) < 0.04f,
                        onClick = { onSelectSpeed(sp) },
                        label = { Text("${sp}x") }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SleepTimerSheet(
    remainingMinutes: Int?,
    onSelectMinutes: (Int?) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(5, 10, 15, 30, 45, 60, 90)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Sleep Timer", color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            if (remainingMinutes != null) {
                Text("Playback pauses in ~$remainingMinutes min", color = ReelColors.AccentGreen, fontSize = 13.sp)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = remainingMinutes == null, onClick = { onSelectMinutes(null); onDismiss() }, label = { Text("Off") })
                options.forEach { mins ->
                    FilterChip(selected = remainingMinutes == mins, onClick = { onSelectMinutes(mins); onDismiss() }, label = { Text("${mins}m") })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksSheet(
    currentPosMs: Long,
    bookmarks: List<BookmarkItem>,
    onAddCurrent: () -> Unit,
    onJumpTo: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Video Bookmarks", color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Button(onClick = onAddCurrent, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent)) {
                Icon(Icons.Rounded.BookmarkAdd, null, tint = ReelColors.Background)
                Text("  Bookmark ${Formatters.formatDuration(currentPosMs).ifEmpty { "0:00" }}", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
            }
            if (bookmarks.isEmpty()) {
                Text("No bookmarks for this video yet.", color = ReelColors.TextSecondary, fontSize = 13.sp)
            } else {
                bookmarks.forEach { bm ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onJumpTo(bm.positionMs); onDismiss() }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(bm.positionLabel, color = ReelColors.Accent, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onDelete(bm.id) }) { Icon(Icons.Rounded.DeleteOutline, "Delete", tint = ReelColors.Danger) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaInfoSheet(video: VideoItem, tech: MediaTechInfo, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Media Info", color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            HorizontalDivider(color = ReelColors.PlaceholderWave)
            InfoRow("File", video.name)
            InfoRow("Decoder", tech.decoderMode)
            InfoRow("Resolution", "${tech.resolution}  (${tech.frameRate})")
            InfoRow("Video", "${tech.videoCodec}  •  ${tech.videoBitrate}")
            InfoRow("Audio", "${tech.audioCodec}  •  ${tech.audioSpec}  •  ${tech.audioBitrate}")
            InfoRow("Size", video.sizeLabel)
            InfoRow("Modified", video.modifiedLabel)
            InfoRow("Path", video.path)
        }
    }
}

@Composable
private fun TrackRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = if (selected) ReelColors.Accent else ReelColors.TextPrimary, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Rounded.Check, null, tint = ReelColors.Accent)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, color = ReelColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(0.28f))
        Text(value, color = ReelColors.TextPrimary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(0.72f))
    }
}
