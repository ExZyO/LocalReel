package com.localreel.app.data.scanner

import android.content.Context
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import com.localreel.app.core.util.Formatters
import com.localreel.app.data.db.VideoDao
import com.localreel.app.data.db.VideoEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** Insert-only selection: discovered paths not already in the library, deduped, order preserved. */
internal fun selectNewEntryPaths(discovered: List<String>, existingPaths: Set<String>): List<String> {
    val seen = HashSet<String>(discovered.size.coerceAtLeast(16))
    return discovered.filter { it !in existingPaths && seen.add(it) }
}

class VideoScanner(private val dao: VideoDao, private val context: Context? = null) {

    private val scanMutex = Mutex()
    private data class CandidateFile(val path: String, val parentPath: String, val rootPath: String, val name: String, val modified: Long, val size: Long, val prev: VideoEntity?, val order: Int)

    suspend fun syncRoots(rootPaths: Set<String>, showHidden: Boolean, respectNomedia: Boolean): Int = scanMutex.withLock {
        withContext(Dispatchers.IO) {
            if (rootPaths.isEmpty()) { dao.clearAll(); return@withContext 0 }
            val existing = dao.getAllSnapshot().associateBy { it.path }
            var nextOrder = (existing.values.maxOfOrNull { it.customOrder } ?: -1) + 1
            val discoveredPaths = HashSet<String>(existing.size.coerceAtLeast(64))
            val candidates = ArrayList<CandidateFile>(128)
            val scannedRoots = HashSet<String>(rootPaths.size)

            for (rootPath in rootPaths.sortedByDescending { it.length }) {
                val rootFile = File(rootPath)
                if (!rootFile.exists() || !rootFile.isDirectory) continue
                scannedRoots += rootPath
                rootFile.walkTopDown()
                    .onEnter { dir ->
                        val n = dir.name
                        if (n == TrashVaultRepository.TRASH_DIR_NAME || n == TrashVaultRepository.VAULT_DIR_NAME) return@onEnter false
                        if (!showHidden && n.startsWith(".") && dir.absolutePath != rootPath) return@onEnter false
                        if (respectNomedia && dir.absolutePath != rootPath && File(dir, ".nomedia").exists()) return@onEnter false
                        true
                    }
                    .forEach { file ->
                        if (!showHidden && file.name.startsWith(".")) return@forEach
                        if (!Formatters.isMediaFile(file)) return@forEach
                        val path = file.absolutePath
                        if (!discoveredPaths.add(path)) return@forEach
                        val modified = file.lastModified(); val size = file.length(); val prev = existing[path]
                        if (prev != null && prev.lastModified == modified && prev.sizeBytes == size && prev.rootPath == rootPath) return@forEach
                        candidates += CandidateFile(path, file.parent.orEmpty(), rootPath, file.name, modified, size, prev, prev?.customOrder ?: nextOrder++)
                    }
            }

            val mediaStoreDurations = if (candidates.any { it.prev == null || it.prev.sizeBytes != it.size || it.prev.durationMs <= 0L }) {
                loadMediaStoreDurations()
            } else emptyMap()

            val semaphore = Semaphore(4)
            val toUpsert = coroutineScope {
                candidates.map { c ->
                    async(Dispatchers.IO) {
                        val dur = when {
                            c.prev != null && c.prev.sizeBytes == c.size && c.prev.durationMs > 0L -> c.prev.durationMs
                            (mediaStoreDurations[c.path] ?: 0L) > 0L -> mediaStoreDurations[c.path] ?: 0L
                            else -> semaphore.withPermit { extractDurationMs(c.path) }
                        }
                        VideoEntity(c.path, c.parentPath, c.rootPath, c.name, c.modified, c.size, dur, c.order, c.prev?.lastPositionMs ?: 0L, c.prev?.playCount ?: 0, c.prev?.lastPlayedAt ?: 0L, c.prev?.rating ?: 0)
                    }
                }.awaitAll()
            }

            // Preserve metadata for unmounted/temporarily unreachable roots; only prune removed roots or scanned roots.
            val toRemove = existing.values.filter { entity ->
                entity.path !in discoveredPaths && (entity.rootPath !in rootPaths || entity.rootPath in scannedRoots)
            }.map { it.path }

            dao.applyScan(toRemove, toUpsert)
            discoveredPaths.size
        }
    }

