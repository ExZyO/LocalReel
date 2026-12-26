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

/** True when movement is clearly rightward-dominant (horizontal exit direction). */
internal fun isRightwardDominant(dispX: Float, dispY: Float): Boolean =
    dispX > 0f && dispX > abs(dispY) * 1.2f

/** True when a rightward swipe has travelled far enough to engage the exit drag. */
internal fun shouldTriggerHorizontalExit(dispX: Float, dispY: Float, triggerPx: Float, inSafeBand: Boolean): Boolean =
    inSafeBand && dispX >= triggerPx && isRightwardDominant(dispX, dispY)

/**
 * True while a rightward-dominant swipe is still short of the exit trigger.
 * The gesture must stay alive here instead of yielding to the vertical pager,
 * otherwise a normal-speed swipe is killed before it can engage the exit.
 * Vertical-dominant movement returns false, so feed scrolling is untouched.
 */
internal fun shouldKeepHorizontalExitAlive(dispX: Float, dispY: Float, inSafeBand: Boolean): Boolean =
    inSafeBand && isRightwardDominant(dispX, dispY)

/** True when movement is large enough that the gesture should yield to the pager / cancel hold. */
internal fun shouldYieldToPager(dispX: Float, dispY: Float, totalTravelPx: Float, holdMoveLimitPx: Float, holdTravelLimitPx: Float): Boolean =
    abs(dispY) >= holdMoveLimitPx || abs(dispX) >= holdMoveLimitPx || totalTravelPx >= holdTravelLimitPx

