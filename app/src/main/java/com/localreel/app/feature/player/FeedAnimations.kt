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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters
import java.util.Locale

private val HudShadow = Shadow(color = Color(0xE6000000), offset = Offset(0f, 2f), blurRadius = 10f)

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
    subtitleSizeSp: Int,
    subtitleBox: Boolean,
    uiHidden: Boolean,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize()) {
        // Clean floating Hold-for-Speed HUD (no pill box)
        AnimatedVisibility(
            visible = holdSpeed != null,
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) + fadeIn(tween(80)),
            exit = fadeOut(tween(110)),
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars).padding(top = 56.dp)
        ) {
            val sp = holdSpeed ?: 2f
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Rounded.FastForward, null, tint = ReelColors.Accent, modifier = Modifier.size(20.dp))
                    Text(
                        text = String.format(Locale.US, "%.2gx", sp),
                        style = TextStyle(color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, shadow = HudShadow)
                    )
                }
                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf(0.5f, 1.0f, 1.5f, 2.0f, 3.0f, 4.0f).forEach { mark ->
                        val active = kotlin.math.abs(sp - mark) < 0.05f
                        Text(
                            text = if (mark % 1f == 0f) "${mark.toInt()}x" else "${mark}x",
                            style = TextStyle(
                                color = if (active) ReelColors.Accent else Color(0xAAFFFFFF),
                                fontSize = if (active) 12.sp else 10.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                shadow = HudShadow
                            )
                        )
                    }
                }
            }
        }

        // Minimal Auto-Skip Silence indicator (no pill box)
        AnimatedVisibility(
            visible = isSkippingSilence && !isPaused && holdSpeed == null,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(140)),
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars).padding(top = 92.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(Icons.Rounded.GraphicEq, null, tint = ReelColors.AccentGreen, modifier = Modifier.size(16.dp))
                Text("2.5x", style = TextStyle(color = ReelColors.AccentGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold, shadow = HudShadow))
            }
        }

        // Clean Play/Pause pop (minimal crisp icon, no thick circle pill)
        AnimatedVisibility(
            visible = (isPaused || pauseBurstVisible) && scrubbingPositionMs == null && holdSpeed == null,
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)) + fadeIn(tween(100)),
            exit = scaleOut(tween(140), targetScale = 1.25f) + fadeOut(tween(140)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Icon(
                imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.92f),
                modifier = Modifier.size(64.dp)
            )
        }

        // Clean, borderless YouTube/MX-style Scrub Frame Preview directly over video (ZERO pill container)
        AnimatedVisibility(
            visible = scrubbingPositionMs != null,
            enter = fadeIn(tween(70)) + scaleIn(initialScale = 0.95f),
            exit = fadeOut(tween(110)),
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 114.dp)
        ) {
            val pos = scrubbingPositionMs ?: 0L
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (scrubPreviewBitmap != null) {
                    val bmpAspect = (scrubPreviewBitmap.width.toFloat() / scrubPreviewBitmap.height.coerceAtLeast(1).toFloat()).coerceIn(0.45f, 2.2f)
                    val prevW = if (bmpAspect >= 1f) 180.dp else (132.dp * bmpAspect)
                    val prevH = if (bmpAspect >= 1f) (180.dp / bmpAspect) else 132.dp
                    Image(
                        bitmap = scrubPreviewBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .width(prevW)
                            .height(prevH)
                            .shadow(10.dp, RoundedCornerShape(4.dp))
                            .clip(RoundedCornerShape(4.dp))
                            .border(
                                width = 1.dp,
                                color = if (scrubFineFrameMode) ReelColors.AccentGreen else Color(0x55FFFFFF),
                                shape = RoundedCornerShape(4.dp)
                            )
                    )
                }
                Text(
                    text = if (scrubFineFrameMode) Formatters.formatPreciseTime(pos)
                    else "${Formatters.formatDuration(pos).ifEmpty { "0:00" }} / ${Formatters.formatDuration(durationMs).ifEmpty { "0:00" }}",
                    style = TextStyle(color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, shadow = HudShadow)
                )
                if (scrubFineFrameMode) {
                    Text("FRAME PRECISION", style = TextStyle(color = ReelColors.AccentGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold, shadow = HudShadow))
                }
                if (!scrubChapterTitle.isNullOrBlank()) {
                    Text(
                        text = scrubChapterTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = ReelColors.AccentAmber, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, shadow = HudShadow)
                    )
                }
            }
        }

        // Clean floating double-tap ±10s feedback (no pill)
        AnimatedVisibility(
            visible = seekFeedbackDeltaSec != null,
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioLowBouncy)) + fadeIn(tween(80)),
            exit = fadeOut(tween(160)),
            modifier = Modifier.align(if ((seekFeedbackDeltaSec ?: 0) < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 42.dp)
        ) {
            val sec = seekFeedbackDeltaSec ?: 0
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(if (sec < 0) Icons.Rounded.FastRewind else Icons.Rounded.FastForward, null, tint = Color.White, modifier = Modifier.size(30.dp))
                Text(
                    text = if (sec < 0) "${sec}s" else "+${sec}s",
                    style = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, shadow = HudShadow)
                )
            }
        }

        // Minimal slim vertical Edge Brightness / Volume bar (no thick pill capsule)
        AnimatedVisibility(
            visible = edgeHudKind != null,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(160)),
            modifier = Modifier.align(if (edgeHudKind == EdgeAdjustKind.BRIGHTNESS) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 24.dp)
        ) {
            val isBright = edgeHudKind == EdgeAdjustKind.BRIGHTNESS
            val pct = if (isBright) (edgeHudValue * 100f).toInt().coerceIn(0, 100) else ((edgeHudValue * 100f).toInt().coerceIn(0, 100) + edgeBoostPercent)
            val barColor = if (!isBright && edgeBoostPercent > 0) ReelColors.AccentAmber else ReelColors.Accent
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(if (isBright) Icons.Rounded.Brightness6 else Icons.AutoMirrored.Rounded.VolumeUp, null, tint = barColor, modifier = Modifier.size(20.dp))
                Box(modifier = Modifier.width(4.dp).height(116.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF)), contentAlignment = Alignment.BottomCenter) {
                    Box(modifier = Modifier.fillMaxWidth().fillMaxHeight(edgeHudValue.coerceIn(0f, 1f)).background(barColor, RoundedCornerShape(2.dp)))
                }
                Text("$pct%", style = TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, shadow = HudShadow))
            }
        }

        if (subtitleText.isNotEmpty()) {
            Text(
                text = subtitleText,
                textAlign = TextAlign.Center,
                style = TextStyle(color = Color.White, fontSize = subtitleSizeSp.sp, fontWeight = FontWeight.SemiBold, shadow = HudShadow),
                modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 24.dp, vertical = if (uiHidden) 28.dp else 118.dp)
                    .then(if (subtitleBox) Modifier.background(Color(0xA6080A10), RoundedCornerShape(4.dp)).padding(horizontal = 10.dp, vertical = 4.dp) else Modifier)
            )
        }
    }
}
