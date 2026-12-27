package com.localreel.app.core.util

import com.localreel.app.data.db.BookmarkDao
import com.localreel.app.data.db.BookmarkEntity
import com.localreel.app.data.db.PlaybackRuleDao
import com.localreel.app.data.db.PlaybackRuleEntity
import com.localreel.app.data.db.PlaylistDao
import com.localreel.app.data.db.PlaylistEntity
import com.localreel.app.data.db.PlaylistEntryEntity
import com.localreel.app.data.db.VideoDao
import com.localreel.app.data.prefs.AppPrefs
import com.localreel.app.data.prefs.PlayerCustomPrefs
import com.localreel.app.feature.dsp.PerTrackEqStore
import com.localreel.app.feature.network.NetworkServerStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

object FullBackupManager {

    const val BACKUP_VERSION = 5

    fun inspectBackup(raw: String): BackupInspection {
        val root = JSONObject(raw)
        require(root.optString("app") == "LocalReel") { "Not a valid LocalReel backup file" }
        val available = LinkedHashSet<BackupModule>()
        val details = LinkedHashMap<BackupModule, String>()

        if (root.has("rootFolders") || root.has("sortOption") || root.has("layoutMode") || root.has("gridColumns")) {
            available += BackupModule.LIBRARY_SETTINGS
            val folders = root.optJSONArray("rootFolders")?.length() ?: 0
            details[BackupModule.LIBRARY_SETTINGS] = "$folders watched folder(s) & browser preferences"
        }
        if (root.has("loopVideo") || root.has("aspectMode") || root.has("subtitleSizeSp") || root.has("sponsorBlockEnabled")) {
            available += BackupModule.PLAYBACK_SETTINGS
            details[BackupModule.PLAYBACK_SETTINGS] = "Playback, decoder & subtitle defaults"
        }
        if (root.has("playerLayout")) {
            available += BackupModule.PLAYER_LAYOUT
            details[BackupModule.PLAYER_LAYOUT] = "Custom Portrait & Landscape button bars"
        }
        if (root.has("playerStyle")) {
            available += BackupModule.PLAYER_STYLE
            details[BackupModule.PLAYER_STYLE] = "Button shape, opacity, border & scale"
        }
        if (root.has("playerBehavior")) {
            available += BackupModule.PLAYER_GESTURES_HUD
            details[BackupModule.PLAYER_GESTURES_HUD] = "Swipe mode, skip time, hold speed, auto-hide & mini-HUD"
        }
        if (root.has("activeDsp") || root.has("dspProfiles")) {
            available += BackupModule.AUDIO_DSP_PROFILES
            val profCount = root.optJSONObject("dspProfiles")?.length() ?: 0
            details[BackupModule.AUDIO_DSP_PROFILES] = "$profCount saved device EQ profile(s)"
        }
        root.optJSONArray("userPresets")?.let { arr ->
            available += BackupModule.USER_EQ_PRESETS
            details[BackupModule.USER_EQ_PRESETS] = "${arr.length()} custom EQ preset(s)"
        }
        root.optJSONObject("perTrackEq")?.let { obj ->
            available += BackupModule.PER_TRACK_EQ
            details[BackupModule.PER_TRACK_EQ] = "${obj.length()} per-track EQ assignment(s)"
        }
        root.optJSONArray("videoStats")?.let { arr ->
            available += BackupModule.VIDEO_STATS
            details[BackupModule.VIDEO_STATS] = "${arr.length()} rated/watched video record(s)"
        }
        root.optJSONArray("bookmarks")?.let { arr ->
            available += BackupModule.BOOKMARKS
            details[BackupModule.BOOKMARKS] = "${arr.length()} saved bookmark(s)"
        }
        root.optJSONArray("playbackRules")?.let { arr ->
            available += BackupModule.PLAYBACK_RULES
            details[BackupModule.PLAYBACK_RULES] = "${arr.length()} playback rule(s)"
        }
        root.optJSONArray("playlists")?.let { arr ->
            available += BackupModule.PLAYLISTS
            details[BackupModule.PLAYLISTS] = "${arr.length()} custom playlist(s)"
        }
        var hasPasswords = false
        root.optJSONArray("networkServers")?.let { arr ->
            available += BackupModule.NETWORK_SERVERS
            for (i in 0 until arr.length()) {
                if (arr.optJSONObject(i)?.optString("password").orEmpty().isNotEmpty()) { hasPasswords = true; break }
            }
            details[BackupModule.NETWORK_SERVERS] = "${arr.length()} WebDAV / SMB server(s)" + if (hasPasswords) " (with passwords)" else " (no passwords)"
        }

        return BackupInspection(
            version = root.optInt("version", 4),
            availableModules = available,
            moduleDetails = details,
            hasNetworkPasswords = hasPasswords
        )
    }

