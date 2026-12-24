package com.localreel.app.feature.player

import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.rememberCoroutineScope
import com.localreel.app.LocalReelApp
import com.localreel.app.core.util.PowerampImporter
import kotlinx.coroutines.launch
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import com.localreel.app.core.model.AudioRouteState
import com.localreel.app.core.model.BookmarkItem
import com.localreel.app.core.model.ChapterItem
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.DeleteConfirmDialog
import com.localreel.app.core.ui.PlaybackRuleDialog
import com.localreel.app.core.ui.PlaybackRuleTarget
import com.localreel.app.data.db.PlaybackRuleEntity
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.ui.RenameItemDialog
import com.localreel.app.core.ui.SortPickerSheet
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.data.prefs.AppPrefs
import com.localreel.app.feature.dsp.EqualizerScreen
import com.localreel.app.feature.export.ClipExportSheet
import kotlin.math.roundToInt

enum class OrientationMode { AUTO, PORTRAIT, LANDSCAPE, LOCKED }

@Composable
fun FeedSystemEffects(uiHidden: Boolean, isPaused: Boolean, orientationMode: OrientationMode) {
    val context = LocalContext.current
    val view = LocalView.current

    LaunchedEffect(uiHidden, view) {
        val window = StorageAccess.findActivity(context)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (uiHidden) controller?.hide(WindowInsetsCompat.Type.systemBars())
        else controller?.show(WindowInsetsCompat.Type.systemBars())
    }
    DisposableEffect(view) {
        onDispose {
            val window = StorageAccess.findActivity(context)?.window
            window?.let { WindowCompat.getInsetsController(it, view) }?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(isPaused) {
        val window = StorageAccess.findActivity(context)?.window
        if (!isPaused) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    DisposableEffect(orientationMode) {
        val activity = StorageAccess.findActivity(context)
        activity?.requestedOrientation = when (orientationMode) {
            OrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            OrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            OrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            OrientationMode.LOCKED -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
        }
        onDispose {}
    }

    DisposableEffect(Unit) {
        onDispose {
            val activity = StorageAccess.findActivity(context) ?: return@onDispose
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            val lp = activity.window.attributes
            if (lp.screenBrightness >= 0f) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                activity.window.attributes = lp
            }
        }
    }
}

fun readEdgeInitialLevel(context: Context, audioManager: AudioManager, kind: EdgeAdjustKind): Float = when (kind) {
    EdgeAdjustKind.BRIGHTNESS -> {
        val lp = StorageAccess.findActivity(context)?.window?.attributes
        if (lp != null && lp.screenBrightness >= 0f) lp.screenBrightness
        else runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f)
    }
    EdgeAdjustKind.VOLUME -> {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
    }
}

fun applyEdgeLevelWithBoost(
    context: Context, audioManager: AudioManager, kind: EdgeAdjustKind,
    currentBase: Float, currentBoost: Int, delta: Float
): Pair<Float, Int> {
    if (kind == EdgeAdjustKind.BRIGHTNESS) {
        val next = (currentBase + delta).coerceIn(0.02f, 1f)
        val window = StorageAccess.findActivity(context)?.window
        if (window != null) { val lp = window.attributes; lp.screenBrightness = next; window.attributes = lp }
        return next to currentBoost
    }
    val combined = (currentBase + currentBoost / 100f + delta).coerceIn(0f, 2f)
    val baseVol = combined.coerceIn(0f, 1f)
    val boostPct = ((combined - 1f).coerceIn(0f, 1f) * 100f).roundToInt()
    val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (baseVol * max).roundToInt(), 0)
    return baseVol to boostPct
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedModalsHost(
    prefs: AppPrefs, routeState: AudioRouteState, playerPool: ReelPlayerPool,
    activeVideo: VideoItem?, activePlayer: ExoPlayer?, activeSort: SortOption, sortDesc: Boolean,
    playbackSpeed: Float, sleepMinutesLeft: Int?, positionMs: Long, durationMs: Long,
    bookmarks: List<BookmarkItem>, chapters: List<ChapterItem>,
    showSort: Boolean, showTracks: Boolean, showSpeed: Boolean, showEq: Boolean,
    showSleep: Boolean, showBookmarks: Boolean, showChapters: Boolean, showTrim: Boolean, showInfo: Boolean, showRule: Boolean,
    renameTarget: VideoItem?, deleteTarget: VideoItem?,
    onSelectSort: (SortOption, Boolean) -> Unit, onSelectSpeed: (Float) -> Unit,
    onSelectSleep: (Int?) -> Unit, onAddBookmark: () -> Unit,
    onJumpTime: (Long) -> Unit, onDeleteBookmark: (Long) -> Unit,
    onSaveRule: (Int, Long?, Long?) -> Unit, onConfirmRename: (VideoItem, String) -> Unit, onConfirmDelete: (VideoItem) -> Unit,
    onDismissAll: () -> Unit
) {
    if (showSort) SortPickerSheet(activeSort, sortDesc, onSelectSort, onDismissAll)
    if (showTracks) {
        TracksPickerSheet(
            playerPool.getTracks(activePlayer, C.TRACK_TYPE_AUDIO),
            playerPool.getTracks(activePlayer, C.TRACK_TYPE_TEXT),
            { playerPool.selectTrack(activePlayer, C.TRACK_TYPE_AUDIO, it) },
            { playerPool.selectTrack(activePlayer, C.TRACK_TYPE_TEXT, it) },
            onDismissAll
        )
    }
    if (showSpeed) SpeedSelectorSheet(playbackSpeed, onSelectSpeed, onDismissAll)
    if (showEq) {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        val app = ctx.applicationContext as LocalReelApp
        val eqImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) scope.launch {
                PowerampImporter.importFromUri(ctx, uri, prefs, app.database.videoDao(), app.database.bookmarkDao())
            }
        }
        ModalBottomSheet(onDismissRequest = onDismissAll, containerColor = ReelColors.Background) {
            EqualizerScreen(prefs, routeState, onRequestImportFile = { eqImporter.launch(arrayOf("*/*")) })
        }
    }
    if (showSleep) SleepTimerSheet(sleepMinutesLeft, onSelectSleep, onDismissAll)
    if (showBookmarks && activeVideo != null) BookmarksSheet(positionMs, bookmarks, onAddBookmark, onJumpTime, onDeleteBookmark, onDismissAll)
    if (showChapters && chapters.isNotEmpty()) ChaptersSheet(chapters, positionMs, onJumpTime, onDismissAll)
    if (showTrim && activeVideo != null) ClipExportSheet(activeVideo, positionMs, durationMs, onDismissAll)
    if (showInfo && activeVideo != null) MediaInfoSheet(activeVideo, playerPool.extractMediaInfo(activePlayer), onDismissAll)
    if (showRule && activeVideo != null) {
        val app = LocalContext.current.applicationContext as LocalReelApp
        val key = PlaybackRuleEntity.videoKey(activeVideo.path)
        PlaybackRuleDialog(
            target = PlaybackRuleTarget(
                title = activeVideo.displayName, scopeLabel = "Video", targetKey = key,
                targetType = PlaybackRuleEntity.TYPE_VIDEO, existing = app.playbackRules.getDirectRule(key),
                currentPositionMs = positionMs
            ),
            onDismiss = onDismissAll,
            onSave = { mode, s, e -> onSaveRule(mode, s, e); onDismissAll() }
        )
    }
    renameTarget?.let { t -> RenameItemDialog("Rename file", t.name, onDismiss = onDismissAll) { n -> onConfirmRename(t, n) } }
    deleteTarget?.let { t -> DeleteConfirmDialog(1, t.name, permanent = false, onDismiss = onDismissAll) { onConfirmDelete(t) } }
}
