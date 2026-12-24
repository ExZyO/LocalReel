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
import kotlin.math.hypot

enum class EdgeAdjustKind { BRIGHTNESS, VOLUME }

val HOLD_SPEED_STEPS = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f, 4.0f)
private const val DEFAULT_HOLD_INDEX = 5 // 2.0x
private const val HOLD_ACTIVATION_MS = 300L
private const val PORTRAIT_FLICK_DP_PER_MS = 0.90f

/**
 * Conflict-free gesture recognizer on PointerEventPass.Initial:
 * - Hold still anywhere (>300ms, only when VerticalPager is NOT scrolling) -> 2.0x speed;
 *   slide ← → while holding to step 0.5x..4.0x
 * - Deliberate vertical drag along outer bezel strip (portrait: <=36dp / 9%, landscape: <=84dp / 16%) -> Brightness / Volume
 *   Fast scroll flicks and curved thumb arcs yield directly to VerticalPager
 * - Two-finger pinch IN -> Poweramp interactive zoom-out exit back to Library
 */
suspend fun PointerInputScope.detectFeedGestures(
    edgeGesturesEnabled: Boolean,
    isTouchLocked: Boolean,
    uiHidden: Boolean,
    isPagerScrolling: () -> Boolean,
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
    val edgeTriggerPx = minOf(7.dp.toPx(), touchSlop * 0.68f).coerceAtLeast(4f)
    val holdMoveLimitPx = minOf(8.dp.toPx(), touchSlop * 0.72f).coerceAtLeast(5f)
    val holdTravelLimitPx = holdMoveLimitPx * 1.4f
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
        val edgeWidthPx = if (isLandscape) {
            minOf(size.width * 0.16f, 84.dp.toPx()).coerceAtLeast(48.dp.toPx())
        } else {
            minOf(size.width * 0.09f, 36.dp.toPx()).coerceAtLeast(24.dp.toPx())
        }
        val minVerticalRatio = if (isLandscape) 1.5f else 2.0f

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
        var totalTravelPx = 0f
        var yieldedToPager = isPagerScrolling()
        val downRealtimeMs = SystemClock.uptimeMillis()
        val holdDeadlineMs = downRealtimeMs + HOLD_ACTIVATION_MS

        fun tryStartHold(originX: Float): Boolean {
            if (isPagerScrolling()) {
                yieldedToPager = true
                return false
            }
            holdSpeedActive = true
            holdSpeedIndex = DEFAULT_HOLD_INDEX
            holdOriginX = originX
            onHoldSpeedStart(HOLD_SPEED_STEPS[holdSpeedIndex])
            return true
        }

        while (true) {
            if (!holdSpeedActive && !yieldedToPager && isPagerScrolling()) {
                yieldedToPager = true
            }

            val nowMs = SystemClock.uptimeMillis()
            val canStartHold = !holdSpeedActive && activeEdge == null && !pinchExiting && !yieldedToPager && inSafeBand
            val remaining = holdDeadlineMs - nowMs

            if (canStartHold && remaining <= 0L) {
                tryStartHold(currentEvent.changes.firstOrNull()?.position?.x ?: startX)
            }

            val event = if (canStartHold && remaining > 0L) {
                withTimeoutOrNull(remaining) { awaitPointerEvent(PointerEventPass.Initial) }
            } else {
                awaitPointerEvent(PointerEventPass.Initial)
            }

            if (event == null) {
                if (currentEvent.changes.count { it.pressed } == 1) {
                    if (!yieldedToPager) {
                        tryStartHold(currentEvent.changes.firstOrNull()?.position?.x ?: startX)
                    }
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
                onPinchExitProgress(((1f - zoom) / 0.28f).coerceIn(0f, 1f))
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
            totalTravelPx += hypot(delta.x, delta.y)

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
                if (isPagerScrolling()) {
                    yieldedToPager = true
                } else if (edgeCandidate != null && abs(dispY) >= edgeTriggerPx) {
                    val elapsedMs = (change.uptimeMillis - down.uptimeMillis).coerceAtLeast(1L)
                    val dpPerMs = (abs(dispY) / density) / elapsedMs
                    val isStrictlyVertical = abs(dispY) > abs(dispX) * minVerticalRatio
                    val isFastPortraitFlick = !isLandscape && dpPerMs > PORTRAIT_FLICK_DP_PER_MS
                    if (isStrictlyVertical && !isFastPortraitFlick) {
                        activeEdge = edgeCandidate
                        onEdgeAdjustStart(edgeCandidate)
                        val sensitivity = (size.height * 0.50f).coerceAtLeast(220f)
                        onEdgeAdjustDelta(edgeCandidate, -dispY / sensitivity)
                        change.consume()
                    } else {
                        yieldedToPager = true
                    }
                } else if (abs(dispY) >= holdMoveLimitPx || abs(dispX) >= holdMoveLimitPx || totalTravelPx >= holdTravelLimitPx) {
                    yieldedToPager = true
                } else if (inSafeBand && SystemClock.uptimeMillis() >= holdDeadlineMs) {
                    if (tryStartHold(change.position.x)) change.consume()
                }
            }
        }

        if (pinchExiting) { onPinchExitCommit(zoom < 0.80f); onGestureConsumedEnd() }
        if (holdSpeedActive) { onHoldSpeedEnd(); onGestureConsumedEnd() }
        if (activeEdge != null) { onEdgeAdjustEnd(); onGestureConsumedEnd() }
    }
}
