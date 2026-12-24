package com.localreel.app.data.scanner

import com.localreel.app.core.model.BrowserSnapshot
import com.localreel.app.core.model.FolderItem
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.Formatters
import com.localreel.app.data.db.VideoEntity
import kotlinx.collections.immutable.toImmutableList
import java.io.File
import java.util.Locale
import kotlin.random.Random

object VideoQueryHelper {

    fun buildSnapshot(
        allEntities: List<VideoEntity>,
        roots: Set<String>,
        currentDir: String?,
        flatten: Boolean,
        sortOption: SortOption,
        searchQuery: String,
        shuffleSeed: Long
    ): BrowserSnapshot {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        val scoped = filterByScope(allEntities, currentDir, flatten)

        val folders = if (flatten || q.isNotEmpty()) emptyList()
        else buildChildFolders(allEntities, roots, currentDir, sortOption)

        val directOrFlatVideos = if (flatten || q.isNotEmpty()) {
            scoped.filter { q.isEmpty() || it.name.lowercase(Locale.ROOT).contains(q) }
        } else if (currentDir == null) {
            emptyList()
        } else {
            scoped.filter { it.parentPath == currentDir }
        }

        val sortedVideos = sortEntities(directOrFlatVideos, sortOption, shuffleSeed).map { it.toUiModel() }
        val title = if (currentDir == null) "Folders" else File(currentDir).name.ifEmpty { currentDir }

        return BrowserSnapshot(currentDir, title, folders.toImmutableList(), sortedVideos.toImmutableList(), scoped.size)
    }

    fun buildPlaybackQueue(
        allEntities: List<VideoEntity>,
        currentDir: String?,
        flatten: Boolean,
        sortOption: SortOption,
        searchQuery: String,
        shuffleSeed: Long
    ): List<VideoItem> {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        val scoped = filterByScope(allEntities, currentDir, flatten = flatten || currentDir == null)
            .filter { q.isEmpty() || it.name.lowercase(Locale.ROOT).contains(q) }
        return sortEntities(scoped, sortOption, shuffleSeed).map { it.toUiModel() }
    }

    fun sortVideoItems(items: List<VideoItem>, sortOption: SortOption, shuffleSeed: Long): List<VideoItem> =
        when (sortOption) {
            SortOption.MODIFIED_DESC -> items.sortedByDescending { it.lastModified }
            SortOption.MODIFIED_ASC -> items.sortedBy { it.lastModified }
            SortOption.NAME_ASC -> items.sortedBy { it.name.lowercase(Locale.ROOT) }
            SortOption.NAME_DESC -> items.sortedByDescending { it.name.lowercase(Locale.ROOT) }
            SortOption.SIZE_DESC -> items.sortedByDescending { it.sizeBytes }
            SortOption.DURATION_DESC -> items.sortedByDescending { it.durationMs }
            SortOption.CUSTOM -> items.sortedWith(compareBy<VideoItem> { it.customOrder }.thenByDescending { it.lastModified })
            SortOption.SHUFFLE -> items.shuffled(Random(shuffleSeed))
        }

    fun VideoEntity.toUiModel(): VideoItem {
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

    private fun filterByScope(all: List<VideoEntity>, currentDir: String?, flatten: Boolean): List<VideoEntity> {
        if (currentDir == null) return all
        val prefix = "$currentDir${File.separator}"
        return if (flatten) all.filter { it.parentPath == currentDir || it.path.startsWith(prefix) }
        else all.filter { it.parentPath == currentDir }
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
            for (v in all) if (v.rootPath in grouped) grouped[v.rootPath]!!.add(v)
        } else {
            val prefix = "$currentDir${File.separator}"
            for (v in all) {
                if (!v.path.startsWith(prefix) || v.parentPath == currentDir) continue
                val relative = v.path.substring(prefix.length)
                val slash = relative.indexOf(File.separatorChar)
                if (slash > 0) grouped.getOrPut("$prefix${relative.substring(0, slash)}") { ArrayList() }.add(v)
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

    private fun sortEntities(list: List<VideoEntity>, sortOption: SortOption, shuffleSeed: Long): List<VideoEntity> =
        when (sortOption) {
            SortOption.MODIFIED_DESC -> list.sortedByDescending { it.lastModified }
            SortOption.MODIFIED_ASC -> list.sortedBy { it.lastModified }
            SortOption.NAME_ASC -> list.sortedBy { it.name.lowercase(Locale.ROOT) }
            SortOption.NAME_DESC -> list.sortedByDescending { it.name.lowercase(Locale.ROOT) }
            SortOption.SIZE_DESC -> list.sortedByDescending { it.sizeBytes }
            SortOption.DURATION_DESC -> list.sortedByDescending { it.durationMs }
            SortOption.CUSTOM -> list.sortedWith(compareBy<VideoEntity> { it.customOrder }.thenByDescending { it.lastModified })
            SortOption.SHUFFLE -> list.shuffled(Random(shuffleSeed))
        }
}
