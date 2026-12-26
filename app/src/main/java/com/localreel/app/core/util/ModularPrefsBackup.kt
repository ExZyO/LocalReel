package com.localreel.app.core.util

import com.localreel.app.core.model.AspectMode
import com.localreel.app.core.model.BrowserViewMode
import com.localreel.app.core.model.LayoutMode
import com.localreel.app.core.model.SortOption
import com.localreel.app.data.prefs.AppPrefs
import com.localreel.app.data.prefs.PlayerCustomPrefs
import com.localreel.app.feature.player.HorizontalSwipeMode
import com.localreel.app.feature.player.PlayerBehaviorConfig
import com.localreel.app.feature.player.PlayerLayoutOps
import com.localreel.app.feature.player.StatusHudMode
import com.localreel.app.feature.player.StatusHudPosition
import org.json.JSONArray
import org.json.JSONObject

/**
 * Modular serialization/deserialization of [AppPrefs] and [PlayerCustomPrefs] sections.
 * Keeps [AppPrefs] lean while letting users pick exact preference modules to back up or restore.
 */
internal object ModularPrefsBackup {

    fun writeSelectedPrefs(
        root: JSONObject,
        selection: BackupSelection,
        prefs: AppPrefs,
        customPrefs: PlayerCustomPrefs?
    ) {
        val fullPrefsJson by lazy { JSONObject(prefs.exportLocalReelBackupJson()) }

        if (BackupModule.LIBRARY_SETTINGS in selection.modules) {
            root.put("rootFolders", JSONArray(prefs.rootFolders.value.toList()))
            root.put("sortOption", prefs.sortOption.value.name)
            root.put("sortDescending", prefs.sortDescending.value)
            root.put("viewMode", prefs.viewMode.value.name)
            root.put("layoutMode", prefs.layoutMode.value.name)
            root.put("gridColumns", prefs.gridColumns.value)
            root.put("showFileExt", prefs.showFileExt.value)
            root.put("showDurationBadge", prefs.showDurationBadge.value)
            root.put("showHiddenFiles", prefs.showHiddenFiles.value)
            root.put("respectNomedia", prefs.respectNomedia.value)
            root.put("githubRepo", prefs.githubRepo.value)
        }

        if (BackupModule.PLAYBACK_SETTINGS in selection.modules) {
            root.put("aspectMode", prefs.aspectMode.value.name)
            root.put("loopVideo", prefs.loopVideo.value)
            root.put("startFromBeginning", prefs.startFromBeginning.value)
            root.put("edgeGestures", prefs.edgeGestures.value)
            root.put("edgeLandscapeOnly", prefs.edgeLandscapeOnly.value)
            root.put("backgroundPlay", prefs.backgroundPlay.value)
            root.put("sponsorBlockEnabled", prefs.sponsorBlockEnabled.value)
            root.put("libassSubtitles", prefs.libassSubtitles.value)
            root.put("preferSoftwareDecoder", prefs.preferSoftwareDecoder.value)
            root.put("subtitleSizeSp", prefs.subtitleSizeSp.value)
            root.put("subtitleBox", prefs.subtitleBox.value)
        }

        if (customPrefs != null) {
            if (BackupModule.PLAYER_LAYOUT in selection.modules) {
                root.put("playerLayout", JSONObject(PlayerLayoutOps.encodeLayoutJson(customPrefs.layoutConfig.value)))
            }
            if (BackupModule.PLAYER_STYLE in selection.modules) {
                root.put("playerStyle", JSONObject(PlayerLayoutOps.encodeStyleJson(customPrefs.controlStyle.value)))
            }
            if (BackupModule.PLAYER_GESTURES_HUD in selection.modules) {
                root.put("playerBehavior", encodeBehavior(customPrefs.behavior.value))
            }
        }

        if (BackupModule.AUDIO_DSP_PROFILES in selection.modules) {
            root.put("perDeviceProfiles", prefs.perDeviceProfiles.value)
            fullPrefsJson.optJSONObject("activeDsp")?.let { root.put("activeDsp", it) }
            fullPrefsJson.optJSONObject("dspProfiles")?.let { root.put("dspProfiles", it) }
        }

        if (BackupModule.USER_EQ_PRESETS in selection.modules) {
            fullPrefsJson.optJSONArray("userPresets")?.let { root.put("userPresets", it) }
        }
    }

