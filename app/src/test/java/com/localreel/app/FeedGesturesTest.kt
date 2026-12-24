package com.localreel.app

import com.localreel.app.feature.player.shouldKeepHorizontalExitAlive
import com.localreel.app.feature.player.shouldTriggerHorizontalExit
import com.localreel.app.feature.player.shouldYieldToPager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedGesturesTest {

    // Mirrors production thresholds: exit engages at 12dp, yield/hold limit at 8dp.
    private val triggerPx = 36f
    private val holdMoveLimitPx = 24f
    private val holdTravelLimitPx = holdMoveLimitPx * 1.4f

    @Test
    fun slowRightwardSwipeStaysAliveUntilExitEngages() {
        // Regression: the 8dp yield rule used to kill the gesture before the
        // 12dp exit trigger, so only fast flicks ever exited the player.
        var dispX = 6f
        while (dispX < triggerPx) {
            assertTrue(
                "exit must stay alive at dispX=$dispX",
                shouldKeepHorizontalExitAlive(dispX, dispY = 2f, inSafeBand = true)
            )
            assertFalse(shouldTriggerHorizontalExit(dispX, dispY = 2f, triggerPx, inSafeBand = true))
            dispX += 6f
        }
        assertTrue(shouldTriggerHorizontalExit(dispX, dispY = 2f, triggerPx, inSafeBand = true))
    }

    @Test
    fun verticalScrollNeverEngagesOrKeepsExit() {
        assertFalse(shouldKeepHorizontalExitAlive(dispX = 4f, dispY = 60f, inSafeBand = true))
        assertFalse(shouldTriggerHorizontalExit(dispX = 4f, dispY = 60f, triggerPx, inSafeBand = true))
        assertTrue(shouldYieldToPager(4f, 60f, 60f, holdMoveLimitPx, holdTravelLimitPx))
    }

    @Test
    fun steepDiagonalYieldsInsteadOfExiting() {
        // Mostly-vertical diagonal: scrolling the feed must win.
        assertFalse(shouldKeepHorizontalExitAlive(dispX = 30f, dispY = 40f, inSafeBand = true))
        assertFalse(shouldTriggerHorizontalExit(dispX = 40f, dispY = 40f, triggerPx, inSafeBand = true))
    }

    @Test
    fun leftwardSwipeDoesNotExit() {
        assertFalse(shouldKeepHorizontalExitAlive(dispX = -50f, dispY = 0f, inSafeBand = true))
        assertFalse(shouldTriggerHorizontalExit(dispX = -50f, dispY = 0f, triggerPx, inSafeBand = true))
    }

    @Test
    fun exitOnlyInsideSafeBand() {
        // Swipes starting over the top/bottom controls must not exit.
        assertFalse(shouldKeepHorizontalExitAlive(dispX = 20f, dispY = 0f, inSafeBand = false))
        assertFalse(shouldTriggerHorizontalExit(dispX = 60f, dispY = 0f, triggerPx, inSafeBand = false))
    }

    @Test
    fun smallMovementDoesNotYield() {
        assertFalse(shouldYieldToPager(4f, 4f, 6f, holdMoveLimitPx, holdTravelLimitPx))
    }
}
