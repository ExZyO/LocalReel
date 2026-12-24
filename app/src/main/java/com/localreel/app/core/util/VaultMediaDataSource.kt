package com.localreel.app.core.util

import android.content.Context
import android.media.MediaDataSource
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * O(1)-seekable MediaDataSource for AES-256-CTR encrypted (.lrv) Private Vault files.
 * Decodes thumbnails & scrub frames purely in RAM with zero unencrypted temp files on disk.
 */
class VaultMediaDataSource(context: Context, file: File) : MediaDataSource() {

    private val raf = RandomAccessFile(file, "r")
    private val iv: ByteArray
    private val plainSize: Long
    private val key = VaultCrypto.getOrCreateMasterKey(context)

    init {
        val header = ByteArray(VaultCrypto.HEADER_SIZE)
        if (raf.read(header) != VaultCrypto.HEADER_SIZE || !header.copyOf(8).contentEquals(VaultCrypto.MAGIC)) {
            runCatching { raf.close() }
            throw IOException("Invalid encrypted vault header")
        }
        iv = header.copyOfRange(8, VaultCrypto.HEADER_SIZE)
        plainSize = (file.length() - VaultCrypto.HEADER_SIZE).coerceAtLeast(0L)
    }

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size <= 0) return 0
        if (position < 0L || position >= plainSize) return -1
        val toRead = minOf(size.toLong(), plainSize - position).toInt()
        raf.seek(VaultCrypto.HEADER_SIZE + position)
        val encBuf = ByteArray(toRead)
        val n = raf.read(encBuf, 0, toRead)
        if (n <= 0) return -1
        return VaultCrypto.createSeekedDecryptCipher(key, iv, position).update(encBuf, 0, n, buffer, offset)
    }

    override fun getSize(): Long = plainSize

    @Synchronized
    override fun close() { runCatching { raf.close() } }
}
