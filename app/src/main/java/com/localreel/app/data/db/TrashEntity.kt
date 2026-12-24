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
    val deletedAt: Long
)
