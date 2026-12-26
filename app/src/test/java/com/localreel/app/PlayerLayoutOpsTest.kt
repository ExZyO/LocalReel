package com.localreel.app

import com.localreel.app.feature.player.PlayerActionId
import com.localreel.app.feature.player.PlayerControlStyle
import com.localreel.app.feature.player.PlayerLayoutConfig
import com.localreel.app.feature.player.PlayerLayoutOps
import com.localreel.app.feature.player.PlayerZone
import com.localreel.app.feature.player.holdSpeedIndexFor
import com.localreel.app.feature.player.shouldKeepHorizontalExitAlive
import com.localreel.app.feature.player.shouldTriggerHorizontalExit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLayoutOpsTest {

    @Test
    fun reordersMovesBetweenZonesAndHidesCleanly() {
        var layout = PlayerLayoutOps.defaultPortrait()
        val origTop = layout.buttonsIn(PlayerZone.TOP_RIGHT)
        assertEquals(PlayerActionId.DECODER, origTop.first())

        // Move DECODER right by 1 slot
        layout = PlayerLayoutOps.moveWithinZone(layout, PlayerZone.TOP_RIGHT, PlayerActionId.DECODER, 1)
        assertEquals(PlayerActionId.DECODER, layout.buttonsIn(PlayerZone.TOP_RIGHT)[1])

        // Promote EQ_DSP from QUICK_ROW to TOP_RIGHT
        layout = PlayerLayoutOps.moveToZone(layout, PlayerActionId.EQ_DSP, PlayerZone.TOP_RIGHT)
        assertTrue(PlayerActionId.EQ_DSP in layout.buttonsIn(PlayerZone.TOP_RIGHT))
        assertFalse(PlayerActionId.EQ_DSP in layout.buttonsIn(PlayerZone.QUICK_ROW))

        // Hide EQ_DSP and verify it appears in unusedActions
        layout = PlayerLayoutOps.hideAction(layout, PlayerActionId.EQ_DSP)
        assertTrue(PlayerActionId.EQ_DSP in PlayerLayoutOps.unusedActions(layout))

        // Add it back into BOTTOM_LEFT
        layout = PlayerLayoutOps.addAction(layout, PlayerActionId.EQ_DSP, PlayerZone.BOTTOM_LEFT)
        assertTrue(PlayerActionId.EQ_DSP in layout.buttonsIn(PlayerZone.BOTTOM_LEFT))
        assertFalse(PlayerActionId.EQ_DSP in PlayerLayoutOps.unusedActions(layout))
    }

    @Test
    fun serializesAndRestoresLayoutAndStyleJson() {
        val modified = PlayerLayoutConfig(
            portrait = PlayerLayoutOps.moveToZone(PlayerLayoutOps.defaultPortrait(), PlayerActionId.LOOP, PlayerZone.TOP_RIGHT),
            landscape = PlayerLayoutOps.hideAction(PlayerLayoutOps.defaultLandscape(), PlayerActionId.MIRROR)
        )
        val raw = PlayerLayoutOps.encodeLayoutJson(modified)
        val restored = PlayerLayoutOps.decodeLayoutJson(raw)
        assertNotNull(restored)
        assertTrue(PlayerActionId.LOOP in restored?.portrait?.buttonsIn(PlayerZone.TOP_RIGHT).orEmpty())
        assertTrue(PlayerActionId.MIRROR in PlayerLayoutOps.unusedActions(restored?.landscape ?: PlayerLayoutOps.defaultLandscape()))

        val style = PlayerControlStyle(cornerRadiusDp = 18f, showBackground = true, backgroundOpacity = 0.65f, showBorder = true, borderOpacity = 0.5f, buttonScale = 1.1f)
        val styleRestored = PlayerLayoutOps.decodeStyleJson(PlayerLayoutOps.encodeStyleJson(style))
        assertEquals(style, styleRestored)
    }

    @Test
    fun gestureHelpersHonorCustomHoldSpeedAndExitMode() {
        assertEquals(3, holdSpeedIndexFor(1.5f))
        assertEquals(4, holdSpeedIndexFor(2.0f))
        assertEquals(6, holdSpeedIndexFor(3.0f))
        assertTrue(shouldKeepHorizontalExitAlive(12f, 2f, inSafeBand = true))
        assertFalse(shouldKeepHorizontalExitAlive(-12f, 2f, inSafeBand = true))
        assertTrue(shouldTriggerHorizontalExit(40f, 2f, triggerPx = 30f, inSafeBand = true))
        assertFalse(shouldTriggerHorizontalExit(-40f, 2f, triggerPx = 30f, inSafeBand = true))
    }
}
