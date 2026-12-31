package com.localreel.app.feature.browser

import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import com.localreel.app.core.ui.ReelTransitions

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import com.localreel.app.core.ui.YouTubePlaylistDialog
import com.localreel.app.feature.media.ExtractedYouTubePlaylist
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.FolderItem
import com.localreel.app.core.model.MainTab
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.CustomOrderDialog
import com.localreel.app.core.ui.AddToPlaylistSheet
import com.localreel.app.core.ui.CreatePlaylistDialog
import com.localreel.app.core.ui.DeleteConfirmDialog
import com.localreel.app.data.scanner.CustomPlaylistItem
import com.localreel.app.core.ui.PlaybackRuleDialog
import com.localreel.app.core.ui.PlaybackRuleTarget
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.ui.RenameItemDialog
import com.localreel.app.data.prefs.AppPrefs
import kotlin.math.abs

@Composable
fun BrowserTopBar(
    title: String,
    breadcrumb: String,
    showBack: Boolean,
    onBack: () -> Unit,
    onDragUpProgress: (Float) -> Unit,
    onDragUpEnd: (Boolean) -> Unit,
    onOpenLibraryHome: () -> Unit,
    onOpenViewOptions: () -> Unit,
    onAddFolder: () -> Unit,
    isScanningNewEntries: Boolean = false,
    onScanNewEntries: () -> Unit = {},
    onCancelScanNewEntries: () -> Unit = {}
) {
    val latestProg by rememberUpdatedState(onDragUpProgress)
    val latestEnd by rememberUpdatedState(onDragUpEnd)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(showBack) {
                if (!showBack) return@pointerInput
                var dy = 0f
                var engaged = false
                detectVerticalDragGestures(
                    onDragStart = { dy = 0f; engaged = false },
                    onVerticalDrag = { change, amount ->
                        if (engaged || amount > 0f) {
                            engaged = true
                            change.consume()
                            dy = (dy + amount).coerceAtLeast(0f)
                            latestProg((dy / 220f).coerceIn(0f, 1f))
                        }
                    },
                    onDragEnd = { if (engaged) latestEnd(dy > 90f); dy = 0f; engaged = false },
                    onDragCancel = { if (engaged) latestEnd(false); dy = 0f; engaged = false }
                )
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showBack) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = ReelColors.TextPrimary) }
        else IconButton(onClick = onOpenLibraryHome) { Icon(Icons.Rounded.GridView, "Library", tint = ReelColors.Accent) }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 2.dp)) {
            Text(title, color = ReelColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(breadcrumb, color = ReelColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Same round button in both states: loading never turns into a square.
        IconButton(
            onClick = if (isScanningNewEntries) onCancelScanNewEntries else onScanNewEntries,
            modifier = Modifier.size(40.dp).clip(CircleShape)
                .semantics { contentDescription = if (isScanningNewEntries) "Cancel Library Scan" else "Scan Library for New Entries" }
        ) {
            if (isScanningNewEntries) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), color = ReelColors.Accent, strokeWidth = 2.5.dp)
            } else {
                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = ReelColors.TextPrimary)
            }
        }
        IconButton(onClick = onOpenViewOptions) { Icon(Icons.Rounded.Tune, "View options", tint = ReelColors.TextPrimary) }
        IconButton(onClick = onAddFolder) { Icon(Icons.Rounded.CreateNewFolder, "Add folder", tint = ReelColors.TextPrimary) }
    }
}

