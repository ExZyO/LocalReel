package com.localreel.app.feature.player

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.graphics.ImageBitmap
import com.localreel.app.LocalReelApp
import com.localreel.app.core.model.ChapterItem
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.Formatters
import com.localreel.app.feature.media.ChapterExtractor
import com.localreel.app.feature.media.ScrubPreviewEngine
import com.localreel.app.feature.media.WaveformExtractor
import kotlinx.coroutines.delay

enum class FeedModal { NONE, SORT, TRACKS, SPEED, EQ, SLEEP, BOOKMARKS, CHAPTERS, TRIM, INFO, RULE, PLAYLIST }

@Composable
fun FeedMediaMetadataEffects(
    app: LocalReelApp,
    request: FeedLaunchRequest,
    currentIndex: Int,
    activeVideo: VideoItem?,
    scrubTargetMs: Long?,
    consumeRenamedPath: (String) -> Boolean,
    onResetClipUi: () -> Unit,
    onChaptersLoaded: (List<ChapterItem>) -> Unit,
    onWaveformLoaded: (FloatArray?) -> Unit,
    onResumeBanner: (Long?) -> Unit,
    onPreviewBitmap: (ImageBitmap?) -> Unit
) {
    val previewEngine = remember(app) { ScrubPreviewEngine(app) }
    DisposableEffect(Unit) { onDispose { previewEngine.release() } }

    LaunchedEffect(currentIndex, activeVideo?.path) {
        val currentPath = activeVideo?.path
        if (currentPath != null && consumeRenamedPath(currentPath)) return@LaunchedEffect
        onResetClipUi()
        onPreviewBitmap(null)
        val v = activeVideo ?: return@LaunchedEffect
        onChaptersLoaded(ChapterExtractor.extractChapters(v.path))
        onWaveformLoaded(if (Formatters.isAudioOnly(v.path)) WaveformExtractor.extractWaveform(v.path) else null)
        if (!request.fromVault && !v.path.startsWith("content://") && !com.localreel.app.feature.media.YouTubeStreamEngine.isYouTubePath(v.path)) app.repository.recordPlayStart(v.path)
        val rule = app.playbackRules.resolveEffective(v.path, request.sourceCategory, app.prefs.startFromBeginning.value, request.sourcePlaylistId)
        val startBound = rule.clipStartMs ?: 0L
        val endBound = rule.clipEndMs
        val explicitPos = if (currentIndex == request.startIndex) request.startPositionMs else null
        val savedResume = if (rule.startFromBeginning) null else v.lastPositionMs.takeIf { pos ->
            pos > maxOf(startBound + 3_000L, 3_000L) &&
                (endBound == null || pos < endBound - 1_500L) &&
                (v.durationMs <= 0L || pos < v.durationMs - 3_000L)
        }
        val targetPos = explicitPos ?: savedResume ?: startBound.takeIf { it > 0L }
        if (targetPos != null) {
            delay(120L)
            app.playerPool.seekPrecision(v.path, targetPos, exactFrame = false)
            if (explicitPos == null && savedResume != null) {
                onResumeBanner(savedResume); delay(4_000L); onResumeBanner(null)
            } else onResumeBanner(null)
        } else onResumeBanner(null)
    }

    LaunchedEffect(activeVideo?.path, scrubTargetMs) {
        val path = activeVideo?.path
        val t = scrubTargetMs
        onPreviewBitmap(if (path != null && t != null) previewEngine.getFrame(path, t) else null)
    }
}

fun buildWindowPaths(queue: List<VideoItem>, currentIndex: Int): Set<String> = buildSet {
    if (currentIndex - 1 in queue.indices) add(queue[currentIndex - 1].path)
    if (currentIndex in queue.indices) add(queue[currentIndex].path)
    if (currentIndex + 1 in queue.indices) add(queue[currentIndex + 1].path)
}

suspend fun renameClipInQueue(
    app: LocalReelApp,
    queue: SnapshotStateList<VideoItem>,
    target: VideoItem,
    newName: String,
    snackbarHost: SnackbarHostState,
    onRenamedInPlace: (oldPath: String, newPath: String) -> Unit,
    onBumpPool: () -> Unit
) {
    // Rename directly on disk without stopping the live ExoPlayer (zero pause/glitch)
    val direct = app.repository.renameVideo(target.path, newName)
    if (direct.isSuccess) {
        val updated = direct.getOrThrow()
        onRenamedInPlace(target.path, updated.path)
        app.playerPool.remapPath(target.path, updated.path)
        app.playbackRules.remapVideoPath(target.path, updated.path)
        app.playlists.remapVideoPath(target.path, updated.path)
        val idx = queue.indexOfFirst { it.path == target.path }
        if (idx >= 0) queue[idx] = updated
        return
    }
    // Fallback if storage requires closing file handle before rename
    val wasPlaying = app.playerPool.getBoundPlayer(target.path)?.playWhenReady == true
    val resumePos = app.playerPool.evict(target.path)
    app.repository.renameVideo(target.path, newName)
        .onSuccess { updated ->
            onRenamedInPlace(target.path, updated.path)
            app.playbackRules.remapVideoPath(target.path, updated.path)
        app.playlists.remapVideoPath(target.path, updated.path)
            val idx = queue.indexOfFirst { it.path == target.path }
            if (idx >= 0) queue[idx] = updated
            onBumpPool()
            delay(80L)
            app.playerPool.getBoundPlayer(updated.path)?.let { p ->
                p.seekTo(resumePos)
                p.playWhenReady = wasPlaying
            }
        }
        .onFailure { err ->
            onBumpPool()
            snackbarHost.showSnackbar(err.message ?: "Rename failed")
        }
}

suspend fun trashClipInQueue(
    app: LocalReelApp,
    queue: SnapshotStateList<VideoItem>,
    target: VideoItem,
    snackbarHost: SnackbarHostState,
    onBumpPool: () -> Unit,
    onQueueEmpty: () -> Unit
) {
    val idx = queue.indexOfFirst { it.path == target.path }
    app.playerPool.evict(target.path)
    val moved = app.trashVault.moveToTrash(listOf(target.path))
    if (moved.isNotEmpty() && idx >= 0) {
        queue.removeAt(idx)
        onBumpPool()
        if (queue.isEmpty()) onQueueEmpty()
        else if (snackbarHost.showSnackbar("Moved to Trash", actionLabel = "UNDO", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
            app.trashVault.restoreFromTrash(moved)
            queue.add(idx.coerceIn(0, queue.size), target)
            onBumpPool()
        }
    }
}
