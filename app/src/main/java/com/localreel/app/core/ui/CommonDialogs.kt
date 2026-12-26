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
import com.localreel.app.core.ui.ReelSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.Formatters
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.delay

@Composable
fun RenameItemDialog(title: String, currentName: String, isFolder: Boolean = false, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    // Autofocus with the whole name selected + keyboard up, so tapping
    // Rename (or the player title) is immediately typeable.
    var text by remember(currentName, isFolder) {
        val initial = if (isFolder) currentName else Formatters.stripExtension(currentName)
        mutableStateOf(TextFieldValue(initial, selection = TextRange(0, initial.length)))
    }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ReelColors.SurfaceElevated,
        title = { Text(title, color = ReelColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text(if (isFolder) "Folder name" else "File name") }, modifier = Modifier.fillMaxWidth().focusRequester(focusRequester))
                if (!isFolder) Text("Extension is preserved automatically if omitted.", color = ReelColors.TextSecondary, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { if (text.text.isNotBlank()) onConfirm(text.text.trim()) }, enabled = text.text.isNotBlank()) { Text("Rename", color = ReelColors.Accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = ReelColors.TextSecondary) } }
    )
}

@Composable
fun DeleteConfirmDialog(
    count: Int,
    singleName: String? = null,
    isFolder: Boolean = false,
    permanent: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val title = if (permanent || isFolder) "Delete permanently?" else "Move to Trash Bin?"
    val body = when {
        isFolder && singleName != null -> "Permanently delete folder \"$singleName\" and all files inside it?"
        permanent && count == 1 && singleName != null -> "Permanently erase \"$singleName\"? This cannot be undone."
        permanent -> "Permanently erase $count files from Trash? This cannot be undone."
        count == 1 && singleName != null -> "Move \"$singleName\" to Trash Bin? It will be kept for 7 days with instant Undo."
        else -> "Move $count selected files to Trash Bin? They will be kept for 7 days."
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ReelColors.SurfaceElevated,
        title = { Text(title, color = ReelColors.TextPrimary) },
        text = { Text(body, color = ReelColors.TextSecondary) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(if (permanent || isFolder) "Delete" else "Move to Trash", color = ReelColors.Danger, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = ReelColors.TextSecondary) } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SortPickerSheet(current: SortOption, descending: Boolean, onSelect: (SortOption, Boolean) -> Unit, onDismiss: () -> Unit) {
    var desc by remember(descending) { mutableStateOf(descending) }
    ReelSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).padding(bottom = 24.dp)) {
            Text("Sort & Playback Order", color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 10.dp)) {
                FlatToggleChip("Newest / Z–A / High", desc) { desc = true }
                FlatToggleChip("Oldest / A–Z / Low", !desc) { desc = false }
            }
            SortOption.entries.forEach { option ->
                val selected = option == current
                Row(modifier = Modifier.fillMaxWidth().clickable { onSelect(option, desc); onDismiss() }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(option.label, color = if (selected) ReelColors.Accent else ReelColors.TextPrimary, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    if (selected) Icon(Icons.Rounded.Check, null, tint = ReelColors.Accent)
                }
            }
        }
    }
}

@Composable
fun CustomOrderDialog(videos: ImmutableList<VideoItem>, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    val pathKey = remember(videos) { videos.map { it.path } }
    val editable = remember(pathKey) { videos.toMutableStateList() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ReelColors.SurfaceElevated,
        title = { Text("Custom Playback Order", color = ReelColors.TextPrimary) },
        text = {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                itemsIndexed(editable, key = { _, item -> item.path }) { index, item ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${index + 1}.", color = ReelColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.width(26.dp))
                        Text(item.displayName, color = ReelColors.TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        IconButton(onClick = { if (index > 0) editable.add(0, editable.removeAt(index)) }, enabled = index > 0) { Icon(Icons.Rounded.VerticalAlignTop, "Top", tint = ReelColors.TextSecondary) }
                        IconButton(onClick = { if (index > 0) editable.add(index - 1, editable.removeAt(index)) }, enabled = index > 0) { Icon(Icons.Rounded.ArrowUpward, "Up", tint = ReelColors.TextPrimary) }
                        IconButton(onClick = { if (index < editable.lastIndex) editable.add(index + 1, editable.removeAt(index)) }, enabled = index < editable.lastIndex) { Icon(Icons.Rounded.ArrowDownward, "Down", tint = ReelColors.TextPrimary) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(editable.map { it.path }) }) { Text("Save Order", color = ReelColors.Accent, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = ReelColors.TextSecondary) } }
    )
}
