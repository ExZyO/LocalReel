package com.localreel.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Per-Video, Per-Folder, or Per-Category (Playlist) playback override.
 * - startFromBeginning: -1 = Inherit, 1 = Always Start from Beginning, 0 = Always Resume
 * - clipStartMs: -1L = unset, >= 0L = start playback at X ms
 * - clipEndMs: -1L = unset, > 0L = end/loop playback at Y ms
 */
@Entity(tableName = "playback_rules")
data class PlaybackRuleEntity(
    @PrimaryKey val targetKey: String,
    val targetType: String,
    val startFromBeginning: Int = INHERIT,
    val clipStartMs: Long = UNSET_MS,
    val clipEndMs: Long = UNSET_MS
) {
    fun isEmpty(): Boolean = startFromBeginning == INHERIT && clipStartMs < 0L && clipEndMs < 0L

    companion object {
        const val INHERIT = -1
        const val RESUME = 0
        const val FROM_BEGINNING = 1
        const val UNSET_MS = -1L

        const val TYPE_VIDEO = "VIDEO"
        const val TYPE_FOLDER = "FOLDER"
        const val TYPE_CATEGORY = "CATEGORY"
        const val TYPE_PLAYLIST = "PLAYLIST"

        fun videoKey(path: String) = "$TYPE_VIDEO:$path"
        fun folderKey(path: String) = "$TYPE_FOLDER:$path"
        fun categoryKey(catName: String) = "$TYPE_CATEGORY:$catName"
        fun playlistKey(id: Long) = "$TYPE_PLAYLIST:$id"
    }
}
