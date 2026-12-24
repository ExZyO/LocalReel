package com.localreel.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "videos",
    indices = [
        Index(value = ["parentPath", "lastModified"]),
        Index(value = ["rootPath", "customOrder"]),
        Index(value = ["lastPlayedAt"]),
        Index(value = ["rating"])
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
    val customOrder: Int,
    val lastPositionMs: Long = 0L,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val rating: Int = 0
)
