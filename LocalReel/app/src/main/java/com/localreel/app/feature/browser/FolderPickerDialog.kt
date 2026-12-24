package com.localreel.app.feature.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.StorageDirItem
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.data.scanner.VideoRepository
import kotlinx.collections.immutable.ImmutableSet
import java.io.File

@Composable
fun ManageFoldersDialog(
    roots: ImmutableSet<String>,
    onAddNewClick: () -> Unit,
    onRemoveRoot: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ReelColors.SurfaceElevated,
        title = { Text("Scanned Folders", color = ReelColors.TextPrimary) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (roots.isEmpty()) {
                    Text(
                        text = "No folders selected yet. Add any folder to scan it and all of its subfolders.",
                        color = ReelColors.TextSecondary,
                        fontSize = 14.sp
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                        items(roots.sorted(), key = { it }) { path ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = ReelColors.Accent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = File(path).name.ifEmpty { path },
                                        color = ReelColors.TextPrimary,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = path,
                                        color = ReelColors.TextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onRemoveRoot(path) }) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "Remove folder",
                                        tint = ReelColors.Danger
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onAddNewClick) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = ReelColors.Accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add Folder", color = ReelColors.Accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = ReelColors.TextSecondary)
            }
        }
    )
}

@Composable
fun StorageFolderPickerDialog(
    repository: VideoRepository,
    onSelectFolder: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val storageRoot = remember { StorageAccess.rootStoragePath() }
    var browsingDir by remember { mutableStateOf(storageRoot) }
    var subDirs by remember { mutableStateOf<List<StorageDirItem>>(emptyList()) }

    LaunchedEffect(browsingDir) {
        subDirs = repository.listSubdirectories(browsingDir)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ReelColors.SurfaceElevated,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (browsingDir != storageRoot) {
                    IconButton(
                        onClick = { browsingDir = File(browsingDir).parent ?: storageRoot },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Parent folder",
                            tint = ReelColors.TextPrimary
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                }
                Column {
                    Text("Pick Folder to Scan", color = ReelColors.TextPrimary, fontSize = 17.sp)
                    Text(
                        text = browsingDir.removePrefix(storageRoot).ifEmpty { "Internal Storage" },
                        color = ReelColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = ReelColors.PlaceholderWave)
                Spacer(Modifier.height(6.dp))
                if (subDirs.isEmpty()) {
                    Text(
                        text = "No subfolders here. Tap \"Scan This Folder\" to include all videos inside.",
                        color = ReelColors.TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(subDirs, key = { it.path }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { browsingDir = item.path }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = ReelColors.Accent,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = item.name,
                                    color = ReelColors.TextPrimary,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (item.childDirCount > 0) {
                                    Text(
                                        text = "${item.childDirCount}",
                                        color = ReelColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSelectFolder(browsingDir) }) {
                Text("Scan This Folder", color = ReelColors.Accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = ReelColors.TextSecondary)
            }
        }
    )
}
