package com.localreel.app.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters

@Composable
fun FeedOverlayHud(
    video: VideoItem,
    index: Int,
    totalCount: Int,
    sortOption: SortOption,
    playbackSpeed: Float,
    isMuted: Boolean,
    loopEnabled: Boolean,
    fillScreen: Boolean,
    positionMs: Long,
    durationMs: Long,
    isScrubbing: Boolean,
    onBack: () -> Unit,
    onOpenSort: () -> Unit,
    onToggleFill: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleLoop: () -> Unit,
    onCycleSpeed: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onOpenTracks: () -> Unit,
    onOpenAudioBoost: () -> Unit,
    onOpenInfo: () -> Unit,
    onShare: () -> Unit,
    onScrubStart: (Float) -> Unit,
    onScrubMove: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuOpen by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color(0xAA000000), Color.Transparent)))
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White) }
            Text(
                text = "${index + 1} / $totalCount",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.background(Color(0x66000000), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp)
            )
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0x66000000))
                    .clickable(onClick = onOpenSort)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.Sort, "Sort", tint = Color.White, modifier = Modifier.size(16.dp))
                Text(sortOption.label, color = Color.White, fontSize = 12.sp)
            }
            IconButton(onClick = onToggleFill) {
                Icon(Icons.Rounded.AspectRatio, "Fit or Fill", tint = if (fillScreen) ReelColors.Accent else Color.White)
            }
            Box {
                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = Color.White) }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = ReelColors.SurfaceElevated) {
                    DropdownMenuItem(text = { Text("Audio & Subtitles", color = ReelColors.TextPrimary) }, onClick = { menuOpen = false; onOpenTracks() })
                    DropdownMenuItem(text = { Text("Volume Boost & Gestures", color = ReelColors.TextPrimary) }, onClick = { menuOpen = false; onOpenAudioBoost() })
                    DropdownMenuItem(text = { Text("Media Info", color = ReelColors.TextPrimary) }, onClick = { menuOpen = false; onOpenInfo() })
                    DropdownMenuItem(text = { Text("Share Video", color = ReelColors.TextPrimary) }, onClick = { menuOpen = false; onShare() })
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(end = 10.dp, bottom = 92.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RailActionButton(
                icon = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                label = if (isMuted) "Muted" else "Sound",
                tint = if (isMuted) ReelColors.Danger else Color.White,
                onClick = onToggleMute
            )
            RailActionButton(
                icon = if (loopEnabled) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                label = if (loopEnabled) "Loop" else "Next",
                tint = if (loopEnabled) ReelColors.Accent else Color.White,
                onClick = onToggleLoop
            )
            RailActionButton(Icons.Rounded.Speed, "${playbackSpeed}x", if (playbackSpeed != 1f) ReelColors.Accent else Color.White, onCycleSpeed)
            RailActionButton(Icons.Rounded.Edit, "Rename", Color.White, onRename)
            RailActionButton(Icons.Rounded.Delete, "Delete", ReelColors.Danger, onDelete)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(start = 14.dp, end = 14.dp, bottom = 10.dp, top = 20.dp)
        ) {
            Text(video.displayName, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 68.dp))
            Text("${video.parentName} • ${video.modifiedLabel} • ${video.sizeLabel}", color = Color(0xCCFFFFFF), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 68.dp))
            Spacer(Modifier.height(4.dp))

            val safeDur = durationMs.coerceAtLeast(1L)
            val fraction = (positionMs.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(Formatters.formatDuration(positionMs).ifEmpty { "0:00" }, color = Color.White, fontSize = 11.sp)
                ReelScrubberBar(fraction, isScrubbing, onScrubStart, onScrubMove, onScrubEnd, Modifier.weight(1f).padding(horizontal = 10.dp))
                Text(Formatters.formatDuration(durationMs).ifEmpty { video.durationLabel.ifEmpty { "0:00" } }, color = Color(0xCCFFFFFF), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun RailActionButton(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 3.dp)
    ) {
        Box(modifier = Modifier.size(40.dp).background(Color(0x73000000), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.height(2.dp))
        Text(label, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
    }
}