    suspend fun inspectCurrentDevice(
        prefs: AppPrefs,
        videoDao: VideoDao,
        bookmarkDao: BookmarkDao,
        ruleDao: PlaybackRuleDao,
        playlistDao: PlaylistDao,
        trackEq: PerTrackEqStore?,
        networkServers: NetworkServerStore?
    ): Map<BackupModule, String> = withContext(Dispatchers.IO) {
        val statsCount = videoDao.getAllSnapshot().count { it.rating > 0 || it.playCount > 0 || it.lastPositionMs > 0L }
        val bmCount = bookmarkDao.getAllSnapshot().size
        val rulesCount = ruleDao.getAllSnapshot().size
        val plCount = playlistDao.getPlaylistsSnapshot().size
        val netCount = networkServers?.getAllSnapshot()?.size ?: 0
        val trackEqCount = trackEq?.getAllSnapshot()?.size ?: 0
        mapOf(
            BackupModule.LIBRARY_SETTINGS to "${prefs.rootFolders.value.size} watched folder(s) & browser prefs",
            BackupModule.PLAYBACK_SETTINGS to "Playback, decoder & subtitle defaults",
            BackupModule.PLAYER_LAYOUT to "Portrait & Landscape custom button bars",
            BackupModule.PLAYER_STYLE to "Button shape, opacity, border & scale",
            BackupModule.PLAYER_GESTURES_HUD to "Gestures, auto-hide & clock/battery HUD",
            BackupModule.AUDIO_DSP_PROFILES to "Active EQ & per-device DSP profiles",
            BackupModule.USER_EQ_PRESETS to "${prefs.userPresets.value.size} custom EQ preset(s)",
            BackupModule.PER_TRACK_EQ to "$trackEqCount per-track EQ assignment(s)",
            BackupModule.VIDEO_STATS to "$statsCount rated/watched video(s)",
            BackupModule.BOOKMARKS to "$bmCount saved bookmark(s)",
            BackupModule.PLAYBACK_RULES to "$rulesCount playback rule(s)",
            BackupModule.PLAYLISTS to "$plCount custom playlist(s)",
            BackupModule.NETWORK_SERVERS to "$netCount WebDAV / SMB server(s)"
        )
    }

