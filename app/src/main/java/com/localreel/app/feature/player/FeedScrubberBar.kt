package com.localreel.app.feature.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import com.localreel.app.core.ui.ReelColors

/**
 * 120Hz progress-bar scrubber with:
 * - Normal horizontal drag for smooth full-timeline seeking
 * - Slide finger UP while dragging (>42.dp) for exact FRAME-BY-FRAME precision (~6s full width)
 * - Embedded Chapter Marker ticks & optional 64-bar Audio Waveform seekbar
 */
@Composable
fun ReelScrubberBar(
    fraction: Float,
    isDragging: Boolean,
    onScrubStart: (Float) -> Unit,
    onScrubMove: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier,
    chapterFractions: List<Float> = emptyList(),
    waveformBars: FloatArray? = null,
    fineScrubDurationMs: Long = 0L,
    onFineModeChanged: (Boolean) -> Unit = {}
) {
    var widthPx by remember { mutableIntStateOf(1) }
    val latestStart by rememberUpdatedState(onScrubStart)
    val latestMove by rememberUpdatedState(onScrubMove)
    val latestEnd by rememberUpdatedState(onScrubEnd)
    val latestFine by rememberUpdatedState(onFineModeChanged)
    val latestDur by rememberUpdatedState(fineScrubDurationMs)
    val trackHeight by animateDpAsState(if (isDragging) 7.5.dp else 3.5.dp, spring(), label = "trackH")
    val thumbScale by animateFloatAsState(if (isDragging) 1.35f else 0.9f, spring(), label = "thumbS")
    val barHeight = if (waveformBars != null) 38.dp else 34.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeight)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val f = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                    latestStart(f)
                    latestMove(f)
                    latestEnd()
                }
            }
            .pointerInput(Unit) {
                val fineLiftPx = 42.dp.toPx()
                var currentFrac = fraction
                var startY = 0f
                var inFine = false
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        startY = offset.y
                        inFine = false
                        currentFrac = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        latestFine(false)
                        latestStart(currentFrac)
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val dur = latestDur
                        val liftUp = startY - change.position.y
                        val nextFine = dur > 0L && liftUp > fineLiftPx
                        if (nextFine != inFine) {
                            inFine = nextFine
                            latestFine(nextFine)
                        }
                        val normDx = dragAmount / widthPx.toFloat()
                        val fracDelta = if (inFine) {
                            val fineSpan = minOf(dur.toFloat(), 6_000f)
                            normDx * (fineSpan / dur.toFloat())
                        } else normDx
                        currentFrac = (currentFrac + fracDelta).coerceIn(0f, 1f)
                        latestMove(currentFrac)
                    },
                    onDragEnd = {
                        if (inFine) { inFine = false; latestFine(false) }
                        latestEnd()
                    },
                    onDragCancel = {
                        if (inFine) { inFine = false; latestFine(false) }
                        latestEnd()
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        if (waveformBars != null && waveformBars.isNotEmpty()) {
            Canvas(modifier = Modifier.fillMaxWidth().height(28.dp).graphicsLayer {}) {
                val n = waveformBars.size
                val slotW = size.width / n
                val barW = (slotW * 0.62f).coerceAtLeast(2f)
                val playedIdx = (fraction.coerceIn(0f, 1f) * n).toInt()
                val cr = CornerRadius(barW / 2f, barW / 2f)

                for (i in 0 until n) {
                    val amp = waveformBars[i].coerceIn(0.14f, 1f)
                    val h = size.height * amp
                    val y = (size.height - h) / 2f
                    val x = i * slotW + (slotW - barW) / 2f
                    drawRoundRect(if (i <= playedIdx) ReelColors.Accent else Color(0x55FFFFFF), Offset(x, y), Size(barW, h), cr)
                }
                chapterFractions.forEach { cf ->
                    val cx = size.width * cf.coerceIn(0f, 1f)
                    drawLine(ReelColors.AccentAmber, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 2.dp.toPx())
                }
            }
        } else {
            Canvas(modifier = Modifier.fillMaxWidth().height(16.dp).graphicsLayer {}) {
                val h = trackHeight.toPx()
                val y = (size.height - h) / 2f
                val r = CornerRadius(h / 2f, h / 2f)
                val fillW = size.width * fraction.coerceIn(0f, 1f)
                drawRoundRect(Color(0x4DFFFFFF), Offset(0f, y), Size(size.width, h), r)
                drawRoundRect(ReelColors.Accent, Offset(0f, y), Size(fillW, h), r)

                chapterFractions.forEach { cf ->
                    val cx = size.width * cf.coerceIn(0f, 1f)
                    drawRect(Color.Black, Offset(cx - 1.5f, y), Size(3f, h))
                    drawCircle(ReelColors.AccentAmber, radius = 2.dp.toPx(), center = Offset(cx, size.height / 2f))
                }

                drawCircle(
                    color = Color.White,
                    radius = 5.5.dp.toPx() * thumbScale,
                    center = Offset(fillW.coerceIn(6.dp.toPx(), (size.width - 6.dp.toPx()).coerceAtLeast(6.dp.toPx())), size.height / 2f)
                )
            }
        }
    }
}
