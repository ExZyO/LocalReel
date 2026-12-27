package com.localreel.app

import com.localreel.app.feature.player.HOLD_SPEED_STEPS
import com.localreel.app.feature.player.computeHorizontalScrubDeltaMs
import com.localreel.app.feature.player.shouldKeepHorizontalScrubAlive
import com.localreel.app.feature.player.shouldTriggerHorizontalScrub
import com.localreel.app.feature.player.shouldYieldToPager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedGesturesTest {

    // Mirrors production thresholds: scrub engages at 10dp, yield/hold limit at 8dp.
    private val triggerPx = 30f
    private val holdMoveLimitPx = 24f
    private val holdTravelLimitPx = holdMoveLimitPx * 1.4f

    @Test
    fun slowRightwardSwipeStaysAliveUntilScrubEngages() {
        var dispX = 6f
        while (dispX < triggerPx) {
            assertTrue(
                "rightward scrub must stay alive at dispX=$dispX",
                shouldKeepHorizontalScrubAlive(dispX, dispY = 2f, inSafeBand = true)
            )
            assertFalse(shouldTriggerHorizontalScrub(dispX, dispY = 2f, triggerPx, inSafeBand = true))
            dispX += 6f
        }
        assertTrue(shouldTriggerHorizontalScrub(dispX, dispY = 2f, triggerPx, inSafeBand = true))
    }

    @Test
    fun slowLeftwardSwipeAlsoEngagesScrub() {
        var dispX = -6f
        while (dispX > -triggerPx) {
            assertTrue(
                "leftward scrub must stay alive at dispX=$dispX",
                shouldKeepHorizontalScrubAlive(dispX, dispY = 2f, inSafeBand = true)
            )
            assertFalse(shouldTriggerHorizontalScrub(dispX, dispY = 2f, triggerPx, inSafeBand = true))
            dispX -= 6f
        }
        assertTrue(shouldTriggerHorizontalScrub(dispX, dispY = 2f, triggerPx, inSafeBand = true))
    }

    @Test
    fun horizontalMovementCancelsHoldBeforeScrubTrigger() {
        // Dragging horizontally past the hold movement limit must prevent 2x hold speed from triggering.
        assertTrue(shouldYieldToPager(dispX = 26f, dispY = 0f, totalTravelPx = 26f, holdMoveLimitPx, holdTravelLimitPx))
        assertTrue(shouldYieldToPager(dispX = -26f, dispY = 0f, totalTravelPx = 26f, holdMoveLimitPx, holdTravelLimitPx))
    }

    @Test
    fun verticalScrollNeverEngagesOrKeepsScrub() {
        assertFalse(shouldKeepHorizontalScrubAlive(dispX = 4f, dispY = 60f, inSafeBand = true))
        assertFalse(shouldTriggerHorizontalScrub(dispX = 4f, dispY = 60f, triggerPx, inSafeBand = true))
        assertTrue(shouldYieldToPager(4f, 60f, 60f, holdMoveLimitPx, holdTravelLimitPx))
    }

    @Test
    fun steepDiagonalYieldsInsteadOfScrubbing() {
        // Mostly-vertical diagonal: scrolling the feed must win.
        assertFalse(shouldKeepHorizontalScrubAlive(dispX = 30f, dispY = 40f, inSafeBand = true))
        assertFalse(shouldTriggerHorizontalScrub(dispX = 40f, dispY = 40f, triggerPx, inSafeBand = true))
    }

    @Test
    fun scrubOnlyInsideSafeBand() {
        // Swipes starting over the top/bottom controls must not trigger horizontal scrub.
        assertFalse(shouldKeepHorizontalScrubAlive(dispX = 20f, dispY = 0f, inSafeBand = false))
        assertFalse(shouldTriggerHorizontalScrub(dispX = 60f, dispY = 0f, triggerPx, inSafeBand = false))
        assertFalse(shouldTriggerHorizontalScrub(dispX = -60f, dispY = 0f, triggerPx, inSafeBand = false))
    }

    @Test
    fun smallMovementDoesNotCancelHold() {
        assertFalse(shouldYieldToPager(4f, 4f, 6f, holdMoveLimitPx, holdTravelLimitPx))
    }

    @Test
    fun holdSpeedStepsMatchMxRange() {
        assertEquals(0.25f, HOLD_SPEED_STEPS.first(), 0.001f)
        assertEquals(2.0f, HOLD_SPEED_STEPS[4], 0.001f)
        assertEquals(4.0f, HOLD_SPEED_STEPS.last(), 0.001f)
    }

    @Test
    fun horizontalScrubCoversShortAndLongVideosSmoothly() {
        // Short 40s video: linear 1:1 (50% drag = +20s)
        assertEquals(20_000L, computeHorizontalScrubDeltaMs(0.5f, 40_000L))
        assertEquals(-10_000L, computeHorizontalScrubDeltaMs(-0.25f, 40_000L))
        // Long 60-min video: fine precision on tiny drag, yet full sweep crosses entire movie
        val oneHour = 3_600_000L
        val smallDrag = computeHorizontalScrubDeltaMs(0.10f, oneHour)
        val fullSweep = computeHorizontalScrubDeltaMs(0.80f, oneHour)
        assertTrue("small drag should stay fine (< 5 min)", smallDrag in 60_000L..300_000L)
        assertTrue("80% sweep should span the entire movie", fullSweep >= oneHour)
    }
}
