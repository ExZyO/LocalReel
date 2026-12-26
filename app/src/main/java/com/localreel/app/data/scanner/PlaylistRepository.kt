package com.localreel.app.data.scanner

import androidx.compose.runtime.Immutable
import com.localreel.app.data.db.PlaylistDao
import com.localreel.app.data.db.PlaylistEntity
import com.localreel.app.data.db.PlaylistEntryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

@Immutable
data class CustomPlaylistItem(
    val id: Long,
    val name: String,
    val videoPaths: List<String>,
    val createdAt: Long
) {
    val count: Int get() = videoPaths.size
}

class PlaylistRepository(private val dao: PlaylistDao) {
    val playlistsFlow: Flow<List<CustomPlaylistItem>> =
        combine(dao.observePlaylists(), dao.observeAllEntries()) { lists, entries ->
            val grouped = entries.groupBy { it.playlistId }
            lists.map { p -> CustomPlaylistItem(p.id, p.name, grouped[p.id].orEmpty().map { it.videoPath }, p.createdAt) }
        }

    suspend fun createPlaylist(name: String, initialPaths: Collection<String> = emptyList()): Long = withContext(Dispatchers.IO) {
        val id = dao.insertPlaylist(PlaylistEntity(name = name.trim().ifBlank { "Untitled Playlist" }, createdAt = System.currentTimeMillis()))
        if (initialPaths.isNotEmpty()) addVideos(id, initialPaths)
        id
    }

    suspend fun renamePlaylist(id: Long, newName: String) = withContext(Dispatchers.IO) {
        val clean = newName.trim(); if (clean.isNotEmpty()) dao.renamePlaylist(id, clean)
    }

    suspend fun deletePlaylist(id: Long) = withContext(Dispatchers.IO) { dao.deletePlaylist(id) }

    suspend fun addVideos(playlistId: Long, paths: Collection<String>): Int = withContext(Dispatchers.IO) {
        if (paths.isEmpty()) return@withContext 0
        var pos = dao.maxPosition(playlistId) + 1; val now = System.currentTimeMillis()
        val items = paths.distinct().map { PlaylistEntryEntity(playlistId, it, pos++, now) }
        dao.insertEntries(items); items.size
    }

    suspend fun removeVideo(playlistId: Long, path: String) = withContext(Dispatchers.IO) { dao.removeEntry(playlistId, path) }
    suspend fun remapVideoPath(oldPath: String, newPath: String) = withContext(Dispatchers.IO) { dao.remapVideoPath(oldPath, newPath) }
    suspend fun remapFolderPrefix(oldDir: String, newDir: String) = withContext(Dispatchers.IO) {
        val oldBase = oldDir.trimEnd('/')
        val newBase = newDir.trimEnd('/')
        val oldPrefix = "$oldBase/"
        val entries = dao.getEntriesSnapshot()
        for (entry in entries) {
            if (entry.videoPath.startsWith(oldPrefix)) {
                dao.remapVideoPath(entry.videoPath, newBase + entry.videoPath.removePrefix(oldBase))
            }
        }
    }
    suspend fun deleteByVideoPaths(paths: Collection<String>) = withContext(Dispatchers.IO) {
        if (paths.isNotEmpty()) paths.chunked(450).forEach { dao.deleteByVideoPaths(it) }
    }
}
