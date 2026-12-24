package com.localreel.app.feature.player

import android.os.SystemClock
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
 * Conflict-free gesture recognizer on PointerEventPass.Initial:
 * - Hold anywhere (>240ms) -> 2.0x speed immediately; slide ← → to step 0.5x..4.0x
 * - Outer Left 22% vertical drag -> Brightness
 * - Outer Right 22% vertical drag -> Volume (+ 100%..200% boost)
 * - Center 56% vertical drag -> VerticalPager video scroll
 * - Two-finger pinch IN -> Poweramp interactive zoom-out exit back to Library
 * - Single tap -> toggle UI visibility (handled in FeedPageContent)
 * - Double tap Left / Center / Right -> -10s / Pause-Resume / +10s (handled in FeedPageContent)
 */
suspend fun PointerInputScope.detectFeedGestures(
    edgeGesturesEnabled: Boolean,
    isTouchLocked: Boolean,
    uiHidden: Boolean,
    onPinchExitProgress: (Float) -> Unit,
    onPinchExitCommit: (Boolean) -> Unit,
    onHoldSpeedStart: (Float) -> Unit,
    onHoldSpeedChange: (Float) -> Unit,
    onHoldSpeedEnd: () -> Unit,
    onEdgeAdjustStart: (EdgeAdjustKind) -> Unit,
    onEdgeAdjustDelta: (EdgeAdjustKind, Float) -> Unit,
    onEdgeAdjustEnd: () -> Unit,
    onGestureConsumedEnd: () -> Unit
) {
    val touchSlop = viewConfiguration.touchSlop
    val edgeTriggerPx = minOf(8.dp.toPx(), touchSlop * 0.80f).coerceAtLeast(5f)
    val holdMoveLimitPx = maxOf(14.dp.toPx(), touchSlop * 1.4f)
    val speedStepPx = 32.dp.toPx()

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (isTouchLocked) return@awaitEachGesture

        val isLandscape = size.width > size.height
        val topExcludePx = if (uiHidden) 18.dp.toPx() else if (isLandscape) 48.dp.toPx() else 78.dp.toPx()
        val bottomExcludePx = if (uiHidden) 18.dp.toPx() else if (isLandscape) 64.dp.toPx() else 104.dp.toPx()
        val startX = down.position.x
        val startY = down.position.y
        val inSafeBand = startY > topExcludePx && startY < (size.height - bottomExcludePx)
        val edgeFraction = if (isLandscape) 0.26f else 0.22f
        val edgeWidthPx = (size.width * edgeFraction).coerceAtLeast(60.dp.toPx())

        val edgeCandidate: EdgeAdjustKind? = if (edgeGesturesEnabled && inSafeBand) {
            when {
                startX <= edgeWidthPx -> EdgeAdjustKind.BRIGHTNESS
                startX >= size.width - edgeWidthPx -> EdgeAdjustKind.VOLUME
                else -> null
            }
        } else null

        var zoom = 1f
        var pinchExiting = false
        var activeEdge: EdgeAdjustKind? = null
        var holdSpeedActive = false
        var holdSpeedIndex = DEFAULT_HOLD_INDEX
        var holdOriginX = startX
        var yieldedToPager = false
        val holdDeadlineMs = SystemClock.uptimeMillis() + 240L

        while (true) {
            val nowMs = SystemClock.uptimeMillis()
            val canStartHold = !holdSpeedActive && activeEdge == null && !pinchExiting && !yieldedToPager && inSafeBand
            val remaining = holdDeadlineMs - nowMs

            if (canStartHold && remaining <= 0L) {
                holdSpeedActive = true
                holdSpeedIndex = DEFAULT_HOLD_INDEX
                holdOriginX = currentEvent.changes.firstOrNull()?.position?.x ?: startX
                onHoldSpeedStart(HOLD_SPEED_STEPS[holdSpeedIndex])
            }

            val event = if (canStartHold && remaining > 0L) {
                withTimeoutOrNull(remaining) { awaitPointerEvent(PointerEventPass.Initial) }
            } else {
                awaitPointerEvent(PointerEventPass.Initial)
            }

            if (event == null) {
                if (currentEvent.changes.count { it.pressed } == 1) {
                    holdSpeedActive = true
                    holdSpeedIndex = DEFAULT_HOLD_INDEX
                    holdOriginX = currentEvent.changes.firstOrNull()?.position?.x ?: startX
                    onHoldSpeedStart(HOLD_SPEED_STEPS[holdSpeedIndex])
                    continue
                } else break
            }

            val pressedCount = event.changes.count { it.pressed }
            if (pressedCount == 0) {
                if (holdSpeedActive || activeEdge != null || pinchExiting) {
                    event.changes.forEach { it.consume() }
                }
                break
            }

            // Two-finger pinch IN = Poweramp interactive zoom-out exit to Library
            if (pressedCount >= 2 && activeEdge == null && !holdSpeedActive) {
                pinchExiting = true
                zoom = (zoom * event.calculateZoom()).coerceIn(0.45f, 1.15f)
                val exitProgress = ((1f - zoom) / 0.28f).coerceIn(0f, 1f)
                onPinchExitProgress(exitProgress)
                event.changes.forEach { it.consume() }
                continue
            }

            if (pinchExiting) {
                event.changes.forEach { it.consume() }
                continue
            }

            val change = event.changes.first()
            val dispX = change.position.x - startX
            val dispY = change.position.y - startY
            val delta = change.positionChange()

            if (holdSpeedActive) {
                change.consume()
                val stepDelta = ((change.position.x - holdOriginX) / speedStepPx).toInt()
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
                if (edgeCandidate != null && abs(dispY) >= edgeTriggerPx && abs(dispY) > abs(dispX) * 1.15f) {
                    activeEdge = edgeCandidate
                    onEdgeAdjustStart(edgeCandidate)
                    val sensitivity = (size.height * 0.50f).coerceAtLeast(220f)
                    onEdgeAdjustDelta(edgeCandidate, -dispY / sensitivity)
                    change.consume()
                } else if (abs(dispY) >= holdMoveLimitPx || abs(dispX) >= holdMoveLimitPx) {
                    yieldedToPager = true
                } else if (inSafeBand && SystemClock.uptimeMillis() >= holdDeadlineMs) {
                    holdSpeedActive = true
                    holdSpeedIndex = DEFAULT_HOLD_INDEX
                    holdOriginX = change.position.x
                    onHoldSpeedStart(HOLD_SPEED_STEPS[holdSpeedIndex])
                    change.consume()
                }
            }
        }

        if (pinchExiting) {
            onPinchExitCommit(zoom < 0.80f)
            onGestureConsumedEnd()
        }
        if (holdSpeedActive) {
            onHoldSpeedEnd()
            onGestureConsumedEnd()
        }
        if (activeEdge != null) {
            onEdgeAdjustEnd()
            onGestureConsumedEnd()
        }
    }
}
