package com.localreel.app.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters

@Composable
fun GestureFeedbackLayer(
    isPaused: Boolean,
    pauseBurstVisible: Boolean,
    seekFeedbackDeltaSec: Int?,
    gestureScrubPosMs: Long?,
    gestureScrubDeltaMs: Long,
    gestureFineFrameMode: Boolean,
    edgeHudKind: EdgeAdjustKind?,
    edgeHudValue: Float,
    edgeBoostPercent: Int,
    scrubbingPositionMs: Long?,
    durationMs: Long,
    subtitleText: String,
    uiHidden: Boolean,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize()) {
        // Spring Play/Pause pop
        AnimatedVisibility(
            visible = (isPaused || pauseBurstVisible) && gestureScrubPosMs == null,
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)) + fadeIn(tween(110)),
            exit = scaleOut(tween(150), targetScale = 1.25f) + fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(modifier = Modifier.size(72.dp).background(Color(0x99000000), CircleShape), contentAlignment = Alignment.Center) {
                Icon(if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, null, tint = Color.White, modifier = Modifier.size(42.dp))
            }
        }

        // MX Player centered live Gesture Scrub overlay (supports macro & frame-by-frame)
        AnimatedVisibility(
            visible = gestureScrubPosMs != null,
            enter = fadeIn(tween(80)) + scaleIn(initialScale = 0.94f),
            exit = fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val pos = gestureScrubPosMs ?: 0L
            Column(
                modifier = Modifier
                    .background(Color(0xC0000000), RoundedCornerShape(18.dp))
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (gestureFineFrameMode) Formatters.formatPreciseTime(pos) else Formatters.formatDuration(pos).ifEmpty { "0:00" },
                    color = Color.White,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "[${Formatters.formatSignedDelta(gestureScrubDeltaMs)}]",
                    color = ReelColors.Accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (gestureFineFrameMode) "FRAME-BY-FRAME PRECISION" else "Slide down for frame precision",
                    color = if (gestureFineFrameMode) ReelColors.AccentGreen else Color(0xB3FFFFFF),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Double-tap ±10s badge
        AnimatedVisibility(
            visible = seekFeedbackDeltaSec != null,
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioLowBouncy)) + fadeIn(tween(90)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(if ((seekFeedbackDeltaSec ?: 0) < 0) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 36.dp)
        ) {
            val sec = seekFeedbackDeltaSec ?: 0
            Row(
                modifier = Modifier.background(Color(0xB3000000), RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(if (sec < 0) Icons.Rounded.FastRewind else Icons.Rounded.FastForward, null, tint = ReelColors.Accent, modifier = Modifier.size(22.dp))
                Text(if (sec < 0) "${sec}s" else "+${sec}s", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Edge brightness / volume (+ >100% boost) vertical HUD pill
        AnimatedVisibility(
            visible = edgeHudKind != null,
            enter = fadeIn(tween(100)) + scaleIn(initialScale = 0.92f),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(if (edgeHudKind == EdgeAdjustKind.BRIGHTNESS) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 24.dp)
        ) {
            val isBright = edgeHudKind == EdgeAdjustKind.BRIGHTNESS
            val pct = if (isBright) (edgeHudValue * 100f).toInt().coerceIn(0, 100)
            else ((edgeHudValue * 100f).toInt().coerceIn(0, 100) + edgeBoostPercent)
            val fillFrac = (edgeHudValue.coerceIn(0f, 1f))
            val barColor = if (!isBright && edgeBoostPercent > 0) ReelColors.AccentAmber else ReelColors.Accent
            Column(
                modifier = Modifier.width(50.dp).background(Color(0xC00A0C12), RoundedCornerShape(24.dp)).padding(vertical = 12.dp, horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(if (isBright) Icons.Rounded.Brightness6 else Icons.AutoMirrored.Rounded.VolumeUp, null, tint = barColor, modifier = Modifier.size(20.dp))
                Box(
                    modifier = Modifier.width(6.dp).height(110.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x44FFFFFF)),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(modifier = Modifier.fillMaxWidth().fillMaxHeight(fillFrac).background(barColor, RoundedCornerShape(4.dp)))
                }
                Text("$pct%", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Bottom scrubber live timestamp
        AnimatedVisibility(
            visible = scrubbingPositionMs != null,
            enter = fadeIn(tween(90)) + scaleIn(initialScale = 0.94f),
            exit = fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 126.dp)
        ) {
            val pos = scrubbingPositionMs ?: 0L
            Text(
                text = "${Formatters.formatDuration(pos).ifEmpty { "0:00" }}  /  ${Formatters.formatDuration(durationMs).ifEmpty { "0:00" }}",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.background(Color(0xBF000000), RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        if (subtitleText.isNotEmpty()) {
            Text(
                text = subtitleText,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 24.dp, vertical = if (uiHidden) 28.dp else 118.dp)
                    .background(Color(0xA6000000), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
fun ReelScrubberBar(
    fraction: Float,
    isDragging: Boolean,
    onScrubStart: (Float) -> Unit,
    onScrubMove: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    var widthPx by remember { mutableIntStateOf(1) }
    val trackHeight by animateDpAsState(if (isDragging) 7.dp else 3.5.dp, spring(), label = "trackH")
    val thumbScale by animateFloatAsState(if (isDragging) 1.35f else 0.9f, spring(), label = "thumbS")

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    onScrubStart((offset.x / widthPx.toFloat()).coerceIn(0f, 1f))
                    onScrubEnd()
                }
            }
            .pointerInput(Unit) {
                var currentFrac = fraction
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        currentFrac = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        onScrubStart(currentFrac)
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        currentFrac = (currentFrac + dragAmount / widthPx.toFloat()).coerceIn(0f, 1f)
                        onScrubMove(currentFrac)
                    },
                    onDragEnd = onScrubEnd,
                    onDragCancel = onScrubEnd
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(16.dp).graphicsLayer {}) {
            val h = trackHeight.toPx()
            val y = (size.height - h) / 2f
            val r = CornerRadius(h / 2f, h / 2f)
            val fillW = size.width * fraction.coerceIn(0f, 1f)
            drawRoundRect(Color(0x4DFFFFFF), Offset(0f, y), Size(size.width, h), r)
            drawRoundRect(ReelColors.Accent, Offset(0f, y), Size(fillW, h), r)
            drawCircle(
                color = Color.White,
                radius = 5.5.dp.toPx() * thumbScale,
                center = Offset(fillW.coerceIn(6.dp.toPx(), (size.width - 6.dp.toPx()).coerceAtLeast(6.dp.toPx())), size.height / 2f)
            )
        }
    }
}
