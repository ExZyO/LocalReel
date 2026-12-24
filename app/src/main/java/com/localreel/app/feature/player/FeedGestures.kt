package com.localreel.app.feature.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign

enum class EdgeAdjustKind { BRIGHTNESS, VOLUME }

/**
 * MX Player + TikTok unified gesture recognizer:
 * - Two-finger spread (>1.15x) hides UI; two-finger pinch (<0.85x) unhides UI (TikTok Clear Display).
 * - Horizontal drag (or hold-then-slide) anywhere scrubs video smoothly:
 *     * Slow movement or sliding finger DOWN switches into exact FRAME-BY-FRAME precision (1/8x sensitivity + SeekParameters.EXACT).
 *     * Fast/wide movement accelerates smoothly to scrub minutes ahead or back without lifting your finger.
 * - Vertical drag strictly on outer 40.dp left/right strips adjusts brightness / volume (+ >100% boost).
 */
suspend fun PointerInputScope.detectFeedGestures(
    edgeGesturesEnabled: Boolean,
    isTouchLocked: Boolean,
    onSetHidden: (Boolean) -> Unit,
    onHorizontalScrubStart: (fineMode: Boolean) -> Unit,
    onHorizontalScrubDelta: (deltaMs: Long, fineMode: Boolean) -> Unit,
    onHorizontalScrubEnd: () -> Unit,
    onEdgeAdjustStart: (EdgeAdjustKind) -> Unit,
    onEdgeAdjustDelta: (EdgeAdjustKind, Float) -> Unit,
    onEdgeAdjustEnd: () -> Unit
) {
    val scrubSlopPx = 18.dp.toPx()
    val fineDropPx = 68.dp.toPx()
    val edgeZonePx = 40.dp.toPx()
    val topExcludePx = 72.dp.toPx()
    val bottomExcludePx = 112.dp.toPx()

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (isTouchLocked) return@awaitEachGesture

        val downTime = down.uptimeMillis
        val startX = down.position.x
        val startY = down.position.y
        val inVerticalSafeBand = startY > topExcludePx && startY < (size.height - bottomExcludePx)
        val edgeCandidate: EdgeAdjustKind? = if (edgeGesturesEnabled && inVerticalSafeBand) {
            when {
                startX <= edgeZonePx -> EdgeAdjustKind.BRIGHTNESS
                startX >= size.width - edgeZonePx -> EdgeAdjustKind.VOLUME
                else -> null
            }
        } else null

        var zoom = 1f
        var totalDx = 0f
        var totalDy = 0f
        var multiTouchUsed = false
        var uiActionFired = false
        var activeEdge: EdgeAdjustKind? = null
        var scrubbing = false
        var startedWithHold = false

        do {
            val event = awaitPointerEvent()
            val pressedCount = event.changes.count { it.pressed }

            if (uiActionFired) {
                event.changes.forEach { it.consume() }
                continue
            }

            if (pressedCount >= 2 && activeEdge == null && !scrubbing) {
                multiTouchUsed = true
                zoom *= event.calculateZoom()
                if (zoom > 1.15f) { onSetHidden(true); uiActionFired = true }
                else if (zoom < 0.85f) { onSetHidden(false); uiActionFired = true }
                if (uiActionFired || abs(zoom - 1f) > 0.05f) event.changes.forEach { it.consume() }
            } else if (!multiTouchUsed && pressedCount == 1) {
                val change = event.changes.first()
                val delta = change.positionChange()
                totalDx += delta.x
                totalDy += delta.y

                if (scrubbing) {
                    val fineMode = startedWithHold || totalDy > fineDropPx
                    val normDx = delta.x / size.width.coerceAtLeast(1).toFloat()
                    val deltaMs = if (fineMode) {
                        // Frame-by-frame precision (~6 seconds across full width, ~33ms per subtle move)
                        (normDx * 6_000f).toLong()
                    } else {
                        // Non-linear smooth scrub: slow = frame-accurate, fast/wide = jump minutes
                        val speedBoost = (abs(delta.x) / 14f).coerceIn(0.6f, 4.5f).pow(1.35f)
                        (sign(delta.x) * abs(normDx) * 75_000f * speedBoost).toLong()
                    }
                    if (deltaMs != 0L) onHorizontalScrubDelta(deltaMs, fineMode)
                    change.consume()
                } else if (activeEdge != null) {
                    val sensitivity = (size.height * 0.52f).coerceAtLeast(220f)
                    onEdgeAdjustDelta(activeEdge, -delta.y / sensitivity)
                    change.consume()
                } else if (!change.isConsumed && inVerticalSafeBand) {
                    val heldBeforeMove = (change.uptimeMillis - downTime) > 260L
                    if (edgeCandidate != null && abs(totalDy) > scrubSlopPx && abs(totalDy) > abs(totalDx) * 1.4f) {
                        activeEdge = edgeCandidate
                        onEdgeAdjustStart(edgeCandidate)
                        val sensitivity = (size.height * 0.52f).coerceAtLeast(220f)
                        onEdgeAdjustDelta(edgeCandidate, -delta.y / sensitivity)
                        change.consume()
                    } else if (abs(totalDx) > scrubSlopPx && abs(totalDx) > abs(totalDy) * 1.4f) {
                        scrubbing = true
                        startedWithHold = heldBeforeMove
                        onHorizontalScrubStart(startedWithHold)
                        change.consume()
                    }
                }
            }
        } while (event.changes.any { it.pressed })

        if (scrubbing) onHorizontalScrubEnd()
        if (activeEdge != null) onEdgeAdjustEnd()
    }
}
