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

val HOLD_SPEED_STEPS = floatArrayOf(0.25f, 0.5f, 1.0f, 1.5f, 2.0f, 2.5f, 3.0f, 4.0f)
private const val HOLD_ACTIVATION_MS = 300L
private const val PORTRAIT_FLICK_DP_PER_MS = 0.90f

internal fun holdSpeedIndexFor(defaultSpeed: Float): Int {
    var bestIdx = 4
    var bestDiff = Float.MAX_VALUE
    for (i in HOLD_SPEED_STEPS.indices) {
        val diff = abs(HOLD_SPEED_STEPS[i] - defaultSpeed)
        if (diff < bestDiff) { bestDiff = diff; bestIdx = i }
    }
    return bestIdx
}

/**
 * Velocity-sensitive incremental horizontal scrub delta (in Double ms for zero rounding drift):
 * - Slow finger drag (<= 110 dp/s): pinpoint precision (~90s per full screen width -> ~1s per 5dp)
 *   even on 2-hour movies; short clips (< 90s) remain 1:1 with clip duration.
 * - Fast finger sweep (110..650+ dp/s): smoothly ramps up to 1.45x full duration per screen width,
 *   letting a single brisk sweep cross an entire movie, then slowing down drops right back into 1s precision.
 */
internal fun computeVelocityScrubDeltaMs(
    deltaPx: Float,
    screenWidthPx: Float,
    speedDpPerSec: Float,
    durationMs: Long
): Double {
    if (durationMs <= 1L || deltaPx == 0f || screenWidthPx <= 0f) return 0.0
    val fracStep = deltaPx.toDouble() / screenWidthPx.toDouble()
    val baseSpanMs = minOf(durationMs.toDouble(), 90_000.0)
    if (durationMs <= 90_000L) return fracStep * baseSpanMs
    val t = ((speedDpPerSec - 110f) / 540f).coerceIn(0f, 1f).toDouble()
    val maxSpanMs = maxOf(baseSpanMs, durationMs.toDouble() * 1.45)
    val effectiveSpanMs = baseSpanMs + (maxSpanMs - baseSpanMs) * (t * t)
    return fracStep * effectiveSpanMs
}

/** True when movement is clearly horizontal-dominant (left or right scrub direction). */
internal fun isHorizontalDominant(dispX: Float, dispY: Float): Boolean =
    abs(dispX) > 0f && abs(dispX) > abs(dispY) * 1.2f

/** True when a horizontal swipe has travelled far enough to engage MX-style scrubbing. */
internal fun shouldTriggerHorizontalScrub(dispX: Float, dispY: Float, triggerPx: Float, inSafeBand: Boolean): Boolean =
    inSafeBand && abs(dispX) >= triggerPx && isHorizontalDominant(dispX, dispY)

/**
 * True while a horizontal-dominant swipe is still short of the scrub trigger.
 * Keeps the gesture alive instead of yielding to the vertical pager or triggering 2x hold.
 */
internal fun shouldKeepHorizontalScrubAlive(dispX: Float, dispY: Float, inSafeBand: Boolean): Boolean =
    inSafeBand && isHorizontalDominant(dispX, dispY)

/** True when rightward swipe-to-exit is enabled and crosses threshold. */
internal fun shouldTriggerHorizontalExit(dispX: Float, dispY: Float, triggerPx: Float, inSafeBand: Boolean): Boolean =
    inSafeBand && dispX >= triggerPx && dispX > abs(dispY) * 1.2f

internal fun shouldKeepHorizontalExitAlive(dispX: Float, dispY: Float, inSafeBand: Boolean): Boolean =
    inSafeBand && dispX > 0f && dispX > abs(dispY) * 1.2f

/** True when movement is large enough that the gesture should yield to the pager / cancel hold. */
internal fun shouldYieldToPager(dispX: Float, dispY: Float, totalTravelPx: Float, holdMoveLimitPx: Float, holdTravelLimitPx: Float): Boolean =
    abs(dispY) >= holdMoveLimitPx || abs(dispX) >= holdMoveLimitPx || totalTravelPx >= holdTravelLimitPx

