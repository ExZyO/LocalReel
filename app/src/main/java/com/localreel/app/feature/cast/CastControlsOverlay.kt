package com.localreel.app.feature.cast

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.cast.MediaRouteButton
import androidx.media3.common.util.UnstableApi
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters

/**
 * First-party Media3 Compose Cast route picker button.
 * Mount in a persistent bar (not inside auto-hiding controls) so the picker dialog stays open.
 */
@OptIn(UnstableApi::class)
@Composable
fun CastRouteActionButton(modifier: Modifier = Modifier) {
    // MediaRouteButton tints from LocalContentColor (black by default here);
    // force white to match the other HUD icons over video.
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        MediaRouteButton(modifier = modifier)
    }
}

/**
 * Full-screen remote control card shown over the feed while Chromecast playback is active.
 */
@Composable
fun CastActiveOverlay(
    state: CastUiState,
    canPrev: Boolean,
    canNext: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onStopCasting: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xF2080A10))
            .padding(horizontal = 24.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(ReelColors.Surface)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier.size(56.dp).background(ReelColors.Accent.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.CastConnected, "Casting", tint = ReelColors.Accent, modifier = Modifier.size(30.dp))
            }

            Text("Casting to TV", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(
                text = state.castingTitle.ifBlank { "Connected to Cast device" },
                color = ReelColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = state.statusMessage ?: "TV playback active • Local EQ/DSP & ASS styling paused",
                color = if (state.statusMessage != null) ReelColors.AccentAmber else ReelColors.TextSecondary,
                fontSize = 11.5.sp,
                textAlign = TextAlign.Center
            )

            val dur = state.durationMs.coerceAtLeast(1L)
            var dragFrac by remember(state.castingPath) { mutableStateOf<Float?>(null) }
            val progress = dragFrac ?: (state.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            val displayPosMs = dragFrac?.let { (it * dur).toLong() } ?: state.positionMs
            Column(modifier = Modifier.fillMaxWidth()) {
                Slider(
                    value = progress,
                    onValueChange = { frac -> dragFrac = frac },
                    onValueChangeFinished = {
                        dragFrac?.let { onSeekTo((it * dur).toLong()) }
                        dragFrac = null
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = ReelColors.Accent,
                        activeTrackColor = ReelColors.Accent,
                        inactiveTrackColor = ReelColors.SurfaceElevated
                    )
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(Formatters.formatDuration(displayPosMs).ifEmpty { "0:00" }, color = ReelColors.TextSecondary, fontSize = 11.5.sp)
                    Text(Formatters.formatDuration(state.durationMs).ifEmpty { "--:--" }, color = ReelColors.TextSecondary, fontSize = 11.5.sp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPrev, enabled = canPrev) {
                    Icon(Icons.Rounded.SkipPrevious, "Previous", tint = if (canPrev) ReelColors.TextPrimary else ReelColors.TextSecondary)
                }
                IconButton(onClick = { onSeekBy(-10_000L) }) {
                    Icon(Icons.Rounded.Replay10, "Back 10s", tint = ReelColors.TextPrimary)
                }
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(52.dp).background(ReelColors.Accent, CircleShape)
                ) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                        tint = ReelColors.Background,
                        modifier = Modifier.size(28.dp)
                    )
                }
                IconButton(onClick = { onSeekBy(10_000L) }) {
                    Icon(Icons.Rounded.Forward10, "Forward 10s", tint = ReelColors.TextPrimary)
                }
                IconButton(onClick = onNext, enabled = canNext) {
                    Icon(Icons.Rounded.SkipNext, "Next", tint = if (canNext) ReelColors.TextPrimary else ReelColors.TextSecondary)
                }
            }

            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onStopCasting,
                colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Stop Casting & Resume on Phone", color = ReelColors.Danger, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
