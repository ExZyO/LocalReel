package com.localreel.app

import com.localreel.app.data.scanner.selectNewEntryPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanNewEntriesTest {

    @Test
    fun insertOnlyExcludesExistingPaths() {
        val discovered = listOf("/a/one.mp4", "/a/two.mp4", "/a/three.mp3")
        val existing = setOf("/a/two.mp4")
        assertEquals(listOf("/a/one.mp4", "/a/three.mp3"), selectNewEntryPaths(discovered, existing))
    }

    @Test
    fun duplicatesFromNestedRootsInsertedOnce() {
        val discovered = listOf("/a/one.mp4", "/a/one.mp4", "/b/two.mp4", "/b/two.mp4")
        assertEquals(listOf("/a/one.mp4", "/b/two.mp4"), selectNewEntryPaths(discovered, emptySet()))
    }

    @Test
    fun emptyAndAllExistingSelectNothing() {
        assertTrue(selectNewEntryPaths(emptyList(), setOf("/a/one.mp4")).isEmpty())
        assertTrue(selectNewEntryPaths(listOf("/a/one.mp4"), setOf("/a/one.mp4")).isEmpty())
    }

    @Test
    fun orderPreservedForStableCustomOrder() {
        val discovered = listOf("/z/last.mp4", "/a/first.mp4", "/m/mid.mp4")
        assertEquals(discovered, selectNewEntryPaths(discovered, emptySet()))
    }
}
