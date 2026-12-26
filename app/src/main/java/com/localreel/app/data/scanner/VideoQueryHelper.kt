package com.localreel.app.data.scanner

import android.util.LruCache
import com.localreel.app.core.model.BrowserSnapshot
import com.localreel.app.core.model.BrowserViewMode
import com.localreel.app.core.model.FolderItem
import com.localreel.app.core.model.LibraryCategory
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.Formatters
import com.localreel.app.data.db.VideoEntity
import kotlinx.collections.immutable.toImmutableList
import java.io.File
import java.util.Locale
import kotlin.random.Random

object VideoQueryHelper {

    private val SEARCH_SEP_REGEX = Regex("[_\\-.]+")
    private val SEARCH_WS_REGEX = Regex("\\s+")
    private val uiModelCache = LruCache<String, VideoItem>(2048)

    fun clearModelCache() { uiModelCache.evictAll() }

    fun buildSnapshot(
        allEntities: List<VideoEntity>,
        roots: Set<String>,
        category: LibraryCategory,
        currentDir: String?,
        viewMode: BrowserViewMode,
        sortOption: SortOption,
        descending: Boolean,
        searchQuery: String,
        shuffleSeed: Long,
        bookmarkedPaths: Set<String>
    ): BrowserSnapshot {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        // Search is global ("Search all videos & audio…"): a non-blank query must
        // ignore the current folder/category scope. Previously it was filtered
        // inside currentDir (or the active category, e.g. Recently Added's
        // take(120)), so the same file was found or not depending on where
        // search was opened from / which folder was last visited.
        if (q.isNotEmpty()) {
            val tokens = q.split(SEARCH_WS_REGEX).filter { it.isNotEmpty() }.map { it.replace(SEARCH_SEP_REGEX, " ").trim() }.filter { it.isNotEmpty() }
            val ordered = sortEntities(allEntities.filter { matchesSearch(it, tokens) }, sortOption, descending, shuffleSeed)
            return BrowserSnapshot(
                currentDir = currentDir,
                category = category,
                title = "Search",
                breadcrumb = "Library > Search",
                folders = emptyList<FolderItem>().toImmutableList(),
                videos = ordered.map { it.toUiModel() }.toImmutableList(),
                totalVideoCount = ordered.size
            )
        }
        if (category != LibraryCategory.FOLDERS) {
            val filtered = when (category) {
                LibraryCategory.PLAYLISTS -> emptyList()
                LibraryCategory.ALL_VIDEOS -> allEntities
                LibraryCategory.TOP_RATED -> allEntities.filter { it.rating >= 4 }.sortedByDescending { it.rating }
                LibraryCategory.LOW_RATED -> allEntities.filter { it.rating in 1..2 }.sortedBy { it.rating }
                LibraryCategory.RECENTLY_PLAYED -> allEntities.filter { it.lastPlayedAt > 0L }.sortedByDescending { it.lastPlayedAt }
                LibraryCategory.RECENTLY_ADDED -> allEntities.sortedByDescending { it.lastModified }.take(120)
                LibraryCategory.MOST_PLAYED -> allEntities.filter { it.playCount > 0 }.sortedByDescending { it.playCount }
                LibraryCategory.BOOKMARKS -> allEntities.filter { it.path in bookmarkedPaths }
                LibraryCategory.LONG_VIDEOS -> allEntities.filter { it.durationMs >= 5L * 60L * 1000L }
                LibraryCategory.FOLDERS, LibraryCategory.PRIVATE_VAULT, LibraryCategory.TRASH_BIN -> emptyList()
            }.let { if (q.isEmpty()) it else it.filter { e -> e.name.contains(q, ignoreCase = true) } }

            val ordered = if (category == LibraryCategory.RECENTLY_PLAYED || category == LibraryCategory.MOST_PLAYED) {
                filtered
            } else {
                sortEntities(filtered, sortOption, descending, shuffleSeed)
            }
            return BrowserSnapshot(
                currentDir = null,
                category = category,
                title = category.label,
                breadcrumb = "Library > ${category.label}",
                folders = emptyList<FolderItem>().toImmutableList(),
                videos = ordered.map { it.toUiModel() }.toImmutableList(),
                totalVideoCount = ordered.size
            )
        }

        val scoped = filterByScope(allEntities, currentDir, recursive = viewMode == BrowserViewMode.ALL_FILES || q.isNotEmpty())
        val folders = when {
            q.isNotEmpty() || viewMode == BrowserViewMode.ALL_FILES -> emptyList()
            viewMode == BrowserViewMode.ALL_FOLDERS -> buildFlatFolders(allEntities, currentDir?.let { "$it${File.separator}" }, sortOption, descending)
            else -> buildChildFolders(allEntities, roots, currentDir, sortOption, descending)
        }

        val visibleVideos = when {
            q.isNotEmpty() -> scoped.filter { it.name.contains(q, ignoreCase = true) }
            viewMode == BrowserViewMode.ALL_FILES -> scoped
            currentDir == null -> emptyList()
            else -> scoped // filterByScope already kept only direct children
        }

        val sortedVideos = sortEntities(visibleVideos, sortOption, descending, shuffleSeed).map { it.toUiModel() }
        val title = if (currentDir == null) "Folders" else currentDir.trimEnd(File.separatorChar).substringAfterLast(File.separatorChar).ifEmpty { currentDir }
        val breadcrumb = currentDir?.removePrefix("/storage/emulated/0/")?.replace("/", " > ") ?: "Library > Folders"

        return BrowserSnapshot(
            currentDir = currentDir,
            category = category,
            title = title,
            breadcrumb = breadcrumb,
            folders = folders.toImmutableList(),
            videos = sortedVideos.toImmutableList(),
            totalVideoCount = if (currentDir == null && viewMode != BrowserViewMode.ALL_FILES) allEntities.size else scoped.size
        )
    }