    fun restoreSelectedPrefs(
        root: JSONObject,
        selection: BackupSelection,
        prefs: AppPrefs,
        customPrefs: PlayerCustomPrefs?
    ): Int {
        if (BackupModule.LIBRARY_SETTINGS in selection.modules) {
            root.optJSONArray("rootFolders")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val r = arr.optString(i).trim()
                    if (r.isNotEmpty()) prefs.addRootFolder(r)
                }
            }
            root.optString("sortOption").takeIf { it.isNotBlank() }?.let { n -> SortOption.entries.firstOrNull { it.name == n }?.let(prefs::setSortOption) }
            if (root.has("sortDescending")) prefs.setSortDescending(root.getBoolean("sortDescending"))
            root.optString("viewMode").takeIf { it.isNotBlank() }?.let { n -> BrowserViewMode.entries.firstOrNull { it.name == n }?.let(prefs::setViewMode) }
            root.optString("layoutMode").takeIf { it.isNotBlank() }?.let { n -> LayoutMode.entries.firstOrNull { it.name == n }?.let(prefs::setLayoutMode) }
            if (root.has("gridColumns")) prefs.setGridColumns(root.getInt("gridColumns"))
            if (root.has("showFileExt")) prefs.setShowFileExt(root.getBoolean("showFileExt"))
            if (root.has("showDurationBadge")) prefs.setShowDurationBadge(root.getBoolean("showDurationBadge"))
            if (root.has("showHiddenFiles")) prefs.setShowHiddenFiles(root.getBoolean("showHiddenFiles"))
            if (root.has("respectNomedia")) prefs.setRespectNomedia(root.getBoolean("respectNomedia"))
            root.optString("githubRepo").takeIf { it.isNotBlank() }?.let(prefs::setGithubRepo)
        }

        if (BackupModule.PLAYBACK_SETTINGS in selection.modules) {
            root.optString("aspectMode").takeIf { it.isNotBlank() }?.let { n -> AspectMode.entries.firstOrNull { it.name == n }?.let(prefs::setAspectMode) }
            if (root.has("loopVideo")) prefs.setLoopVideo(root.getBoolean("loopVideo"))
            if (root.has("startFromBeginning")) prefs.setStartFromBeginning(root.getBoolean("startFromBeginning"))
            if (root.has("edgeGestures")) prefs.setEdgeGestures(root.getBoolean("edgeGestures"))
            if (root.has("edgeLandscapeOnly")) prefs.setEdgeLandscapeOnly(root.getBoolean("edgeLandscapeOnly"))
            if (root.has("backgroundPlay")) prefs.setBackgroundPlay(root.getBoolean("backgroundPlay"))
            if (root.has("sponsorBlockEnabled")) prefs.setSponsorBlockEnabled(root.getBoolean("sponsorBlockEnabled"))
            if (root.has("libassSubtitles")) prefs.setLibassSubtitles(root.getBoolean("libassSubtitles"))
            if (root.has("preferSoftwareDecoder")) prefs.setPreferSoftwareDecoder(root.getBoolean("preferSoftwareDecoder"))
            if (root.has("subtitleSizeSp")) prefs.setSubtitleSizeSp(root.getInt("subtitleSizeSp"))
            if (root.has("subtitleBox")) prefs.setSubtitleBox(root.getBoolean("subtitleBox"))
        }

        if (customPrefs != null) {
            if (BackupModule.PLAYER_LAYOUT in selection.modules) {
                root.optJSONObject("playerLayout")?.let { obj ->
                    PlayerLayoutOps.decodeLayoutJson(obj.toString())?.let(customPrefs::setLayoutConfig)
                }
            }
            if (BackupModule.PLAYER_STYLE in selection.modules) {
                root.optJSONObject("playerStyle")?.let { obj ->
                    PlayerLayoutOps.decodeStyleJson(obj.toString())?.let(customPrefs::setControlStyle)
                }
            }
            if (BackupModule.PLAYER_GESTURES_HUD in selection.modules) {
                root.optJSONObject("playerBehavior")?.let { obj ->
                    customPrefs.updateBehavior { decodeBehavior(obj) }
                }
            }
        }

        // Delegate DSP profiles & user presets via filtered JSON so AppPrefs applies them safely
        val dspFiltered = JSONObject()
        if (BackupModule.AUDIO_DSP_PROFILES in selection.modules) {
            if (root.has("perDeviceProfiles")) dspFiltered.put("perDeviceProfiles", root.getBoolean("perDeviceProfiles"))
            root.optJSONObject("dspProfiles")?.let { dspFiltered.put("dspProfiles", it) }
            root.optJSONObject("activeDsp")?.let { dspFiltered.put("activeDsp", it) }
        }
        if (BackupModule.USER_EQ_PRESETS in selection.modules) {
            root.optJSONArray("userPresets")?.let { dspFiltered.put("userPresets", it) }
        }
        return if (dspFiltered.length() > 0) prefs.importLocalReelBackupJson(dspFiltered.toString()) else 0
    }

    internal fun encodeBehavior(b: PlayerBehaviorConfig): JSONObject = JSONObject()
        .put("horizontalSwipeMode", b.horizontalSwipeMode.name)
        .put("doubleTapSeekSec", b.doubleTapSeekSec)
        .put("holdSpeedDefault", b.holdSpeedDefault.toDouble())
        .put("holdSpeedStepDp", b.holdSpeedStepDp)
        .put("autoHideControlsSec", b.autoHideControlsSec)
        .put("statusHudMode", b.statusHudMode.name)
        .put("statusHudShowClock", b.statusHudShowClock)
        .put("statusHudShowBattery", b.statusHudShowBattery)
        .put("statusHudPosition", b.statusHudPosition.name)

    internal fun decodeBehavior(o: JSONObject): PlayerBehaviorConfig = PlayerBehaviorConfig(
        horizontalSwipeMode = HorizontalSwipeMode.entries.firstOrNull { it.name == o.optString("horizontalSwipeMode") } ?: HorizontalSwipeMode.SCRUB,
        doubleTapSeekSec = o.optInt("doubleTapSeekSec", 10).coerceIn(5, 30),
        holdSpeedDefault = o.optDouble("holdSpeedDefault", 2.0).toFloat().coerceIn(1.5f, 3.0f),
        holdSpeedStepDp = o.optInt("holdSpeedStepDp", 32).coerceIn(18, 56),
        autoHideControlsSec = o.optInt("autoHideControlsSec", 0).coerceIn(0, 15),
        statusHudMode = StatusHudMode.entries.firstOrNull { it.name == o.optString("statusHudMode") } ?: StatusHudMode.OFF,
        statusHudShowClock = o.optBoolean("statusHudShowClock", true),
        statusHudShowBattery = o.optBoolean("statusHudShowBattery", true),
        statusHudPosition = StatusHudPosition.entries.firstOrNull { it.name == o.optString("statusHudPosition") } ?: StatusHudPosition.TOP_RIGHT
    )
}
