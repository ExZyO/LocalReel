package com.localreel.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TrashDao {

    @Query("SELECT * FROM trash_items ORDER BY deletedAt DESC")
    fun observeAll(): Flow<List<TrashEntity>>

    @Query("SELECT * FROM trash_items")
    suspend fun getAllSnapshot(): List<TrashEntity>

    @Query("SELECT * FROM trash_items WHERE trashPath = :trashPath LIMIT 1")
    suspend fun getByPath(trashPath: String): TrashEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: TrashEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<TrashEntity>)

    @Query("DELETE FROM trash_items WHERE trashPath IN (:paths)")
    suspend fun deleteByPaths(paths: List<String>)

    @Query("DELETE FROM trash_items")
    suspend fun clearAll()
}
