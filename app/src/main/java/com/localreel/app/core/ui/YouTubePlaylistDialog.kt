package com.localreel.app.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.feature.media.ExtractedYouTubePlaylist
import com.localreel.app.feature.media.YouTubeStreamEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun YouTubePlaylistDialog(
    onDismiss: () -> Unit,
    onPlayNow: (ExtractedYouTubePlaylist) -> Unit,
    onSaveAndPlay: (ExtractedYouTubePlaylist) -> Unit
) {
    val scope = rememberCoroutineScope()
    var urlText by remember { mutableStateOf("") }
    var audioOnly by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var loadJob by remember { mutableStateOf<Job?>(null) }

    fun cancelAndDismiss() {
        loadJob?.cancel()
        loadJob = null
        loading = false
        onDismiss()
    }

    fun triggerLoad(saveToLibrary: Boolean) {
        val raw = urlText.trim()
        if (raw.isEmpty()) return
        loadJob?.cancel()
        loadJob = scope.launch {
            loading = true; errorMsg = null
            try {
                YouTubeStreamEngine.extractPlaylistOrVideo(raw, audioOnly)
                    .onSuccess { extracted ->
                        loading = false
                        if (saveToLibrary) onSaveAndPlay(extracted) else onPlayNow(extracted)
                        onDismiss()
                    }
                    .onFailure { err -> loading = false; errorMsg = err.message ?: "Failed to load YouTube link" }
            } finally {
                loading = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = ::cancelAndDismiss,
        containerColor = ReelColors.SurfaceElevated,
        title = {
            Column {
                Text("Stream YouTube Playlist / Video", color = ReelColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("Streams directly via ExoPlayer + 32-bit EQ without downloading", color = ReelColors.TextSecondary, fontSize = 11.5.sp)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = urlText, onValueChange = { urlText = it; errorMsg = null },
                    singleLine = true, enabled = !loading,
                    label = { Text("YouTube Playlist or Video URL") },
                    placeholder = { Text("https://youtube.com/playlist?list=...") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FlatToggleChip("Video + Audio", !audioOnly, Modifier.weight(1f)) { audioOnly = false }
                    FlatToggleChip("Audio Only", audioOnly, Modifier.weight(1f)) { audioOnly = true }
                }
                if (loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ReelColors.Accent)
                    Text("Fetching playlist…", color = ReelColors.TextSecondary, fontSize = 12.sp)
                }
                errorMsg?.let { Text(it, color = ReelColors.Danger, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(enabled = !loading && urlText.isNotBlank(), onClick = { triggerLoad(false) }) { Text("Stream", color = ReelColors.TextPrimary) }
                TextButton(enabled = !loading && urlText.isNotBlank(), onClick = { triggerLoad(true) }) { Text("Save & Play", color = ReelColors.Accent, fontWeight = FontWeight.Bold) }
            }
        },
        dismissButton = { TextButton(onClick = ::cancelAndDismiss) { Text("Cancel", color = ReelColors.TextSecondary) } }
    )
}
