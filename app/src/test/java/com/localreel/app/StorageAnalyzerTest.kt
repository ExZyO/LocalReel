package com.localreel.app

import com.localreel.app.feature.media.StorageAnalyzer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StorageAnalyzerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun detectsExactDuplicatesAndRejectsSameSizePartialCollision() = runBlocking {
        val root = tempFolder.newFolder("media")
        val sub = File(root, "copies").apply { mkdirs() }

        // 300 KB payload (> 3 * 64 KB so partial hash skips the gap between head/mid/tail)
        val basePayload = ByteArray(300 * 1024) { (it % 251).toByte() }
        val orig = File(root, "clip_a.mp4").apply { writeBytes(basePayload); setLastModified(1_000_000L) }
        val dupe = File(sub, "clip_a_copy.mp4").apply { writeBytes(basePayload); setLastModified(2_000_000L) }

        // Same size + identical head/mid/tail slices, differs ONLY at byte 80 KB (inside gap)
        val nearCollisionPayload = basePayload.copyOf().also { it[80 * 1024] = (it[80 * 1024].toInt() xor 0xFF).toByte() }
        File(sub, "clip_almost_same.mp4").writeBytes(nearCollisionPayload)

        // Audio file + ignored encrypted vault file + ignored .nomedia subfolder
        File(root, "song.flac").writeBytes(ByteArray(4096) { 7 })
        File(root, "secret.lrv").writeBytes(basePayload)
        val nomediaDir = File(root, "hidden_album").apply { mkdirs() }
        File(nomediaDir, ".nomedia").createNewFile()
        File(nomediaDir, "ignored.mp4").writeBytes(basePayload)

        val report = StorageAnalyzer.analyze(setOf(root.absolutePath), showHidden = false, respectNomedia = true)

        assertEquals(4, report.totalFiles)
        assertEquals(3, report.videoCount)
        assertEquals(1, report.audioCount)
        assertEquals(1, report.duplicateGroups.size)

        val group = report.duplicateGroups.first()
        assertEquals(2, group.files.size)
        assertEquals(orig.absolutePath, group.files[0].path)
        assertEquals(dupe.absolutePath, group.files[1].path)
        assertEquals(basePayload.size.toLong(), report.totalReclaimableBytes)
        assertTrue(report.typeStats.any { it.label == "MP4" && it.fileCount == 3 })
        assertTrue(report.typeStats.any { it.label == "FLAC" && it.fileCount == 1 })
    }

    @Test
    fun formatsBytesReadably() {
        assertEquals("512 B", StorageAnalyzer.formatBytes(512L))
        assertEquals("2.0 KB", StorageAnalyzer.formatBytes(2048L))
        assertEquals("1.5 MB", StorageAnalyzer.formatBytes(1_572_864L))
        assertEquals("1.50 GB", StorageAnalyzer.formatBytes(1_610_612_736L))
    }
}