suspend fun PointerInputScope.detectFeedGestures(
    edgeGesturesEnabled: Boolean,
    isTouchLocked: Boolean,
    uiHidden: Boolean,
    horizontalSwipeMode: HorizontalSwipeMode,
    holdSpeedDefault: Float,
    holdSpeedStepDp: Int,
    isPagerScrolling: () -> Boolean,
    onExitDragProgress: (Float) -> Unit,
    onExitDragEnd: (Boolean) -> Unit,
    onHorizontalScrubStart: () -> Unit,
    onHorizontalScrubDelta: (deltaPx: Float, screenWidthPx: Float, speedDpPerSec: Float) -> Unit,
    onHorizontalScrubEnd: (Boolean) -> Unit,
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
    val horizTriggerPx = maxOf(10.dp.toPx(), touchSlop * 0.85f)
    val holdMoveLimitPx = minOf(8.dp.toPx(), touchSlop * 0.72f).coerceAtLeast(5f)
    val holdTravelLimitPx = holdMoveLimitPx * 1.4f
    val speedStepPx = holdSpeedStepDp.coerceIn(18, 56).dp.toPx()
    val defaultHoldIdx = holdSpeedIndexFor(holdSpeedDefault)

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

        var zoom = 1f; var pinchExiting = false; var horizExiting = false; var exitProg = 0f; var exitLastVelX = 0f
        var horizScrubbing = false; var lastScrubUptimeMs = down.uptimeMillis; var smoothedScrubSpeed = 0f
        var activeEdge: EdgeAdjustKind? = null; var holdSpeedActive = false; var holdSpeedIndex = defaultHoldIdx
        var holdOriginX = startX; var totalTravelPx = 0f; var lastDispX = 0f; var lastDispY = 0f
        var yieldedToPager = isPagerScrolling()
        val holdDeadlineMs = SystemClock.uptimeMillis() + HOLD_ACTIVATION_MS

        fun tryStartHold(originX: Float): Boolean {
            if (shouldYieldToPager(lastDispX, lastDispY, totalTravelPx, holdMoveLimitPx, holdTravelLimitPx)) return false
            if (isPagerScrolling()) { yieldedToPager = true; return false }
            holdSpeedActive = true; holdSpeedIndex = defaultHoldIdx; holdOriginX = originX
            onHoldSpeedStart(HOLD_SPEED_STEPS[holdSpeedIndex]); return true
        }

        var completedNaturally = false
        try {
            while (true) {
                if (!holdSpeedActive && !horizScrubbing && !horizExiting && !pinchExiting && !yieldedToPager && isPagerScrolling()) yieldedToPager = true
                val stillEnoughForHold = !shouldYieldToPager(lastDispX, lastDispY, totalTravelPx, holdMoveLimitPx, holdTravelLimitPx)
                val canStartHold = !holdSpeedActive && activeEdge == null && !pinchExiting && !horizScrubbing && !horizExiting && !yieldedToPager && inSafeBand && stillEnoughForHold
                val remaining = holdDeadlineMs - SystemClock.uptimeMillis()
                if (canStartHold && remaining <= 0L) tryStartHold(currentEvent.changes.firstOrNull { it.id == down.id }?.position?.x ?: startX)

                val event = if (canStartHold && remaining > 0L) withTimeoutOrNull(remaining) { awaitPointerEvent(PointerEventPass.Initial) }
                else awaitPointerEvent(PointerEventPass.Initial)

                if (event == null) {
                    if (currentEvent.changes.count { it.pressed } == 1) {
                        if (!yieldedToPager && !horizScrubbing && !horizExiting) tryStartHold(currentEvent.changes.firstOrNull { it.id == down.id }?.position?.x ?: startX)
                        continue
                    } else break
                }

                val pressedCount = event.changes.count { it.pressed }
                if (pressedCount == 0) {
                    if (holdSpeedActive || activeEdge != null || pinchExiting || horizScrubbing || horizExiting) event.changes.forEach { it.consume() }
                    break
                }

                if (pressedCount >= 2 && activeEdge == null && !holdSpeedActive && !horizScrubbing && !horizExiting) {
                    pinchExiting = true
                    zoom = (zoom * event.calculateZoom()).coerceIn(0.45f, 1.15f)
                    onExitDragProgress(((1f - zoom) / 0.28f).coerceIn(0f, 1f))
                    event.changes.forEach { it.consume() }
                    continue
                }
                if (pinchExiting) { event.changes.forEach { it.consume() }; continue }

                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    if (holdSpeedActive || activeEdge != null || horizScrubbing || horizExiting) change.consume()
                    break
                }
                val dispX = change.position.x - startX; val dispY = change.position.y - startY
                lastDispX = dispX; lastDispY = dispY
                val delta = change.positionChange(); totalTravelPx += hypot(delta.x, delta.y)

                if (horizScrubbing) {
                    change.consume()
                    val dtMs = (change.uptimeMillis - lastScrubUptimeMs).coerceIn(4L, 120L)
                    lastScrubUptimeMs = change.uptimeMillis
                    val instantSpeed = (abs(delta.x) / density.coerceAtLeast(1f)) / (dtMs / 1000f)
                    smoothedScrubSpeed = smoothedScrubSpeed * 0.65f + instantSpeed * 0.35f
                    if (delta.x != 0f) onHorizontalScrubDelta(delta.x, size.width.coerceAtLeast(1).toFloat(), smoothedScrubSpeed)
                    continue
                }
                if (horizExiting) {
                    change.consume()
                    exitLastVelX = delta.x
                    exitProg = (dispX / (size.width * 0.42f).coerceAtLeast(160f)).coerceIn(0f, 1f)
                    onExitDragProgress(exitProg)
                    continue
                }
                if (holdSpeedActive) {
                    change.consume()
                    val nextIdx = (defaultHoldIdx + ((change.position.x - holdOriginX) / speedStepPx).toInt()).coerceIn(0, HOLD_SPEED_STEPS.lastIndex)
                    if (nextIdx != holdSpeedIndex) { holdSpeedIndex = nextIdx; onHoldSpeedChange(HOLD_SPEED_STEPS[nextIdx]) }
                    continue
                }
                if (activeEdge != null) {
                    onEdgeAdjustDelta(activeEdge, -delta.y / (size.height * 0.50f).coerceAtLeast(220f)); change.consume(); continue
                }

                if (!yieldedToPager) {
                    if (isPagerScrolling()) {
                        yieldedToPager = true
                    } else if (horizontalSwipeMode == HorizontalSwipeMode.SCRUB && shouldTriggerHorizontalScrub(dispX, dispY, horizTriggerPx, inSafeBand)) {
                        horizScrubbing = true; lastScrubUptimeMs = change.uptimeMillis; smoothedScrubSpeed = 0f; onHorizontalScrubStart(); change.consume()
                    } else if (horizontalSwipeMode == HorizontalSwipeMode.SCRUB && shouldKeepHorizontalScrubAlive(dispX, dispY, inSafeBand)) {
                        // Keep alive until scrub threshold is crossed (do not yield or trigger 2x hold).
                    } else if (horizontalSwipeMode == HorizontalSwipeMode.EXIT && shouldTriggerHorizontalExit(dispX, dispY, horizTriggerPx, inSafeBand)) {
                        horizExiting = true; exitProg = (dispX / (size.width * 0.42f).coerceAtLeast(160f)).coerceIn(0f, 1f); onExitDragProgress(exitProg); change.consume()
                    } else if (horizontalSwipeMode == HorizontalSwipeMode.EXIT && shouldKeepHorizontalExitAlive(dispX, dispY, inSafeBand)) {
                        // Keep alive until swipe-to-exit threshold is crossed.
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
            if (horizExiting) { onExitDragEnd(completedNaturally && (exitProg > 0.25f || exitLastVelX > 15f)); onGestureConsumedEnd() }
            if (horizScrubbing) { onHorizontalScrubEnd(completedNaturally); onGestureConsumedEnd() }
            if (holdSpeedActive) { onHoldSpeedEnd(); onGestureConsumedEnd() }
            if (activeEdge != null) { onEdgeAdjustEnd(); onGestureConsumedEnd() }
        }
    }
}
