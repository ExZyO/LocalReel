package com.localreel.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "bookmarks",
    indices = [Index(value = ["videoPath"])]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val videoPath: String,
    val videoName: String,
    val positionMs: Long,
    val note: String,
    val createdAt: Long
)
