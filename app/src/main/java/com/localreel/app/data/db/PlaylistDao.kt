package com.localreel.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlist_entries ORDER BY position ASC, addedAt ASC")
    fun observeAllEntries(): Flow<List<PlaylistEntryEntity>>

    @Query("SELECT * FROM playlists")
    suspend fun getPlaylistsSnapshot(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_entries")
    suspend fun getEntriesSnapshot(): List<PlaylistEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(entity: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEntries(entries: List<PlaylistEntryEntity>)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_entries WHERE playlistId = :playlistId")
    suspend fun maxPosition(playlistId: Long): Int

    @Query("DELETE FROM playlist_entries WHERE playlistId = :playlistId AND (videoPath = :path OR substr(videoPath, 1, length(:path) + 1) = :path || '|')")
    suspend fun removeEntry(playlistId: Long, path: String)

    @Query("DELETE FROM playlist_entries WHERE videoPath IN (:paths)")
    suspend fun deleteByVideoPaths(paths: List<String>)

    @Query("UPDATE playlist_entries SET videoPath = :newPath WHERE videoPath = :oldPath")
    suspend fun remapVideoPath(oldPath: String, newPath: String)
}
