package com.localreel.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "trash_items")
data class TrashEntity(
    @PrimaryKey val trashPath: String,
    val originalPath: String,
    val originalName: String,
    val parentPath: String,
    val rootPath: String,
    val lastModified: Long,
    val sizeBytes: Long,
    val durationMs: Long,
    val deletedAt: Long,
    val customOrder: Int = 0,
    val lastPositionMs: Long = 0L,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val rating: Int = 0
)
