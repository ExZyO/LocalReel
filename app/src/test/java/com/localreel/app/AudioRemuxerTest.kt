package com.localreel.app

import com.localreel.app.feature.player.AudioRemuxer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AudioRemuxerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun fileWithHeader(name: String, header: ByteArray): File =
        File(tempFolder.root, name).apply { writeBytes(header + ByteArray(1024)) }

    @Test
    fun detectsRenamedMp4WithNonM4aAudioExtensionOnly() {
        val ftyp = byteArrayOf(0, 0, 0, 24) + "ftypisom".toByteArray(Charsets.US_ASCII)
        val renamedMp3 = fileWithHeader("song.mp3", ftyp)
        assertTrue(AudioRemuxer.isMp4Container(renamedMp3))
        assertTrue(AudioRemuxer.shouldRemuxProactively(renamedMp3.absolutePath))
        val realM4a = fileWithHeader("album_track.m4a", ftyp)
        assertTrue(AudioRemuxer.isMp4Container(realM4a))
        assertTrue(AudioRemuxer.isAudioExtension(realM4a.absolutePath))
        assertFalse(AudioRemuxer.shouldRemuxProactively(realM4a.absolutePath))
        val realM4b = fileWithHeader("audiobook.m4b", ftyp)
        assertTrue(AudioRemuxer.isMp4Container(realM4b))
        assertTrue(AudioRemuxer.isAudioExtension(realM4b.absolutePath))
        assertFalse(AudioRemuxer.shouldRemuxProactively(realM4b.absolutePath))
        val realMp4 = fileWithHeader("clip.mp4", ftyp)
        assertFalse(AudioRemuxer.shouldRemuxProactively(realMp4.absolutePath))
        val bogusFtyp = byteArrayOf(0x7F, 0x00, 0x00, 0x00) + "ftypisom".toByteArray(Charsets.US_ASCII)
        val bogusFile = fileWithHeader("corrupt.mp3", bogusFtyp)
        assertFalse(AudioRemuxer.isMp4Container(bogusFile))
    }

    @Test
    fun realMp3AndRemotePathsAreNotRemuxed() {
        val mp3 = fileWithHeader("song.mp3", "ID3".toByteArray(Charsets.US_ASCII) + ByteArray(9))
        assertFalse(AudioRemuxer.isMp4Container(mp3))
        assertFalse(AudioRemuxer.shouldRemuxProactively(mp3.absolutePath))
        assertTrue(AudioRemuxer.isAudioExtension("a/b/Song.FLAC"))
        assertFalse(AudioRemuxer.isAudioExtension("a/b/clip.mkv"))
        assertFalse(AudioRemuxer.isMisnamedAudioCandidate("net://smb/nas01/track.mp3"))
        assertFalse(AudioRemuxer.isMisnamedAudioCandidate("content://media/external/audio/1.mp3"))
        assertFalse(AudioRemuxer.isMisnamedAudioCandidate("yt://dQw4w9WgXcQ"))
    }

    @Test
    fun preservesShortFramePtsAndFixesBackwardJumps() {
        val frameDurUs = 21_333L
        val p0 = AudioRemuxer.nextMonotonicPtsUs(0L, 0L, frameDurUs, hasPrevious = false)
        val p1 = AudioRemuxer.nextMonotonicPtsUs(20_000L, p0, frameDurUs, hasPrevious = true)
        val p2 = AudioRemuxer.nextMonotonicPtsUs(40_000L, p1, frameDurUs, hasPrevious = true)
        assertEquals(0L, p0); assertEquals(20_000L, p1); assertEquals(40_000L, p2)
        val p3 = AudioRemuxer.nextMonotonicPtsUs(40_000L, p2, frameDurUs, hasPrevious = true)
        val p4 = AudioRemuxer.nextMonotonicPtsUs(10_000L, p3, frameDurUs, hasPrevious = true)
        assertEquals(61_333L, p3); assertEquals(82_666L, p4)
        assertEquals(0L, AudioRemuxer.nextMonotonicPtsUs(-500L, 0L, frameDurUs, hasPrevious = false))
    }

    @Test
    fun cacheNameStableAndPrunesOldestOverLimit() {
        val a = AudioRemuxer.cacheFileName("/x/song.mp3", 115_000_000L, 42L)
        assertEquals(a, AudioRemuxer.cacheFileName("/x/song.mp3", 115_000_000L, 42L))
        assertTrue(a.endsWith(".m4a"))
        assertFalse(a == AudioRemuxer.cacheFileName("/x/song.mp3", 115_000_000L, 43L))
        assertFalse(a == AudioRemuxer.cacheFileName("/x/other.mp3", 115_000_000L, 42L))
        val dir = tempFolder.newFolder("remux_cache")
        val f1 = File(dir, "old.m4a").apply { writeBytes(ByteArray(100)); setLastModified(1_000L) }
        val f2 = File(dir, "mid.m4a").apply { writeBytes(ByteArray(100)); setLastModified(2_000L) }
        val f3 = File(dir, "new.m4a").apply { writeBytes(ByteArray(100)); setLastModified(3_000L) }
        AudioRemuxer.pruneCacheIfNeeded(dir, maxBytes = 150L, keep = f3)
        assertFalse(f1.exists()); assertFalse(f2.exists()); assertTrue(f3.exists())
    }

    @Test
    fun detectsMp4WithBoxesBeforeFtypAndLargesize() {
        val ftyp = byteArrayOf(0, 0, 0, 24) + "ftypisom".toByteArray(Charsets.US_ASCII) + ByteArray(16)
        // free box before ftyp (some muxers emit this)
        val freeFirst = byteArrayOf(0, 0, 0, 16) + "free".toByteArray(Charsets.US_ASCII) + ByteArray(8) + ftyp
        assertTrue(AudioRemuxer.isMp4Container(fileWithHeader("free_first.mp3", freeFirst)))
        // moov first, no ftyp at all
        val moovFirst = byteArrayOf(0, 0, 0, 16) + "moov".toByteArray(Charsets.US_ASCII) + ByteArray(8)
        assertTrue(AudioRemuxer.isMp4Container(fileWithHeader("moov_first.mp3", moovFirst)))
        // largesize mdat box (size==1, 64-bit size follows)
        val largesize = byteArrayOf(0, 0, 0, 1) + "mdat".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(0, 0, 0, 0, 0, 0, 0, 32) + ByteArray(16)
        assertTrue(AudioRemuxer.isMp4Container(fileWithHeader("largesize.mp3", largesize)))
        // box size running past EOF is not a container
        val truncated = byteArrayOf(0, 0, 0x10, 0) + "free".toByteArray(Charsets.US_ASCII) + ByteArray(8)
        assertFalse(AudioRemuxer.isMp4Container(fileWithHeader("truncated.mp3", truncated)))
    }

    @Test
    fun cachedM4aValidationRejectsTruncatedAndRequiresMoov() {
        fun box(type: String, payload: Int): ByteArray {
            val size = 8 + payload
            return byteArrayOf((size shr 24).toByte(), (size shr 16).toByte(), (size shr 8).toByte(), size.toByte()) +
                type.toByteArray(Charsets.US_ASCII) + ByteArray(payload)
        }
        val valid = File(tempFolder.root, "valid.m4a").apply {
            writeBytes(box("ftyp", 16) + box("mdat", 64) + box("moov", 32))
        }
        assertTrue(AudioRemuxer.isValidCachedM4a(valid))
        // Truncated write: valid ftyp header, mdat runs past EOF, no moov.
        val truncated = File(tempFolder.root, "truncated.m4a").apply {
            writeBytes(box("ftyp", 16) + byteArrayOf(0, 0x10, 0, 0) + "mdat".toByteArray(Charsets.US_ASCII) + ByteArray(32))
        }
        assertTrue(AudioRemuxer.isMp4Container(truncated))
        assertFalse(AudioRemuxer.isValidCachedM4a(truncated))
        // Complete boxes but no moov is not a playable cache entry.
        val noMoov = File(tempFolder.root, "no_moov.m4a").apply {
            writeBytes(box("ftyp", 16) + box("mdat", 64))
        }
        assertFalse(AudioRemuxer.isValidCachedM4a(noMoov))
    }
}
