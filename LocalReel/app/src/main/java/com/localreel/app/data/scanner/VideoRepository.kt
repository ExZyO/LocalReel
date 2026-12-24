package com.localreel.app.data.scanner

import android.content.Context
import com.localreel.app.core.model.BrowserSnapshot
import com.localreel.app.core.model.FolderItem
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.StorageDirItem
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.Formatters
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.data.db.VideoDao
import com.localreel.app.data.db.VideoEntity
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.random.Random

class VideoRepository(
    private val context: Context,
    private val dao: VideoDao,
    private val scanner: VideoScanner
) {
    val allVideosFlow: Flow<List<VideoEntity>> = dao.observeAll()

    suspend fun syncRoots(roots: Set<String>): Int = scanner.syncRoots(roots)

    suspend fun listSubdirectories(dirPath: String): List<StorageDirItem> =
        withContext(Dispatchers.IO) {
            val dir = File(dirPath)
            dir.listFiles()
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
            if (!file.exists() || file.delete()) {
                deleted += path
            }
        }
        if (deleted.isNotEmpty()) {
            deleted.chunked(450).forEach { dao.deleteByPaths(it) }
            StorageAccess.syncMediaStore(context, deleted)
        }
        deleted.size
    }

    suspend fun saveCustomOrder(orderedPaths: List<String>) = withContext(Dispatchers.IO) {
        dao.persistCustomOrder(orderedPaths)
    }

    suspend fun buildSnapshot(
        allEntities: List<VideoEntity>,
        roots: Set<String>,
        currentDir: String?,
        flatten: Boolean,
        sortOption: SortOption,
        searchQuery: String,
        shuffleSeed: Long
    ): BrowserSnapshot = withContext(Dispatchers.Default) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        val scoped = filterByScope(allEntities, currentDir, flatten)

        val folders = if (flatten || q.isNotEmpty()) {
            emptyList()
        } else {
            buildChildFolders(allEntities, roots, currentDir, sortOption)
        }

        val directOrFlatVideos = if (flatten || q.isNotEmpty()) {
            scoped.filter { q.isEmpty() || it.name.lowercase(Locale.ROOT).contains(q) }
        } else if (currentDir == null) {
            emptyList()
        } else {
            scoped.filter { it.parentPath == currentDir }
        }

        val sortedVideos = sortEntities(directOrFlatVideos, sortOption, shuffleSeed)
            .map { it.toUiModel() }

        val title = when {
            currentDir == null -> "Folders"
            else -> File(currentDir).name.ifEmpty { currentDir }
        }

        BrowserSnapshot(
            currentDir = currentDir,
            title = title,
            folders = folders.toImmutableList(),
            videos = sortedVideos.toImmutableList(),
            totalVideoCount = scoped.size
        )
    }

    suspend fun buildPlaybackQueue(
        allEntities: List<VideoEntity>,
        currentDir: String?,
        flatten: Boolean,
        sortOption: SortOption,
        searchQuery: String,
        shuffleSeed: Long
    ): List<VideoItem> = withContext(Dispatchers.Default) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        val scoped = filterByScope(allEntities, currentDir, flatten = flatten || currentDir == null)
            .filter { q.isEmpty() || it.name.lowercase(Locale.ROOT).contains(q) }
        sortEntities(scoped, sortOption, shuffleSeed).map { it.toUiModel() }
    }

    fun sortVideoItems(
        items: List<VideoItem>,
        sortOption: SortOption,
        shuffleSeed: Long
    ): List<VideoItem> = when (sortOption) {
        SortOption.MODIFIED_DESC -> items.sortedByDescending { it.lastModified }
        SortOption.MODIFIED_ASC -> items.sortedBy { it.lastModified }
        SortOption.NAME_ASC -> items.sortedBy { it.name.lowercase(Locale.ROOT) }
        SortOption.NAME_DESC -> items.sortedByDescending { it.name.lowercase(Locale.ROOT) }
        SortOption.SIZE_DESC -> items.sortedByDescending { it.sizeBytes }
        SortOption.DURATION_DESC -> items.sortedByDescending { it.durationMs }
        SortOption.CUSTOM -> items.sortedWith(compareBy<VideoItem> { it.customOrder }.thenByDescending { it.lastModified })
        SortOption.SHUFFLE -> items.shuffled(Random(shuffleSeed))
    }

    private fun filterByScope(
        all: List<VideoEntity>,
        currentDir: String?,
        flatten: Boolean
    ): List<VideoEntity> {
        if (currentDir == null) return all
        val prefix = "$currentDir${File.separator}"
        return if (flatten) {
            all.filter { it.parentPath == currentDir || it.path.startsWith(prefix) }
        } else {
            all.filter { it.parentPath == currentDir }
        }
    }

    private fun buildChildFolders(
        all: List<VideoEntity>,
        roots: Set<String>,
        currentDir: String?,
        sortOption: SortOption
    ): List<FolderItem> {
        val grouped = LinkedHashMap<String, MutableList<VideoEntity>>()

        if (currentDir == null) {
            roots.forEach { grouped.putIfAbsent(it, ArrayList()) }
            for (v in all) {
                if (v.rootPath in grouped) grouped[v.rootPath]!!.add(v)
            }
        } else {
            val prefix = "$currentDir${File.separator}"
            for (v in all) {
                if (!v.path.startsWith(prefix) || v.parentPath == currentDir) continue
                val relative = v.path.substring(prefix.length)
                val slash = relative.indexOf(File.separatorChar)
                if (slash > 0) {
                    val childDir = "$prefix${relative.substring(0, slash)}"
                    grouped.getOrPut(childDir) { ArrayList() }.add(v)
                }
            }
        }

        val items = grouped.map { (dirPath, videos) ->
            val dirFile = File(dirPath)
            val newest = videos.maxByOrNull { it.lastModified }
            val parentLabel = dirFile.parentFile?.name.orEmpty().ifEmpty { "Storage" }
            FolderItem(
                path = dirPath,
                name = dirFile.name.ifEmpty { dirPath },
                parentName = parentLabel,
                videoCount = videos.size,
                latestModified = newest?.lastModified ?: dirFile.lastModified(),
                coverVideoPath = newest?.path,
                coverThumbKey = newest?.let { "${it.path}_${it.lastModified}_${it.sizeBytes}" },
                subtitleLabel = "$parentLabel • ${videos.size}"
            )
        }

        return when (sortOption) {
            SortOption.MODIFIED_DESC -> items.sortedByDescending { it.latestModified }
            SortOption.MODIFIED_ASC -> items.sortedBy { it.latestModified }
            SortOption.NAME_DESC -> items.sortedByDescending { it.name.lowercase(Locale.ROOT) }
            else -> items.sortedBy { it.name.lowercase(Locale.ROOT) }
        }
    }

    private fun sortEntities(
        list: List<VideoEntity>,
        sortOption: SortOption,
        shuffleSeed: Long
    ): List<VideoEntity> = when (sortOption) {
        SortOption.MODIFIED_DESC -> list.sortedByDescending { it.lastModified }
        SortOption.MODIFIED_ASC -> list.sortedBy { it.lastModified }
        SortOption.NAME_ASC -> list.sortedBy { it.name.lowercase(Locale.ROOT) }
        SortOption.NAME_DESC -> list.sortedByDescending { it.name.lowercase(Locale.ROOT) }
        SortOption.SIZE_DESC -> list.sortedByDescending { it.sizeBytes }
        SortOption.DURATION_DESC -> list.sortedByDescending { it.durationMs }
        SortOption.CUSTOM -> list.sortedWith(compareBy<VideoEntity> { it.customOrder }.thenByDescending { it.lastModified })
        SortOption.SHUFFLE -> list.shuffled(Random(shuffleSeed))
    }

    private fun VideoEntity.toUiModel(): VideoItem {
        val parentDir = File(parentPath).name.ifEmpty { "Storage" }
        return VideoItem(
            path = path,
            parentPath = parentPath,
            parentName = parentDir,
            rootPath = rootPath,
            name = name,
            displayName = Formatters.stripExtension(name),
            lastModified = lastModified,
            sizeBytes = sizeBytes,
            durationMs = durationMs,
            customOrder = customOrder,
            sizeLabel = Formatters.formatSize(sizeBytes),
            durationLabel = Formatters.formatDuration(durationMs),
            modifiedLabel = Formatters.formatDate(lastModified),
            thumbKey = "${path}_${lastModified}_${sizeBytes}"
        )
    }
}
