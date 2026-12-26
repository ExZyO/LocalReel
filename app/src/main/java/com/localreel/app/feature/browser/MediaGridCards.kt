package com.localreel.app.feature.browser

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.FolderItem
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.ReelColors

private val CardShape = RoundedCornerShape(8.dp)
private val CountPillShape = RoundedCornerShape(10.dp)
private val RowShape = RoundedCornerShape(6.dp)
private val FolderIconShape = RoundedCornerShape(12.dp)
private val DurationBadgeShape = RoundedCornerShape(8.dp)
private val NewBadgeShape = RoundedCornerShape(6.dp)
private val RowThumbShape = RoundedCornerShape(10.dp)
private val RowDurationShape = RoundedCornerShape(5.dp)
private val RowNewShape = RoundedCornerShape(4.dp)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderGridCard(item: FolderItem, onClick: () -> Unit, onRule: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier, thumbSizePx: Int = 360) {
    var menuExpanded by remember { mutableStateOf(false) }
    var thumbLoaded by remember(item.coverThumbKey) { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth().clip(CardShape).combinedClickable(onClick = onClick, onLongClick = { menuExpanded = true }).padding(bottom = 4.dp)) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(CardShape).background(ReelColors.PlaceholderBg)) {
            if (!thumbLoaded) WaveformPlaceholder(Modifier.fillMaxSize())
            if (item.coverVideoPath != null && item.coverThumbKey != null) {
                VideoThumbImage(item.coverVideoPath, item.coverThumbKey, Modifier.fillMaxSize(), sizePx = thumbSizePx, onLoaded = { thumbLoaded = true })
            }
            Box(modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(Color(0xB30A0C12), CountPillShape).padding(horizontal = 7.dp, vertical = 3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Folder, null, tint = ReelColors.Accent, modifier = Modifier.size(13.dp))
                    Text(" ${item.videoCount}", color = ReelColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.MoreVert, "Folder options", tint = Color.White, modifier = Modifier.background(Color(0x800A0C12), CircleShape).padding(4.dp).size(16.dp))
                }
                if (menuExpanded) DropdownMenu(expanded = true, onDismissRequest = { menuExpanded = false }, containerColor = ReelColors.SurfaceElevated) {
                    DropdownMenuItem(text = { Text("Start / End & Resume", color = ReelColors.Accent) }, onClick = { menuExpanded = false; onRule() })
                    DropdownMenuItem(text = { Text("Rename Folder", color = ReelColors.TextPrimary) }, onClick = { menuExpanded = false; onRename() })
                    DropdownMenuItem(text = { Text("Delete Folder", color = ReelColors.Danger) }, onClick = { menuExpanded = false; onDelete() })
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(item.name, color = ReelColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        Text(item.subtitleLabel, color = ReelColors.TextSecondary, fontSize = 12.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderListRow(item: FolderItem, onClick: () -> Unit, onRule: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().clip(RowShape).background(ReelColors.Surface)
            .combinedClickable(onClick = onClick, onLongClick = { menuExpanded = true }).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(48.dp).clip(FolderIconShape).background(ReelColors.PlaceholderBg), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Folder, null, tint = ReelColors.Accent, modifier = Modifier.size(28.dp))
            if (item.newCount > 0) {
                Text("${item.newCount}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopEnd).background(ReelColors.Danger, CircleShape).padding(horizontal = 5.dp, vertical = 1.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(item.name, color = ReelColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            Text(item.subtitleLabel, color = ReelColors.TextSecondary, fontSize = 12.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { menuExpanded = true }) { Icon(Icons.Rounded.MoreVert, "Options", tint = ReelColors.TextSecondary) }
            if (menuExpanded) DropdownMenu(expanded = true, onDismissRequest = { menuExpanded = false }, containerColor = ReelColors.SurfaceElevated) {
                DropdownMenuItem(text = { Text("Start / End & Resume", color = ReelColors.Accent) }, onClick = { menuExpanded = false; onRule() })
                DropdownMenuItem(text = { Text("Rename Folder", color = ReelColors.TextPrimary) }, onClick = { menuExpanded = false; onRename() })
                DropdownMenuItem(text = { Text("Delete Folder", color = ReelColors.Danger) }, onClick = { menuExpanded = false; onDelete() })
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoGridCard(
    item: VideoItem, selected: Boolean, isNowPlaying: Boolean, selectionMode: Boolean, showExt: Boolean, showDuration: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit, onRule: () -> Unit, onAddToPlaylist: () -> Unit, onRemoveFromPlaylist: (() -> Unit)? = null, onShare: () -> Unit, onLockVault: () -> Unit,
    onRename: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier, thumbSizePx: Int = 360
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var thumbLoaded by remember(item.thumbKey) { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth().clip(CardShape).combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(bottom = 4.dp)) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(CardShape).background(ReelColors.PlaceholderBg)
                .then(if (selected) Modifier.border(2.5.dp, ReelColors.Accent, CardShape) else if (isNowPlaying) Modifier.border(1.8.dp, ReelColors.Accent.copy(alpha = 0.8f), CardShape) else Modifier)
        ) {
            if (!thumbLoaded) WaveformPlaceholder(Modifier.fillMaxSize())
            VideoThumbImage(item.path, item.thumbKey, Modifier.fillMaxSize(), sizePx = thumbSizePx, onLoaded = { thumbLoaded = true })
            if (showDuration && item.durationLabel.isNotEmpty()) {
                Text(item.durationLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).background(Color(0xBF0A0C12), DurationBadgeShape).padding(horizontal = 6.dp, vertical = 2.dp))
            }
            if (selectionMode) {
                Box(modifier = Modifier.align(Alignment.TopStart).padding(8.dp).size(24.dp).background(if (selected) ReelColors.Accent else Color(0x88000000), CircleShape), contentAlignment = Alignment.Center) {
                    if (selected) Icon(Icons.Rounded.CheckCircle, "Selected", tint = Color(0xFF0A0C12), modifier = Modifier.size(20.dp))
                }
            } else {
                if (item.isNew) {
                    Text("NEW", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(ReelColors.Danger, NewBadgeShape).padding(horizontal = 5.dp, vertical = 2.dp))
                }
                Box(modifier = Modifier.align(Alignment.TopEnd)) {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.MoreVert, "Options", tint = Color.White, modifier = Modifier.background(Color(0x800A0C12), CircleShape).padding(4.dp).size(16.dp))
                    }
                    if (menuExpanded) VideoOverflowMenu(menuExpanded, { menuExpanded = false }, onRule, onAddToPlaylist, onRemoveFromPlaylist, onShare, onLockVault, onRename, onDelete)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(if (showExt) item.name else item.displayName, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        Text("${item.parentName} • ${item.modifiedLabel}", color = ReelColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoListRow(
    item: VideoItem, selected: Boolean, isNowPlaying: Boolean, selectionMode: Boolean, showExt: Boolean, showDuration: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit, onRule: () -> Unit, onAddToPlaylist: () -> Unit, onRemoveFromPlaylist: (() -> Unit)? = null, onShare: () -> Unit, onLockVault: () -> Unit,
    onRename: () -> Unit, onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var thumbLoaded by remember(item.thumbKey) { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().clip(RowShape)
            .background(when { selected -> ReelColors.Accent.copy(alpha = 0.18f); isNowPlaying -> ReelColors.SurfaceElevated; else -> ReelColors.Surface }).then(if (isNowPlaying && !selected) Modifier.border(1.dp, ReelColors.Accent.copy(alpha = 0.45f), RowShape) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(86.dp).height(56.dp).clip(RowThumbShape).background(ReelColors.PlaceholderBg)) {
            if (!thumbLoaded) WaveformPlaceholder(Modifier.fillMaxSize())
            VideoThumbImage(item.path, item.thumbKey, Modifier.fillMaxSize(), sizePx = 220, onLoaded = { thumbLoaded = true })
            if (showDuration && item.durationLabel.isNotEmpty()) {
                Text(item.durationLabel, color = Color.White, fontSize = 10.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color(0xC00A0C12), RowDurationShape).padding(horizontal = 4.dp, vertical = 1.dp))
            }
            if (item.isNew && !selectionMode) {
                Text("NEW", color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopStart).padding(4.dp).background(ReelColors.Danger, RowNewShape).padding(horizontal = 4.dp, vertical = 1.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(if (showExt) item.name else item.displayName, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${item.modifiedLabel} • ${item.sizeLabel}", color = ReelColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        if (selectionMode) {
            Icon(Icons.Rounded.CheckCircle, "Selected", tint = if (selected) ReelColors.Accent else ReelColors.TextSecondary, modifier = Modifier.padding(8.dp).size(22.dp))
        } else {
            Box {
                IconButton(onClick = { menuExpanded = true }) { Icon(Icons.Rounded.MoreVert, "Options", tint = ReelColors.TextSecondary) }
                if (menuExpanded) VideoOverflowMenu(menuExpanded, { menuExpanded = false }, onRule, onAddToPlaylist, onRemoveFromPlaylist, onShare, onLockVault, onRename, onDelete)
            }
        }
    }
}

@Composable
private fun VideoOverflowMenu(expanded: Boolean, onDismiss: () -> Unit, onRule: () -> Unit, onAddToPlaylist: () -> Unit, onRemoveFromPlaylist: (() -> Unit)?, onShare: () -> Unit, onLockVault: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = ReelColors.SurfaceElevated) {
        DropdownMenuItem(text = { Text("Start / End & Resume", color = ReelColors.Accent) }, onClick = { onDismiss(); onRule() })
        DropdownMenuItem(text = { Text("Add to Playlist", color = ReelColors.TextPrimary) }, onClick = { onDismiss(); onAddToPlaylist() })
        if (onRemoveFromPlaylist != null) DropdownMenuItem(text = { Text("Remove from Playlist", color = ReelColors.Danger) }, onClick = { onDismiss(); onRemoveFromPlaylist() })
        DropdownMenuItem(text = { Text("Share", color = ReelColors.TextPrimary) }, onClick = { onDismiss(); onShare() })
        DropdownMenuItem(text = { Text("Lock in Vault", color = ReelColors.Accent) }, onClick = { onDismiss(); onLockVault() })
        DropdownMenuItem(text = { Text("Rename", color = ReelColors.TextPrimary) }, onClick = { onDismiss(); onRename() })
        DropdownMenuItem(text = { Text("Move to Trash", color = ReelColors.Danger) }, onClick = { onDismiss(); onDelete() })
    }
}
