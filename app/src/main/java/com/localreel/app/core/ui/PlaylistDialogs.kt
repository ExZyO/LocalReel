package com.localreel.app.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import com.localreel.app.data.scanner.CustomPlaylistItem
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    videoCount: Int,
    playlists: List<CustomPlaylistItem>,
    onPickPlaylist: (CustomPlaylistItem) -> Unit,
    onCreateAndAdd: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var creating by remember { mutableStateOf(playlists.isEmpty()) }
    var newName by remember { mutableStateOf("") }

    ReelSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Add $videoCount item(s) to Playlist", color = ReelColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = { creating = !creating }) {
                    Icon(Icons.Rounded.Add, null, tint = ReelColors.Accent)
                    Text("New", color = ReelColors.Accent, fontWeight = FontWeight.SemiBold)
                }
            }
            if (creating) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = newName, onValueChange = { newName = it }, singleLine = true, label = { Text("New playlist name") }, modifier = Modifier.weight(1f))
                    TextButton(enabled = newName.isNotBlank(), onClick = { onCreateAndAdd(newName.trim()); onDismiss() }) { Text("Create", color = ReelColors.Accent, fontWeight = FontWeight.Bold) }
                }
            }
            if (playlists.isNotEmpty()) {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                    items(playlists, key = { it.id }) { pl ->
                        Row(modifier = Modifier.fillMaxWidth().clickable { onPickPlaylist(pl); onDismiss() }.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Rounded.PlaylistPlay, null, tint = ReelColors.Accent)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pl.name, color = ReelColors.TextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${pl.count} file(s)", color = ReelColors.TextSecondary, fontSize = 11.5.sp)
                            }
                        }
                    }
                }
            } else if (!creating) {
                Spacer(Modifier.height(4.dp))
                Text("No playlists yet. Tap + New to create one.", color = ReelColors.TextSecondary, fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun CreatePlaylistDialog(title: String = "Create Playlist", initialName: String = "", onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    // Same autofocus + keyboard + select-all as Rename (rename playlist).
    var text by remember(initialName) { mutableStateOf(TextFieldValue(initialName, selection = TextRange(0, initialName.length))) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = ReelColors.SurfaceElevated,
        title = { Text(title, color = ReelColors.TextPrimary) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text("Playlist name") }, modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)) },
        confirmButton = { TextButton(enabled = text.text.isNotBlank(), onClick = { onConfirm(text.text.trim()) }) { Text("Save", color = ReelColors.Accent, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = ReelColors.TextSecondary) } }
    )
}
