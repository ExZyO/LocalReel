package com.localreel.app.feature.media

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.coroutineContext

@Immutable
data class MediaFileEntry(
    val path: String,
    val name: String,
    val parentPath: String,
    val parentName: String,
    val extension: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val isAudio: Boolean
)

@Immutable
data class DuplicateGroup(
    val hashHex: String,
    val sizeBytes: Long,
    val files: List<MediaFileEntry>
) {
    val reclaimableBytes: Long get() = sizeBytes * (files.size - 1).coerceAtLeast(0)
}

@Immutable
data class FolderStorageStat(
    val folderPath: String,
    val folderName: String,
    val fileCount: Int,
    val totalBytes: Long,
    val shareFraction: Float
)

@Immutable
data class TypeStorageStat(
    val label: String,
    val fileCount: Int,
    val totalBytes: Long,
    val shareFraction: Float
)

@Immutable
data class StorageReport(
    val totalFiles: Int,
    val videoCount: Int,
    val audioCount: Int,
    val totalBytes: Long,
    val folderStats: List<FolderStorageStat>,
    val typeStats: List<TypeStorageStat>,
    val largestFiles: List<MediaFileEntry>,
    val duplicateGroups: List<DuplicateGroup>,
    val totalReclaimableBytes: Long,
    val scanDurationMs: Long
)

/**
 * Aves-inspired fast local storage analyzer & exact duplicate finder.
 * 3-stage duplicate pipeline (zero false positives):
 *   1. Group by exact byte size (eliminates unique-size files with 0 disk reads)
 *   2. Partial SHA-256 over head + middle + tail 64 KB slices (eliminates near-matches in ms)
 *   3. Full streaming SHA-256 verification on surviving collisions
 */
object StorageAnalyzer {

