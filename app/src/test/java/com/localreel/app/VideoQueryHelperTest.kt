package com.localreel.app

import com.localreel.app.core.model.BrowserViewMode
import com.localreel.app.core.model.LibraryCategory
import com.localreel.app.core.model.SortOption
import com.localreel.app.data.db.VideoEntity
import com.localreel.app.data.scanner.VideoQueryHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoQueryHelperTest {

    private val sampleEntities = listOf(
        VideoEntity("/root/Anime/ep1.mkv", "/root/Anime", "/root", "ep1.mkv", 1_000L, 500_000L, 1_200_000L, 0, 0L, 5, 5_000L, 5),
        VideoEntity("/root/Anime/ep2.mkv", "/root/Anime", "/root", "ep2.mkv", 2_000L, 700_000L, 120_000L, 1, 0L, 1, 2_000L, 2),
        VideoEntity("/root/Music/track.flac", "/root/Music", "/root", "track.flac", 3_000L, 300_000L, 240_000L, 2, 0L, 9, 9_000L, 4)
    )

    @Test
    fun hierarchyGroupsSubfoldersAndCountsCorrectly() {
        val snap = VideoQueryHelper.buildSnapshot(
            allEntities = sampleEntities, roots = setOf("/root"), category = LibraryCategory.FOLDERS,
            currentDir = "/root", viewMode = BrowserViewMode.HIERARCHY,
            sortOption = SortOption.NAME, descending = false, searchQuery = "", shuffleSeed = 1L,
            bookmarkedPaths = emptySet()
        )
        assertEquals(2, snap.folders.size)
        assertEquals("Anime", snap.folders[0].name)
        assertEquals(2, snap.folders[0].videoCount)
        assertEquals("Music", snap.folders[1].name)
        assertEquals(1, snap.folders[1].videoCount)
    }

    @Test
    fun smartCategoriesAndSearchFilterAccurately() {
        val topRated = VideoQueryHelper.buildSnapshot(
            allEntities = sampleEntities, roots = setOf("/root"), category = LibraryCategory.TOP_RATED,
            currentDir = null, viewMode = BrowserViewMode.ALL_FILES,
            sortOption = SortOption.RATING, descending = true, searchQuery = "", shuffleSeed = 1L,
            bookmarkedPaths = emptySet()
        )
        assertEquals(2, topRated.videos.size)
        assertEquals("ep1", topRated.videos[0].displayName)

        val longClips = VideoQueryHelper.buildSnapshot(
            allEntities = sampleEntities, roots = setOf("/root"), category = LibraryCategory.LONG_VIDEOS,
            currentDir = null, viewMode = BrowserViewMode.ALL_FILES,
            sortOption = SortOption.DURATION, descending = true, searchQuery = "", shuffleSeed = 1L,
            bookmarkedPaths = emptySet()
        )
        assertEquals(1, longClips.videos.size)
        assertEquals("ep1", longClips.videos[0].displayName)

        val searched = VideoQueryHelper.buildSnapshot(
            allEntities = sampleEntities, roots = setOf("/root"), category = LibraryCategory.FOLDERS,
            currentDir = "/root", viewMode = BrowserViewMode.HIERARCHY,
            sortOption = SortOption.NAME, descending = false, searchQuery = "flac", shuffleSeed = 1L,
            bookmarkedPaths = emptySet()
        )
        assertEquals(1, searched.videos.size)
        assertTrue(searched.videos[0].name.endsWith(".flac"))
    }

    @Test
    fun searchIsGlobalRegardlessOfCurrentFolderOrCategory() {
        // Inside /root/Music, searching a file that lives in /root/Anime must still find it.
        val fromOtherFolder = VideoQueryHelper.buildSnapshot(
            allEntities = sampleEntities, roots = setOf("/root"), category = LibraryCategory.FOLDERS,
            currentDir = "/root/Music", viewMode = BrowserViewMode.HIERARCHY,
            sortOption = SortOption.NAME, descending = false, searchQuery = "ep1", shuffleSeed = 1L,
            bookmarkedPaths = emptySet()
        )
        assertEquals(1, fromOtherFolder.videos.size)
        assertEquals("ep1.mkv", fromOtherFolder.videos[0].name)

        // From a smart category that excludes it (low rated), search must still find it.
        val fromCategory = VideoQueryHelper.buildSnapshot(
            allEntities = sampleEntities, roots = setOf("/root"), category = LibraryCategory.LOW_RATED,
            currentDir = null, viewMode = BrowserViewMode.ALL_FILES,
            sortOption = SortOption.NAME, descending = false, searchQuery = "track flac", shuffleSeed = 1L,
            bookmarkedPaths = emptySet()
        )
        assertEquals(1, fromCategory.videos.size)
        assertEquals("track.flac", fromCategory.videos[0].name)
    }
}
