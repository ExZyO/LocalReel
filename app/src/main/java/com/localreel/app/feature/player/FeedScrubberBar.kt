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
 * 120Hz interactive seekbar supporting:
 * - Slim expanding video scrubber with embedded Chapter Marker ticks
 * - Poweramp-style 64-bar Audio Waveform seekbar when `waveformBars` is provided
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
    waveformBars: FloatArray? = null
) {
    var widthPx by remember { mutableIntStateOf(1) }
    val trackHeight by animateDpAsState(if (isDragging) 7.dp else 3.5.dp, spring(), label = "trackH")
    val thumbScale by animateFloatAsState(if (isDragging) 1.35f else 0.9f, spring(), label = "thumbS")
    val barHeight = if (waveformBars != null) 34.dp else 28.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeight)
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
                    val color = if (i <= playedIdx) ReelColors.Accent else Color(0x55FFFFFF)
                    drawRoundRect(color, Offset(x, y), Size(barW, h), cr)
                }
                // Chapter ticks on waveform
                chapterFractions.forEach { cf ->
                    val cx = (size.width * cf.coerceIn(0f, 1f))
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

                // Chapter tick markers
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