    private const val SLICE_BYTES = 64 * 1024
    private const val STREAM_BUF_BYTES = 128 * 1024
    private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "ts", "m2ts", "3gp", "flv", "wmv", "mpg", "mpeg")
    private val AUDIO_EXTS = setOf("mp3", "flac", "m4a", "m4b", "aac", "opus", "ogg", "wav", "wma", "alac", "aiff", "mka")
    private val SKIP_DIRS = setOf(".localreel_trash", ".localreel_vault", ".localreeltrash", ".localreelvault", ".thumbnails")

    suspend fun analyze(
        rootFolders: Set<String>,
        showHidden: Boolean = false,
        respectNomedia: Boolean = true,
        onProgress: (phase: String, scannedFiles: Int) -> Unit = { _, _ -> }
    ): StorageReport = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val seenCanonical = HashSet<String>()
        val seenDirs = HashSet<String>()
        val entries = ArrayList<MediaFileEntry>(256)

        onProgress("Scanning folders…", 0)
        for (root in rootFolders) {
            val dir = File(root)
            if (dir.exists() && dir.isDirectory) {
                walkDir(dir, showHidden, respectNomedia, seenCanonical, seenDirs, entries) { count ->
                    if (count % 100 == 0) onProgress("Scanning folders…", count)
                }
            }
        }
        coroutineContext.ensureActive()

        val totalBytes = entries.sumOf { it.sizeBytes }
        val safeTotal = totalBytes.coerceAtLeast(1L).toFloat()
        val audioCount = entries.count { it.isAudio }
        val videoCount = entries.size - audioCount

        val folderStats = entries
            .groupBy { it.parentPath }
            .map { (folderPath, list) ->
                val sum = list.sumOf { it.sizeBytes }
                FolderStorageStat(
                    folderPath = folderPath,
                    folderName = list.first().parentName,
                    fileCount = list.size,
                    totalBytes = sum,
                    shareFraction = (sum / safeTotal).coerceIn(0f, 1f)
                )
            }
            .sortedByDescending { it.totalBytes }
            .take(15)

        val typeStats = entries
            .groupBy { it.extension.uppercase(Locale.ROOT) }
            .map { (ext, list) ->
                val sum = list.sumOf { it.sizeBytes }
                TypeStorageStat(
                    label = ext,
                    fileCount = list.size,
                    totalBytes = sum,
                    shareFraction = (sum / safeTotal).coerceIn(0f, 1f)
                )
            }
            .sortedByDescending { it.totalBytes }
            .take(10)

        val largestFiles = entries.sortedByDescending { it.sizeBytes }.take(20)

        onProgress("Checking duplicates…", entries.size)
        val duplicateGroups = findExactDuplicates(entries)
        val reclaimable = duplicateGroups.sumOf { it.reclaimableBytes }

        StorageReport(
            totalFiles = entries.size,
            videoCount = videoCount,
            audioCount = audioCount,
            totalBytes = totalBytes,
            folderStats = folderStats,
            typeStats = typeStats,
            largestFiles = largestFiles,
            duplicateGroups = duplicateGroups,
            totalReclaimableBytes = reclaimable,
            scanDurationMs = (System.currentTimeMillis() - started).coerceAtLeast(1L)
        )
    }

    private suspend fun walkDir(
        dir: File,
        showHidden: Boolean,
        respectNomedia: Boolean,
        seenCanonical: MutableSet<String>,
        seenDirs: MutableSet<String>,
        out: MutableList<MediaFileEntry>,
        onCount: (Int) -> Unit
    ) {
        coroutineContext.ensureActive()
        val dirCanonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
        if (!seenDirs.add(dirCanonical)) return
        val children = dir.listFiles() ?: return
        if (respectNomedia && children.any { it.isFile && it.name.equals(".nomedia", ignoreCase = true) }) return

        for (child in children) {
            val name = child.name
            if (name.lowercase(Locale.ROOT) in SKIP_DIRS) continue
            if (!showHidden && name.startsWith(".")) continue
            if (child.isDirectory) {
                walkDir(child, showHidden, respectNomedia, seenCanonical, seenDirs, out, onCount)
            } else if (child.isFile) {
                val ext = child.extension.lowercase(Locale.ROOT)
                val isAudio = ext in AUDIO_EXTS
                if (!isAudio && ext !in VIDEO_EXTS) continue
                val canonical = runCatching { child.canonicalPath }.getOrDefault(child.absolutePath)
                if (!seenCanonical.add(canonical)) continue
                val parent = child.parentFile
                out += MediaFileEntry(
                    path = child.absolutePath,
                    name = name,
                    parentPath = parent?.absolutePath.orEmpty(),
                    parentName = parent?.name?.ifBlank { "Storage" } ?: "Storage",
                    extension = ext,
                    sizeBytes = child.length().coerceAtLeast(0L),
                    lastModified = child.lastModified(),
                    isAudio = isAudio
                )
                onCount(out.size)
            }
        }
    }

    private suspend fun findExactDuplicates(entries: List<MediaFileEntry>): List<DuplicateGroup> {
        val sizeBuckets = entries.filter { it.sizeBytes > 0L }.groupBy { it.sizeBytes }.values.filter { it.size > 1 }
        if (sizeBuckets.isEmpty()) return emptyList()

        val partialBuckets = ArrayList<List<MediaFileEntry>>()
        for (bucket in sizeBuckets) {
            coroutineContext.ensureActive()
            val byPartial = bucket.groupBy { partialFingerprint(File(it.path), it.sizeBytes) }
            for ((fp, list) in byPartial) {
                if (fp != null && list.size > 1) partialBuckets += list
            }
        }
        if (partialBuckets.isEmpty()) return emptyList()

        val confirmed = ArrayList<DuplicateGroup>()
        val streamBuf = ByteArray(STREAM_BUF_BYTES)
        for (bucket in partialBuckets) {
            coroutineContext.ensureActive()
            val byFull = HashMap<String?, MutableList<MediaFileEntry>>()
            for (entry in bucket) {
                val hash = fullSha256(File(entry.path), streamBuf)
                byFull.getOrPut(hash) { ArrayList() }.add(entry)
            }
            for ((hash, list) in byFull) {
                if (hash != null && list.size > 1) {
                    val ordered = list.sortedWith(compareBy<MediaFileEntry>({ it.lastModified }, { it.path.length }, { it.path }))
                    confirmed += DuplicateGroup(hashHex = hash, sizeBytes = ordered.first().sizeBytes, files = ordered)
                }
            }
        }
        return confirmed.sortedByDescending { it.reclaimableBytes }
    }

    private fun partialFingerprint(file: File, size: Long): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(size.toString().toByteArray(Charsets.UTF_8))
        val buf = ByteArray(SLICE_BYTES)
        RandomAccessFile(file, "r").use { raf ->
            if (size <= SLICE_BYTES * 3L) {
                while (true) {
                    val n = raf.read(buf); if (n <= 0) break
                    md.update(buf, 0, n)
                }
            } else {
                val offsets = longArrayOf(0L, (size - SLICE_BYTES) / 2L, size - SLICE_BYTES)
                for (off in offsets) {
                    raf.seek(off)
                    var rem = SLICE_BYTES
                    while (rem > 0) {
                        val n = raf.read(buf, 0, rem); if (n <= 0) break
                        md.update(buf, 0, n); rem -= n
                    }
                }
            }
        }
        toHex(md.digest())
    }.getOrNull()

    private suspend fun fullSha256(file: File, buf: ByteArray): String? {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { fis ->
                while (true) {
                    coroutineContext.ensureActive()
                    val n = fis.read(buf); if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            toHex(md.digest())
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private fun toHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) append("%02x".format(b))
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }
}
