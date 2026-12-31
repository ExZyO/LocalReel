package com.localreel.app.data.scanner

import android.content.Context
import com.localreel.app.core.model.BookmarkItem
import com.localreel.app.core.model.BrowserSnapshot
import com.localreel.app.core.model.BrowserViewMode
import com.localreel.app.core.model.LibraryCategory
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.StorageDirItem
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.Formatters
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.data.db.BookmarkDao
import com.localreel.app.data.db.BookmarkEntity
import com.localreel.app.data.db.VideoDao
import com.localreel.app.data.db.VideoEntity
import com.localreel.app.data.scanner.VideoQueryHelper.toUiModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class VideoRepository(
    private val context: Context,
    private val dao: VideoDao,
    private val bookmarkDao: BookmarkDao,
    private val scanner: VideoScanner
) {
    val allVideosFlow: Flow<List<VideoEntity>> = dao.observeAll()
    val allBookmarksFlow: Flow<List<BookmarkItem>> = bookmarkDao.observeAll().map { list -> list.map { it.toUiModel() } }

    fun observeBookmarksForVideo(path: String): Flow<List<BookmarkItem>> =
        bookmarkDao.observeForVideo(path).map { list -> list.map { it.toUiModel() } }

    suspend fun syncRoots(roots: Set<String>, showHidden: Boolean, respectNomedia: Boolean): Int =
        scanner.syncRoots(roots, showHidden, respectNomedia)

    suspend fun scanNewEntries(
        roots: Set<String>, showHidden: Boolean, respectNomedia: Boolean,
        onProgress: (scanned: Int, newFound: Int, added: Int) -> Unit = { _, _, _ -> }
    ): Int = scanner.scanNewEntries(roots, showHidden, respectNomedia, onProgress)

    suspend fun listSubdirectories(dirPath: String, showHidden: Boolean = false): List<StorageDirItem> =
        withContext(Dispatchers.IO) {
            File(dirPath).listFiles()
                .orEmpty()
                .asSequence()
                .filter { it.isDirectory && (showHidden || !it.name.startsWith(".")) }
                .sortedBy { it.name.lowercase(Locale.ROOT) }
                .map { child ->
                    val subCount = child.listFiles()?.count { it.isDirectory && (showHidden || !it.name.startsWith(".")) } ?: 0
                    StorageDirItem(child.absolutePath, child.name, subCount)
                }
                .toList()
        }

    suspend fun saveProgress(path: String, positionMs: Long) = withContext(Dispatchers.IO) {
        dao.updateProgress(path, positionMs.coerceAtLeast(0L), System.currentTimeMillis())
    }

    suspend fun recordPlayStart(path: String) = withContext(Dispatchers.IO) {
        dao.incrementPlayCount(path, System.currentTimeMillis())
    }

    suspend fun setRating(path: String, rating: Int) = withContext(Dispatchers.IO) {
        dao.updateRating(path, rating.coerceIn(0, 5))
    }

    suspend fun addBookmark(videoPath: String, videoName: String, positionMs: Long, note: String = "") =
        withContext(Dispatchers.IO) {
            bookmarkDao.insert(BookmarkEntity(videoPath = videoPath, videoName = videoName, positionMs = positionMs.coerceAtLeast(0L), note = note.trim(), createdAt = System.currentTimeMillis()))
        }

    suspend fun deleteBookmark(id: Long) = withContext(Dispatchers.IO) { bookmarkDao.deleteById(id) }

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
                require(newFile.absolutePath == oldFile.absolutePath || !newFile.exists()) { "A file named \"$finalName\" already exists" }
                if (newFile.absolutePath != oldFile.absolutePath) check(oldFile.renameTo(newFile)) { "Could not rename file" }

                val existing = dao.getByPath(oldPath)
                val updated = VideoEntity(
                    path = newFile.absolutePath,
                    parentPath = newFile.parent.orEmpty(),
                    rootPath = existing?.rootPath ?: newFile.parent.orEmpty(),
                    name = newFile.name,
                    lastModified = newFile.lastModified(),
                    sizeBytes = newFile.length(),
                    durationMs = existing?.durationMs ?: 0L,
                    customOrder = existing?.customOrder ?: 0,
                    lastPositionMs = existing?.lastPositionMs ?: 0L,
                    playCount = existing?.playCount ?: 0,
                    lastPlayedAt = existing?.lastPlayedAt ?: 0L,
                    rating = existing?.rating ?: 0
                )
                dao.replaceRenamed(oldPath, updated)
                bookmarkDao.remapVideoPath(oldPath, updated.path, updated.name)
                StorageAccess.syncMediaStore(context, listOf(oldPath, updated.path))
                updated.toUiModel()
            }
        }

    suspend fun renameFolder(oldDirPath: String, requestedName: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val clean = requestedName.trim().replace(Regex("[/\\\\:*?\"<>|]"), "")
                require(clean.isNotEmpty()) { "Folder name cannot be empty" }
                val normalizedOld = oldDirPath.trimEnd(File.separatorChar)
                val oldDir = File(normalizedOld)
                require(oldDir.exists() && oldDir.isDirectory) { "Folder no longer exists" }
                val newDir = File(oldDir.parentFile, clean)
                require(newDir.absolutePath == oldDir.absolutePath || !newDir.exists()) { "A folder named \"$clean\" already exists" }
                if (newDir.absolutePath != oldDir.absolutePath) check(oldDir.renameTo(newDir)) { "Could not rename folder" }

                val newDirPath = newDir.absolutePath.trimEnd(File.separatorChar)
                val prefix = "$normalizedOld${File.separator}"
                val affected = dao.getAllSnapshot().filter { it.path.startsWith(prefix) }
                if (affected.isNotEmpty()) {
                    val oldPaths = affected.map { it.path }
                    val updated = affected.map { e ->
                        val nextPath = newDirPath + e.path.removePrefix(normalizedOld)
                        val nextParent = if (e.parentPath == normalizedOld) newDirPath else newDirPath + e.parentPath.removePrefix(normalizedOld)
                        val nextRoot = if (e.rootPath == normalizedOld) newDirPath else if (e.rootPath.startsWith(prefix)) newDirPath + e.rootPath.removePrefix(normalizedOld) else e.rootPath
                        e.copy(path = nextPath, parentPath = nextParent, rootPath = nextRoot)
                    }
                    dao.replaceBatch(oldPaths, updated)
                    for (i in affected.indices) {
                        bookmarkDao.remapVideoPath(affected[i].path, updated[i].path, updated[i].name)
                    }
                    StorageAccess.syncMediaStore(context, oldPaths + updated.map { it.path })
                }
                newDirPath
            }
        }

    suspend fun deleteFolder(dirPath: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = dirPath.trimEnd(File.separatorChar)
            val dir = File(normalized)
            val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath).trimEnd(File.separatorChar)
            val storageRoot = runCatching { File(StorageAccess.rootStoragePath()).canonicalPath }.getOrDefault(StorageAccess.rootStoragePath()).trimEnd(File.separatorChar)
            require(canonical != storageRoot && canonical.length > storageRoot.length) { "Refusing to delete storage root" }
            require(!StorageAccess.isVaultPath(canonical) && !canonical.endsWith("/${TrashVaultRepository.TRASH_DIR_NAME}")) { "Refusing to delete protected folder" }

            val prefix = "$normalized${File.separator}"
            val affectedPaths = dao.getAllSnapshot().filter { it.path.startsWith(prefix) }.map { it.path }
            if (dir.exists()) check(dir.deleteRecursively()) { "Could not delete folder completely" }
            if (affectedPaths.isNotEmpty()) {
                affectedPaths.chunked(450).forEach {
                    dao.deleteByPaths(it)
                    bookmarkDao.deleteByVideoPaths(it)
                }
                StorageAccess.syncMediaStore(context, affectedPaths)
            }
            affectedPaths.size
        }
    }

    suspend fun saveCustomOrder(orderedPaths: List<String>) = withContext(Dispatchers.IO) {
        dao.persistCustomOrder(orderedPaths)
    }

    suspend fun buildSnapshot(
        allEntities: List<VideoEntity>, roots: Set<String>, category: LibraryCategory,
        currentDir: String?, viewMode: BrowserViewMode, sortOption: SortOption,
        descending: Boolean, searchQuery: String, shuffleSeed: Long, bookmarkedPaths: Set<String>
    ): BrowserSnapshot = withContext(Dispatchers.Default) {
        VideoQueryHelper.buildSnapshot(allEntities, roots, category, currentDir, viewMode, sortOption, descending, searchQuery, shuffleSeed, bookmarkedPaths)
    }

    suspend fun buildPlaybackQueue(
        allEntities: List<VideoEntity>, category: LibraryCategory, currentDir: String?,
        viewMode: BrowserViewMode, sortOption: SortOption, descending: Boolean,
        searchQuery: String, shuffleSeed: Long, bookmarkedPaths: Set<String>
    ): List<VideoItem> = withContext(Dispatchers.Default) {
        VideoQueryHelper.buildPlaybackQueue(allEntities, category, currentDir, viewMode, sortOption, descending, searchQuery, shuffleSeed, bookmarkedPaths)
    }

    fun sortVideoItems(items: List<VideoItem>, sortOption: SortOption, descending: Boolean, shuffleSeed: Long): List<VideoItem> =
        VideoQueryHelper.sortVideoItems(items, sortOption, descending, shuffleSeed)

    private fun BookmarkEntity.toUiModel() = BookmarkItem(
        id, videoPath, Formatters.stripExtension(videoName), positionMs,
        Formatters.formatDuration(positionMs).ifEmpty { "0:00" }, note, createdAt
    )
}
