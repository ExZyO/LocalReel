package com.localreel.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "vault_items")
data class VaultEntity(
    @PrimaryKey val vaultPath: String,
    val originalPath: String,
    val originalName: String,
    val parentPath: String,
    val rootPath: String,
    val lastModified: Long,
    val sizeBytes: Long,
    val durationMs: Long,
    val lockedAt: Long
)
