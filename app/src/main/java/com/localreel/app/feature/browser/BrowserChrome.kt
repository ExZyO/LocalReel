package com.localreel.app.feature.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.CustomOrderDialog
import com.localreel.app.core.ui.DeleteConfirmDialog
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.ui.RenameVideoDialog
import com.localreel.app.core.ui.SortPickerSheet

@Composable
fun BrowserTopBar(
    title: String,
    subtitle: String,
    showBack: Boolean,
    flatten: Boolean,
    onBack: () -> Unit,
    onToggleFlatten: () -> Unit,
    onOpenSort: () -> Unit,
    onAddFolder: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showBack) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = ReelColors.TextPrimary)
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = if (showBack) 2.dp else 6.dp)
        ) {
            Text(
                text = title,
                color = ReelColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = ReelColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onToggleFlatten) {
            Icon(
                imageVector = if (flatten) Icons.Rounded.ViewAgenda else Icons.Rounded.AccountTree,
                contentDescription = if (flatten) "Show folder tree" else "Flatten subfolders",
                tint = if (flatten) ReelColors.Accent else ReelColors.TextSecondary
            )
        }
        IconButton(onClick = onOpenSort) {
            Icon(Icons.AutoMirrored.Rounded.Sort, "Sort", tint = ReelColors.TextPrimary)
        }
        IconButton(onClick = onAddFolder) {
            Icon(Icons.Rounded.CreateNewFolder, "Add folder", tint = ReelColors.TextPrimary)
        }
    }
}

@Composable
fun EmptyFoldersState(onPickFolder: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.CreateNewFolder,
            contentDescription = null,
            tint = ReelColors.Accent,
            modifier = Modifier.size(56.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Select a folder to scan",
            color = ReelColors.TextPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "LocalReel scans the folder and every subfolder inside it, keeping your folder structure intact and letting you swipe videos vertically.",
            color = ReelColors.TextSecondary,
            fontSize = 14.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(22.dp))
        Button(
            onClick = onPickFolder,
            colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent)
        ) {
            Text("Choose Folder", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun BrowserDialogsHost(
    state: BrowserUiState,
    viewModel: BrowserViewModel,
    showSortSheet: Boolean,
    showManageFolders: Boolean,
    showFolderPicker: Boolean,
    showCustomOrder: Boolean,
    renameTarget: VideoItem?,
    deleteTargets: List<VideoItem>,
    onDismissSort: () -> Unit,
    onDismissManage: () -> Unit,
    onSwitchManageToPicker: () -> Unit,
    onDismissPicker: () -> Unit,
    onDismissCustomOrder: () -> Unit,
    onDismissRename: () -> Unit,
    onDismissDelete: () -> Unit
) {
    if (showSortSheet) {
        SortPickerSheet(
            current = state.sortOption,
            onSelect = viewModel::setSortOption,
            onDismiss = onDismissSort
        )
    }
    if (showManageFolders) {
        ManageFoldersDialog(
            roots = state.rootFolders,
            onAddNewClick = onSwitchManageToPicker,
            onRemoveRoot = viewModel::removeRootFolder,
            onDismiss = onDismissManage
        )
    }
    if (showFolderPicker) {
        StorageFolderPickerDialog(
            repository = viewModel.repository,
            onSelectFolder = { path ->
                onDismissPicker()
                viewModel.addRootFolder(path)
            },
            onDismiss = onDismissPicker
        )
    }
    if (showCustomOrder && state.snapshot.videos.isNotEmpty()) {
        CustomOrderDialog(
            videos = state.snapshot.videos,
            onDismiss = onDismissCustomOrder,
            onSave = { ordered ->
                onDismissCustomOrder()
                viewModel.saveCustomOrder(ordered)
            }
        )
    }
    renameTarget?.let { target ->
        RenameVideoDialog(
            currentName = target.name,
            onDismiss = onDismissRename,
            onConfirm = { newName ->
                onDismissRename()
                viewModel.renameVideo(target.path, newName)
            }
        )
    }
    if (deleteTargets.isNotEmpty()) {
        DeleteConfirmDialog(
            count = deleteTargets.size,
            singleName = deleteTargets.singleOrNull()?.name,
            onDismiss = onDismissDelete,
            onConfirm = {
                val paths = deleteTargets.map { it.path }
                onDismissDelete()
                viewModel.deletePaths(paths)
            }
        )
    }
}