    fun buildPlaybackQueue(
        allEntities: List<VideoEntity>,
        category: LibraryCategory,
        currentDir: String?,
        viewMode: BrowserViewMode,
        sortOption: SortOption,
        descending: Boolean,
        searchQuery: String,
        shuffleSeed: Long,
        bookmarkedPaths: Set<String>
    ): List<VideoItem> {
        val snap = buildSnapshot(
            allEntities, emptySet(), category, currentDir,
            if (category == LibraryCategory.FOLDERS) BrowserViewMode.ALL_FILES else viewMode,
            sortOption, descending, searchQuery, shuffleSeed, bookmarkedPaths
        )
        return snap.videos
    }

    fun sortVideoItems(items: List<VideoItem>, sortOption: SortOption, descending: Boolean, shuffleSeed: Long): List<VideoItem> {
        val base = when (sortOption) {
            SortOption.MODIFIED -> items.sortedBy { it.lastModified }
            SortOption.NAME -> items.map { it.name.lowercase(Locale.ROOT) to it }.sortedBy { it.first }.map { it.second }
            SortOption.PLAYED_TIME -> items.sortedBy { it.lastPlayedAt }
            SortOption.RATING -> items.sortedBy { it.rating }
            SortOption.DURATION -> items.sortedBy { it.durationMs }
            SortOption.SIZE -> items.sortedBy { it.sizeBytes }
            SortOption.CUSTOM -> return items.sortedWith(compareBy<VideoItem> { it.customOrder }.thenByDescending { it.lastModified })
            SortOption.SHUFFLE -> return items.shuffled(Random(shuffleSeed))
        }
        return if (descending) base.asReversed() else base
    }

    fun VideoEntity.toUiModel(): VideoItem {
        val cacheKey = "${path}_${lastModified}_${sizeBytes}_${durationMs}_${customOrder}_${lastPositionMs}_${playCount}_${lastPlayedAt}_${rating}"
        uiModelCache.get(cacheKey)?.let { return it }
        val parentDir = parentPath.trimEnd(File.separatorChar).substringAfterLast(File.separatorChar).ifEmpty { "Storage" }
        val item = VideoItem(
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
            lastPositionMs = lastPositionMs,
            playCount = playCount,
            lastPlayedAt = lastPlayedAt,
            rating = rating,
            sizeLabel = Formatters.formatSize(sizeBytes),
            durationLabel = Formatters.formatDuration(durationMs),
            modifiedLabel = Formatters.formatDate(lastModified),
            thumbKey = "${path}_${lastModified}_${sizeBytes}",
            isNew = playCount == 0
        )
        uiModelCache.put(cacheKey, item)
        return item
    }

    // Tokenised, order-independent match so "COTE S4", "S4 COTE", extra
    // spaces, and separator differences (COTE_S4 / COTE-S4 / COTE.S4.mp4)
    // all match the same file. Parent folder name is searchable too.
    private fun matchesSearch(e: VideoEntity, tokens: List<String>): Boolean {
        val nameNorm = e.name.lowercase(Locale.ROOT).replace(SEARCH_SEP_REGEX, " ")
        val parentNorm = e.parentPath.substringAfterLast(File.separatorChar).lowercase(Locale.ROOT).replace(SEARCH_SEP_REGEX, " ")
        return tokens.all { it in nameNorm || it in parentNorm }
    }