suspend fun PointerInputScope.detectFeedGestures(
    edgeGesturesEnabled: Boolean,
    isTouchLocked: Boolean,
    uiHidden: Boolean,
    isPagerScrolling: () -> Boolean,
    onExitDragProgress: (Float) -> Unit,
    onExitDragEnd: (Boolean) -> Unit,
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
    val horizExitTriggerPx = maxOf(12.dp.toPx(), touchSlop * 0.95f)
    val holdMoveLimitPx = minOf(8.dp.toPx(), touchSlop * 0.72f).coerceAtLeast(5f)
    val holdTravelLimitPx = holdMoveLimitPx * 1.4f
    val speedStepPx = 32.dp.toPx()

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (isTouchLocked) return@awaitEachGesture

        val isLandscape = size.width > size.height
        val topExcludePx = if (uiHidden) 18.dp.toPx() else if (isLandscape) 48.dp.toPx() else 78.dp.toPx()
        val bottomExcludePx = if (uiHidden) 18.dp.toPx() else if (isLandscape) 64.dp.toPx() else 104.dp.toPx()
        val startX = down.position.x; val startY = down.position.y
        val inSafeBand = startY > topExcludePx && startY < (size.height - bottomExcludePx)
        val edgeWidthPx = if (isLandscape) minOf(size.width * 0.22f, 110.dp.toPx()).coerceAtLeast(64.dp.toPx()) else minOf(size.width * 0.18f, 72.dp.toPx()).coerceAtLeast(48.dp.toPx())
        val minVerticalRatio = if (isLandscape) 1.5f else 2.0f

        val edgeCandidate: EdgeAdjustKind? = if (edgeGesturesEnabled && inSafeBand) {
            when { startX <= edgeWidthPx -> EdgeAdjustKind.BRIGHTNESS; startX >= size.width - edgeWidthPx -> EdgeAdjustKind.VOLUME; else -> null }
        } else null

        var zoom = 1f; var pinchExiting = false; var horizExiting = false; var horizProgress = 0f; var lastHorizVel = 0f
        var activeEdge: EdgeAdjustKind? = null; var holdSpeedActive = false; var holdSpeedIndex = DEFAULT_HOLD_INDEX
        var holdOriginX = startX; var totalTravelPx = 0f; var yieldedToPager = isPagerScrolling()
        val holdDeadlineMs = SystemClock.uptimeMillis() + HOLD_ACTIVATION_MS

        fun tryStartHold(originX: Float): Boolean {
            if (totalTravelPx >= holdTravelLimitPx) return false
            if (isPagerScrolling()) { yieldedToPager = true; return false }
            holdSpeedActive = true; holdSpeedIndex = DEFAULT_HOLD_INDEX; holdOriginX = originX
            onHoldSpeedStart(HOLD_SPEED_STEPS[holdSpeedIndex]); return true
        }

        var completedNaturally = false
        try {
            while (true) {
                if (!holdSpeedActive && !horizExiting && !pinchExiting && !yieldedToPager && isPagerScrolling()) yieldedToPager = true
                val canStartHold = !holdSpeedActive && activeEdge == null && !pinchExiting && !horizExiting && !yieldedToPager && inSafeBand
                val remaining = holdDeadlineMs - SystemClock.uptimeMillis()
                if (canStartHold && remaining <= 0L) tryStartHold(currentEvent.changes.firstOrNull { it.id == down.id }?.position?.x ?: startX)

                val event = if (canStartHold && remaining > 0L) withTimeoutOrNull(remaining) { awaitPointerEvent(PointerEventPass.Initial) }
                else awaitPointerEvent(PointerEventPass.Initial)

                if (event == null) {
                    if (currentEvent.changes.count { it.pressed } == 1) {
                        if (!yieldedToPager) tryStartHold(currentEvent.changes.firstOrNull { it.id == down.id }?.position?.x ?: startX)
                        continue
                    } else break
                }

                val pressedCount = event.changes.count { it.pressed }
                if (pressedCount == 0) {
                    if (holdSpeedActive || activeEdge != null || pinchExiting || horizExiting) event.changes.forEach { it.consume() }
                    break
                }

                if (pressedCount >= 2 && activeEdge == null && !holdSpeedActive && !horizExiting) {
                    pinchExiting = true
                    zoom = (zoom * event.calculateZoom()).coerceIn(0.45f, 1.15f)
                    onExitDragProgress(((1f - zoom) / 0.28f).coerceIn(0f, 1f))
                    event.changes.forEach { it.consume() }
                    continue
                }
                if (pinchExiting) { event.changes.forEach { it.consume() }; continue }

                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    if (holdSpeedActive || activeEdge != null || horizExiting) change.consume()
                    break
                }
                val dispX = change.position.x - startX; val dispY = change.position.y - startY
                val delta = change.positionChange(); totalTravelPx += hypot(delta.x, delta.y)

                if (horizExiting) {
                    change.consume(); lastHorizVel = delta.x
                    horizProgress = (dispX / (size.width * 0.48f).coerceAtLeast(180f)).coerceIn(0f, 1f)
                    onExitDragProgress(horizProgress)
                    continue
                }
                if (holdSpeedActive) {
                    change.consume()
                    val nextIdx = (DEFAULT_HOLD_INDEX + ((change.position.x - holdOriginX) / speedStepPx).toInt()).coerceIn(0, HOLD_SPEED_STEPS.lastIndex)
                    if (nextIdx != holdSpeedIndex) { holdSpeedIndex = nextIdx; onHoldSpeedChange(HOLD_SPEED_STEPS[nextIdx]) }
                    continue
                }
                if (activeEdge != null) {
                    onEdgeAdjustDelta(activeEdge, -delta.y / (size.height * 0.50f).coerceAtLeast(220f)); change.consume(); continue
                }

                if (!yieldedToPager) {
                    if (isPagerScrolling()) {
                        yieldedToPager = true
                    } else if (shouldTriggerHorizontalExit(dispX, dispY, horizExitTriggerPx, inSafeBand)) {
                        horizExiting = true
                        horizProgress = (dispX / (size.width * 0.48f).coerceAtLeast(180f)).coerceIn(0f, 1f)
                        onExitDragProgress(horizProgress); change.consume()
                    } else if (shouldKeepHorizontalExitAlive(dispX, dispY, inSafeBand)) {
                        // Rightward-dominant: keep the horizontal exit gesture alive.
                        // Vertical-dominant movement still yields to the pager below.
                    } else if (edgeCandidate != null && abs(dispY) >= edgeTriggerPx) {
                        val elapsedMs = (change.uptimeMillis - down.uptimeMillis).coerceAtLeast(1L)
                        val dpPerMs = (abs(dispY) / density) / elapsedMs
                        if (abs(dispY) > abs(dispX) * minVerticalRatio && (isLandscape || dpPerMs <= PORTRAIT_FLICK_DP_PER_MS)) {
                            activeEdge = edgeCandidate; onEdgeAdjustStart(edgeCandidate)
                            onEdgeAdjustDelta(edgeCandidate, -dispY / (size.height * 0.50f).coerceAtLeast(220f)); change.consume()
                        } else yieldedToPager = true
                    } else if (shouldYieldToPager(dispX, dispY, totalTravelPx, holdMoveLimitPx, holdTravelLimitPx)) {
                        yieldedToPager = true
                    } else if (inSafeBand && SystemClock.uptimeMillis() >= holdDeadlineMs) {
                        if (tryStartHold(change.position.x)) change.consume()
                    }
                }
            }
            completedNaturally = true
        } finally {
            if (pinchExiting) { onExitDragEnd(completedNaturally && zoom < 0.80f); onGestureConsumedEnd() }
            if (horizExiting) { onExitDragEnd(completedNaturally && (horizProgress > 0.28f || lastHorizVel > 16f)); onGestureConsumedEnd() }
            if (holdSpeedActive) { onHoldSpeedEnd(); onGestureConsumedEnd() }
            if (activeEdge != null) { onEdgeAdjustEnd(); onGestureConsumedEnd() }
        }
    }
}
