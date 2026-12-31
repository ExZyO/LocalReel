package com.localreel.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoDao {

    @Query("SELECT * FROM videos")
    fun observeAll(): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos")
    suspend fun getAllSnapshot(): List<VideoEntity>

    @Query("SELECT * FROM videos WHERE path = :path LIMIT 1")
    suspend fun getByPath(path: String): VideoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<VideoEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: VideoEntity)

    @Query("DELETE FROM videos WHERE path IN (:paths)")
    suspend fun deleteByPaths(paths: List<String>)

    @Query("DELETE FROM videos WHERE path = :path")
    suspend fun deleteByPath(path: String)

    @Query("DELETE FROM videos")
    suspend fun clearAll()

    @Query("UPDATE videos SET customOrder = :order WHERE path = :path")
    suspend fun updateCustomOrder(path: String, order: Int)

    @Query("UPDATE videos SET lastPositionMs = :posMs, lastPlayedAt = :playedAt WHERE path = :path")
    suspend fun updateProgress(path: String, posMs: Long, playedAt: Long)

    @Query("UPDATE videos SET playCount = playCount + 1, lastPlayedAt = :playedAt WHERE path = :path")
    suspend fun incrementPlayCount(path: String, playedAt: Long)

    @Query("UPDATE videos SET rating = :rating WHERE path = :path")
    suspend fun updateRating(path: String, rating: Int)

    @Query("UPDATE videos SET rating = :rating, playCount = :playCount, lastPlayedAt = :playedAt, lastPositionMs = :lastPosMs WHERE path = :path")
    suspend fun applyImportedStats(path: String, rating: Int, playCount: Int, playedAt: Long, lastPosMs: Long)

    @Transaction
    suspend fun replaceRenamed(oldPath: String, updated: VideoEntity) {
        deleteByPath(oldPath); upsert(updated)
    }

    @Transaction
    suspend fun replaceBatch(oldPaths: List<String>, updated: List<VideoEntity>) {
        if (oldPaths.isNotEmpty()) oldPaths.chunked(450).forEach { deleteByPaths(it) }
        if (updated.isNotEmpty()) updated.chunked(450).forEach { upsertAll(it) }
    }

    /** Insert-only: existing rows (same path) are ignored, never replaced/merged. Row id -1 = ignored. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNewOnly(items: List<VideoEntity>): List<Long>

    /** Returns how many rows were actually inserted. Empty input is a no-op. */
    @Transaction
    suspend fun insertNewEntries(items: List<VideoEntity>): Int {
        if (items.isEmpty()) return 0
        return items.chunked(450).sumOf { chunk -> insertNewOnly(chunk).count { it != -1L } }
    }

    @Transaction
    suspend fun applyScan(removedPaths: List<String>, upserted: List<VideoEntity>) {
        if (removedPaths.isNotEmpty()) {
            removedPaths.chunked(450).forEach { deleteByPaths(it) }
        }
        if (upserted.isNotEmpty()) {
            val latestByPath = getAllSnapshot().associateBy { it.path }
            val merged = upserted.map { item ->
                val cur = latestByPath[item.path]
                if (cur != null) {
                    item.copy(
                        customOrder = cur.customOrder,
                        lastPositionMs = maxOf(item.lastPositionMs, cur.lastPositionMs),
                        playCount = maxOf(item.playCount, cur.playCount),
                        lastPlayedAt = maxOf(item.lastPlayedAt, cur.lastPlayedAt),
                        rating = if (cur.rating > 0) cur.rating else item.rating
                    )
                } else item
            }
            merged.chunked(450).forEach { upsertAll(it) }
        }
    }

    @Transaction
    suspend fun persistCustomOrder(orderedPaths: List<String>) {
        orderedPaths.forEachIndexed { index, path -> updateCustomOrder(path, index) }
    }
}
