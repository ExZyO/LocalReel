package com.localreel.app.feature.search

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.Locale

data class CatalogWriteEntry(
    val relativePath: String,
    val name: String,
    val isDir: Boolean,
    val sizeBytes: Long,
    val lastModified: Long
)

data class DecodedCatalogEntry(
    val index: Int,
    val relativePath: String,
    val name: String,
    val isDir: Boolean,
    val sizeBytes: Long,
    val lastModified: Long
)

/**
 * Zero-heap memory-mapped catalog text store (`catalog_v1.bin` + `catalog_v1.idx`).
 *
 * All searchable entry names and relative paths live in OS page cache via [MappedByteBuffer],
 * keeping Java heap near zero even for 10,000+ WebDAV/TorBox or local files.
 * Rows are decoded lazily on render via [decodeEntry].
 */
class MmapCatalogStore private constructor(
    private val raf: RandomAccessFile,
    private val mapped: MappedByteBuffer,
    val entryCount: Int,
    val builtAtMs: Long,
    val byteOffsets: LongArray,
    val byteLengths: IntArray,
    val isDirFlags: ByteArray,
    val sizeBytesArr: LongArray,
    val lastModifiedArr: LongArray,
    val isPureAsciiArr: ByteArray
) : AutoCloseable {

    private val allIndices: IntArray = IntArray(entryCount) { it }

    fun isDir(index: Int): Boolean = index in 0 until entryCount && isDirFlags[index].toInt() != 0
    fun sizeBytes(index: Int): Long = if (index in 0 until entryCount) sizeBytesArr[index] else 0L
    fun lastModified(index: Int): Long = if (index in 0 until entryCount) lastModifiedArr[index] else 0L

    /** Lazy row decoding: reads ONLY the single entry slice from OS page cache on UI render. */
    fun decodeEntry(index: Int): DecodedCatalogEntry? {
        if (index !in 0 until entryCount) return null
        val offLong = byteOffsets[index]
        val len = byteLengths[index]
        if (offLong < 0L || len <= 0 || offLong + len > mapped.capacity().toLong()) return null
        val off = offLong.toInt()
        val buf = mapped.duplicate()
        val bytes = ByteArray(len)
        buf.position(off)
        buf.get(bytes)
        val raw = String(bytes, Charsets.UTF_8)
        val sep = raw.indexOf('\t')
        val relPath = if (sep >= 0) raw.substring(0, sep) else raw
        val name = if (sep >= 0) raw.substring(sep + 1) else relPath.substringAfterLast('/')
        return DecodedCatalogEntry(index, relPath, name, isDir(index), sizeBytesArr[index], lastModifiedArr[index])
    }

    /**
     * Multi-token instant search backed by C++ ARM64 NEON SIMD over [MappedByteBuffer]
     * with automatic pure-Kotlin fallback for non-ASCII queries or JVM unit tests.
     */
    fun search(rawQuery: String, caseSensitive: Boolean = false, maxHits: Int = MediaSearchHitTable.MAX_STORED_HITS): MediaSearchHitTable {
        val tokens = rawQuery.trim()
            .replace(TOKEN_SEP_REGEX, " ")
            .split(' ')
            .filter { it.isNotEmpty() }
            .take(8)
        val table = MediaSearchHitTable(initialCapacity = 128, maxStoredHits = maxHits)
        if (tokens.isEmpty() || entryCount == 0) return table

        val allAscii = tokens.all { tok -> tok.all { ch -> ch.code in 1..127 } }
        if (allAscii && NativeMediaSearchBridge.isAvailable) {
            if (scanNativeAscii(tokens, caseSensitive, maxHits, table)) return table
        }
        scanKotlinFallback(tokens, allAscii, caseSensitive, maxHits, table)
        return table
    }

    private fun scanNativeAscii(
        tokens: List<String>,
        caseSensitive: Boolean,
        maxHits: Int,
        outTable: MediaSearchHitTable
    ): Boolean {
        val normalized = if (caseSensitive) tokens else tokens.map { it.lowercase(Locale.US) }
        val totalTokBytes = normalized.sumOf { it.length }
        if (totalTokBytes <= 0 || totalTokBytes > 4096) return false
        val packed = ByteArray(totalTokBytes)
        val tokOffsets = IntArray(normalized.size)
        val tokLengths = IntArray(normalized.size)
        var cursor = 0
        for (i in normalized.indices) {
            tokOffsets[i] = cursor
            val b = normalized[i].toByteArray(Charsets.US_ASCII)
            tokLengths[i] = b.size
            System.arraycopy(b, 0, packed, cursor, b.size)
            cursor += b.size
        }
        val safeMax = maxHits.coerceAtMost(entryCount)
        val outPacked = IntArray(safeMax * 3)
        val res = NativeMediaSearchBridge.scanEntriesMultiTokenAscii(
            mappedBuffer = mapped,
            entryOffsets = byteOffsets,
            entryLengths = byteLengths,
            entryIndices = allIndices,
            packedTokens = packed,
            tokenOffsets = tokOffsets,
            tokenLengths = tokLengths,
            caseSensitive = caseSensitive,
            maxHits = safeMax,
            outPackedHits = outPacked
        )
        if (res < 0L) return false
        val stored = (res ushr 32).toInt()
        val total = (res and 0xFFFFFFFFL).toInt()
        for (i in 0 until stored) {
            val base = i * 3
            val idx = outPacked[base]
            outTable.addHit(idx, outPacked[base + 1], outPacked[base + 2], isDir(idx))
        }
        if (total > stored) outTable.addOverflowCount(total - stored)
        return true
    }

    private fun scanKotlinFallback(
        tokens: List<String>,
        allAscii: Boolean,
        caseSensitive: Boolean,
        maxHits: Int,
        outTable: MediaSearchHitTable
    ) {
        val buf = mapped.duplicate()
        val normTokens = if (caseSensitive) tokens else tokens.map { it.lowercase(Locale.ROOT) }
        val asciiNeedles = if (allAscii) normTokens.map { it.toByteArray(Charsets.US_ASCII) } else null
        var scratch = ByteArray(512)
        for (idx in 0 until entryCount) {
            val len = byteLengths[idx]
            if (len <= 0) continue
            if (scratch.size < len) scratch = ByteArray(maxOf(len, scratch.size * 2))
            buf.position(byteOffsets[idx].toInt())
            buf.get(scratch, 0, len)
            if (asciiNeedles != null) {
                val firstPos = indexOfAscii(scratch, len, asciiNeedles[0], caseSensitive)
                if (firstPos < 0) continue
                var ok = true
                for (t in 1 until asciiNeedles.size) {
                    if (indexOfAscii(scratch, len, asciiNeedles[t], caseSensitive) < 0) { ok = false; break }
                }
                if (ok) outTable.addHit(idx, firstPos, firstPos + asciiNeedles[0].size, isDir(idx))
            } else {
                val text = String(scratch, 0, len, Charsets.UTF_8)
                val hay = if (caseSensitive) text else text.lowercase(Locale.ROOT)
                val firstPos = hay.indexOf(normTokens[0])
                if (firstPos < 0) continue
                var ok = true
                for (t in 1 until normTokens.size) {
                    if (!hay.contains(normTokens[t])) { ok = false; break }
                }
                if (ok) outTable.addHit(idx, firstPos, firstPos + normTokens[0].length, isDir(idx))
            }
            if (outTable.size >= maxHits && outTable.totalMatchCount >= maxHits + 10_000) break
        }
    }

    override fun close() {
        runCatching { raf.close() }
    }

    companion object {
        private const val MAGIC = 0x4C524331 // "LRC1"
        private const val VERSION = 1
        private val TOKEN_SEP_REGEX = Regex("[._\\-/\\\\]+")

        private fun binFile(dir: File, key: String): File = File(dir, "catalog_${key}_v1.bin")
        private fun idxFile(dir: File, key: String): File = File(dir, "catalog_${key}_v1.idx")

        fun writeAtomically(dir: File, key: String, entries: List<CatalogWriteEntry>): Boolean {
            return runCatching {
                dir.mkdirs()
                val binTmp = File(dir, "catalog_${key}_v1.bin.tmp")
                val idxTmp = File(dir, "catalog_${key}_v1.idx.tmp")
                val offsets = LongArray(entries.size)
                val lengths = IntArray(entries.size)
                val pureAscii = ByteArray(entries.size)
                var pos = 0L

                BufferedOutputStream(FileOutputStream(binTmp), 32 * 1024).use { out ->
                    for (i in entries.indices) {
                        val e = entries[i]
                        // Store "relativePath\tname" so searches match both folder path & filename
                        val payload = "${e.relativePath}\t${e.name}".toByteArray(Charsets.UTF_8)
                        var ascii = 1
                        for (b in payload) {
                            if ((b.toInt() and 0x80) != 0) { ascii = 0; break }
                        }
                        offsets[i] = pos
                        lengths[i] = payload.size
                        pureAscii[i] = ascii.toByte()
                        out.write(payload)
                        pos += payload.size
                    }
                    out.flush()
                }

                DataOutputStream(BufferedOutputStream(FileOutputStream(idxTmp), 16 * 1024)).use { out ->
                    out.writeInt(MAGIC)
                    out.writeInt(VERSION)
                    out.writeLong(System.currentTimeMillis())
                    out.writeInt(entries.size)
                    for (i in entries.indices) {
                        val e = entries[i]
                        out.writeLong(offsets[i])
                        out.writeInt(lengths[i])
                        out.writeByte(if (e.isDir) 1 else 0)
                        out.writeByte(pureAscii[i].toInt())
                        out.writeLong(e.sizeBytes)
                        out.writeLong(e.lastModified)
                    }
                    out.flush()
                }

                val targetBin = binFile(dir, key)
                val targetIdx = idxFile(dir, key)
                if (targetBin.exists()) targetBin.delete()
                if (targetIdx.exists()) targetIdx.delete()
                check(binTmp.renameTo(targetBin)) { "Failed to commit catalog bin" }
                check(idxTmp.renameTo(targetIdx)) { "Failed to commit catalog idx" }
                true
            }.getOrDefault(false)
        }

        fun openReadOnly(dir: File, key: String): MmapCatalogStore? {
            val bin = binFile(dir, key)
            val idx = idxFile(dir, key)
            if (!bin.exists() || !idx.exists() || bin.length() <= 0L) return null
            return runCatching {
                val offsets: LongArray
                val lengths: IntArray
                val isDirs: ByteArray
                val asciiArr: ByteArray
                val sizes: LongArray
                val modifieds: LongArray
                val count: Int
                val builtAt: Long

                DataInputStream(BufferedInputStream(FileInputStream(idx), 16 * 1024)).use { inp ->
                    if (inp.readInt() != MAGIC || inp.readInt() != VERSION) return null
                    builtAt = inp.readLong()
                    count = inp.readInt()
                    if (count < 0 || count > 2_000_000) return null
                    offsets = LongArray(count)
                    lengths = IntArray(count)
                    isDirs = ByteArray(count)
                    asciiArr = ByteArray(count)
                    sizes = LongArray(count)
                    modifieds = LongArray(count)
                    for (i in 0 until count) {
                        offsets[i] = inp.readLong()
                        lengths[i] = inp.readInt()
                        isDirs[i] = inp.readByte()
                        asciiArr[i] = inp.readByte()
                        sizes[i] = inp.readLong()
                        modifieds[i] = inp.readLong()
                    }
                }

                val raf = RandomAccessFile(bin, "r")
                val mapped = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0L, raf.length())
                NativeMediaSearchBridge.prefetchSafely(mapped)
                MmapCatalogStore(raf, mapped, count, builtAt, offsets, lengths, isDirs, sizes, modifieds, asciiArr)
            }.getOrNull()
        }

        private fun indexOfAscii(hay: ByteArray, hayLen: Int, needle: ByteArray, caseSensitive: Boolean): Int {
            val m = needle.size
            if (m <= 0 || hayLen < m) return -1
            val limit = hayLen - m
            val first = needle[0].toInt() and 0xFF
            for (i in 0..limit) {
                var hb = hay[i].toInt() and 0xFF
                if (!caseSensitive && hb in 65..90) hb += 32
                if (hb != first) continue
                var matched = true
                for (k in 1 until m) {
                    var cb = hay[i + k].toInt() and 0xFF
                    if (!caseSensitive && cb in 65..90) cb += 32
                    if (cb != (needle[k].toInt() and 0xFF)) { matched = false; break }
                }
                if (matched) return i
            }
            return -1
        }
    }
}
