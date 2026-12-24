package com.localreel.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "videos",
    indices = [
        Index(value = ["parentPath", "lastModified"]),
        Index(value = ["rootPath", "customOrder"])
    ]
)
data class VideoEntity(
    @PrimaryKey val path: String,
    val parentPath: String,
    val rootPath: String,
    val name: String,
    val lastModified: Long,
    val sizeBytes: Long,
    val durationMs: Long,
    val customOrder: Int
)