    suspend fun exportFullBackupJson(
        prefs: AppPrefs,
        videoDao: VideoDao,
        bookmarkDao: BookmarkDao,
        ruleDao: PlaybackRuleDao,
        playlistDao: PlaylistDao,
        customPrefs: PlayerCustomPrefs? = null,
        trackEq: PerTrackEqStore? = null,
        networkServers: NetworkServerStore? = null,
        selection: BackupSelection = BackupSelection(),
        onBeforeVideoStatsRestore: (suspend () -> Unit)? = null
    ): String = withContext(Dispatchers.IO) {
        val root = JSONObject()
            .put("app", "LocalReel")
            .put("version", BACKUP_VERSION)
            .put("exportedAt", System.currentTimeMillis())

        ModularPrefsBackup.writeSelectedPrefs(root, selection, prefs, customPrefs)

        if (BackupModule.PER_TRACK_EQ in selection.modules && trackEq != null) {
            root.put("perTrackEq", JSONObject(PerTrackEqStore.toJson(trackEq.getAllSnapshot())))
        }
        if (BackupModule.VIDEO_STATS in selection.modules || BackupModule.LIBRARY_SETTINGS in selection.modules) {
            onBeforeVideoStatsRestore?.invoke()
        }
        if (BackupModule.VIDEO_STATS in selection.modules) {
            val statsArr = JSONArray()
            videoDao.getAllSnapshot().forEach { v ->
                if (v.rating > 0 || v.playCount > 0 || v.lastPositionMs > 0L) {
                    statsArr.put(JSONObject().put("path", v.path).put("rating", v.rating).put("playCount", v.playCount).put("lastPlayedAt", v.lastPlayedAt).put("lastPositionMs", v.lastPositionMs))
                }
            }
            root.put("videoStats", statsArr)
        }
        if (BackupModule.BOOKMARKS in selection.modules) {
            val bmArr = JSONArray()
            bookmarkDao.getAllSnapshot().forEach { b ->
                bmArr.put(JSONObject().put("videoPath", b.videoPath).put("videoName", b.videoName).put("positionMs", b.positionMs).put("note", b.note).put("createdAt", b.createdAt))
            }
            root.put("bookmarks", bmArr)
        }
        if (BackupModule.PLAYBACK_RULES in selection.modules) {
            val rulesArr = JSONArray()
            ruleDao.getAllSnapshot().forEach { r ->
                rulesArr.put(JSONObject().put("targetKey", r.targetKey).put("targetType", r.targetType).put("startFromBeginning", r.startFromBeginning).put("clipStartMs", r.clipStartMs).put("clipEndMs", r.clipEndMs))
            }
            root.put("playbackRules", rulesArr)
        }
        if (BackupModule.PLAYLISTS in selection.modules) {
            val playlistsArr = JSONArray()
            val entriesByPl = playlistDao.getEntriesSnapshot().groupBy { it.playlistId }
            playlistDao.getPlaylistsSnapshot().forEach { pl ->
                val pathsArr = JSONArray()
                entriesByPl[pl.id].orEmpty().sortedBy { it.position }.forEach { pathsArr.put(it.videoPath) }
                playlistsArr.put(JSONObject().put("id", pl.id).put("name", pl.name).put("createdAt", pl.createdAt).put("paths", pathsArr))
            }
            root.put("playlists", playlistsArr)
        }
        if (BackupModule.NETWORK_SERVERS in selection.modules && networkServers != null) {
            val servers = networkServers.getAllSnapshot().map { s ->
                if (selection.includeNetworkPasswords) s else s.copy(password = "")
            }
            root.put("networkServers", JSONArray(NetworkServerStore.toJson(servers)))
        }
        root.toString(2)
    }

