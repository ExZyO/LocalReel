package com.localreel.app.feature.player

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import com.localreel.app.core.model.AudioRouteState
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.ui.ReelColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale

/**
 * mpv-style compact monospace telemetry overlay.
 * Polls ExoPlayer every 500 ms only while [visible] is true.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlaybackStatsHud(
    visible: Boolean,
    activePath: String?,
    playerPool: ReelPlayerPool,
    preferSwDecoder: Boolean,
    routeState: AudioRouteState,
    dsp: DspSettings,
    libassEnabled: Boolean,
    poolEpoch: Int,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var stats by remember { mutableStateOf<PlaybackStatsSnapshot?>(null) }
    val latestPreferSw by rememberUpdatedState(preferSwDecoder)
    val latestRoute by rememberUpdatedState(routeState)
    val latestDsp by rememberUpdatedState(dsp)
    val latestLibass by rememberUpdatedState(libassEnabled)

    LaunchedEffect(visible, activePath, poolEpoch) {
        if (!visible || activePath == null) {
            stats = null
            return@LaunchedEffect
        }
        while (isActive) {
            val player = playerPool.getBoundPlayer(activePath)
            val assActive = latestLibass && playerPool.getAssHandler(activePath) != null
            stats = PlaybackStatsEngine.captureSnapshot(player, activePath, latestPreferSw, latestRoute, latestDsp, assActive)
            delay(500L)
        }
    }

    AnimatedVisibility(
        visible = visible && stats != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 10.dp, top = 54.dp, end = 10.dp)
    ) {
        val s = stats ?: return@AnimatedVisibility
        Column(
            modifier = Modifier
                .widthIn(max = 330.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xCC07090F))
                .border(1.dp, Color(0x38FFFFFF), RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = "STATS • ${s.sourceLabel}",
                    color = ReelColors.Accent,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close stats",
                    tint = Color(0xAAFFFFFF),
                    modifier = Modifier.size(15.dp).clickable(onClick = onDismiss)
                )
            }
            StatMonoLine("VID", s.videoLine, Color.White)
            val dropColor = when {
                s.droppedFrames > 15 -> ReelColors.Danger
                s.droppedFrames > 0 -> ReelColors.AccentAmber
                else -> Color(0xFFD6DCE8)
            }
            StatMonoLine("DEC", s.decoderLine, dropColor)
            StatMonoLine("AUD", s.audioLine, Color(0xFFD6DCE8))
            StatMonoLine("DSP", s.dspLine, ReelColors.AccentGreen)
            StatMonoLine("OUT", s.routeLine, Color(0xFFBAC4D6))
            StatMonoLine("BUF", s.bufferLine, Color(0xFFBAC4D6))
        }
    }
}

@Composable
private fun StatMonoLine(tag: String, value: String, color: Color) {
    Text(
        text = "$tag  $value",
        color = color,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        fontFamily = FontFamily.Monospace,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * Compact floating exact +/-1 frame-step & lossless PNG screenshot bar.
 */
@Composable
fun FrameStepControlsBar(
    visible: Boolean,
    positionMs: Long,
    frameRate: Float,
    capturingScreenshot: Boolean,
    onStepBack: () -> Unit,
    onStepForward: () -> Unit,
    onCaptureScreenshot: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 118.dp, start = 12.dp, end = 12.dp)
    ) {
        val fpsLabel = String.format(Locale.US, "%.2ffps", FrameStepCalculator.resolveFrameRate(frameRate))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xDC0A0C12))
                .border(1.dp, Color(0x38FFFFFF), RoundedCornerShape(8.dp))
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(onClick = onStepBack, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.SkipPrevious, "Previous frame", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 6.dp)
            ) {
                Text(
                    text = FrameStepCalculator.formatTimestampWithMs(positionMs),
                    color = ReelColors.Accent,
                    fontSize = 12.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "-1f / +1f • $fpsLabel",
                    color = ReelColors.TextSecondary,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            IconButton(onClick = onStepForward, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.SkipNext, "Next frame", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onCaptureScreenshot, enabled = !capturingScreenshot, modifier = Modifier.size(36.dp)) {
                if (capturingScreenshot) {
                    CircularProgressIndicator(color = ReelColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                } else {
                    Icon(Icons.Rounded.CameraAlt, "Capture PNG frame", tint = ReelColors.AccentGreen, modifier = Modifier.size(19.dp))
                }
            }
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Close, "Hide frame tools", tint = Color(0xAAFFFFFF), modifier = Modifier.size(16.dp))
            }
        }
    }
}
