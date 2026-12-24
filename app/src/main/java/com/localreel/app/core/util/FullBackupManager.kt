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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

object FullBackupManager {

    suspend fun exportFullBackupJson(
        prefs: AppPrefs, videoDao: VideoDao, bookmarkDao: BookmarkDao, ruleDao: PlaybackRuleDao, playlistDao: PlaylistDao
    ): String = withContext(Dispatchers.IO) {
        val root = JSONObject(prefs.exportLocalReelBackupJson()).put("version", 4)
        val statsArr = JSONArray()
        videoDao.getAllSnapshot().forEach { v ->
            if (v.rating > 0 || v.playCount > 0 || v.lastPositionMs > 0L) {
                statsArr.put(JSONObject().put("path", v.path).put("rating", v.rating).put("playCount", v.playCount).put("lastPlayedAt", v.lastPlayedAt).put("lastPositionMs", v.lastPositionMs))
            }
        }
        root.put("videoStats", statsArr)

        val bmArr = JSONArray()
        bookmarkDao.getAllSnapshot().forEach { b ->
            bmArr.put(JSONObject().put("videoPath", b.videoPath).put("videoName", b.videoName).put("positionMs", b.positionMs).put("note", b.note).put("createdAt", b.createdAt))
        }
        root.put("bookmarks", bmArr)

        val rulesArr = JSONArray()
        ruleDao.getAllSnapshot().forEach { r ->
            rulesArr.put(JSONObject().put("targetKey", r.targetKey).put("targetType", r.targetType).put("startFromBeginning", r.startFromBeginning).put("clipStartMs", r.clipStartMs).put("clipEndMs", r.clipEndMs))
        }
        root.put("playbackRules", rulesArr)

        val playlistsArr = JSONArray()
        val entriesByPl = playlistDao.getEntriesSnapshot().groupBy { it.playlistId }
        playlistDao.getPlaylistsSnapshot().forEach { pl ->
            val pathsArr = JSONArray()
            entriesByPl[pl.id].orEmpty().sortedBy { it.position }.forEach { pathsArr.put(it.videoPath) }
            playlistsArr.put(JSONObject().put("name", pl.name).put("createdAt", pl.createdAt).put("paths", pathsArr))
        }
        root.put("playlists", playlistsArr)
        root.toString(2)
    }

    suspend fun restoreFullBackupJson(
        raw: String, prefs: AppPrefs, videoDao: VideoDao, bookmarkDao: BookmarkDao, ruleDao: PlaybackRuleDao, playlistDao: PlaylistDao
    ): String = withContext(Dispatchers.IO) {
        val eqCount = prefs.importLocalReelBackupJson(raw)
        val root = JSONObject(raw)
        var statsCount = 0; val existingByPath = videoDao.getAllSnapshot().associateBy { it.path }
        root.optJSONArray("videoStats")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue; val p = o.optString("path")
                if (p in existingByPath) { videoDao.applyImportedStats(p, o.optInt("rating", 0), o.optInt("playCount", 0), o.optLong("lastPlayedAt", 0L), o.optLong("lastPositionMs", 0L)); statsCount++ }
            }
        }
        var bmCount = 0
        root.optJSONArray("bookmarks")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue; val p = o.optString("videoPath"); val pos = o.optLong("positionMs", 0L)
                if (p.isNotBlank() && bookmarkDao.countNearby(p, pos) == 0) {
                    bookmarkDao.insert(BookmarkEntity(videoPath = p, videoName = o.optString("videoName"), positionMs = pos, note = o.optString("note"), createdAt = o.optLong("createdAt", System.currentTimeMillis())))
                    bmCount++
                }
            }
        }
        var rulesCount = 0
        root.optJSONArray("playbackRules")?.let { arr ->
            val rules = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { o ->
                PlaybackRuleEntity(o.optString("targetKey"), o.optString("targetType"), o.optInt("startFromBeginning", -1), o.optLong("clipStartMs", -1L), o.optLong("clipEndMs", -1L))
            }
            if (rules.isNotEmpty()) { ruleDao.upsertAll(rules); rulesCount = rules.size }
        }
        var plCount = 0
        root.optJSONArray("playlists")?.let { arr ->
            val existingNames = playlistDao.getPlaylistsSnapshot().map { it.name.lowercase() }.toMutableSet()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue; val name = o.optString("name").trim()
                if (name.isEmpty() || name.lowercase() in existingNames) continue
                existingNames += name.lowercase()
                val plId = playlistDao.insertPlaylist(PlaylistEntity(name = name, createdAt = o.optLong("createdAt", System.currentTimeMillis())))
                val pathsArr = o.optJSONArray("paths") ?: continue
                val entries = (0 until pathsArr.length()).map { idx -> PlaylistEntryEntity(plId, pathsArr.optString(idx), idx, System.currentTimeMillis()) }.filter { it.videoPath.isNotBlank() }
                if (entries.isNotEmpty()) playlistDao.insertEntries(entries)
                plCount++
            }
        }
        "Restored backup: $eqCount EQ, $statsCount stats, $bmCount bookmarks, $rulesCount rules, $plCount playlists"
    }
}
