package com.localreel.app.feature.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import kotlin.math.abs

enum class EdgeAdjustKind { BRIGHTNESS, VOLUME }

val HOLD_SPEED_STEPS = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f, 4.0f)
private const val DEFAULT_HOLD_INDEX = 5 // 2.0x

/**
 * Conflict-free gesture engine running on PointerEventPass.Initial so VerticalPager
 * never steals outer-edge Brightness/Volume drags or Hold-for-Speed slides:
 * - Outer Left 22% vertical drag -> Brightness
 * - Outer Right 22% vertical drag -> Volume (+ 100%..200% boost)
 * - Center 56% vertical drag -> VerticalPager scroll (unconsumed)
 * - Hold anywhere (>280ms) -> 2.0x speed immediately; slide thumb left/right while holding to step 0.5x..4.0x
 * - Two-finger spread (>1.15x) hides UI; two-finger pinch (<0.85x) unhides UI
 * - Video seeking / frame-by-frame scrubbing lives exclusively in ReelScrubberBar (progress bar)
 */
suspend fun PointerInputScope.detectFeedGestures(
    edgeGesturesEnabled: Boolean,
    isTouchLocked: Boolean,
    onSetHidden: (Boolean) -> Unit,
    onHoldSpeedStart: (Float) -> Unit,
    onHoldSpeedChange: (Float) -> Unit,
    onHoldSpeedEnd: () -> Unit,
    onEdgeAdjustStart: (EdgeAdjustKind) -> Unit,
    onEdgeAdjustDelta: (EdgeAdjustKind, Float) -> Unit,
    onEdgeAdjustEnd: () -> Unit
) {
    val touchSlop = viewConfiguration.touchSlop
    // Trigger edge capture strictly BEFORE VerticalPager hits touchSlop
    val edgeTriggerPx = minOf(6.dp.toPx(), touchSlop * 0.65f).coerceAtLeast(4f)
    val holdCancelSlopPx = touchSlop * 1.15f
    val speedStepPx = 34.dp.toPx()
    val topExcludePx = 88.dp.toPx()
    val bottomExcludePx = 118.dp.toPx()

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (isTouchLocked) return@awaitEachGesture

        val startX = down.position.x
        val startY = down.position.y
        val inSafeBand = startY > topExcludePx && startY < (size.height - bottomExcludePx)
        val edgeFraction = if (size.width > size.height) 0.28f else 0.22f
        val edgeWidthPx = (size.width * edgeFraction).coerceAtLeast(64.dp.toPx())

        val edgeCandidate: EdgeAdjustKind? = if (edgeGesturesEnabled && inSafeBand) {
            when {
                startX <= edgeWidthPx -> EdgeAdjustKind.BRIGHTNESS
                startX >= size.width - edgeWidthPx -> EdgeAdjustKind.VOLUME
                else -> null
            }
        } else null

        var zoom = 1f
        var totalDx = 0f
        var totalDy = 0f
        var multiTouchUsed = false
        var uiActionFired = false
        var activeEdge: EdgeAdjustKind? = null
        var holdSpeedActive = false
        var holdSpeedIndex = DEFAULT_HOLD_INDEX
        var holdSlideDx = 0f
        var yieldedToPager = false
        val holdDeadlineMs = down.uptimeMillis + 280L

        while (true) {
            val remainingToHold = (holdDeadlineMs - currentEvent.changes.firstOrNull()?.uptimeMillis.let { it ?: down.uptimeMillis })
                .coerceAtLeast(1L)

            val event = if (!holdSpeedActive && activeEdge == null && !multiTouchUsed && !yieldedToPager && inSafeBand) {
                withTimeoutOrNull(remainingToHold) {
                    awaitPointerEvent(PointerEventPass.Initial)
                }
            } else {
                awaitPointerEvent(PointerEventPass.Initial)
            }

            // Timeout fired while 1 finger stayed still -> enter Hold-for-2x Speed mode!
            if (event == null) {
                val stillDown = currentEvent.changes.count { it.pressed } == 1
                if (stillDown && abs(totalDx) < holdCancelSlopPx && abs(totalDy) < holdCancelSlopPx) {
                    holdSpeedActive = true
                    holdSpeedIndex = DEFAULT_HOLD_INDEX
                    holdSlideDx = 0f
                    onHoldSpeedStart(HOLD_SPEED_STEPS[holdSpeedIndex])
                    continue
                } else {
                    yieldedToPager = true
                    continue
                }
            }

            val pressedCount = event.changes.count { it.pressed }
            if (pressedCount == 0) {
                if (holdSpeedActive || activeEdge != null || uiActionFired) {
                    event.changes.forEach { it.consume() }
                }
                break
            }

            if (uiActionFired) {
                event.changes.forEach { it.consume() }
                continue
            }

            if (pressedCount >= 2 && activeEdge == null && !holdSpeedActive) {
                multiTouchUsed = true
                zoom *= event.calculateZoom()
                if (zoom > 1.15f) { onSetHidden(true); uiActionFired = true }
                else if (zoom < 0.85f) { onSetHidden(false); uiActionFired = true }
                if (uiActionFired || abs(zoom - 1f) > 0.05f) event.changes.forEach { it.consume() }
                continue
            }

            if (multiTouchUsed) {
                event.changes.forEach { it.consume() }
                continue
            }

            val change = event.changes.first()
            val delta = change.positionChange()
            totalDx += delta.x
            totalDy += delta.y

            if (holdSpeedActive) {
                change.consume()
                holdSlideDx += delta.x
                val stepDelta = (holdSlideDx / speedStepPx).toInt()
                val nextIdx = (DEFAULT_HOLD_INDEX + stepDelta).coerceIn(0, HOLD_SPEED_STEPS.lastIndex)
                if (nextIdx != holdSpeedIndex) {
                    holdSpeedIndex = nextIdx
                    onHoldSpeedChange(HOLD_SPEED_STEPS[nextIdx])
                }
                continue
            }

            if (activeEdge != null) {
                val sensitivity = (size.height * 0.50f).coerceAtLeast(220f)
                onEdgeAdjustDelta(activeEdge, -delta.y / sensitivity)
                change.consume()
                continue
            }

            if (!yieldedToPager) {
                if (edgeCandidate != null && abs(totalDy) >= edgeTriggerPx && abs(totalDy) > abs(totalDx) * 1.15f) {
                    activeEdge = edgeCandidate
                    onEdgeAdjustStart(edgeCandidate)
                    val sensitivity = (size.height * 0.50f).coerceAtLeast(220f)
                    onEdgeAdjustDelta(edgeCandidate, -totalDy / sensitivity)
                    change.consume()
                } else if (abs(totalDy) >= holdCancelSlopPx || abs(totalDx) >= holdCancelSlopPx) {
                    // Center vertical swipe or quick flick: let VerticalPager handle it cleanly
                    yieldedToPager = true
                }
            }
        }

        if (holdSpeedActive) onHoldSpeedEnd()
        if (activeEdge != null) onEdgeAdjustEnd()
    }
}
