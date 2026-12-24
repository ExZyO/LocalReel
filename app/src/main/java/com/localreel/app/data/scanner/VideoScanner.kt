package com.localreel.app.data.scanner

import android.media.MediaMetadataRetriever
import com.localreel.app.core.util.Formatters
import com.localreel.app.data.db.VideoDao
import com.localreel.app.data.db.VideoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class VideoScanner(private val dao: VideoDao) {

    private val scanMutex = Mutex()

    suspend fun syncRoots(
        rootPaths: Set<String>,
        showHidden: Boolean,
        respectNomedia: Boolean
    ): Int = scanMutex.withLock {
        withContext(Dispatchers.IO) {
            if (rootPaths.isEmpty()) {
                dao.clearAll()
                return@withContext 0
            }

            val existing = dao.getAllSnapshot().associateBy { it.path }
            var nextOrder = (existing.values.maxOfOrNull { it.customOrder } ?: -1) + 1
            val discoveredPaths = HashSet<String>(existing.size.coerceAtLeast(64))
            val toUpsert = ArrayList<VideoEntity>(128)
            val orderedRoots = rootPaths.sortedByDescending { it.length }

            for (rootPath in orderedRoots) {
                val rootFile = File(rootPath)
                if (!rootFile.exists() || !rootFile.isDirectory) continue

                rootFile.walkTopDown()
                    .onEnter { dir ->
                        val n = dir.name
                        if (n == TrashVaultRepository.TRASH_DIR_NAME || n == TrashVaultRepository.VAULT_DIR_NAME) {
                            return@onEnter false
                        }
                        if (!showHidden && n.startsWith(".") && dir.absolutePath != rootPath) return@onEnter false
                        if (respectNomedia && dir.absolutePath != rootPath && File(dir, ".nomedia").exists()) return@onEnter false
                        true
                    }
                    .forEach { file ->
                        if (!showHidden && file.name.startsWith(".")) return@forEach
                        if (!Formatters.isMediaFile(file)) return@forEach
                        val path = file.absolutePath
                        if (!discoveredPaths.add(path)) return@forEach

                        val modified = file.lastModified()
                        val size = file.length()
                        val prev = existing[path]

                        if (prev != null && prev.lastModified == modified && prev.sizeBytes == size && prev.rootPath == rootPath) {
                            return@forEach
                        }

                        val durationMs = if (prev != null && prev.sizeBytes == size && prev.durationMs > 0L) {
                            prev.durationMs
                        } else {
                            extractDurationMs(path)
                        }

                        toUpsert += VideoEntity(
                            path = path,
                            parentPath = file.parent.orEmpty(),
                            rootPath = rootPath,
                            name = file.name,
                            lastModified = modified,
                            sizeBytes = size,
                            durationMs = durationMs,
                            customOrder = prev?.customOrder ?: nextOrder++,
                            lastPositionMs = prev?.lastPositionMs ?: 0L,
                            playCount = prev?.playCount ?: 0,
                            lastPlayedAt = prev?.lastPlayedAt ?: 0L,
                            rating = prev?.rating ?: 0
                        )
                    }
            }

            val removedPaths = existing.keys.filterNot { it in discoveredPaths }
            removedPaths.chunked(BATCH_SIZE).forEach { dao.deleteByPaths(it) }
            toUpsert.chunked(BATCH_SIZE).forEach { dao.upsertAll(it) }
            discoveredPaths.size
        }
    }

    private fun extractDurationMs(path: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private companion object {
        const val BATCH_SIZE = 450
    }
}
