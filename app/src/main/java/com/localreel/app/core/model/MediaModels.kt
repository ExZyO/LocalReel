package com.localreel.app.core.model

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList

@Immutable
data class VideoItem(
    val path: String,
    val parentPath: String,
    val parentName: String,
    val rootPath: String,
    val name: String,
    val displayName: String,
    val lastModified: Long,
    val sizeBytes: Long,
    val durationMs: Long,
    val customOrder: Int,
    val sizeLabel: String,
    val durationLabel: String,
    val modifiedLabel: String,
    val thumbKey: String
)

@Immutable
data class FolderItem(
    val path: String,
    val name: String,
    val parentName: String,
    val videoCount: Int,
    val latestModified: Long,
    val coverVideoPath: String?,
    val coverThumbKey: String?,
    val subtitleLabel: String
)

@Immutable
data class BrowserSnapshot(
    val currentDir: String?,
    val title: String,
    val folders: ImmutableList<FolderItem>,
    val videos: ImmutableList<VideoItem>,
    val totalVideoCount: Int
)

@Immutable
data class StorageDirItem(
    val path: String,
    val name: String,
    val childDirCount: Int
)

@Immutable
data class FeedLaunchRequest(
    val videos: ImmutableList<VideoItem>,
    val startIndex: Int,
    val sortOption: SortOption,
    val shuffleSeed: Long,
    val scopeDir: String?,
    val flatten: Boolean,
    val searchQuery: String
)

@Immutable
data class TrackChoice(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val selected: Boolean
)

@Immutable
data class MediaTechInfo(
    val resolution: String,
    val frameRate: String,
    val videoCodec: String,
    val videoBitrate: String,
    val audioCodec: String,
    val audioSpec: String,
    val audioBitrate: String
)
