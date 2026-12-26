package com.localreel.app

import com.localreel.app.feature.network.NetworkCatalogIndexer
import com.localreel.app.feature.network.NetworkMediaClient
import com.localreel.app.feature.network.NetworkSortMode
import com.localreel.app.feature.search.CatalogWriteEntry
import com.localreel.app.feature.search.MmapCatalogStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MmapCatalogSearchTest {

    @Test
    fun writesReadsAndSearchesMultiTokenAsciiAndUnicodeLazily() {
        val dir = File(System.getProperty("java.io.tmpdir"), "localreel_mmap_test_${System.nanoTime()}")
        try {
            val entries = listOf(
                CatalogWriteEntry("Movies/Dune.Part.Two.2024.2160p.mkv", "Dune.Part.Two.2024.2160p.mkv", false, 8_000_000_000L, 1_700_000_300L),
                CatalogWriteEntry("Movies/Dune.2021.1080p.mp4", "Dune.2021.1080p.mp4", false, 2_500_000_000L, 1_700_000_100L),
                CatalogWriteEntry("Anime/進撃の巨人", "進撃の巨人", true, 0L, 1_700_000_500L),
                CatalogWriteEntry("Movies/Dune Collection", "Dune Collection", true, 0L, 1_700_000_200L)
            )
            assertTrue(MmapCatalogStore.writeAtomically(dir, "torbox_test", entries))

            MmapCatalogStore.openReadOnly(dir, "torbox_test").use { store ->
                assertNotNull(store)
                val s = store ?: return
                assertEquals(4, s.entryCount)

                // Multi-token ASCII search matches folder path + filename
                val hits = s.search("dune 2160p")
                assertEquals(1, hits.size)
                assertEquals(1, hits.totalMatchCount)
                val decoded = s.decodeEntry(hits.entryIndices[0])
                assertEquals("Dune.Part.Two.2024.2160p.mkv", decoded?.name)

                // Unicode fallback query works cleanly
                val jpHits = s.search("進撃")
                assertEquals(1, jpHits.size)
                assertEquals("進撃の巨人", s.decodeEntry(jpHits.entryIndices[0])?.name)

                // Sort by size keeps folders first, then largest video first
                val (sortedBySize, total) = NetworkCatalogIndexer.searchSortedIndices(s, "dune", NetworkSortMode.SIZE_LARGE)
                assertEquals(3, total)
                assertTrue(s.isDir(sortedBySize[0])) // "Dune Collection" folder first
                assertEquals("Dune.Part.Two.2024.2160p.mkv", s.decodeEntry(sortedBySize[1])?.name)
                assertEquals("Dune.2021.1080p.mp4", s.decodeEntry(sortedBySize[2])?.name)

                // Sort by date oldest puts 2021 before 2024 after folder
                val (sortedByDateOld, _) = NetworkCatalogIndexer.searchSortedIndices(s, "dune", NetworkSortMode.DATE_OLD)
                assertTrue(s.isDir(sortedByDateOld[0]))
                assertEquals("Dune.2021.1080p.mp4", s.decodeEntry(sortedByDateOld[1])?.name)
                assertEquals("Dune.Part.Two.2024.2160p.mkv", s.decodeEntry(sortedByDateOld[2])?.name)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun parsesWebDavLastModifiedDates() {
        val rfc1123 = NetworkMediaClient.parseWebDavDate("Sat, 26 Dec 2026 22:00:00 GMT")
        val iso = NetworkMediaClient.parseWebDavDate("2026-12-26T22:00:00Z")
        assertTrue(rfc1123 > 0L)
        assertEquals(rfc1123, iso)
        assertEquals(0L, NetworkMediaClient.parseWebDavDate("not-a-date"))
    }
}
