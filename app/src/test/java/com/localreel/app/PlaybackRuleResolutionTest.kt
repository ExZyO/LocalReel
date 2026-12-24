package com.localreel.app

import com.localreel.app.core.model.LibraryCategory
import com.localreel.app.data.db.PlaybackRuleEntity
import com.localreel.app.data.scanner.PlaybackRuleStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRuleResolutionTest {

    @Test
    fun priorityChainVideoOverridesFolderPlaylistCategoryGlobal() {
        val catKey = PlaybackRuleEntity.categoryKey(LibraryCategory.ALL_VIDEOS.name)
        val plKey = PlaybackRuleEntity.playlistKey(7L)
        val parentKey = PlaybackRuleEntity.folderKey("/storage/emulated/0/Movies")
        val subKey = PlaybackRuleEntity.folderKey("/storage/emulated/0/Movies/Anime")
        val videoPath = "/storage/emulated/0/Movies/Anime/ep1.mkv"
        val vidKey = PlaybackRuleEntity.videoKey(videoPath)

        val rules = mapOf(
            catKey to PlaybackRuleEntity(catKey, PlaybackRuleEntity.TYPE_CATEGORY, PlaybackRuleEntity.FROM_BEGINNING, 5_000L, 120_000L),
            plKey to PlaybackRuleEntity(plKey, PlaybackRuleEntity.TYPE_PLAYLIST, PlaybackRuleEntity.INHERIT, 10_000L, PlaybackRuleEntity.UNSET_MS),
            parentKey to PlaybackRuleEntity(parentKey, PlaybackRuleEntity.TYPE_FOLDER, PlaybackRuleEntity.INHERIT, PlaybackRuleEntity.UNSET_MS, 90_000L),
            subKey to PlaybackRuleEntity(subKey, PlaybackRuleEntity.TYPE_FOLDER, PlaybackRuleEntity.RESUME, 15_000L, PlaybackRuleEntity.UNSET_MS),
            vidKey to PlaybackRuleEntity(vidKey, PlaybackRuleEntity.TYPE_VIDEO, PlaybackRuleEntity.INHERIT, 20_000L, PlaybackRuleEntity.UNSET_MS)
        )

        val eff = PlaybackRuleStore.resolveFromMap(rules, videoPath, LibraryCategory.ALL_VIDEOS, globalStartFromBeginning = true, playlistId = 7L)
        assertFalse("Subfolder RESUME should override category & global", eff.startFromBeginning)
        assertEquals("Video start should win", 20_000L, eff.clipStartMs)
        assertEquals("Parent folder end should inherit when video/subfolder unset", 90_000L, eff.clipEndMs)
        assertTrue(eff.hasCustomWindow)
    }

    @Test
    fun invalidEndBeforeStartIsIgnored() {
        val videoPath = "/storage/emulated/0/clip.mp4"
        val key = PlaybackRuleEntity.videoKey(videoPath)
        val rules = mapOf(key to PlaybackRuleEntity(key, PlaybackRuleEntity.TYPE_VIDEO, PlaybackRuleEntity.INHERIT, 30_000L, 20_000L))
        val eff = PlaybackRuleStore.resolveFromMap(rules, videoPath, null, globalStartFromBeginning = false)
        assertEquals(30_000L, eff.clipStartMs)
        assertNull("End <= Start must be dropped", eff.clipEndMs)
    }

    @Test
    fun fallsBackToGlobalSettingWhenNoRuleMatches() {
        val effTrue = PlaybackRuleStore.resolveFromMap(emptyMap(), "/a/b.mp4", null, globalStartFromBeginning = true)
        val effFalse = PlaybackRuleStore.resolveFromMap(emptyMap(), "/a/b.mp4", null, globalStartFromBeginning = false)
        assertTrue(effTrue.startFromBeginning)
        assertFalse(effFalse.startFromBeginning)
        assertFalse(effTrue.hasCustomWindow)
    }
}
