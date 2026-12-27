package com.localreel.app

import com.localreel.app.feature.player.HOLD_SPEED_STEPS
import com.localreel.app.feature.player.computeVelocityScrubDeltaMs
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
    fun velocityScrubIsPreciseWhenSlowAndCrossesWholeMovieWhenFast() {
        // Short 40s video: linear 1:1 regardless of speed
        assertEquals(20_000.0, computeVelocityScrubDeltaMs(500f, 1000f, 60f, 40_000L), 1.0)
        assertEquals(-10_000.0, computeVelocityScrubDeltaMs(-250f, 1000f, 400f, 40_000L), 1.0)

        // Long 2-hour movie (7,200s): slow drag (60 dp/s) over 5% width moves ONLY ~4.5 seconds!
        val twoHours = 7_200_000L
        val slowNudgeMs = computeVelocityScrubDeltaMs(50f, 1000f, 60f, twoHours)
        assertEquals(4_500.0, slowNudgeMs, 50.0)

        // Fast sweep (700 dp/s) over 70% width spans the entire 2-hour movie!
        val fastSweepMs = computeVelocityScrubDeltaMs(700f, 1000f, 700f, twoHours)
        assertTrue("fast sweep should cross entire 2h movie", fastSweepMs >= twoHours.toDouble())
    }
}
