package com.localreel.app.core.util

import android.content.Context
import android.media.MediaDataSource
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec

/**
 * Zero-allocation, O(1)-seekable MediaDataSource for AES-256-CTR encrypted (.lrv) Vault files.
 * Reuses a single Cipher instance and scratch buffer; sequential reads skip Cipher.init() entirely.
 */
class VaultMediaDataSource(context: Context, file: File) : MediaDataSource() {

    private val raf = RandomAccessFile(file, "r")
    private val iv: ByteArray
    private val plainSize: Long
    private val key = VaultCrypto.getOrCreateMasterKey(context)
    private val cipher: Cipher = Cipher.getInstance("AES/CTR/NoPadding")
    private var scratch = ByteArray(64 * 1024)
    private val zeroBlock = ByteArray(16)
    private var nextExpectedPos: Long = -1L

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
        if (scratch.size < toRead) scratch = ByteArray(toRead)

        if (position != nextExpectedPos) {
            raf.seek(VaultCrypto.HEADER_SIZE + position)
            val blockOffset = position / 16L
            val intraBlock = (position % 16L).toInt()
            cipher.init(Cipher.DECRYPT_MODE, key, IvParameterSpec(VaultCrypto.addCounterToIv(iv, blockOffset)))
            if (intraBlock > 0) cipher.update(zeroBlock, 0, intraBlock)
        }

        val n = raf.read(scratch, 0, toRead)
        if (n <= 0) { nextExpectedPos = -1L; return -1 }
        val dec = cipher.update(scratch, 0, n, buffer, offset)
        nextExpectedPos = position + n
        return dec
    }

    override fun getSize(): Long = plainSize

    @Synchronized
    override fun close() {
        nextExpectedPos = -1L
        runCatching { raf.close() }
    }
}
