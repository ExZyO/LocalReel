package com.localreel.app.feature.dsp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.ReelColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Poweramp-style rotary dial:
 * - Drag up/down to sweep smoothly
 * - Double-tap to reset to defaultValue
 * - Supports unipolar gradient arcs (e.g., Volume/Stereo) and bipolar center-zero arcs (Balance/Tempo)
 */
@Composable
fun PowerampRotaryKnob(
    value: Float,
    onValueChange: (Float) -> Unit,
    label: String,
    valueText: String,
    modifier: Modifier = Modifier,
    size: Dp = 78.dp,
    accentColor: Color = ReelColors.AccentGreen,
    defaultValue: Float = 0f,
    bipolar: Boolean = false,
    enabled: Boolean = true,
    valueChip: Boolean = false,
    accentEndColor: Color? = null,
    negativeAccentColor: Color? = null,
    faceColor: Color = Color(0xFF1A2234)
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
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var totalDx = 0f
                        var totalDy = 0f
                        var lockedVertical = false
                        var cur = latestValue
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (lockedVertical) change.consume()
                                break
                            }
                            val delta = change.positionChange()
                            if (!lockedVertical) {
                                if (change.isConsumed) break
                                totalDx += delta.x
                                totalDy += delta.y
                                if (abs(totalDx) > slop && abs(totalDx) >= abs(totalDy) * 0.85f) {
                                    break
                                }
                                if (abs(totalDy) > slop && abs(totalDy) > abs(totalDx) * 1.15f) {
                                    lockedVertical = true
                                    cur = latestValue
                                    change.consume()
                                    val prev = cur
                                    cur = (cur - totalDy / 240f).coerceIn(0f, 1f)
                                    if (bipolar && ((prev < 0.5f && cur >= 0.5f) || (prev > 0.5f && cur <= 0.5f))) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    latestChange(cur)
                                }
                            } else {
                                change.consume()
                                val prev = cur
                                cur = (cur - delta.y / 240f).coerceIn(0f, 1f)
                                if (bipolar && ((prev < 0.5f && cur >= 0.5f) || (prev > 0.5f && cur <= 0.5f))) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                latestChange(cur)
                            }
                        }
                    }
                }
        ) {
            val dim = this.size.minDimension
            val arcStroke = (dim * 0.052f).coerceIn(3f, 8.5f)
            val rimStroke = (dim * 0.018f).coerceIn(1.5f, 3f)
            val arcPad = arcStroke * 0.85f + 2f
            val arcSize = Size(this.size.width - arcPad * 2f, this.size.height - arcPad * 2f)
            val arcTopLeft = Offset(arcPad, arcPad)
            val faceRadius = ((dim - arcPad * 2f) / 2f) - arcStroke * 0.55f
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val startAngle = 135f
            val totalSweep = 270f
            val clamped = value.coerceIn(0f, 1f)

            val bodyColor = if (enabled) faceColor else Color(0xFF131826)
            val rimColor = if (enabled) Color(0xFF637494) else Color(0x22637494)
            drawCircle(color = bodyColor, radius = faceRadius, center = Offset(cx, cy))
            drawCircle(color = rimColor, radius = faceRadius, center = Offset(cx, cy), style = Stroke(width = rimStroke))

            if (enabled) {
                if (bipolar) {
                    val midAngle = 270f
                    val sweep = (clamped - 0.5f) * totalSweep
                    if (abs(sweep) > 1f) {
                        val tint = if (sweep < 0f && negativeAccentColor != null) negativeAccentColor else accentColor
                        drawArc(color = tint.copy(alpha = 0.24f), startAngle = midAngle, sweepAngle = sweep, useCenter = false, topLeft = arcTopLeft, size = arcSize, style = Stroke(width = arcStroke * 2.1f, cap = StrokeCap.Round))
                        drawArc(color = tint, startAngle = midAngle, sweepAngle = sweep, useCenter = false, topLeft = arcTopLeft, size = arcSize, style = Stroke(width = arcStroke, cap = StrokeCap.Round))
                    }
                } else if (clamped > 0.005f) {
                    val sweep = clamped * totalSweep
                    if (accentEndColor != null) {
                        rotate(degrees = startAngle, pivot = Offset(cx, cy)) {
                            val glowBrush = Brush.sweepGradient(0f to accentColor.copy(alpha = 0.24f), 0.75f to accentEndColor.copy(alpha = 0.24f), 1f to accentEndColor.copy(alpha = 0.24f), center = Offset(cx, cy))
                            val arcBrush = Brush.sweepGradient(0f to accentColor, 0.75f to accentEndColor, 1f to accentEndColor, center = Offset(cx, cy))
                            drawArc(glowBrush, 0f, sweep, false, arcTopLeft, arcSize, style = Stroke(arcStroke * 2.1f, cap = StrokeCap.Round))
                            drawArc(arcBrush, 0f, sweep, false, arcTopLeft, arcSize, style = Stroke(arcStroke, cap = StrokeCap.Round))
                        }
                    } else {
                        drawArc(color = accentColor.copy(alpha = 0.24f), startAngle = startAngle, sweepAngle = sweep, useCenter = false, topLeft = arcTopLeft, size = arcSize, style = Stroke(width = arcStroke * 2.1f, cap = StrokeCap.Round))
                        drawArc(color = accentColor, startAngle = startAngle, sweepAngle = sweep, useCenter = false, topLeft = arcTopLeft, size = arcSize, style = Stroke(width = arcStroke, cap = StrokeCap.Round))
                    }
                }
            }

            val angleRad = (startAngle + clamped * totalSweep) * PI / 180.0
            val dotDist = faceRadius * 0.68f
            val dotRadius = (dim * 0.058f).coerceIn(2.8f, 7.5f)
            drawCircle(
                color = if (enabled) Color(0xFF9FB0CE) else Color(0x28FFFFFF),
                radius = dotRadius,
                center = Offset(cx + (dotDist * cos(angleRad)).toFloat(), cy + (dotDist * sin(angleRad)).toFloat())
            )
        }

        if (valueChip) {
            Spacer(Modifier.height(5.dp))
            EqValueChip(label, valueText)
        } else if (label.isNotEmpty() || valueText.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            val labelAlpha = if (enabled) 1f else 0.35f
            if (label.isNotEmpty()) {
                Text(label, color = ReelColors.TextPrimary.copy(alpha = labelAlpha), fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            if (valueText.isNotEmpty()) {
                Text(valueText, color = ReelColors.TextSecondary.copy(alpha = labelAlpha), fontSize = 12.5.sp)
            }
        }
    }
}
