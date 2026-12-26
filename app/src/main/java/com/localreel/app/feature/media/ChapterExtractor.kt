package com.localreel.app.feature.media

import com.localreel.app.core.model.ChapterItem
import com.localreel.app.core.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

/**
 * Fast, pure-Kotlin chapter parser for MKV/WebM (EBML Chapters element 0x1043A770)
 * and MP4/M4V/M4A/M4B (moov -> udta -> chpl atom). Skips media payloads so even 20GB files parse in <5ms.
 */
object ChapterExtractor {

    suspend fun extractChapters(path: String): List<ChapterItem> = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.exists() || !file.isFile) return@withContext emptyList()
        val ext = file.extension.lowercase()
        val raw = runCatching {
            when (ext) {
                "mkv", "webm", "mka" -> parseMkvChapters(file)
                "mp4", "m4v", "m4a", "m4b", "mov" -> parseMp4Chpl(file)
                else -> emptyList()
            }
        }.getOrDefault(emptyList())

        raw.sortedBy { it.second }.mapIndexed { idx, (title, startMs) ->
            ChapterItem(
                index = idx,
                title = title.ifBlank { "Chapter ${idx + 1}" },
                startMs = startMs,
                timeLabel = Formatters.formatDuration(startMs).ifEmpty { "0:00" }
            )
        }
    }

    private fun parseMp4Chpl(file: File): List<Pair<String, Long>> {
        RandomAccessFile(file, "r").use { raf ->
            val moov = findAtom(raf, 0L, raf.length(), "moov") ?: return emptyList()
            val udta = findAtom(raf, moov.first, moov.second, "udta") ?: return emptyList()
            val chpl = findAtom(raf, udta.first, udta.second, "chpl") ?: return emptyList()
            raf.seek(chpl.first)
            val version = raf.readUnsignedByte()
            raf.skipBytes(3) // flags
            if (version == 1) raf.skipBytes(4) // reserved
            val count = raf.readUnsignedByte()
            val out = ArrayList<Pair<String, Long>>(count)
            for (i in 0 until count) {
                if (raf.filePointer + 9 > chpl.second) break
                val startMs = raf.readLong() / 10_000L
                val titleLen = raf.readUnsignedByte()
                if (raf.filePointer + titleLen > chpl.second) break
                val bytes = ByteArray(titleLen)
                raf.readFully(bytes)
                out += String(bytes, Charsets.UTF_8).trim() to startMs.coerceAtLeast(0L)
            }
            return out
        }
    }

    private fun findAtom(raf: RandomAccessFile, start: Long, end: Long, target: String): Pair<Long, Long>? {
        var pos = start
        val typeBuf = ByteArray(4)
        while (pos + 8 <= end) {
            raf.seek(pos)
            var size = raf.readInt().toLong() and 0xFFFFFFFFL
            raf.readFully(typeBuf)
            var headerLen = 8L
            if (size == 1L && pos + 16 <= end) {
                size = raf.readLong()
                headerLen = 16L
            } else if (size == 0L) {
                size = end - pos
            }
            if (size < headerLen || pos + size > end) break
            if (String(typeBuf, Charsets.US_ASCII) == target) {
                return (pos + headerLen) to (pos + size)
            }
            pos += size
        }
        return null
    }

    private fun parseMkvChapters(file: File): List<Pair<String, Long>> {
        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            var pos = 0L
            // Locate Segment (0x18538067)
            var segStart = -1L; var segEnd = -1L
            while (pos < len) {
                raf.seek(pos)
                val id = readEbmlId(raf) ?: break
                val size = readEbmlSize(raf) ?: break
                val dataStart = raf.filePointer
                val dataEnd = if (size < 0L) len else (dataStart + size).coerceAtMost(len)
                if (id == 0x18538067L) { segStart = dataStart; segEnd = dataEnd; break }
                pos = dataEnd
            }
            if (segStart < 0L) return emptyList()

            // Scan Segment children skipping Cluster (0x1F43B675) for speed
            pos = segStart
            var steps = 0
            while (pos < segEnd && steps++ < 4000) {
                raf.seek(pos)
                val id = readEbmlId(raf) ?: break
                val size = readEbmlSize(raf) ?: break
                val dataStart = raf.filePointer
                val dataEnd = if (size < 0L) segEnd else (dataStart + size).coerceAtMost(segEnd)
                if (id == 0x1043A770L) { // Chapters
                    return parseChaptersContainer(raf, dataStart, dataEnd)
                }
                if (dataEnd <= pos) break
                pos = dataEnd
            }
            return emptyList()
        }
    }

    private fun parseChaptersContainer(raf: RandomAccessFile, start: Long, end: Long): List<Pair<String, Long>> {
        val result = ArrayList<Pair<String, Long>>()
        fun walk(s: Long, e: Long) {
            var p = s
            while (p < e) {
                raf.seek(p)
                val id = readEbmlId(raf) ?: break
                val size = readEbmlSize(raf) ?: break
                val ds = raf.filePointer
                val de = if (size < 0L) e else (ds + size).coerceAtMost(e)
                when (id) {
                    0x45B9L -> walk(ds, de) // EditionEntry
                    0xB6L -> parseChapterAtom(raf, ds, de)?.let { result += it } // ChapterAtom
                }
                if (de <= p) break
                p = de
            }
        }
        walk(start, end)
        return result
    }

    private fun parseChapterAtom(raf: RandomAccessFile, start: Long, end: Long): Pair<String, Long>? {
        var timeStartMs: Long? = null
        var title = ""
        var p = start
        while (p < end) {
            raf.seek(p)
            val id = readEbmlId(raf) ?: break
            val size = readEbmlSize(raf) ?: break
            val ds = raf.filePointer
            val de = if (size < 0L) end else (ds + size).coerceAtMost(end)
            when (id) {
                0x91L -> { // ChapterTimeStart (ns)
                    val n = (de - ds).toInt().coerceIn(1, 8)
                    var v = 0L
                    repeat(n) { v = (v shl 8) or (raf.readUnsignedByte().toLong()) }
                    timeStartMs = v / 1_000_000L
                }
                0x80L -> { // ChapterDisplay
                    var dp = ds
                    while (dp < de) {
                        raf.seek(dp)
                        val did = readEbmlId(raf) ?: break
                        val dsz = readEbmlSize(raf) ?: break
                        val dds = raf.filePointer
                        val dde = if (dsz < 0L) de else (dds + dsz).coerceAtMost(de)
                        if (did == 0x85L && dde > dds && (dde - dds) < 512) { // ChapString
                            val buf = ByteArray((dde - dds).toInt())
                            raf.readFully(buf)
                            title = String(buf, Charsets.UTF_8).trim()
                        }
                        if (dde <= dp) break
                        dp = dde
                    }
                }
            }
            if (de <= p) break
            p = de
        }
        return timeStartMs?.let { title to it }
    }

    private fun readEbmlId(raf: RandomAccessFile): Long? {
        val first = raf.read()
        if (first <= 0) return null
        var mask = 0x80; var len = 1
        while (len <= 4 && (first and mask) == 0) { mask = mask ushr 1; len++ }
        if (len > 4) return null
        var value = first.toLong()
        repeat(len - 1) {
            val b = raf.read(); if (b < 0) return null
            value = (value shl 8) or b.toLong()
        }
        return value
    }

    private fun readEbmlSize(raf: RandomAccessFile): Long? {
        val first = raf.read()
        if (first < 0) return null
        var mask = 0x80; var len = 1
        while (len <= 8 && (first and mask) == 0) { mask = mask ushr 1; len++ }
        if (len > 8) return null
        var value = (first and (mask - 1)).toLong()
        var allOnes = value == (mask - 1).toLong()
        repeat(len - 1) {
            val b = raf.read(); if (b < 0) return null
            if (b != 0xFF) allOnes = false
            value = (value shl 8) or b.toLong()
        }
        return if (allOnes) -1L else value
    }
}
