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
    val lastPositionMs: Long,
    val playCount: Int,
    val lastPlayedAt: Long,
    val rating: Int,
    val sizeLabel: String,
    val durationLabel: String,
    val modifiedLabel: String,
    val thumbKey: String,
    val isNew: Boolean
)

@Immutable
data class FolderItem(
    val path: String,
    val name: String,
    val parentName: String,
    val videoCount: Int,
    val newCount: Int,
    val latestModified: Long,
    val coverVideoPath: String?,
    val coverThumbKey: String?,
    val subtitleLabel: String
)

@Immutable
data class BookmarkItem(
    val id: Long,
    val videoPath: String,
    val videoName: String,
    val positionMs: Long,
    val positionLabel: String,
    val note: String,
    val createdAt: Long
)

@Immutable
data class TrashItem(
    val trashPath: String,
    val originalPath: String,
    val originalName: String,
    val displayName: String,
    val sizeLabel: String,
    val durationLabel: String,
    val daysRemaining: Int
)

@Immutable
data class VaultItem(
    val vaultPath: String,
    val originalPath: String,
    val originalName: String,
    val displayName: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val sizeLabel: String,
    val durationLabel: String,
    val lockedAt: Long
)

@Immutable
data class ChapterItem(val index: Int, val title: String, val startMs: Long, val timeLabel: String)

@Immutable
data class BrowserSnapshot(
    val currentDir: String?,
    val category: LibraryCategory,
    val title: String,
    val breadcrumb: String,
    val folders: ImmutableList<FolderItem>,
    val videos: ImmutableList<VideoItem>,
    val totalVideoCount: Int
)

@Immutable
data class StorageDirItem(val path: String, val name: String, val childDirCount: Int)

@Immutable
data class FeedLaunchRequest(
    val videos: ImmutableList<VideoItem>,
    val startIndex: Int,
    val startPositionMs: Long? = null,
    val sortOption: SortOption,
    val sortDescending: Boolean,
    val shuffleSeed: Long,
    val fromVault: Boolean = false,
    val sourceCategory: LibraryCategory? = null,
    val sourcePlaylistId: Long? = null
)

@Immutable
data class TrackChoice(val groupIndex: Int, val trackIndex: Int, val label: String, val selected: Boolean)

@Immutable
data class MediaTechInfo(
    val resolution: String,
    val frameRate: String,
    val videoCodec: String,
    val videoBitrate: String,
    val audioCodec: String,
    val audioSpec: String,
    val audioBitrate: String,
    val decoderMode: String
)

/**
 * Matches Poweramp's exact parametric EQ band schema:
 * type: 0=Low Shelf, 1=High Shelf, 2=Low Pass, 3=Peaking, 4=High Pass, 5=Band Pass
 * channels: 0=L+R, 1=Left, 2=Right
 */
@Immutable
data class ParametricBand(
    val type: Int = 3,
    val channels: Int = 0,
    val frequency: Float = 1000f,
    val q: Float = 0.707f,
    val gain: Float = 0f,
    val color: Int = 0
)

@Immutable
data class DspSettings(
    val eqEnabled: Boolean = false,
    val toneEnabled: Boolean = true,
    val limiterEnabled: Boolean = true,
    val parametricMode: Boolean = false,
    val preampDb: Float = 0f,
    val presetName: String = "Flat",
    val bandsDb: List<Float> = List(10) { 0f },
    val parametricBands: List<ParametricBand> = emptyList(),
    val bassBoost: Float = 0f,
    val trebleBoost: Float = 0f,
    val balance: Float = 0f,
    val stereoExpand: Float = 0f,
    val mono: Boolean = false,
    val volumeBoost: Int = 0,
    val autoLevel: Boolean = false,
    val nightMode: Boolean = false,
    val skipSilence: Boolean = false,
    val audioDelayMs: Int = 0,
    val replayGainMode: Int = 0
)

@Immutable
data class AudioRouteState(val route: AudioRouteType, val deviceName: String)

@Immutable
data class GitHubReleaseInfo(
    val tagName: String,
    val title: String,
    val body: String,
    val publishedAt: String,
    val apkUrl: String?,
    val apkName: String?,
    val apkSizeBytes: Long
)

@Immutable
data class GitHubRunInfo(
    val id: Long,
    val title: String,
    val status: String,
    val conclusion: String?,
    val updatedAt: String,
    val htmlUrl: String
)
