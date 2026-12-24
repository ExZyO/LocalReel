package com.localreel.app.feature.dsp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.ReelColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Poweramp-inspired rotary dial:
 * - Drag up/down to sweep smoothly
 * - Double-tap to reset to defaultValue
 * - Optional bipolar mode (center at 12 o'clock, e.g., Stereo Balance)
 */
@Composable
fun PowerampRotaryKnob(
    value: Float,
    onValueChange: (Float) -> Unit,
    label: String,
    valueText: String,
    modifier: Modifier = Modifier,
    size: Dp = 68.dp,
    accentColor: Color = ReelColors.AccentGreen,
    defaultValue: Float = 0f,
    bipolar: Boolean = false,
    enabled: Boolean = true,
    valueChip: Boolean = false
) {
    val haptic = LocalHapticFeedback.current
    val latestValue by rememberUpdatedState(value)
    val latestChange by rememberUpdatedState(onValueChange)

    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            modifier = Modifier
                .size(size)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(onDoubleTap = {
                        latestChange(defaultValue)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    })
                }
                .pointerInput(enabled, bipolar) {
                    if (!enabled) return@pointerInput
                    var cur = latestValue
                    detectVerticalDragGestures(
                        onDragStart = { cur = latestValue },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val delta = -dragAmount / 240f
                            val prev = cur
                            cur = (cur + delta).coerceIn(0f, 1f)
                            if (bipolar && ((prev < 0.5f && cur >= 0.5f) || (prev > 0.5f && cur <= 0.5f))) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            latestChange(cur)
                        }
                    )
                }
        ) {
            val stroke = (size.toPx() * 0.085f).coerceIn(3f, 8f)
            val pad = stroke + 4f
            val arcSize = Size(this.size.width - pad * 2, this.size.height - pad * 2)
            val topLeft = Offset(pad, pad)
            val startAngle = 135f
            val totalSweep = 270f
            val clamped = value.coerceIn(0f, 1f)
            val activeTint = if (enabled) accentColor else Color(0xFF475569)

            // Knob body
            drawCircle(color = Color(0xFF101522), radius = (this.size.minDimension - pad * 2) / 2f)
            drawCircle(color = Color(0xFF5B6B8C), radius = (this.size.minDimension - pad * 2) / 2f, style = Stroke(width = 2.5f))
            // Background track arc
            drawArc(
                color = Color(0x33FFFFFF),
                startAngle = startAngle,
                sweepAngle = totalSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            // Active glowing value arc
            if (bipolar) {
                val midAngle = 270f
                val sweep = (clamped - 0.5f) * totalSweep
                if (kotlin.math.abs(sweep) > 1f) {
                    drawArc(activeTint, midAngle, sweep, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                }
            } else if (clamped > 0.005f) {
                drawArc(activeTint, startAngle, clamped * totalSweep, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }

            // Indicator notch line inside knob
            val angleRad = (startAngle + clamped * totalSweep) * PI / 180.0
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val rOuter = (this.size.minDimension / 2f) - stroke * 1.6f
            val rInner = rOuter * 0.68f
            drawLine(
                color = if (enabled) Color.White else Color(0x66FFFFFF),
                start = Offset(cx + (rInner * cos(angleRad)).toFloat(), cy + (rInner * sin(angleRad)).toFloat()),
                end = Offset(cx + (rOuter * cos(angleRad)).toFloat(), cy + (rOuter * sin(angleRad)).toFloat()),
                strokeWidth = (stroke * 0.65f).coerceAtLeast(2f),
                cap = StrokeCap.Round
            )
        }
        if (valueChip) {
            Spacer(Modifier.height(8.dp))
            EqValueChip(label, valueText)
        } else if (label.isNotEmpty() || valueText.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            if (label.isNotEmpty()) {
                Text(label, color = ReelColors.TextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
            }
            if (valueText.isNotEmpty()) {
                Text(valueText, color = ReelColors.TextSecondary, fontSize = 10.5.sp)
            }
        }
    }
}
