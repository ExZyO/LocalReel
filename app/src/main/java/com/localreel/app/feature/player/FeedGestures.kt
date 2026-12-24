package com.localreel.app.feature.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import kotlin.math.abs

enum class EdgeAdjustKind { BRIGHTNESS, VOLUME }

suspend fun PointerInputScope.detectFeedGestures(
    edgeGesturesEnabled: Boolean,
    onSetHidden: (Boolean) -> Unit,
    onToggleHidden: () -> Unit,
    onEdgeAdjustStart: (EdgeAdjustKind) -> Unit,
    onEdgeAdjustDelta: (EdgeAdjustKind, Float) -> Unit,
    onEdgeAdjustEnd: () -> Unit
) {
    val swipeThresholdPx = 72.dp.toPx()
    val edgeZonePx = 42.dp.toPx()
    val topExcludePx = 76.dp.toPx()
    val bottomExcludePx = 116.dp.toPx()
    val edgeSlopPx = 18.dp.toPx()

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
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
        var dx = 0f
        var dy = 0f
        var multiTouchUsed = false
        var uiActionFired = false
        var activeEdge: EdgeAdjustKind? = null

        do {
            val event = awaitPointerEvent()
            val pressedCount = event.changes.count { it.pressed }

            if (uiActionFired) {
                event.changes.forEach { it.consume() }
                continue
            }

            if (pressedCount >= 2 && activeEdge == null) {
                multiTouchUsed = true
                zoom *= event.calculateZoom()
                if (zoom > 1.15f) { onSetHidden(true); uiActionFired = true }
                else if (zoom < 0.85f) { onSetHidden(false); uiActionFired = true }
                if (uiActionFired || abs(zoom - 1f) > 0.05f) event.changes.forEach { it.consume() }
            } else if (!multiTouchUsed && pressedCount == 1) {
                val change = event.changes.first()
                val delta = change.positionChange()
                dx += delta.x
                dy += delta.y

                if (activeEdge != null) {
                    val sensitivity = (size.height * 0.55f).coerceAtLeast(240f)
                    onEdgeAdjustDelta(activeEdge, -delta.y / sensitivity)
                    change.consume()
                } else if (!change.isConsumed) {
                    if (edgeCandidate != null && abs(dy) > edgeSlopPx && abs(dy) > abs(dx) * 1.4f) {
                        activeEdge = edgeCandidate
                        onEdgeAdjustStart(edgeCandidate)
                        val sensitivity = (size.height * 0.55f).coerceAtLeast(240f)
                        onEdgeAdjustDelta(edgeCandidate, -delta.y / sensitivity)
                        change.consume()
                    } else if (inVerticalSafeBand && abs(dx) > swipeThresholdPx && abs(dx) > abs(dy) * 2.0f) {
                        onToggleHidden()
                        uiActionFired = true
                        change.consume()
                    }
                }
            }
        } while (event.changes.any { it.pressed })

        if (activeEdge != null) onEdgeAdjustEnd()
    }
}
