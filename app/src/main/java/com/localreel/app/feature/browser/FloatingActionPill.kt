package com.localreel.app.feature.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Shuffle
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
    onToggleSearch: () -> Unit,
    onToggleSelect: () -> Unit,
    onSelectAll: () -> Unit,
    onDeleteSelected: () -> Unit,
    onOpenSort: () -> Unit,
    onOpenCustomOrder: () -> Unit,
    onManageFolders: () -> Unit,
    onRescan: () -> Unit,
    modifier: Modifier = Modifier
) {
    var overflowOpen by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier,
        color = ReelColors.PillSurface,
        shape = RoundedCornerShape(28.dp),
        shadowElevation = 10.dp
    ) {
        if (selectionMode) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = onToggleSelect) {
                    Icon(Icons.Rounded.Close, "Exit select", tint = ReelColors.TextPrimary)
                }
                Text(
                    text = "$selectedCount selected",
                    color = ReelColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
                IconButton(onClick = onSelectAll) {
                    Icon(Icons.Rounded.SelectAll, "Select all", tint = ReelColors.TextPrimary)
                }
                IconButton(
                    onClick = onDeleteSelected,
                    enabled = selectedCount > 0
                ) {
                    Icon(
                        Icons.Rounded.Delete,
                        "Delete selected",
                        tint = if (selectedCount > 0) ReelColors.Danger else ReelColors.TextSecondary
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(onClick = onShufflePlay, enabled = hasVideos) {
                    Icon(
                        Icons.Rounded.Shuffle,
                        "Shuffle vertical feed",
                        tint = if (hasVideos) ReelColors.TextPrimary else ReelColors.TextSecondary
                    )
                }
                IconButton(onClick = onPlayFeed, enabled = hasVideos) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        "Play vertical feed",
                        tint = if (hasVideos) ReelColors.Accent else ReelColors.TextSecondary,
                        modifier = Modifier.size(28.dp)
                    )
                }
                IconButton(onClick = onToggleSearch) {
                    Icon(Icons.Rounded.Search, "Search", tint = ReelColors.TextPrimary)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(ReelColors.SurfaceElevated)
                        .clickable(enabled = hasVideos, onClick = onToggleSelect)
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = "Select",
                        color = if (hasVideos) ReelColors.TextPrimary else ReelColors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Box {
                    IconButton(onClick = { overflowOpen = true }) {
                        Icon(Icons.Rounded.MoreVert, "More options", tint = ReelColors.TextPrimary)
                    }
                    DropdownMenu(
                        expanded = overflowOpen,
                        onDismissRequest = { overflowOpen = false },
                        containerColor = ReelColors.SurfaceElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text("Sort by…", color = ReelColors.TextPrimary) },
                            onClick = {
                                overflowOpen = false
                                onOpenSort()
                            }
                        )
                        if (hasVideos) {
                            DropdownMenuItem(
                                text = { Text("Edit Custom Order", color = ReelColors.TextPrimary) },
                                onClick = {
                                    overflowOpen = false
                                    onOpenCustomOrder()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Manage Scanned Folders", color = ReelColors.TextPrimary) },
                            onClick = {
                                overflowOpen = false
                                onManageFolders()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Rescan Storage", color = ReelColors.TextPrimary) },
                            onClick = {
                                overflowOpen = false
                                onRescan()
                            }
                        )
                    }
                }
            }
        }
    }
}
