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
private val SpeedMarks = floatArrayOf(0.25f, 0.5f, 1.0f, 1.5f, 2.0f, 2.5f, 3.0f, 4.0f)

private fun formatMxClock(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L)) / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

@Composable
fun GestureFeedbackLayer(
    isPaused: Boolean,
    pauseBurstVisible: Boolean,
    holdSpeed: Float?,
    isSkippingSilence: Boolean,
    seekFeedbackDeltaSec: Int?,
    scrubbingPositionMs: Long?,
    horizontalScrubOriginMs: Long?,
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
    val isHorizontalScrub = horizontalScrubOriginMs != null && scrubbingPositionMs != null
    Box(modifier = modifier.fillMaxSize()) {
        // MX-style Hold-for-Speed HUD at top with speed steps & active dot
        AnimatedVisibility(
            visible = holdSpeed != null,
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) + fadeIn(tween(80)),
            exit = fadeOut(tween(110)),
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars).padding(top = 48.dp, start = 16.dp, end = 16.dp)
        ) {
            val sp = holdSpeed ?: 2f
            val speedLabel = when {
                sp == 0.25f -> "0.25x"
                sp % 1f == 0f -> "${sp.toInt()}.0x"
                else -> "${sp}x"
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    SpeedMarks.forEach { mark ->
                        val active = kotlin.math.abs(sp - mark) < 0.05f
                        val label = when {
                            mark == 0.25f -> "0.25x"
                            mark % 1f == 0f -> "${mark.toInt()}.0x"
                            else -> "${mark}x"
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = label,
                                style = TextStyle(
                                    color = if (active) ReelColors.Accent else Color(0xCCFFFFFF),
                                    fontSize = if (active) 12.sp else 10.5.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    shadow = HudShadow
                                )
                            )
                            Box(
                                modifier = Modifier
                                    .size(if (active) 10.dp else 5.dp)
                                    .clip(CircleShape)
                                    .background(if (active) ReelColors.Accent else Color(0x99FFFFFF))
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.FastForward, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Text(
                        text = "$speedLabel Speed Playing",
                        style = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, shadow = HudShadow)
                    )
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

        // MX Player style centered horizontal-scrub timestamp + signed delta ([+00:06])
        AnimatedVisibility(
            visible = isHorizontalScrub,
            enter = fadeIn(tween(60)),
            exit = fadeOut(tween(110)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val pos = scrubbingPositionMs ?: 0L
            val origin = horizontalScrubOriginMs ?: pos
            val deltaMs = pos - origin
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = formatMxClock(pos),
                    style = TextStyle(color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold, shadow = HudShadow)
                )
                Text(
                    text = "[${Formatters.formatSignedDelta(deltaMs)}]",
                    style = TextStyle(color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, shadow = HudShadow)
                )
                if (!scrubChapterTitle.isNullOrBlank()) {
                    Text(
                        text = scrubChapterTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = ReelColors.AccentAmber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, shadow = HudShadow)
                    )
                }
            }
        }

        // Minimal bottom seek strip during horizontal scrub when main HUD is hidden
        AnimatedVisibility(
            visible = isHorizontalScrub && uiHidden,
            enter = fadeIn(tween(70)),
            exit = fadeOut(tween(110)),
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            val pos = scrubbingPositionMs ?: 0L
            val safeDur = durationMs.coerceAtLeast(1L)
            val frac = (pos.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f)
            val remMs = (safeDur - pos).coerceAtLeast(0L)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Text(formatMxClock(pos), style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, shadow = HudShadow))
                Box(modifier = Modifier.weight(1f).height(14.dp), contentAlignment = Alignment.CenterStart) {
                    Box(modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF)))
                    Box(modifier = Modifier.fillMaxWidth(frac).height(3.dp).clip(RoundedCornerShape(2.dp)).background(ReelColors.Accent))
                }
                Text("-${formatMxClock(remMs)}", style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, shadow = HudShadow))
            }
        }

        // Clean, borderless YouTube/MX-style Scrub Frame Preview directly over video when dragging the bottom seekbar
        AnimatedVisibility(
            visible = scrubbingPositionMs != null && !isHorizontalScrub,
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
