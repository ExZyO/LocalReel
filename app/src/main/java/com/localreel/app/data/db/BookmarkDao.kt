package com.localreel.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookmarkDao {

    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    suspend fun getAllSnapshot(): List<BookmarkEntity>

    @Query("SELECT * FROM bookmarks WHERE videoPath = :path ORDER BY positionMs ASC")
    fun observeForVideo(path: String): Flow<List<BookmarkEntity>>

    @Query("SELECT COUNT(*) FROM bookmarks WHERE videoPath = :path AND ABS(positionMs - :posMs) < 1500")
    suspend fun countNearby(path: String, posMs: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM bookmarks WHERE videoPath IN (:paths)")
    suspend fun deleteByVideoPaths(paths: List<String>)

    @Query("UPDATE bookmarks SET videoPath = :newPath, videoName = :newName WHERE videoPath = :oldPath")
    suspend fun remapVideoPath(oldPath: String, newPath: String, newName: String)
}