@Composable
fun PowerampBottomDock(
    activeTab: MainTab,
    nowPlayingVideo: VideoItem?,
    isPlayingNow: Boolean,
    hasUpdateBadge: Boolean = false,
    backdropLayer: GraphicsLayer? = null,
    backdropOrigin: Offset = Offset.Zero,
    onSelectTab: (MainTab) -> Unit,
    onMiniPlayerClick: () -> Unit,
    onMiniDragEnterProgress: (Float) -> Unit,
    onMiniDragEnterEnd: (Boolean) -> Unit,
    onMiniPlayPause: () -> Unit,
    onMiniSkip: (Int) -> Unit,
    onMiniDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val latestClick by rememberUpdatedState(onMiniPlayerClick)
    val latestEnterProg by rememberUpdatedState(onMiniDragEnterProgress)
    val latestEnterEnd by rememberUpdatedState(onMiniDragEnterEnd)
    val latestSkip by rememberUpdatedState(onMiniSkip)
    val latestDismiss by rememberUpdatedState(onMiniDismiss)
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val animXState = animateFloatAsState(dragX, spring(stiffness = Spring.StiffnessMediumLow), label = "miniX")
    val animYState = animateFloatAsState(dragY, spring(stiffness = Spring.StiffnessMediumLow), label = "miniY")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        if (nowPlayingVideo != null) {
            Surface(
                color = Color(0xE0181F30),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .graphicsLayer {
                        val ax = animXState.value
                        val ay = animYState.value
                        translationX = ax.coerceIn(-90f, 90f)
                        translationY = ay.coerceIn(-56f, 34f)
                        val lift = 1f + (-ay / 420f).coerceIn(0f, 0.06f)
                        scaleX = lift; scaleY = lift
                    }
                    .pointerInput(Unit) {
                        var totalX = 0f; var totalY = 0f; var liftingPlayer = false
                        detectDragGestures(
                            onDragStart = { totalX = 0f; totalY = 0f; liftingPlayer = false },
                            onDrag = { change, amount ->
                                change.consume(); totalX += amount.x; totalY += amount.y
                                if (!liftingPlayer && totalY < -18f && abs(totalY) > abs(totalX) * 1.2f) liftingPlayer = true
                                if (liftingPlayer) latestEnterProg((-totalY / 360f).coerceIn(0f, 1f))
                                else { dragX = totalX * 0.65f; dragY = totalY * 0.55f }
                            },
                            onDragEnd = {
                                if (liftingPlayer) latestEnterEnd(-totalY > 95f)
                                else when {
                                    totalY > 68f && abs(totalY) > abs(totalX) -> { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); latestDismiss() }
                                    totalX < -68f -> { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); latestSkip(1) }
                                    totalX > 68f -> { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); latestSkip(-1) }
                                }
                                dragX = 0f; dragY = 0f; liftingPlayer = false
                            },
                            onDragCancel = { if (liftingPlayer) latestEnterEnd(false); dragX = 0f; dragY = 0f; liftingPlayer = false }
                        )
                    }
                    .clickable { latestClick() }
            ) {
                Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(38.dp).clip(RoundedCornerShape(6.dp)).background(ReelColors.PlaceholderBg)) {
                        WaveformPlaceholder(Modifier.fillMaxSize())
                        VideoThumbImage(nowPlayingVideo.path, nowPlayingVideo.thumbKey, Modifier.fillMaxSize(), sizePx = 120)
                    }
                    Spacer(Modifier.width(10.dp))
                    AnimatedContent(
                        targetState = nowPlayingVideo,
                        contentKey = { it.path },
                        transitionSpec = { (slideInHorizontally(ReelTransitions.slideSpringSpec) { it / 3 } + fadeIn(ReelTransitions.springSpec) + scaleIn(ReelTransitions.springSpec, initialScale = 0.86f)) togetherWith (slideOutHorizontally(ReelTransitions.slideSettleSpec) { -it / 3 } + fadeOut(ReelTransitions.settleSpec) + scaleOut(ReelTransitions.settleSpec, targetScale = 1.10f)) },
                        label = "miniTrackSlide",
                        modifier = Modifier.weight(1f)
                    ) { vid ->
                        Column {
                            Text(vid.displayName, color = ReelColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(vid.parentName, color = ReelColors.TextSecondary, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton(onClick = onMiniPlayPause, modifier = Modifier.size(34.dp)) {
                        Icon(if (isPlayingNow) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause", tint = ReelColors.Accent)
                    }
                }
            }
        }

        LiquidGlassNavBar(
            activeTab = activeTab,
            hasUpdateBadge = hasUpdateBadge,
            backdropLayer = backdropLayer,
            backdropOrigin = backdropOrigin,
            onSelectTab = onSelectTab
        )
    }
}

