package com.localreel.app

import com.localreel.app.core.util.UpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManagerTest {

    @Test
    fun newerBaseVersionDetected() {
        assertTrue(UpdateManager.isNewerTag("v4.0.0-b40", "3.7.0-b39"))
        assertTrue(UpdateManager.isNewerTag("V4.0.0", "3.7.0-b39"))
        assertTrue(UpdateManager.isNewerTag("v4.0.0-b41", "4.0.0-b40"))
    }

    @Test
    fun sameVersionReturnsReinstallState() {
        assertEquals(0, UpdateManager.compareVersions("v4.0.0-b40", "4.0.0-b40"))
        assertEquals(0, UpdateManager.compareVersions("v4.0.0", "4.0.0"))
        assertTrue(UpdateManager.isSameVersion("v4.0.0-b40", "4.0.0-b40"))
        assertFalse(UpdateManager.isNewerTag("v4.0.0-b40", "4.0.0-b40"))
    }

    @Test
    fun olderRemoteIsNotNewer() {
        assertTrue(UpdateManager.compareVersions("v3.6.2-b25", "4.0.0-b40") < 0)
        assertFalse(UpdateManager.isNewerTag("v3.6.2-b25", "4.0.0-b40"))
        assertFalse(UpdateManager.isSameVersion("v3.6.2-b25", "4.0.0-b40"))
    }

    @Test
    fun cleanReleaseVsBuildTagIsAntisymmetric() {
        assertTrue(UpdateManager.compareVersions("v4.0.0", "4.0.0-b40") > 0)
        assertTrue(UpdateManager.compareVersions("v4.0.0-b40", "4.0.0") < 0)
        assertFalse(UpdateManager.isNewerTag("v4.0.0-b40", "4.0.0"))
        assertFalse(UpdateManager.isSameVersion("v4.0.0-b40", "4.0.0"))
    }
}
