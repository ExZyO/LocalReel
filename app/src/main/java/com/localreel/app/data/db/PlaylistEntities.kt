package com.localreel.app.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val createdAt: Long
)

@Entity(
    tableName = "playlist_entries",
    primaryKeys = ["playlistId", "videoPath"],
    foreignKeys = [ForeignKey(entity = PlaylistEntity::class, parentColumns = ["id"], childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["playlistId", "position"]), Index(value = ["videoPath"])]
)
data class PlaylistEntryEntity(
    val playlistId: Long,
    val videoPath: String,
    val position: Int,
    val addedAt: Long
)