@Composable
fun EmptyFoldersState(onPickFolder: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Rounded.CreateNewFolder, null, tint = ReelColors.Accent, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(16.dp))
        Text("Select a folder to scan", color = ReelColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text("LocalReel scans every subfolder inside and lets you browse like Poweramp / MX Player and swipe vertically like TikTok.", color = ReelColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(22.dp))
        Button(onClick = onPickFolder, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent)) {
            Text("Choose Folder", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun BrowserDialogsHost(
    state: BrowserUiState, viewModel: BrowserViewModel, prefs: AppPrefs,
    showViewOptions: Boolean, showManageFolders: Boolean, showFolderPicker: Boolean, showCustomOrder: Boolean,
    renameVideoTarget: VideoItem?, renameFolderTarget: FolderItem?,
    deleteVideoTargets: List<VideoItem>, deleteFolderTarget: FolderItem?, ruleTarget: PlaybackRuleTarget?,
    playlistAddPaths: List<String>, showCreatePlaylist: Boolean, showYouTubeDialog: Boolean, renamePlaylistTarget: CustomPlaylistItem?,
    onPlayYouTubeNow: (ExtractedYouTubePlaylist) -> Unit, onSaveYouTubeAndPlay: (ExtractedYouTubePlaylist) -> Unit,
    onDismissViewOptions: () -> Unit, onDismissManage: () -> Unit, onSwitchManageToPicker: () -> Unit,
    onDismissPicker: () -> Unit, onDismissCustomOrder: () -> Unit,
    onDismissRenameVideo: () -> Unit, onDismissRenameFolder: () -> Unit,
    onDismissDeleteVideos: () -> Unit, onDismissDeleteFolder: () -> Unit, onDismissRule: () -> Unit,
    onDismissPlaylistAdd: () -> Unit, onDismissCreatePlaylist: () -> Unit, onDismissYouTube: () -> Unit, onDismissRenamePlaylist: () -> Unit
) {
    if (showViewOptions) ViewOptionsSheet(prefs, viewModel::setSort, viewModel::triggerRescan, onDismissViewOptions)
    if (showManageFolders) ManageFoldersDialog(state.rootFolders, onSwitchManageToPicker, viewModel::removeRootFolder, onDismissManage)
    if (showFolderPicker) StorageFolderPickerDialog(viewModel.repository, { path -> onDismissPicker(); viewModel.addRootFolder(path) }, onDismissPicker)
    if (showCustomOrder && state.snapshot.videos.isNotEmpty()) {
        CustomOrderDialog(state.snapshot.videos, onDismissCustomOrder) { ordered -> onDismissCustomOrder(); viewModel.saveCustomOrder(ordered) }
    }
    renameVideoTarget?.let { t -> RenameItemDialog("Rename file", t.name, onDismiss = onDismissRenameVideo) { n -> onDismissRenameVideo(); viewModel.renameVideo(t.path, n) } }
    renameFolderTarget?.let { f -> RenameItemDialog("Rename folder", f.name, isFolder = true, onDismiss = onDismissRenameFolder) { n -> onDismissRenameFolder(); viewModel.renameFolder(f.path, n) } }
    if (deleteVideoTargets.isNotEmpty()) {
        DeleteConfirmDialog(deleteVideoTargets.size, deleteVideoTargets.singleOrNull()?.name, permanent = false, onDismiss = onDismissDeleteVideos) {
            val paths = deleteVideoTargets.map { it.path }; onDismissDeleteVideos(); viewModel.moveToTrash(paths)
        }
    }
    deleteFolderTarget?.let { f ->
        DeleteConfirmDialog(1, f.name, isFolder = true, permanent = true, onDismiss = onDismissDeleteFolder) { onDismissDeleteFolder(); viewModel.deleteFolder(f.path) }
    }
    ruleTarget?.let { rt -> PlaybackRuleDialog(rt, onDismiss = onDismissRule) { mode, s, e -> onDismissRule(); viewModel.savePlaybackRule(rt, mode, s, e) } }
    if (playlistAddPaths.isNotEmpty()) {
        AddToPlaylistSheet(playlistAddPaths.size, state.playlists, { viewModel.addToPlaylist(it, playlistAddPaths) }, { viewModel.createPlaylist(it, playlistAddPaths) }, onDismissPlaylistAdd)
    }
    if (showCreatePlaylist) CreatePlaylistDialog(onDismiss = onDismissCreatePlaylist) { name -> onDismissCreatePlaylist(); viewModel.createPlaylist(name) }
    if (showYouTubeDialog) YouTubePlaylistDialog(onDismiss = onDismissYouTube, onPlayNow = onPlayYouTubeNow, onSaveAndPlay = onSaveYouTubeAndPlay)
    renamePlaylistTarget?.let { pl -> CreatePlaylistDialog("Rename Playlist", pl.name, onDismiss = onDismissRenamePlaylist) { name -> onDismissRenamePlaylist(); viewModel.renamePlaylist(pl.id, name) } }
}
