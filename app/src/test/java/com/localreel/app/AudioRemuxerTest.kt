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
    fun detectsRenamedMp4WithAudioExtension() {
        // ftyp box: size(4) + "ftyp" + major brand
        val ftyp = byteArrayOf(0, 0, 0, 24) + "ftypisom".toByteArray(Charsets.US_ASCII)
        val renamed = fileWithHeader("song.mp3", ftyp)
        assertTrue(AudioRemuxer.isMp4Container(renamed))
        assertTrue(AudioRemuxer.shouldRemuxProactively(renamed.absolutePath))

        val realMp4 = fileWithHeader("clip.mp4", ftyp)
        assertFalse(AudioRemuxer.shouldRemuxProactively(realMp4.absolutePath))
    }

    @Test
    fun realMp3IsNotRemuxed() {
        val mp3 = fileWithHeader("song.mp3", "ID3".toByteArray(Charsets.US_ASCII) + ByteArray(9))
        assertFalse(AudioRemuxer.isMp4Container(mp3))
        assertFalse(AudioRemuxer.shouldRemuxProactively(mp3.absolutePath))
        assertTrue(AudioRemuxer.isAudioExtension("a/b/Song.FLAC"))
        assertFalse(AudioRemuxer.isAudioExtension("a/b/clip.mkv"))
    }

    @Test
    fun cacheNameStableAndKeyedByFileIdentity() {
        val a = AudioRemuxer.cacheFileName("/x/song.mp3", 115_000_000L, 42L)
        assertEquals(a, AudioRemuxer.cacheFileName("/x/song.mp3", 115_000_000L, 42L))
        assertTrue(a.endsWith(".m4a"))
        assertFalse(a == AudioRemuxer.cacheFileName("/x/song.mp3", 115_000_000L, 43L))
        assertFalse(a == AudioRemuxer.cacheFileName("/x/other.mp3", 115_000_000L, 42L))
    }
}