    private fun filterByScope(all: List<VideoEntity>, currentDir: String?, recursive: Boolean): List<VideoEntity> {
        if (currentDir == null) return all
        val prefix = "$currentDir${File.separator}"
        return if (recursive) all.filter { it.parentPath == currentDir || it.path.startsWith(prefix) }
        else all.filter { it.parentPath == currentDir }
    }

    private fun buildFlatFolders(all: List<VideoEntity>, prefix: String?, sortOption: SortOption, descending: Boolean): List<FolderItem> {
        val grouped = LinkedHashMap<String, MutableList<VideoEntity>>()
        val current = prefix?.trimEnd(File.separatorChar)
        for (v in all) {
            if (prefix != null && !v.path.startsWith(prefix)) continue
            if (current != null && v.parentPath == current) continue
            grouped.getOrPut(v.parentPath) { ArrayList() }.add(v)
        }
        return sortFolders(grouped.map { (dir, vids) -> toFolderItem(dir, vids) }, sortOption, descending)
    }

    private fun buildChildFolders(
        all: List<VideoEntity>,
        roots: Set<String>,
        currentDir: String?,
        sortOption: SortOption,
        descending: Boolean
    ): List<FolderItem> {
        val grouped = LinkedHashMap<String, MutableList<VideoEntity>>()
        if (currentDir == null) {
            roots.forEach { grouped.putIfAbsent(it, ArrayList()) }
            for (v in all) grouped[v.rootPath]?.add(v)
        } else {
            val prefix = "$currentDir${File.separator}"
            for (v in all) {
                if (!v.path.startsWith(prefix) || v.parentPath == currentDir) continue
                val slash = v.path.indexOf(File.separatorChar, prefix.length)
                if (slash > prefix.length) grouped.getOrPut(v.path.substring(0, slash)) { ArrayList() }.add(v)
            }
        }
        return sortFolders(grouped.map { (dir, vids) -> toFolderItem(dir, vids) }, sortOption, descending)
    }

    private fun toFolderItem(dirPath: String, videos: List<VideoEntity>): FolderItem {
        val dirFile = File(dirPath)
        var newest: VideoEntity? = null; var newCount = 0
        for (v in videos) { if (newest == null || v.lastModified > newest.lastModified) newest = v; if (v.playCount == 0) newCount++ }
        val parentLabel = dirFile.parentFile?.name.orEmpty().ifEmpty { "Storage" }
        return FolderItem(
            path = dirPath,
            name = dirFile.name.ifEmpty { dirPath },
            parentName = parentLabel,
            videoCount = videos.size,
            newCount = newCount,
            latestModified = newest?.lastModified ?: dirFile.lastModified(),
            coverVideoPath = newest?.path,
            coverThumbKey = newest?.let { "${it.path}_${it.lastModified}_${it.sizeBytes}" },
            subtitleLabel = "$parentLabel • ${videos.size} files"
        )
    }

    private fun sortFolders(items: List<FolderItem>, sortOption: SortOption, descending: Boolean): List<FolderItem> {
        val base = when (sortOption) {
            SortOption.MODIFIED -> items.sortedBy { it.latestModified }
            else -> items.map { it.name.lowercase(Locale.ROOT) to it }.sortedBy { it.first }.map { it.second }
        }
        return if (descending && (sortOption == SortOption.MODIFIED || sortOption == SortOption.NAME)) base.asReversed() else base
    }

    private fun sortEntities(list: List<VideoEntity>, sortOption: SortOption, descending: Boolean, shuffleSeed: Long): List<VideoEntity> {
        val base = when (sortOption) {
            SortOption.MODIFIED -> list.sortedBy { it.lastModified }
            SortOption.NAME -> list.map { it.name.lowercase(Locale.ROOT) to it }.sortedBy { it.first }.map { it.second }
            SortOption.PLAYED_TIME -> list.sortedBy { it.lastPlayedAt }
            SortOption.RATING -> list.sortedBy { it.rating }
            SortOption.DURATION -> list.sortedBy { it.durationMs }
            SortOption.SIZE -> list.sortedBy { it.sizeBytes }
            SortOption.CUSTOM -> return list.sortedWith(compareBy<VideoEntity> { it.customOrder }.thenByDescending { it.lastModified })
            SortOption.SHUFFLE -> return list.shuffled(Random(shuffleSeed))
        }
        return if (descending) base.asReversed() else base
    }
}
