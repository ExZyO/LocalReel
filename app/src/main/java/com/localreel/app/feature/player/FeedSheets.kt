package com.localreel.app.feature.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.MediaTechInfo
import com.localreel.app.core.model.TrackChoice
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.ReelColors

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioAndGestureSheet(
    volumeBoostPercent: Int,
    autoLevelEnabled: Boolean,
    nightModeEnabled: Boolean,
    edgeGesturesEnabled: Boolean,
    onVolumeBoostChange: (Int) -> Unit,
    onAutoLevelChange: (Boolean) -> Unit,
    onNightModeChange: (Boolean) -> Unit,
    onEdgeGesturesChange: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text("32-Bit Float Audio DSP & Gestures", color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(14.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Volume Boost (Soft-Limiter)", color = ReelColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text("${100 + volumeBoostPercent}%", color = ReelColors.Accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Text("Clean 32-bit float gain up to +15 dB with soft-clipping protection.", color = ReelColors.TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            ReelScrubberBar(
                fraction = volumeBoostPercent / 100f,
                isDragging = true,
                onScrubStart = { onVolumeBoostChange((it * 100f).toInt()) },
                onScrubMove = { onVolumeBoostChange((it * 100f).toInt()) },
                onScrubEnd = {}
            )

            HorizontalDivider(color = ReelColors.PlaceholderWave, modifier = Modifier.padding(vertical = 12.dp))
            ToggleRow(
                title = "Auto-Level Volume (AGC)",
                subtitle = "Keeps loud and quiet clips at a consistent volume while scrolling.",
                checked = autoLevelEnabled,
                onCheckedChange = onAutoLevelChange
            )
            Spacer(Modifier.height(10.dp))
            ToggleRow(
                title = "Night Mode (Dialogue Boost)",
                subtitle = "4:1 compressor lifts quiet voices and tames sudden loud peaks.",
                checked = nightModeEnabled,
                onCheckedChange = onNightModeChange
            )
            HorizontalDivider(color = ReelColors.PlaceholderWave, modifier = Modifier.padding(vertical = 12.dp))
            ToggleRow(
                title = "Edge Brightness & Volume Swipes",
                subtitle = "Drag outer left edge for brightness and outer right edge for volume.",
                checked = edgeGesturesEnabled,
                onCheckedChange = onEdgeGesturesChange
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaInfoSheet(video: VideoItem, tech: MediaTechInfo, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Media Info", color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            HorizontalDivider(color = ReelColors.PlaceholderWave)
            InfoRow("File", video.name)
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
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = ReelColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = ReelColors.TextSecondary, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun TrackRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            color = if (selected) ReelColors.Accent else ReelColors.TextPrimary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            fontSize = 14.sp,
            modifier = Modifier.weight(1f)
        )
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
