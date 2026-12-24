package com.localreel.app.feature.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * TikTok-style Clear Display gestures:
 * - Two-finger spread (zoom > 1.15x) hides UI; two-finger pinch (zoom < 0.85x) unhides UI.
 * - Deliberate one-handed horizontal swipe toggles UI without interfering with vertical paging.
 */
suspend fun PointerInputScope.detectUiVisibilityGestures(
    onSetHidden: (Boolean) -> Unit,
    onToggleHidden: () -> Unit
) {
    val swipeThresholdPx = 72.dp.toPx()
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var zoom = 1f
        var dx = 0f
        var dy = 0f
        var multiTouchUsed = false
        var actionFired = false

        do {
            val event = awaitPointerEvent()
            if (actionFired) {
                event.changes.forEach { it.consume() }
                continue
            }

            val pressedCount = event.changes.count { it.pressed }
            if (pressedCount >= 2) {
                multiTouchUsed = true
                zoom *= event.calculateZoom()
                if (zoom > 1.15f) {
                    onSetHidden(true)
                    actionFired = true
                } else if (zoom < 0.85f) {
                    onSetHidden(false)
                    actionFired = true
                }
                if (actionFired || abs(zoom - 1f) > 0.05f) {
                    event.changes.forEach { it.consume() }
                }
            } else if (!multiTouchUsed && pressedCount == 1) {
                val change = event.changes.first()
                if (!change.isConsumed) {
                    val delta = change.positionChange()
                    dx += delta.x
                    dy += delta.y
                    if (abs(dx) > swipeThresholdPx && abs(dx) > abs(dy) * 2.0f) {
                        onToggleHidden()
                        actionFired = true
                        change.consume()
                    }
                }
            }
        } while (event.changes.any { it.pressed })
    }
}
