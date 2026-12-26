package com.localreel.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface VaultDao {

    @Query("SELECT * FROM vault_items ORDER BY lockedAt DESC")
    fun observeAll(): Flow<List<VaultEntity>>

    @Query("SELECT * FROM vault_items WHERE vaultPath = :vaultPath LIMIT 1")
    suspend fun getByPath(vaultPath: String): VaultEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: VaultEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<VaultEntity>)

    @Query("DELETE FROM vault_items WHERE vaultPath = :vaultPath")
    suspend fun deleteByPath(vaultPath: String)
}
