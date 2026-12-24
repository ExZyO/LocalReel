package com.localreel.app.data.scanner

import android.content.Context
import com.localreel.app.core.model.BrowserSnapshot
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.StorageDirItem
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.data.db.VideoDao
import com.localreel.app.data.db.VideoEntity
import com.localreel.app.data.scanner.VideoQueryHelper.toUiModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class VideoRepository(
    private val context: Context,
    private val dao: VideoDao,
    private val scanner: VideoScanner
) {
    val allVideosFlow: Flow<List<VideoEntity>> = dao.observeAll()

    suspend fun syncRoots(roots: Set<String>): Int = scanner.syncRoots(roots)

    suspend fun listSubdirectories(dirPath: String): List<StorageDirItem> =
        withContext(Dispatchers.IO) {
            File(dirPath).listFiles()
                .orEmpty()
                .asSequence()
                .filter { it.isDirectory && !it.name.startsWith(".") }
                .sortedBy { it.name.lowercase(Locale.ROOT) }
                .map { child ->
                    val subCount = child.listFiles()?.count { it.isDirectory && !it.name.startsWith(".") } ?: 0
                    StorageDirItem(child.absolutePath, child.name, subCount)
                }
                .toList()
        }

    suspend fun renameVideo(oldPath: String, requestedName: String): Result<VideoItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                val clean = requestedName.trim().replace(Regex("[/\\\\:*?\"<>|]"), "")
                require(clean.isNotEmpty()) { "Filename cannot be empty" }

                val oldFile = File(oldPath)
                require(oldFile.exists()) { "File no longer exists" }

                val oldExt = oldFile.extension
                val finalName = if (clean.contains('.') || oldExt.isEmpty()) clean else "$clean.$oldExt"
                val newFile = File(oldFile.parentFile, finalName)
                require(newFile.absolutePath == oldFile.absolutePath || !newFile.exists()) {
                    "A file named \"$finalName\" already exists"
                }

                if (newFile.absolutePath != oldFile.absolutePath) {
                    check(oldFile.renameTo(newFile)) { "Could not rename file on storage" }
                }

                val existing = dao.getByPath(oldPath)
                val updated = VideoEntity(
                    path = newFile.absolutePath,
                    parentPath = newFile.parent.orEmpty(),
                    rootPath = existing?.rootPath ?: newFile.parent.orEmpty(),
                    name = newFile.name,
                    lastModified = newFile.lastModified(),
                    sizeBytes = newFile.length(),
                    durationMs = existing?.durationMs ?: 0L,
                    customOrder = existing?.customOrder ?: 0
                )
                dao.replaceRenamed(oldPath, updated)
                StorageAccess.syncMediaStore(context, listOf(oldPath, updated.path))
                updated.toUiModel()
            }
        }

    suspend fun deleteVideos(paths: Collection<String>): Int = withContext(Dispatchers.IO) {
        val deleted = ArrayList<String>(paths.size)
        for (path in paths) {
            val file = File(path)
            if (!file.exists() || file.delete()) deleted += path
        }
        if (deleted.isNotEmpty()) {
            deleted.chunked(450).forEach { dao.deleteByPaths(it) }
            StorageAccess.syncMediaStore(context, deleted)
        }
        deleted.size
    }

    suspend fun renameFolder(oldDirPath: String, requestedName: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val clean = requestedName.trim().replace(Regex("[/\\\\:*?\"<>|]"), "")
                require(clean.isNotEmpty()) { "Folder name cannot be empty" }

                val oldDir = File(oldDirPath)
                require(oldDir.exists() && oldDir.isDirectory) { "Folder no longer exists" }
                val newDir = File(oldDir.parentFile, clean)
                require(newDir.absolutePath == oldDir.absolutePath || !newDir.exists()) {
                    "A folder named \"$clean\" already exists"
                }

                if (newDir.absolutePath != oldDir.absolutePath) {
                    check(oldDir.renameTo(newDir)) { "Could not rename folder on storage" }
                }

                val newDirPath = newDir.absolutePath
                val prefix = "$oldDirPath${File.separator}"
                val affected = dao.getAllSnapshot().filter { it.path.startsWith(prefix) }
                if (affected.isNotEmpty()) {
                    val oldPaths = affected.map { it.path }
                    val updated = affected.map { entity ->
                        val nextPath = newDirPath + entity.path.removePrefix(oldDirPath)
                        val nextParent = if (entity.parentPath == oldDirPath) newDirPath
                        else newDirPath + entity.parentPath.removePrefix(oldDirPath)
                        val nextRoot = if (entity.rootPath == oldDirPath) newDirPath
                        else if (entity.rootPath.startsWith(prefix)) newDirPath + entity.rootPath.removePrefix(oldDirPath)
                        else entity.rootPath
                        entity.copy(path = nextPath, parentPath = nextParent, rootPath = nextRoot)
                    }
                    dao.replaceBatch(oldPaths, updated)
                    StorageAccess.syncMediaStore(context, oldPaths + updated.map { it.path })
                }
                newDirPath
            }
        }

    suspend fun deleteFolder(dirPath: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(dirPath)
            val prefix = "$dirPath${File.separator}"
            val affectedPaths = dao.getAllSnapshot().filter { it.path.startsWith(prefix) }.map { it.path }

            if (dir.exists()) check(dir.deleteRecursively()) { "Could not delete folder completely" }
            if (affectedPaths.isNotEmpty()) {
                affectedPaths.chunked(450).forEach { dao.deleteByPaths(it) }
                StorageAccess.syncMediaStore(context, affectedPaths)
            }
            affectedPaths.size
        }
    }

    suspend fun saveCustomOrder(orderedPaths: List<String>) = withContext(Dispatchers.IO) {
        dao.persistCustomOrder(orderedPaths)
    }

    suspend fun buildSnapshot(
        allEntities: List<VideoEntity>, roots: Set<String>, currentDir: String?,
        flatten: Boolean, sortOption: SortOption, searchQuery: String, shuffleSeed: Long
    ): BrowserSnapshot = withContext(Dispatchers.Default) {
        VideoQueryHelper.buildSnapshot(allEntities, roots, currentDir, flatten, sortOption, searchQuery, shuffleSeed)
    }

    suspend fun buildPlaybackQueue(
        allEntities: List<VideoEntity>, currentDir: String?, flatten: Boolean,
        sortOption: SortOption, searchQuery: String, shuffleSeed: Long
    ): List<VideoItem> = withContext(Dispatchers.Default) {
        VideoQueryHelper.buildPlaybackQueue(allEntities, currentDir, flatten, sortOption, searchQuery, shuffleSeed)
    }

    fun sortVideoItems(items: List<VideoItem>, sortOption: SortOption, shuffleSeed: Long): List<VideoItem> =
        VideoQueryHelper.sortVideoItems(items, sortOption, shuffleSeed)
}
