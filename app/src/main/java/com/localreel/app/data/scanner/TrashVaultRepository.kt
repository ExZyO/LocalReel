package com.localreel.app.data.scanner

import android.content.Context
import com.localreel.app.core.model.TrashItem
import com.localreel.app.core.model.VaultItem
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.Formatters
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.core.util.VaultCrypto
import com.localreel.app.data.db.BookmarkDao
import com.localreel.app.data.db.TrashDao
import com.localreel.app.data.db.TrashEntity
import com.localreel.app.data.db.VaultDao
import com.localreel.app.data.db.VaultEntity
import com.localreel.app.data.db.VideoDao
import com.localreel.app.data.db.VideoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Manages the 7-day Undo-Delete Trash Bin (.localreel_trash) and
 * Biometric Private Vault (.localreel_vault + .nomedia) with instant atomic file moves.
 */
class TrashVaultRepository(
    private val context: Context,
    private val videoDao: VideoDao,
    private val bookmarkDao: BookmarkDao,
    private val trashDao: TrashDao,
    private val vaultDao: VaultDao
) {
    val trashFlow: Flow<List<TrashItem>> = trashDao.observeAll().map { list ->
        val now = System.currentTimeMillis()
        list.map { e ->
            val ageMs = (now - e.deletedAt).coerceAtLeast(0L)
            val daysLeft = ((RETENTION_MS - ageMs) / DAY_MS).toInt().coerceIn(0, 7)
            TrashItem(
                trashPath = e.trashPath,
                originalPath = e.originalPath,
                originalName = e.originalName,
                displayName = Formatters.stripExtension(e.originalName),
                sizeLabel = Formatters.formatSize(e.sizeBytes),
                durationLabel = Formatters.formatDuration(e.durationMs),
                daysRemaining = daysLeft
            )
        }
    }

    val vaultFlow: Flow<List<VaultItem>> = vaultDao.observeAll().map { list ->
        list.map { e ->
            VaultItem(
                vaultPath = e.vaultPath,
                originalPath = e.originalPath,
                originalName = e.originalName,
                displayName = Formatters.stripExtension(e.originalName),
                sizeBytes = e.sizeBytes,
                durationMs = e.durationMs,
                sizeLabel = Formatters.formatSize(e.sizeBytes),
                durationLabel = Formatters.formatDuration(e.durationMs),
                lockedAt = e.lockedAt
            )
        }
    }

    suspend fun moveToTrash(paths: Collection<String>): List<String> = withContext(Dispatchers.IO) {
        val trashDir = ensureHiddenDir(TRASH_DIR_NAME)
        val movedEntities = ArrayList<TrashEntity>(paths.size)
        val removedOrigPaths = ArrayList<String>(paths.size)
        val now = System.currentTimeMillis()

        for (path in paths) {
            val src = File(path)
            val existing = videoDao.getByPath(path)
            if (!src.exists()) {
                removedOrigPaths += path
                continue
            }
            val dst = File(trashDir, "${UUID.randomUUID().toString().take(8)}_${src.name}")
            if (StorageAccess.moveFileSafely(src, dst)) {
                val entry = TrashEntity(
                    trashPath = dst.absolutePath,
                    originalPath = path,
                    originalName = src.name,
                    parentPath = existing?.parentPath ?: src.parent.orEmpty(),
                    rootPath = existing?.rootPath ?: src.parent.orEmpty(),
                    lastModified = existing?.lastModified ?: dst.lastModified(),
                    sizeBytes = existing?.sizeBytes ?: dst.length(),
                    durationMs = existing?.durationMs ?: 0L,
                    deletedAt = now,
                    customOrder = existing?.customOrder ?: 0,
                    lastPositionMs = existing?.lastPositionMs ?: 0L,
                    playCount = existing?.playCount ?: 0,
                    lastPlayedAt = existing?.lastPlayedAt ?: 0L,
                    rating = existing?.rating ?: 0
                )
                // Persist per-item immediately so a mid-batch kill never orphans trashed files.
                trashDao.upsert(entry)
                movedEntities += entry
                removedOrigPaths += path
            }
        }

        if (removedOrigPaths.isNotEmpty()) {
            removedOrigPaths.chunked(450).forEach { videoDao.deleteByPaths(it) }
            StorageAccess.syncMediaStore(context, removedOrigPaths)
        }
        movedEntities.map { it.trashPath }
    }

    suspend fun restoreFromTrash(trashPaths: Collection<String>): Int = withContext(Dispatchers.IO) {
        var restored = 0
        val toDelete = ArrayList<String>()
        val toRestoreVideos = ArrayList<VideoEntity>()
        val mediaSync = ArrayList<String>()

        for (tPath in trashPaths) {
            val entity = trashDao.getByPath(tPath) ?: continue
            val src = File(entity.trashPath)
            if (!src.exists()) { toDelete += tPath; continue }

            val target = uniqueDestination(File(entity.originalPath))
            if (StorageAccess.moveFileSafely(src, target)) {
                toDelete += tPath
                toRestoreVideos += VideoEntity(
                    path = target.absolutePath,
                    parentPath = target.parent.orEmpty(),
                    rootPath = entity.rootPath,
                    name = target.name,
                    lastModified = entity.lastModified,
                    sizeBytes = target.length(),
                    durationMs = entity.durationMs,
                    customOrder = entity.customOrder,
                    lastPositionMs = entity.lastPositionMs,
                    playCount = entity.playCount,
                    lastPlayedAt = entity.lastPlayedAt,
                    rating = entity.rating
                )
                if (target.absolutePath != entity.originalPath) {
                    bookmarkDao.remapVideoPath(entity.originalPath, target.absolutePath, target.name)
                }
                mediaSync += target.absolutePath
                restored++
            }
        }

        if (toDelete.isNotEmpty()) trashDao.deleteByPaths(toDelete)
        if (toRestoreVideos.isNotEmpty()) videoDao.upsertAll(toRestoreVideos)
        if (mediaSync.isNotEmpty()) StorageAccess.syncMediaStore(context, mediaSync)
        restored
    }

    suspend fun deleteFromTrashForever(trashPaths: Collection<String>): Int = withContext(Dispatchers.IO) {
        var count = 0
        val removed = ArrayList<String>()
        val origPaths = ArrayList<String>()
        for (tPath in trashPaths) {
            val entity = trashDao.getByPath(tPath)
            val f = File(tPath)
            if (!f.exists() || f.delete()) {
                removed += tPath
                if (entity != null) origPaths += entity.originalPath
                count++
            }
        }
        if (removed.isNotEmpty()) trashDao.deleteByPaths(removed)
        if (origPaths.isNotEmpty()) origPaths.chunked(450).forEach { bookmarkDao.deleteByVideoPaths(it) }
        count
    }

    suspend fun emptyTrash(): Int = withContext(Dispatchers.IO) {
        val all = trashDao.getAllSnapshot()
        deleteFromTrashForever(all.map { it.trashPath })
    }

    suspend fun purgeExpiredTrash(): Int = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - RETENTION_MS
        val expired = trashDao.getAllSnapshot().filter { it.deletedAt < cutoff }.map { it.trashPath }
        if (expired.isEmpty()) 0 else deleteFromTrashForever(expired)
    }

    suspend fun lockInVault(paths: Collection<String>): Int = withContext(Dispatchers.IO) {
        val vaultDir = ensureHiddenDir(VAULT_DIR_NAME)
        val locked = ArrayList<VaultEntity>(paths.size)
        val removedOrig = ArrayList<String>(paths.size)
        val now = System.currentTimeMillis()

        for (path in paths) {
            val src = File(path)
            if (!src.exists()) continue
            val existing = videoDao.getByPath(path)
            val dst = File(vaultDir, "${UUID.randomUUID().toString().take(12)}${VaultCrypto.VAULT_EXT}")
            if (VaultCrypto.encryptFile(context, src, dst)) {
                if (src.delete()) {
                    val entry = VaultEntity(
                        vaultPath = dst.absolutePath,
                        originalPath = path,
                        originalName = src.name,
                        parentPath = existing?.parentPath ?: src.parent.orEmpty(),
                        rootPath = existing?.rootPath ?: src.parent.orEmpty(),
                        lastModified = existing?.lastModified ?: dst.lastModified(),
                        sizeBytes = existing?.sizeBytes ?: dst.length(),
                        durationMs = existing?.durationMs ?: 0L,
                        lockedAt = now,
                        customOrder = existing?.customOrder ?: 0,
                        lastPositionMs = existing?.lastPositionMs ?: 0L,
                        playCount = existing?.playCount ?: 0,
                        lastPlayedAt = existing?.lastPlayedAt ?: 0L,
                        rating = existing?.rating ?: 0
                    )
                    vaultDao.upsert(entry)
                    locked += entry
                    removedOrig += path
                } else {
                    // Clean up orphaned ciphertext if the original could not be deleted.
                    runCatching { dst.delete() }
                }
            }
        }

        if (removedOrig.isNotEmpty()) {
            removedOrig.chunked(450).forEach { videoDao.deleteByPaths(it) }
            StorageAccess.syncMediaStore(context, removedOrig)
        }
        locked.size
    }

    suspend fun unhideFromVault(vaultPath: String): Boolean = withContext(Dispatchers.IO) {
        val entity = vaultDao.getByPath(vaultPath) ?: return@withContext false
        val src = File(entity.vaultPath)
        if (!src.exists()) { vaultDao.deleteByPath(vaultPath); return@withContext false }

        val target = uniqueDestination(File(entity.originalPath))
        if (!VaultCrypto.decryptFile(context, src, target)) return@withContext false
        runCatching { src.delete() }

        vaultDao.deleteByPath(vaultPath)
        videoDao.upsert(
            VideoEntity(
                path = target.absolutePath,
                parentPath = target.parent.orEmpty(),
                rootPath = entity.rootPath,
                name = target.name,
                lastModified = entity.lastModified,
                sizeBytes = target.length(),
                durationMs = entity.durationMs,
                customOrder = entity.customOrder,
                lastPositionMs = entity.lastPositionMs,
                playCount = entity.playCount,
                lastPlayedAt = entity.lastPlayedAt,
                rating = entity.rating
            )
        )
        if (target.absolutePath != entity.originalPath) {
            bookmarkDao.remapVideoPath(entity.originalPath, target.absolutePath, target.name)
        }
        StorageAccess.syncMediaStore(context, listOf(target.absolutePath))
        true
    }

    suspend fun deleteFromVaultForever(vaultPath: String): Boolean = withContext(Dispatchers.IO) {
        val file = File(vaultPath)
        if (!file.exists() || file.delete()) {
            vaultDao.deleteByPath(vaultPath)
            true
        } else false
    }

    fun vaultItemToVideoItem(v: VaultItem): VideoItem = VideoItem(
        path = v.vaultPath,
        parentPath = File(v.vaultPath).parent.orEmpty(),
        parentName = "Private Vault",
        rootPath = File(v.vaultPath).parent.orEmpty(),
        name = v.originalName,
        displayName = v.displayName,
        lastModified = v.lockedAt,
        sizeBytes = v.sizeBytes,
        durationMs = v.durationMs,
        customOrder = 0,
        lastPositionMs = 0L,
        playCount = 1,
        lastPlayedAt = v.lockedAt,
        rating = 0,
        sizeLabel = v.sizeLabel,
        durationLabel = v.durationLabel,
        modifiedLabel = Formatters.formatDate(v.lockedAt),
        thumbKey = "${v.vaultPath}_${v.lockedAt}_${v.sizeBytes}",
        isNew = false
    )

    private fun ensureHiddenDir(name: String): File {
        val dir = File(StorageAccess.rootStoragePath(), name)
        if (!dir.exists()) dir.mkdirs()
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        return dir
    }

    private fun uniqueDestination(preferred: File): File {
        if (!preferred.exists()) return preferred
        val base = Formatters.stripExtension(preferred.name)
        val ext = preferred.extension.let { if (it.isEmpty()) "" else ".$it" }
        var n = 1
        while (true) {
            val candidate = File(preferred.parentFile, "${base}_restored$n$ext")
            if (!candidate.exists()) return candidate
            n++
        }
    }

    companion object {
        const val TRASH_DIR_NAME = ".localreel_trash"
        const val VAULT_DIR_NAME = ".localreel_vault"
        private const val DAY_MS = 24L * 60L * 60L * 1000L
        private const val RETENTION_MS = 7L * DAY_MS
    }
}
