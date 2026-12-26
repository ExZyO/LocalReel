package com.localreel.app.feature.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.abs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.data.db.PlaybackRuleEntity
import com.localreel.app.data.scanner.CustomPlaylistItem
import kotlinx.collections.immutable.ImmutableList

@Composable
fun PlaylistsListView(
    playlists: ImmutableList<CustomPlaylistItem>,
    activeRuleKeys: Set<String>,
    onCreateClick: () -> Unit,
    onImportYouTubeClick: () -> Unit,
    onOpenPlaylist: (CustomPlaylistItem) -> Unit,
    onRulePlaylist: (CustomPlaylistItem) -> Unit,
    onRenamePlaylist: (CustomPlaylistItem) -> Unit,
    onDeletePlaylist: (CustomPlaylistItem) -> Unit,
    canSwipeEnterPlayer: Boolean = false,
    onSwipeBackProgress: (Float) -> Unit = {},
    onSwipeBackEnd: (Boolean) -> Unit = {},
    onSwipeEnterPlayerProgress: (Float) -> Unit = {},
    onSwipeEnterPlayerEnd: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val lCanEnter by rememberUpdatedState(canSwipeEnterPlayer)
    val lBackP by rememberUpdatedState(onSwipeBackProgress); val lBackE by rememberUpdatedState(onSwipeBackEnd)
    val lEntP by rememberUpdatedState(onSwipeEnterPlayerProgress); val lEntE by rememberUpdatedState(onSwipeEnterPlayerEnd)
    var confirmDeletePl by remember { mutableStateOf<CustomPlaylistItem?>(null) }

    Column(modifier = modifier.fillMaxSize().pointerInput(Unit) {
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val sx = down.position.x; val sy = down.position.y; var mode = 0; var prog = 0f; var vel = 0f
            var completed = false
            try {
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) { if (mode == 2 || mode == 3) ch.consume(); break }
                    if (ch.isConsumed && mode == 0) break
                    val dx = ch.position.x - sx; val dy = ch.position.y - sy
                    if (mode == 0) {
                        if (abs(dy) > slop && abs(dy) >= abs(dx) * 0.95f) mode = 1
                        else if (dx > slop && abs(dx) > abs(dy) * 1.2f) mode = 2
                        else if (dx < -slop && abs(dx) > abs(dy) * 1.2f && lCanEnter) mode = 3
                    }
                    if (mode == 2) { ch.consume(); vel = ch.positionChange().x; prog = (dx / (size.width * 0.42f).coerceAtLeast(160f)).coerceIn(0f, 1f); lBackP(prog) }
                    else if (mode == 3) { ch.consume(); vel = -ch.positionChange().x; prog = (-dx / (size.width * 0.42f).coerceAtLeast(160f)).coerceIn(0f, 1f); lEntP(prog) }
                }
                completed = true
            } finally {
                if (mode == 2) lBackE(completed && (prog > 0.25f || vel > 15f))
                if (mode == 3) lEntE(completed && (prog > 0.24f || vel > 15f))
            }
        }
    }) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            Button(onClick = onImportYouTubeClick, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated)) {
                Text("+ YouTube URL", color = ReelColors.Accent, fontWeight = FontWeight.SemiBold)
            }
            Button(onClick = onCreateClick, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent)) {
                Icon(Icons.Rounded.Add, null, tint = ReelColors.Background, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("New Playlist", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
            }
        }
        if (playlists.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.PlaylistPlay, null, tint = ReelColors.Accent, modifier = Modifier.size(52.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("No custom playlists yet", color = ReelColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("Create a playlist or tap ⋮ -> Add to Playlist on any video.", color = ReelColors.TextSecondary, fontSize = 12.5.sp)
                }
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 152.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(playlists, key = { it.id }, contentType = { "playlist" }) { pl ->
                    val hasRule = PlaybackRuleEntity.playlistKey(pl.id) in activeRuleKeys
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface)
                            .clickable { onOpenPlaylist(pl) }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.PlaylistPlay, null, tint = ReelColors.Accent, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pl.name, color = ReelColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${pl.count} file(s)", color = ReelColors.TextSecondary, fontSize = 12.sp)
                        }
                        IconButton(onClick = { onRulePlaylist(pl) }, modifier = Modifier.size(34.dp)) { Icon(Icons.Rounded.Tune, "Rules", tint = if (hasRule) ReelColors.Accent else ReelColors.TextSecondary, modifier = Modifier.size(18.dp)) }
                        IconButton(onClick = { onRenamePlaylist(pl) }, modifier = Modifier.size(34.dp)) { Icon(Icons.Rounded.Edit, "Rename", tint = ReelColors.TextSecondary, modifier = Modifier.size(18.dp)) }
                        IconButton(onClick = { confirmDeletePl = pl }, modifier = Modifier.size(34.dp)) { Icon(Icons.Rounded.DeleteOutline, "Delete", tint = ReelColors.Danger, modifier = Modifier.size(18.dp)) }
                    }
                }
            }
        }
    }

    confirmDeletePl?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmDeletePl = null },
            containerColor = ReelColors.Surface,
            title = { Text("Delete Playlist?", color = ReelColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = { Text("Delete playlist \"${target.name}\"? Your video files will not be deleted.", color = ReelColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { confirmDeletePl = null; onDeletePlaylist(target) }) {
                    Text("Delete", color = ReelColors.Danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDeletePl = null }) { Text("Cancel", color = ReelColors.TextPrimary) } }
        )
    }
}