    suspend fun restoreFullBackupJson(
        raw: String,
        prefs: AppPrefs,
        videoDao: VideoDao,
        bookmarkDao: BookmarkDao,
        ruleDao: PlaybackRuleDao,
        playlistDao: PlaylistDao,
        customPrefs: PlayerCustomPrefs? = null,
        trackEq: PerTrackEqStore? = null,
        networkServers: NetworkServerStore? = null,
        selection: BackupSelection = BackupSelection(),
        onBeforeVideoStatsRestore: (suspend () -> Unit)? = null
    ): String = withContext(Dispatchers.IO) {
        val root = JSONObject(raw)
        require(root.optString("app") == "LocalReel") { "Not a valid LocalReel backup file" }

        val parts = ArrayList<String>()
        val eqCount = ModularPrefsBackup.restoreSelectedPrefs(root, selection, prefs, customPrefs)
        if (BackupModule.LIBRARY_SETTINGS in selection.modules || BackupModule.PLAYBACK_SETTINGS in selection.modules) parts += "settings"
        if (BackupModule.PLAYER_LAYOUT in selection.modules && root.has("playerLayout")) parts += "player layout"
        if (BackupModule.PLAYER_STYLE in selection.modules && root.has("playerStyle")) parts += "button style"
        if (BackupModule.PLAYER_GESTURES_HUD in selection.modules && root.has("playerBehavior")) parts += "gestures/HUD"
        if (eqCount > 0) parts += "$eqCount EQ presets"

        if (BackupModule.PER_TRACK_EQ in selection.modules && trackEq != null) {
            root.optJSONObject("perTrackEq")?.let { obj ->
                val n = trackEq.importAll(PerTrackEqStore.fromJson(obj.toString()))
                if (n > 0) parts += "$n track EQ"
            }
        }
        if (BackupModule.VIDEO_STATS in selection.modules || BackupModule.LIBRARY_SETTINGS in selection.modules) {
            onBeforeVideoStatsRestore?.invoke()
        }
        if (BackupModule.VIDEO_STATS in selection.modules) {
            var statsCount = 0
            val existingByPath = videoDao.getAllSnapshot().associateBy { it.path }
            root.optJSONArray("videoStats")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue; val p = o.optString("path")
                    val cur = existingByPath[p] ?: continue
                    val r = o.optInt("rating", 0).let { if (it > 0) it else cur.rating }
                    val plays = maxOf(o.optInt("playCount", 0), cur.playCount)
                    val playedAt = maxOf(o.optLong("lastPlayedAt", 0L), cur.lastPlayedAt)
                    val pos = o.optLong("lastPositionMs", 0L).let { if (it > 0L) it else cur.lastPositionMs }
                    videoDao.applyImportedStats(p, r, plays, playedAt, pos); statsCount++
                }
            }
            if (statsCount > 0) parts += "$statsCount stats"
        }
        if (BackupModule.BOOKMARKS in selection.modules) {
            var bmCount = 0
            root.optJSONArray("bookmarks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue; val p = o.optString("videoPath"); val pos = o.optLong("positionMs", 0L)
                    if (p.isNotBlank() && !StorageAccess.isVaultPath(p) && bookmarkDao.countNearby(p, pos) == 0) {
                        bookmarkDao.insert(BookmarkEntity(videoPath = p, videoName = o.optString("videoName"), positionMs = pos, note = o.optString("note"), createdAt = o.optLong("createdAt", System.currentTimeMillis())))
                        bmCount++
                    }
                }
            }
            if (bmCount > 0) parts += "$bmCount bookmarks"
        }
        val playlistIdRemap = HashMap<Long, Long>()
        if (BackupModule.PLAYLISTS in selection.modules) {
            var plCount = 0
            root.optJSONArray("playlists")?.let { arr ->
                val existingByLower = playlistDao.getPlaylistsSnapshot().associateBy { it.name.lowercase() }.toMutableMap()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue; val name = o.optString("name").trim()
                    if (name.isEmpty()) continue
                    val oldId = o.optLong("id", -1L)
                    val existing = existingByLower[name.lowercase()]
                    if (existing != null) { if (oldId > 0L) playlistIdRemap[oldId] = existing.id; continue }
                    val plId = playlistDao.insertPlaylist(PlaylistEntity(name = name, createdAt = o.optLong("createdAt", System.currentTimeMillis())))
                    if (oldId > 0L) playlistIdRemap[oldId] = plId
                    existingByLower[name.lowercase()] = PlaylistEntity(plId, name, o.optLong("createdAt", System.currentTimeMillis()))
                    val pathsArr = o.optJSONArray("paths") ?: continue
                    val entries = (0 until pathsArr.length()).map { idx -> PlaylistEntryEntity(plId, pathsArr.optString(idx), idx, System.currentTimeMillis()) }.filter { it.videoPath.isNotBlank() }
                    if (entries.isNotEmpty()) playlistDao.insertEntries(entries)
                    plCount++
                }
            }
            if (plCount > 0) parts += "$plCount playlists"
        }
        if (BackupModule.PLAYBACK_RULES in selection.modules) {
            var rulesCount = 0
            root.optJSONArray("playbackRules")?.let { arr ->
                val rules = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { o ->
                    var targetKey = o.optString("targetKey"); val targetType = o.optString("targetType")
                    if (targetType == PlaybackRuleEntity.TYPE_PLAYLIST && targetKey.startsWith("${PlaybackRuleEntity.TYPE_PLAYLIST}:")) {
                        val oldId = targetKey.removePrefix("${PlaybackRuleEntity.TYPE_PLAYLIST}:").toLongOrNull()
                        if (oldId != null && oldId in playlistIdRemap) targetKey = PlaybackRuleEntity.playlistKey(playlistIdRemap.getValue(oldId))
                    }
                    PlaybackRuleEntity(targetKey, targetType, o.optInt("startFromBeginning", -1), o.optLong("clipStartMs", -1L), o.optLong("clipEndMs", -1L))
                }
                if (rules.isNotEmpty()) { ruleDao.upsertAll(rules); rulesCount = rules.size }
            }
            if (rulesCount > 0) parts += "$rulesCount rules"
        }
        if (BackupModule.NETWORK_SERVERS in selection.modules && networkServers != null) {
            root.optJSONArray("networkServers")?.let { arr ->
                val imported = NetworkServerStore.fromJson(arr.toString())
                val n = networkServers.importServers(imported, selection.includeNetworkPasswords)
                if (n > 0) parts += "$n WebDAV/SMB servers"
            }
        }
        if (parts.isEmpty()) "Restored backup (no new changes)" else "Restored: ${parts.joinToString(", ")}"
    }
}
