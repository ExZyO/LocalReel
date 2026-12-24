package com.localreel.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaybackRuleDao {
    @Query("SELECT * FROM playback_rules")
    fun observeAll(): Flow<List<PlaybackRuleEntity>>

    @Query("SELECT * FROM playback_rules")
    suspend fun getAllSnapshot(): List<PlaybackRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: PlaybackRuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rules: List<PlaybackRuleEntity>)

    @Query("DELETE FROM playback_rules WHERE targetKey = :key")
    suspend fun deleteByKey(key: String)

    @Query("DELETE FROM playback_rules WHERE targetKey IN (:keys)")
    suspend fun deleteByKeys(keys: List<String>)

    @Query("DELETE FROM playback_rules")
    suspend fun deleteAll()
}
