package com.localreel.app

import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.model.SortOption
import com.localreel.app.feature.player.FeedModal
import com.localreel.app.feature.player.PlayerViewModel
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerViewModelTest {

    @Test
    fun abRepeatCyclesCleanlyAndRejectsInvalidB() {
        val vm = PlayerViewModel()
        assertNull(vm.state.value.abLabel)

        vm.cycleAbRepeat(10_000L)
        assertEquals(10_000L, vm.state.value.abPointA)
        assertEquals("Set B", vm.state.value.abLabel)

        // Setting B before A resets A
        vm.cycleAbRepeat(5_000L)
        assertNull(vm.state.value.abPointA)
        assertNull(vm.state.value.abPointB)

        // Valid A -> B -> Clear cycle
        vm.cycleAbRepeat(10_000L)
        vm.cycleAbRepeat(25_000L)
        assertEquals("A-B ON", vm.state.value.abLabel)

        vm.cycleAbRepeat(26_000L)
        assertNull(vm.state.value.abPointA)
        assertNull(vm.state.value.abPointB)
    }

    @Test
    fun bindSessionAndResetForNewClipPreserveUiHidden() {
        val vm = PlayerViewModel()
        vm.update { it.copy(uiHidden = true, playbackSpeed = 1.5f, holdSpeed = 2.0f, activeModal = FeedModal.EQ) }
        assertEquals(2.0f, vm.state.value.effectiveSpeed, 0.001f)

        vm.resetForNewClip()
        assertNull(vm.state.value.holdSpeed)
        assertEquals(1.5f, vm.state.value.effectiveSpeed, 0.001f)
        assertFalse(vm.state.value.isPaused)

        val req = FeedLaunchRequest(persistentListOf(), 0, null, SortOption.NAME, false, 42L)
        vm.bindSession(req)
        assertTrue("uiHidden persists across session bind", vm.state.value.uiHidden)
        assertEquals(SortOption.NAME, vm.state.value.activeSort)

        vm.bumpPool()
        assertEquals(1, vm.state.value.poolEpoch)
        vm.dismissModals()
        assertEquals(FeedModal.NONE, vm.state.value.activeModal)
    }
}
