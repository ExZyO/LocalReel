package com.localreel.app.feature.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.TrashItem
import com.localreel.app.core.model.VaultItem
import com.localreel.app.core.ui.ReelColors
import kotlinx.collections.immutable.ImmutableList

@Composable
fun TrashBinView(
    items: ImmutableList<TrashItem>,
    onRestore: (TrashItem) -> Unit,
    onDeleteForever: (TrashItem) -> Unit,
    onEmptyTrash: () -> Unit,
    modifier: Modifier = Modifier
) {
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmDeleteTarget by remember { mutableStateOf<TrashItem?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        if (items.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Items auto-purge after 7 days", color = ReelColors.TextSecondary, fontSize = 12.sp)
                Text(
                    text = "Empty Trash",
                    color = ReelColors.Danger,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { confirmEmpty = true }.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
        if (items.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Trash Bin is empty", color = ReelColors.TextSecondary, fontSize = 15.sp)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 140.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(items, key = { it.trashPath }, contentType = { "trash" }) { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface).padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.displayName, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${item.sizeLabel} • ${item.daysRemaining}d left", color = ReelColors.TextSecondary, fontSize = 11.5.sp)
                        }
                        IconButton(onClick = { onRestore(item) }) {
                            Icon(Icons.Rounded.RestoreFromTrash, "Restore", tint = ReelColors.AccentGreen)
                        }
                        IconButton(onClick = { confirmDeleteTarget = item }) {
                            Icon(Icons.Rounded.DeleteForever, "Delete forever", tint = ReelColors.Danger)
                        }
                    }
                }
            }
        }
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            containerColor = ReelColors.Surface,
            title = { Text("Empty Trash?", color = ReelColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = { Text("Permanently delete all ${items.size} item(s) in Trash? This cannot be undone.", color = ReelColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { confirmEmpty = false; onEmptyTrash() }) {
                    Text("Empty Trash", color = ReelColors.Danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Cancel", color = ReelColors.TextPrimary) } }
        )
    }

    confirmDeleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmDeleteTarget = null },
            containerColor = ReelColors.Surface,
            title = { Text("Delete Forever?", color = ReelColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = { Text("Permanently erase \"${target.displayName}\"? This cannot be undone.", color = ReelColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { confirmDeleteTarget = null; onDeleteForever(target) }) {
                    Text("Delete", color = ReelColors.Danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteTarget = null }) { Text("Cancel", color = ReelColors.TextPrimary) } }
        )
    }
}

@Composable
fun PrivateVaultView(
    unlocked: Boolean,
    items: ImmutableList<VaultItem>,
    onUnlockClick: () -> Unit,
    onLockNow: () -> Unit,
    onPlayItem: (VaultItem) -> Unit,
    onUnhideItem: (VaultItem) -> Unit,
    onDeleteItem: (VaultItem) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!unlocked) {
        Column(
            modifier = modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Rounded.Lock, null, tint = ReelColors.Accent, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(14.dp))
            Text("Private Vault Locked", color = ReelColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("Hidden from Android Gallery & MediaStore. Verify with Fingerprint, Face, or PIN to open.", color = ReelColors.TextSecondary, fontSize = 13.5.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            Button(onClick = onUnlockClick, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent)) {
                Text("Unlock Vault", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
            }
        }
        return
    }

    var confirmVaultDelete by remember { mutableStateOf<VaultItem?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${items.size} hidden file(s) • auto-locks on exit", color = ReelColors.AccentGreen, fontSize = 12.sp)
            Text(
                text = "Lock Now",
                color = ReelColors.Accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onLockNow).padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        if (items.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                Text("No hidden files yet. Tap ⋮ on any video and choose \"Lock in Vault\".", color = ReelColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 140.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(items, key = { it.vaultPath }, contentType = { "vault" }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ReelColors.Surface)
                            .clickable { onPlayItem(item) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.width(72.dp).height(48.dp).clip(RoundedCornerShape(8.dp)).background(ReelColors.PlaceholderBg)) {
                            WaveformPlaceholder(Modifier.fillMaxSize())
                            VideoThumbImage(item.vaultPath, "${item.vaultPath}_${item.lockedAt}", Modifier.fillMaxSize(), sizePx = 180)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.displayName, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${item.sizeLabel} • ${item.durationLabel}", color = ReelColors.TextSecondary, fontSize = 11.5.sp)
                        }
                        IconButton(onClick = { onUnhideItem(item) }) {
                            Icon(Icons.Rounded.LockOpen, "Unhide", tint = ReelColors.AccentGreen)
                        }
                        IconButton(onClick = { confirmVaultDelete = item }) {
                            Icon(Icons.Rounded.DeleteForever, "Delete forever", tint = ReelColors.Danger)
                        }
                    }
                }
            }
        }
    }

    confirmVaultDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmVaultDelete = null },
            containerColor = ReelColors.Surface,
            title = { Text("Delete From Vault Forever?", color = ReelColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = { Text("Permanently erase \"${target.displayName}\" from Private Vault? This cannot be undone.", color = ReelColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { confirmVaultDelete = null; onDeleteItem(target) }) {
                    Text("Delete", color = ReelColors.Danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { confirmVaultDelete = null }) { Text("Cancel", color = ReelColors.TextPrimary) } }
        )
    }
}
