package com.localreel.app.feature.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.ReelColors

@Composable
fun FloatingActionPill(
    selectionMode: Boolean,
    selectedCount: Int,
    hasVideos: Boolean,
    onShufflePlay: () -> Unit,
    onPlayFeed: () -> Unit,
    onOpenSearch: () -> Unit,
    onToggleSelect: () -> Unit,
    onSelectAll: () -> Unit,
    onRuleSelected: () -> Unit,
    onPlaylistSelected: () -> Unit,
    onVaultSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onOpenScopeRule: () -> Unit,
    onOpenViewOptions: () -> Unit,
    onOpenCustomOrder: () -> Unit,
    onManageFolders: () -> Unit,
    onRescan: () -> Unit,
    modifier: Modifier = Modifier
) {
    var overflowOpen by remember { mutableStateOf(false) }

    Surface(modifier = modifier.padding(horizontal = 12.dp), color = ReelColors.SurfaceElevated.copy(alpha = 0.96f), shape = RoundedCornerShape(4.dp), shadowElevation = 4.dp) {
        if (selectionMode) {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(onClick = onToggleSelect) { Icon(Icons.Rounded.Close, "Exit", tint = ReelColors.TextPrimary) }
                Text("$selectedCount", color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
                IconButton(onClick = onSelectAll) { Icon(Icons.Rounded.SelectAll, "Select all", tint = ReelColors.TextPrimary) }
                IconButton(onClick = onRuleSelected, enabled = selectedCount > 0) { Icon(Icons.Rounded.Timer, "Start/End Rules", tint = if (selectedCount > 0) ReelColors.Accent else ReelColors.TextSecondary) }
                IconButton(onClick = onPlaylistSelected, enabled = selectedCount > 0) { Icon(Icons.Rounded.PlaylistAdd, "Add to Playlist", tint = if (selectedCount > 0) ReelColors.TextPrimary else ReelColors.TextSecondary) }
                IconButton(onClick = onVaultSelected, enabled = selectedCount > 0) {
                    Icon(Icons.Rounded.Lock, "Lock in Vault", tint = if (selectedCount > 0) ReelColors.Accent else ReelColors.TextSecondary)
                }
                IconButton(onClick = onDeleteSelected, enabled = selectedCount > 0) {
                    Icon(Icons.Rounded.Delete, "Move to Trash", tint = if (selectedCount > 0) ReelColors.Danger else ReelColors.TextSecondary)
                }
            }
        } else {
            Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(onClick = onShufflePlay, enabled = hasVideos) { Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (hasVideos) ReelColors.TextPrimary else ReelColors.TextSecondary) }
                IconButton(onClick = onPlayFeed, enabled = hasVideos) { Icon(Icons.Rounded.PlayArrow, "Play", tint = if (hasVideos) ReelColors.Accent else ReelColors.TextSecondary, modifier = Modifier.size(28.dp)) }
                IconButton(onClick = onOpenSearch) { Icon(Icons.Rounded.Search, "Search", tint = ReelColors.TextPrimary) }
                Box(modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = hasVideos, onClick = onToggleSelect).padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Text("Select", color = if (hasVideos) ReelColors.TextPrimary else ReelColors.TextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
                Box {
                    IconButton(onClick = { overflowOpen = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = ReelColors.TextPrimary) }
                    DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }, containerColor = ReelColors.SurfaceElevated) {
                        DropdownMenuItem(text = { Text("Start / End & Resume Rule", color = ReelColors.Accent) }, onClick = { overflowOpen = false; onOpenScopeRule() })
                        DropdownMenuItem(text = { Text("View & Sort Options", color = ReelColors.TextPrimary) }, onClick = { overflowOpen = false; onOpenViewOptions() })
                        if (hasVideos) DropdownMenuItem(text = { Text("Edit Custom Order", color = ReelColors.TextPrimary) }, onClick = { overflowOpen = false; onOpenCustomOrder() })
                        DropdownMenuItem(text = { Text("Manage Scanned Folders", color = ReelColors.TextPrimary) }, onClick = { overflowOpen = false; onManageFolders() })
                        DropdownMenuItem(text = { Text("Rescan Storage", color = ReelColors.TextPrimary) }, onClick = { overflowOpen = false; onRescan() })
                    }
                }
            }
        }
    }
}
