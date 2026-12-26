package com.localreel.app

import com.localreel.app.core.util.BackupModule
import com.localreel.app.core.util.FullBackupManager
import com.localreel.app.core.util.ModularPrefsBackup
import com.localreel.app.feature.network.NetworkProtocol
import com.localreel.app.feature.network.NetworkServer
import com.localreel.app.feature.network.NetworkServerStore
import com.localreel.app.feature.player.HorizontalSwipeMode
import com.localreel.app.feature.player.PlayerBehaviorConfig
import com.localreel.app.feature.player.PlayerControlStyle
import com.localreel.app.feature.player.PlayerLayoutConfig
import com.localreel.app.feature.player.PlayerLayoutOps
import com.localreel.app.feature.player.StatusHudMode
import com.localreel.app.feature.player.StatusHudPosition
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModularBackupTest {

    @Test
    fun inspectsModularV5BackupAccuratelyIncludingNetworkPasswords() {
        val servers = listOf(
            NetworkServer(
                id = "tb01",
                name = "TorBox",
                protocol = NetworkProtocol.WEBDAV,
                host = "https://webdav.torbox.app",
                username = "user@example.com",
                password = "secret"
            )
        )
        val root = JSONObject()
            .put("app", "LocalReel")
            .put("version", FullBackupManager.BACKUP_VERSION)
            .put("playerLayout", JSONObject(PlayerLayoutOps.encodeLayoutJson(PlayerLayoutConfig())))
            .put("playerStyle", JSONObject(PlayerLayoutOps.encodeStyleJson(PlayerControlStyle(cornerRadiusDp = 14f, showBackground = true))))
            .put("playerBehavior", ModularPrefsBackup.encodeBehavior(PlayerBehaviorConfig(horizontalSwipeMode = HorizontalSwipeMode.EXIT, doubleTapSeekSec = 15, autoHideControlsSec = 5, statusHudMode = StatusHudMode.WHEN_HIDDEN, statusHudPosition = StatusHudPosition.TOP_LEFT)))
            .put("perTrackEq", JSONObject().put("/movies/a.mp4", "Vocal Clarity"))
            .put("networkServers", JSONArray(NetworkServerStore.toJson(servers)))

        val inspection = FullBackupManager.inspectBackup(root.toString())
        assertEquals(FullBackupManager.BACKUP_VERSION, inspection.version)
        assertTrue(BackupModule.PLAYER_LAYOUT in inspection.availableModules)
        assertTrue(BackupModule.PLAYER_STYLE in inspection.availableModules)
        assertTrue(BackupModule.PLAYER_GESTURES_HUD in inspection.availableModules)
        assertTrue(BackupModule.PER_TRACK_EQ in inspection.availableModules)
        assertTrue(BackupModule.NETWORK_SERVERS in inspection.availableModules)
        assertFalse(BackupModule.BOOKMARKS in inspection.availableModules)
        assertTrue(inspection.hasNetworkPasswords)
        assertTrue(inspection.moduleDetails[BackupModule.NETWORK_SERVERS].orEmpty().contains("1 WebDAV / SMB"))
    }

    @Test
    fun detectsPasswordFreeNetworkBackupAndRoundTripsBehaviorConfig() {
        val servers = listOf(
            NetworkServer(name = "TorBox", protocol = NetworkProtocol.WEBDAV, host = "https://webdav.torbox.app", username = "me", password = "")
        )
        val root = JSONObject()
            .put("app", "LocalReel")
            .put("version", FullBackupManager.BACKUP_VERSION)
            .put("networkServers", JSONArray(NetworkServerStore.toJson(servers)))

        val inspection = FullBackupManager.inspectBackup(root.toString())
        assertTrue(BackupModule.NETWORK_SERVERS in inspection.availableModules)
        assertFalse(inspection.hasNetworkPasswords)

        val origBehavior = PlayerBehaviorConfig(
            horizontalSwipeMode = HorizontalSwipeMode.EXIT,
            doubleTapSeekSec = 30,
            holdSpeedDefault = 2.5f,
            holdSpeedStepDp = 22,
            autoHideControlsSec = 8,
            statusHudMode = StatusHudMode.ALWAYS,
            statusHudShowClock = true,
            statusHudShowBattery = false,
            statusHudPosition = StatusHudPosition.BOTTOM_LEFT
        )
        val decoded = ModularPrefsBackup.decodeBehavior(ModularPrefsBackup.encodeBehavior(origBehavior))
        assertEquals(origBehavior, decoded)
    }
}
