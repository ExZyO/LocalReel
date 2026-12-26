package com.localreel.app.feature.player

import kotlinx.coroutines.Job

/**
 * Tracks transient per-path retry, audio-only fallback, remux, and corrupt-edit-list
 * state for [ReelPlayerPool] so pool orchestration stays cohesive and readable.
 */
internal class ReelPathState {
    val resolveJobs = HashMap<String, Job>(ReelPlayerPool.MAX_PLAYERS)
    val retriedPaths = HashSet<String>(4)
    val audioOnlyPaths = HashSet<String>(4)
    val remuxedPaths = HashMap<String, String>(4)
    val remuxAttemptedPaths = HashSet<String>(4)
    val remuxFailedPaths = HashSet<String>(4)
    val remuxCacheRetryPaths = HashSet<String>(4)
    val terminalErrorPaths = HashSet<String>(4)
    val ignoreEditListPaths = HashSet<String>(4)

    fun clearTransient(path: String) {
        resolveJobs.remove(path)?.cancel()
        retriedPaths.remove(path)
        audioOnlyPaths.remove(path)
        remuxFailedPaths.remove(path)
        remuxAttemptedPaths.remove(path)
        remuxCacheRetryPaths.remove(path)
        terminalErrorPaths.remove(path)
    }

    fun remap(oldPath: String, newPath: String) {
        if (audioOnlyPaths.remove(oldPath)) audioOnlyPaths.add(newPath)
        remuxedPaths.remove(oldPath)?.let { remuxedPaths[newPath] = it }
        if (remuxAttemptedPaths.remove(oldPath)) remuxAttemptedPaths.add(newPath)
        if (remuxFailedPaths.remove(oldPath)) remuxFailedPaths.add(newPath)
        if (remuxCacheRetryPaths.remove(oldPath)) remuxCacheRetryPaths.add(newPath)
        if (terminalErrorPaths.remove(oldPath)) terminalErrorPaths.add(newPath)
        if (ignoreEditListPaths.remove(oldPath)) ignoreEditListPaths.add(newPath)
    }

    fun resetOnRelease() {
        resolveJobs.values.forEach { it.cancel() }
        resolveJobs.clear()
        retriedPaths.clear()
        audioOnlyPaths.clear()
        remuxedPaths.clear()
        remuxAttemptedPaths.clear()
        remuxFailedPaths.clear()
        remuxCacheRetryPaths.clear()
        terminalErrorPaths.clear()
        // ignoreEditListPaths is intentionally kept to avoid re-parsing a known corrupt edts box.
    }
}