    /**
     * Incremental scan: only files whose path is not already in the library are
     * processed/inserted. Known files are never reparsed or updated, missing
     * files are never deleted, and empty roots never clear the library.
     * Inserts happen in chunks, so cancelling keeps entries already added.
     * Returns the number of new entries added.
     */
    suspend fun scanNewEntries(
        rootPaths: Set<String>, showHidden: Boolean, respectNomedia: Boolean,
        onProgress: (scanned: Int, newFound: Int, added: Int) -> Unit = { _, _, _ -> }
    ): Int = scanMutex.withLock {
        withContext(Dispatchers.IO) {
            if (rootPaths.isEmpty()) return@withContext 0
            val job = currentCoroutineContext()
            val existing = dao.getAllSnapshot()
            val existingPaths = existing.mapTo(HashSet(existing.size.coerceAtLeast(64))) { it.path }
            var nextOrder = (existing.maxOfOrNull { it.customOrder } ?: -1) + 1
            val seen = HashSet<String>(64)
            val candidates = ArrayList<CandidateFile>(128)
            var scanned = 0
            for (rootPath in rootPaths.sortedByDescending { it.length }) {
                val rootFile = File(rootPath)
                if (!rootFile.exists() || !rootFile.isDirectory) continue
                rootFile.walkTopDown()
                    .onEnter { dir ->
                        val n = dir.name
                        if (n == TrashVaultRepository.TRASH_DIR_NAME || n == TrashVaultRepository.VAULT_DIR_NAME) return@onEnter false
                        if (!showHidden && n.startsWith(".") && dir.absolutePath != rootPath) return@onEnter false
                        if (respectNomedia && dir.absolutePath != rootPath && File(dir, ".nomedia").exists()) return@onEnter false
                        true
                    }
                    .forEach { file ->
                        if (!job.isActive) throw CancellationException("Scan cancelled")
                        if (!showHidden && file.name.startsWith(".")) return@forEach
                        if (!Formatters.isMediaFile(file)) return@forEach
                        val path = file.absolutePath
                        if (!seen.add(path)) return@forEach
                        scanned++
                        if (scanned % 100 == 0) onProgress(scanned, candidates.size, 0)
                        if (path in existingPaths) return@forEach
                        candidates += CandidateFile(path, file.parent.orEmpty(), rootPath, file.name, file.lastModified(), file.length(), null, nextOrder++)
                    }
            }
            currentCoroutineContext().ensureActive()
            onProgress(scanned, candidates.size, 0)
            if (candidates.isEmpty()) return@withContext 0
            val mediaStoreDurations = loadMediaStoreDurations()
            val semaphore = Semaphore(4)
            var added = 0
            for (chunk in candidates.chunked(25)) {
                currentCoroutineContext().ensureActive()
                val entities = coroutineScope {
                    chunk.map { c ->
                        async(Dispatchers.IO) {
                            val dur = (mediaStoreDurations[c.path] ?: 0L).takeIf { it > 0L }
                                ?: semaphore.withPermit { extractDurationMs(c.path) }
                            VideoEntity(c.path, c.parentPath, c.rootPath, c.name, c.modified, c.size, dur, c.order, 0L, 0, 0L, 0)
                        }
                    }.awaitAll()
                }
                // Chunk already extracted: persist insert-only (IGNORE) even if
                // cancel lands right here, so added entries are never lost and
                // existing rows are never replaced. Next chunk checks active.
                val inserted = withContext(NonCancellable) { dao.insertNewEntries(entities) }
                added += inserted
                onProgress(scanned, candidates.size, added)
            }
            added
        }
    }

    @Suppress("DEPRECATION")
    private fun loadMediaStoreDurations(): Map<String, Long> {
        val ctx = context?.applicationContext ?: return emptyMap()
        val result = HashMap<String, Long>(256)
        val projection = arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DURATION)
        for (uri in listOf(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)) {
            runCatching {
                ctx.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                    val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    val durIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
                    if (dataIdx < 0 || durIdx < 0) return@use
                    while (cursor.moveToNext()) {
                        val path = cursor.getString(dataIdx) ?: continue
                        val dur = cursor.getLong(durIdx)
                        if (dur > 0L) result[path] = dur
                    }
                }
            }
        }
        return result
    }

    private fun extractDurationMs(path: String): Long {
        val r = MediaMetadataRetriever()
        return try { r.setDataSource(path); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L }
        catch (_: Throwable) { 0L } finally { runCatching { r.release() } }
    }
}
