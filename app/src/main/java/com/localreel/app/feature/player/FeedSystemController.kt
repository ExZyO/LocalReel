package com.localreel.app.feature.player

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.DeleteConfirmDialog
import com.localreel.app.core.ui.RenameItemDialog
import com.localreel.app.core.ui.SortPickerSheet
import com.localreel.app.core.util.StorageAccess
import kotlin.math.roundToInt

@Composable
fun FeedSystemEffects(uiHidden: Boolean, isPaused: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current

    DisposableEffect(uiHidden, view) {
        val window = StorageAccess.findActivity(context)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (uiHidden) controller?.hide(WindowInsetsCompat.Type.systemBars())
        else controller?.show(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    DisposableEffect(isPaused) {
        val window = StorageAccess.findActivity(context)?.window
        if (!isPaused) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    DisposableEffect(Unit) {
        onDispose {
            val window = StorageAccess.findActivity(context)?.window ?: return@onDispose
            val lp = window.attributes
            if (lp.screenBrightness >= 0f) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
            }
        }
    }
}

fun readEdgeInitialLevel(context: Context, audioManager: AudioManager, kind: EdgeAdjustKind): Float = when (kind) {
    EdgeAdjustKind.BRIGHTNESS -> {
        val lp = StorageAccess.findActivity(context)?.window?.attributes
        if (lp != null && lp.screenBrightness >= 0f) lp.screenBrightness
        else runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        }.getOrDefault(0.5f)
    }
    EdgeAdjustKind.VOLUME -> {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
    }
}

fun applyEdgeLevel(context: Context, audioManager: AudioManager, kind: EdgeAdjustKind, targetLevel: Float): Float {
    val clamped = targetLevel.coerceIn(if (kind == EdgeAdjustKind.BRIGHTNESS) 0.02f else 0f, 1f)
    when (kind) {
        EdgeAdjustKind.BRIGHTNESS -> {
            val window = StorageAccess.findActivity(context)?.window ?: return clamped
            val lp = window.attributes
            lp.screenBrightness = clamped
            window.attributes = lp
        }
        EdgeAdjustKind.VOLUME -> {
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (clamped * max).roundToInt(), 0)
        }
    }
    return clamped
}

@Composable
fun FeedDialogsHost(
    activeVideo: VideoItem?,
    activePlayer: ExoPlayer?,
    playerPool: ReelPlayerPool,
    activeSort: SortOption,
    volumeBoost: Int,
    autoLevel: Boolean,
    nightMode: Boolean,
    edgeGestures: Boolean,
    showSortSheet: Boolean,
    showTracksSheet: Boolean,
    showBoostSheet: Boolean,
    showInfoSheet: Boolean,
    renameTarget: VideoItem?,
    deleteTarget: VideoItem?,
    onSelectSort: (SortOption) -> Unit,
    onVolumeBoostChange: (Int) -> Unit,
    onAutoLevelChange: (Boolean) -> Unit,
    onNightModeChange: (Boolean) -> Unit,
    onEdgeGesturesChange: (Boolean) -> Unit,
    onConfirmRename: (VideoItem, String) -> Unit,
    onConfirmDelete: (VideoItem) -> Unit,
    onDismissSort: () -> Unit,
    onDismissTracks: () -> Unit,
    onDismissBoost: () -> Unit,
    onDismissInfo: () -> Unit,
    onDismissRename: () -> Unit,
    onDismissDelete: () -> Unit
) {
    if (showSortSheet) SortPickerSheet(activeSort, onSelectSort, onDismissSort)
    if (showTracksSheet) {
        TracksPickerSheet(
            audioTracks = playerPool.getTracks(activePlayer, C.TRACK_TYPE_AUDIO),
            subtitleTracks = playerPool.getTracks(activePlayer, C.TRACK_TYPE_TEXT),
            onSelectAudio = { playerPool.selectTrack(activePlayer, C.TRACK_TYPE_AUDIO, it) },
            onSelectSubtitle = { playerPool.selectTrack(activePlayer, C.TRACK_TYPE_TEXT, it) },
            onDismiss = onDismissTracks
        )
    }
    if (showBoostSheet) {
        AudioAndGestureSheet(
            volumeBoost, autoLevel, nightMode, edgeGestures,
            onVolumeBoostChange, onAutoLevelChange, onNightModeChange, onEdgeGesturesChange, onDismissBoost
        )
    }
    if (showInfoSheet && activeVideo != null) MediaInfoSheet(activeVideo, playerPool.extractMediaInfo(activePlayer), onDismissInfo)
    renameTarget?.let { target ->
        RenameItemDialog("Rename video", target.name, onDismiss = onDismissRename) { newName -> onConfirmRename(target, newName) }
    }
    deleteTarget?.let { target ->
        DeleteConfirmDialog(1, target.name, onDismiss = onDismissDelete) { onConfirmDelete(target) }
    }
}
