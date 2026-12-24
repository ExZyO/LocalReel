package com.localreel.app.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters
import java.util.Locale

@Composable
fun GestureFeedbackLayer(
    isPaused: Boolean,
    pauseBurstVisible: Boolean,
    holdSpeed: Float?,
    isSkippingSilence: Boolean,
    seekFeedbackDeltaSec: Int?,
    scrubbingPositionMs: Long?,
    scrubFineFrameMode: Boolean,
    scrubPreviewBitmap: ImageBitmap?,
    scrubChapterTitle: String?,
    edgeHudKind: EdgeAdjustKind?,
    edgeHudValue: Float,
    edgeBoostPercent: Int,
    durationMs: Long,
    subtitleText: String,
    uiHidden: Boolean,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize()) {
        // Hold-for-2x + Slide-to-Change-Speed interactive HUD pill
        AnimatedVisibility(
            visible = holdSpeed != null,
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) + fadeIn(tween(90)),
            exit = fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars).padding(top = 56.dp)
        ) {
            val sp = holdSpeed ?: 2f
            Column(
                modifier = Modifier
                    .background(Color(0xD80A0C12), RoundedCornerShape(20.dp))
                    .border(1.dp, ReelColors.Accent.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.FastForward, null, tint = ReelColors.Accent, modifier = Modifier.size(18.dp))
                    Text(String.format(Locale.US, "%.2gx speed", sp), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf(0.5f, 1.0f, 1.5f, 2.0f, 3.0f, 4.0f).forEach { mark ->
                        val active = kotlin.math.abs(sp - mark) < 0.05f
                        Text(
                            text = if (mark % 1f == 0f) "${mark.toInt()}x" else "${mark}x",
                            color = if (active) ReelColors.Accent else Color(0x88FFFFFF),
                            fontSize = if (active) 11.5.sp else 10.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
                Text("Slide ← → to adjust speed", color = Color(0x99FFFFFF), fontSize = 9.5.sp)
            }
        }

        // Smart Auto-Skip Silence badge
        AnimatedVisibility(
            visible = isSkippingSilence && !isPaused && holdSpeed == null,
            enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.9f),
            exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars).padding(top = 96.dp)
        ) {
            Row(
                modifier = Modifier.background(Color(0xC00A0C12), RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(Icons.Rounded.GraphicEq, null, tint = ReelColors.AccentGreen, modifier = Modifier.size(16.dp))
                Text("Skipping silence • 2.5x", color = ReelColors.AccentGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Spring Play/Pause pop
        AnimatedVisibility(
            visible = (isPaused || pauseBurstVisible) && scrubbingPositionMs == null && holdSpeed == null,
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)) + fadeIn(tween(110)),
            exit = scaleOut(tween(150), targetScale = 1.25f) + fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(modifier = Modifier.size(72.dp).background(Color(0x99000000), CircleShape), contentAlignment = Alignment.Center) {
                Icon(if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, null, tint = Color.White, modifier = Modifier.size(42.dp))
            }
        }

        // Progress-bar Live Scrub Frame-Preview + Fine Frame-by-Frame Precision Card
        AnimatedVisibility(
            visible = scrubbingPositionMs != null,
            enter = fadeIn(tween(80)) + scaleIn(initialScale = 0.94f),
            exit = fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 122.dp)
        ) {
            val pos = scrubbingPositionMs ?: 0L
            Column(
                modifier = Modifier
                    .background(Color(0xD80A0C12), RoundedCornerShape(16.dp))
                    .border(1.dp, if (scrubFineFrameMode) ReelColors.AccentGreen else Color(0x33FFFFFF), RoundedCornerShape(16.dp))
                    .padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (scrubPreviewBitmap != null) {
                    Image(
                        bitmap = scrubPreviewBitmap, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(176.dp).height(100.dp).clip(RoundedCornerShape(10.dp))
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    text = if (scrubFineFrameMode) Formatters.formatPreciseTime(pos)
                    else "${Formatters.formatDuration(pos).ifEmpty { "0:00" }} / ${Formatters.formatDuration(durationMs).ifEmpty { "0:00" }}",
                    color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (scrubFineFrameMode) "FRAME-BY-FRAME PRECISION" else "Slide up for frame precision",
                    color = if (scrubFineFrameMode) ReelColors.AccentGreen else Color(0xB3FFFFFF),
                    fontSize = 10.sp, fontWeight = FontWeight.Medium
                )
                if (!scrubChapterTitle.isNullOrBlank()) {
                    Text(scrubChapterTitle, color = ReelColors.AccentAmber, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Double-tap ±10s badge
        AnimatedVisibility(
            visible = seekFeedbackDeltaSec != null,
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioLowBouncy)) + fadeIn(tween(90)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.align(if ((seekFeedbackDeltaSec ?: 0) < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 36.dp)
        ) {
            val sec = seekFeedbackDeltaSec ?: 0
            Row(modifier = Modifier.background(Color(0xB3000000), RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(if (sec < 0) Icons.Rounded.FastRewind else Icons.Rounded.FastForward, null, tint = ReelColors.Accent, modifier = Modifier.size(22.dp))
                Text(if (sec < 0) "${sec}s" else "+${sec}s", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Edge brightness / volume (+ >100% boost) HUD pill
        AnimatedVisibility(
            visible = edgeHudKind != null,
            enter = fadeIn(tween(100)) + scaleIn(initialScale = 0.92f),
            exit = fadeOut(tween(180)),
            modifier = Modifier.align(if (edgeHudKind == EdgeAdjustKind.BRIGHTNESS) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 24.dp)
        ) {
            val isBright = edgeHudKind == EdgeAdjustKind.BRIGHTNESS
            val pct = if (isBright) (edgeHudValue * 100f).toInt().coerceIn(0, 100) else ((edgeHudValue * 100f).toInt().coerceIn(0, 100) + edgeBoostPercent)
            val barColor = if (!isBright && edgeBoostPercent > 0) ReelColors.AccentAmber else ReelColors.Accent
            Column(
                modifier = Modifier.width(50.dp).background(Color(0xC00A0C12), RoundedCornerShape(24.dp)).padding(vertical = 12.dp, horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(if (isBright) Icons.Rounded.Brightness6 else Icons.AutoMirrored.Rounded.VolumeUp, null, tint = barColor, modifier = Modifier.size(20.dp))
                Box(modifier = Modifier.width(6.dp).height(110.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x44FFFFFF)), contentAlignment = Alignment.BottomCenter) {
                    Box(modifier = Modifier.fillMaxWidth().fillMaxHeight(edgeHudValue.coerceIn(0f, 1f)).background(barColor, RoundedCornerShape(4.dp)))
                }
                Text("$pct%", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (subtitleText.isNotEmpty()) {
            Text(
                text = subtitleText, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 24.dp, vertical = if (uiHidden) 28.dp else 118.dp)
                    .background(Color(0xA6000000), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}
