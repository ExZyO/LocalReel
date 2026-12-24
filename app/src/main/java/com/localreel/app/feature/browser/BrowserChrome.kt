package com.localreel.app.feature.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.FolderItem
import com.localreel.app.core.model.MainTab
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.CustomOrderDialog
import com.localreel.app.core.ui.DeleteConfirmDialog
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.ui.RenameItemDialog
import com.localreel.app.data.prefs.AppPrefs

@Composable
fun BrowserTopBar(
    title: String,
    breadcrumb: String,
    showBack: Boolean,
    onBack: () -> Unit,
    onOpenLibraryHome: () -> Unit,
    onOpenViewOptions: () -> Unit,
    onAddFolder: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (showBack) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = ReelColors.TextPrimary) }
        } else {
            IconButton(onClick = onOpenLibraryHome) { Icon(Icons.Rounded.GridView, "Library", tint = ReelColors.Accent) }
        }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 2.dp)) {
            Text(title, color = ReelColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(breadcrumb, color = ReelColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    onSelectTab: (MainTab) -> Unit,
    onMiniPlayerClick: () -> Unit,
    onMiniPlayPause: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ReelColors.Surface.copy(alpha = 0.96f))
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        if (nowPlayingVideo != null) {
            Surface(
                color = ReelColors.SurfaceElevated,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .clickable(onClick = onMiniPlayerClick)
            ) {
                Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)).background(ReelColors.PlaceholderBg)) {
                        WaveformPlaceholder(Modifier.fillMaxSize())
                        VideoThumbImage(nowPlayingVideo.path, nowPlayingVideo.thumbKey, Modifier.fillMaxSize(), sizePx = 120)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(nowPlayingVideo.displayName, color = ReelColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(nowPlayingVideo.parentName, color = ReelColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onMiniPlayPause, modifier = Modifier.size(36.dp)) {
                        Icon(if (isPlayingNow) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause", tint = ReelColors.Accent)
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            DockIcon(Icons.Rounded.GridView, "Library", activeTab == MainTab.LIBRARY) { onSelectTab(MainTab.LIBRARY) }
            DockIcon(Icons.Rounded.Equalizer, "EQ & DSP", activeTab == MainTab.EQUALIZER) { onSelectTab(MainTab.EQUALIZER) }
            DockIcon(Icons.Rounded.Search, "Search", activeTab == MainTab.SEARCH) { onSelectTab(MainTab.SEARCH) }
            DockIcon(Icons.Rounded.Menu, "Settings", activeTab == MainTab.SETTINGS) { onSelectTab(MainTab.SETTINGS) }
        }
    }
}

@Composable
private fun DockIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, selected: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, desc, tint = if (selected) ReelColors.Accent else ReelColors.TextSecondary, modifier = Modifier.size(25.dp))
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
    state: BrowserUiState,
    viewModel: BrowserViewModel,
    prefs: AppPrefs,
    showViewOptions: Boolean,
    showManageFolders: Boolean,
    showFolderPicker: Boolean,
    showCustomOrder: Boolean,
    renameVideoTarget: VideoItem?,
    renameFolderTarget: FolderItem?,
    deleteVideoTargets: List<VideoItem>,
    deleteFolderTarget: FolderItem?,
    onDismissViewOptions: () -> Unit,
    onDismissManage: () -> Unit,
    onSwitchManageToPicker: () -> Unit,
    onDismissPicker: () -> Unit,
    onDismissCustomOrder: () -> Unit,
    onDismissRenameVideo: () -> Unit,
    onDismissRenameFolder: () -> Unit,
    onDismissDeleteVideos: () -> Unit,
    onDismissDeleteFolder: () -> Unit
) {
    if (showViewOptions) ViewOptionsSheet(prefs, viewModel::setSort, viewModel::triggerRescan, onDismissViewOptions)
    if (showManageFolders) ManageFoldersDialog(state.rootFolders, onSwitchManageToPicker, viewModel::removeRootFolder, onDismissManage)
    if (showFolderPicker) {
        StorageFolderPickerDialog(viewModel.repository, { path -> onDismissPicker(); viewModel.addRootFolder(path) }, onDismissPicker)
    }
    if (showCustomOrder && state.snapshot.videos.isNotEmpty()) {
        CustomOrderDialog(state.snapshot.videos, onDismissCustomOrder) { ordered -> onDismissCustomOrder(); viewModel.saveCustomOrder(ordered) }
    }
    renameVideoTarget?.let { target ->
        RenameItemDialog("Rename file", target.name, onDismiss = onDismissRenameVideo) { newName ->
            onDismissRenameVideo(); viewModel.renameVideo(target.path, newName)
        }
    }
    renameFolderTarget?.let { folder ->
        RenameItemDialog("Rename folder", folder.name, isFolder = true, onDismiss = onDismissRenameFolder) { newName ->
            onDismissRenameFolder(); viewModel.renameFolder(folder.path, newName)
        }
    }
    if (deleteVideoTargets.isNotEmpty()) {
        DeleteConfirmDialog(deleteVideoTargets.size, deleteVideoTargets.singleOrNull()?.name, onDismiss = onDismissDeleteVideos) {
            val paths = deleteVideoTargets.map { it.path }; onDismissDeleteVideos(); viewModel.deletePaths(paths)
        }
    }
    deleteFolderTarget?.let { folder ->
        DeleteConfirmDialog(1, folder.name, isFolder = true, onDismiss = onDismissDeleteFolder) {
            onDismissDeleteFolder(); viewModel.deleteFolder(folder.path)
        }
    }
}
