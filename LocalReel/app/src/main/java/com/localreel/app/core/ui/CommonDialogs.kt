package com.localreel.app.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.Formatters
import kotlinx.collections.immutable.ImmutableList

@Composable
fun RenameVideoDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(currentName) {
        mutableStateOf(Formatters.stripExtension(currentName))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ReelColors.SurfaceElevated,
        title = { Text("Rename video", color = ReelColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("File name") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Extension is preserved automatically if omitted.",
                    color = ReelColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (text.isNotBlank()) onConfirm(text.trim()) },
                enabled = text.isNotBlank()
            ) {
                Text("Rename", color = ReelColors.Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = ReelColors.TextSecondary)
            }
        }
    )
}

@Composable
fun DeleteConfirmDialog(
    count: Int,
    singleName: String? = null,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val body = if (count == 1 && singleName != null) {
        "Permanently delete \"$singleName\" from device storage?"
    } else {
        "Permanently delete $count selected videos from device storage?"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ReelColors.SurfaceElevated,
        title = { Text("Delete permanently?", color = ReelColors.TextPrimary) },
        text = { Text(body, color = ReelColors.TextSecondary) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Delete", color = ReelColors.Danger, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = ReelColors.TextSecondary)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SortPickerSheet(
    current: SortOption,
    onSelect: (SortOption) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ReelColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "Sort & Playback Order",
                color = ReelColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            SortOption.entries.forEach { option ->
                val selected = option == current
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onSelect(option)
                            onDismiss()
                        }
                        .padding(vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = option.label,
                        color = if (selected) ReelColors.Accent else ReelColors.TextPrimary,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        fontSize = 15.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = ReelColors.Accent
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CustomOrderDialog(
    videos: ImmutableList<VideoItem>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit
) {
    val editable = remember(videos) { videos.toMutableStateList() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ReelColors.SurfaceElevated,
        title = { Text("Custom Playback Order", color = ReelColors.TextPrimary) },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
            ) {
                itemsIndexed(editable, key = { _, item -> item.path }) { index, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${index + 1}.",
                            color = ReelColors.TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.width(26.dp)
                        )
                        Text(
                            text = item.displayName,
                            color = ReelColors.TextPrimary,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                if (index > 0) {
                                    val moved = editable.removeAt(index)
                                    editable.add(0, moved)
                                }
                            },
                            enabled = index > 0
                        ) {
                            Icon(Icons.Rounded.VerticalAlignTop, "Move to top", tint = ReelColors.TextSecondary)
                        }
                        IconButton(
                            onClick = {
                                if (index > 0) {
                                    val moved = editable.removeAt(index)
                                    editable.add(index - 1, moved)
                                }
                            },
                            enabled = index > 0
                        ) {
                            Icon(Icons.Rounded.ArrowUpward, "Move up", tint = ReelColors.TextPrimary)
                        }
                        IconButton(
                            onClick = {
                                if (index < editable.lastIndex) {
                                    val moved = editable.removeAt(index)
                                    editable.add(index + 1, moved)
                                }
                            },
                            enabled = index < editable.lastIndex
                        ) {
                            Icon(Icons.Rounded.ArrowDownward, "Move down", tint = ReelColors.TextPrimary)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(editable.map { it.path }) }) {
                Text("Save Order", color = ReelColors.Accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = ReelColors.TextSecondary)
            }
        }
    )
}
