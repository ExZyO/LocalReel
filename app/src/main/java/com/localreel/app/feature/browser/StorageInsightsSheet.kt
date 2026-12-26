package com.localreel.app.feature.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import com.localreel.app.core.ui.ReelSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.FlatToggleChip
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.feature.media.DuplicateGroup
import com.localreel.app.feature.media.StorageAnalyzer
import com.localreel.app.feature.media.StorageReport
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageInsightsSheet(
    rootFolders: Set<String>,
    showHidden: Boolean,
    respectNomedia: Boolean,
    onTrashPaths: suspend (List<String>) -> Int,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var scanEpoch by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(true) }
    var trashing by remember { mutableStateOf(false) }
    var progressLabel by remember { mutableStateOf("Scanning folders…") }
    var report by remember { mutableStateOf<StorageReport?>(null) }
    var selectedForTrash by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun trashAndRescan(paths: List<String>) {
        if (trashing || paths.isEmpty()) return
        scope.launch {
            trashing = true
            try {
                if (onTrashPaths(paths) > 0) scanEpoch++
            } finally {
                trashing = false
            }
        }
    }

    LaunchedEffect(rootFolders, showHidden, respectNomedia, scanEpoch) {
        scanning = true
        selectedForTrash = emptySet()
        report = StorageAnalyzer.analyze(rootFolders, showHidden, respectNomedia) { phase, count ->
            val label = if (count > 0) "$phase ($count files)" else phase
            scope.launch { progressLabel = label }
        }
        scanning = false
    }

    ReelSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface, dismissible = !trashing) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(min = 360.dp, max = 640.dp).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Storage & Duplicates", color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                IconButton(onClick = { if (!scanning && !trashing) scanEpoch++ }) {
                    Icon(Icons.Rounded.Refresh, "Rescan", tint = ReelColors.Accent)
                }
            }

            val rep = report
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FlatToggleChip("Storage", tab == 0) { tab = 0 }
                val dupLabel = if (rep != null && rep.duplicateGroups.isNotEmpty()) "Duplicates (${rep.duplicateGroups.size})" else "Duplicates"
                FlatToggleChip(dupLabel, tab == 1) { tab = 1 }
            }

            if (scanning || rep == null) {
                Box(modifier = Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = ReelColors.Accent, strokeWidth = 2.5.dp, modifier = Modifier.size(32.dp))
                        Text(progressLabel, color = ReelColors.TextSecondary, fontSize = 13.sp)
                    }
                }
            } else if (tab == 0) {
                StorageOverviewTab(rep, trashing, onTrashSingle = { trashAndRescan(listOf(it)) }, modifier = Modifier.weight(1f))
            } else {
                DuplicatesTab(
                    report = rep,
                    selected = selectedForTrash,
                    trashing = trashing,
                    onToggle = { group, path ->
                        val next = if (path in selectedForTrash) selectedForTrash - path else selectedForTrash + path
                        if (group.files.any { it.path !in next }) selectedForTrash = next
                    },
                    onSelectAllExtras = {
                        selectedForTrash = rep.duplicateGroups.flatMap { g -> g.files.drop(1).map { it.path } }.toSet()
                    },
                    onClearSelection = { selectedForTrash = emptySet() },
                    onTrashSelected = { trashAndRescan(selectedForTrash.toList()) },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun StorageOverviewTab(report: StorageReport, trashing: Boolean, onTrashSingle: (String) -> Unit, modifier: Modifier = Modifier) {
    LazyColumn(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "summary", contentType = "summary") {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.SurfaceElevated).padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                StatPill("Total", StorageAnalyzer.formatBytes(report.totalBytes))
                StatPill("Videos", "${report.videoCount}")
                StatPill("Audio", "${report.audioCount}")
                StatPill("Dupes", StorageAnalyzer.formatBytes(report.totalReclaimableBytes))
            }
        }

        if (report.typeStats.isNotEmpty()) {
            item(key = "types_hdr", contentType = "header") { Text("By Format", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            items(report.typeStats, key = { "type_${it.label}" }, contentType = { "type_stat" }) { stat ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${stat.label} (${stat.fileCount})", color = ReelColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(StorageAnalyzer.formatBytes(stat.totalBytes), color = ReelColors.TextSecondary, fontSize = 12.sp)
                    }
                    LinearProgressIndicator(progress = { stat.shareFraction }, color = ReelColors.Accent, trackColor = ReelColors.SurfaceElevated, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)))
                }
            }
        }

        if (report.folderStats.isNotEmpty()) {
            item(key = "folders_hdr", contentType = "header") { Text("Top Folders", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            items(report.folderStats, key = { "folder_${it.folderPath}" }, contentType = { "folder_stat" }) { f ->
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(ReelColors.SurfaceElevated).padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Folder, null, tint = ReelColors.Accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(f.folderName, color = ReelColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${f.fileCount} files • ${(f.shareFraction * 100).toInt()}%", color = ReelColors.TextSecondary, fontSize = 11.5.sp)
                    }
                    Text(StorageAnalyzer.formatBytes(f.totalBytes), color = ReelColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (report.largestFiles.isNotEmpty()) {
            item(key = "largest_hdr", contentType = "header") { Text("Largest Files", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            items(report.largestFiles, key = { "large_${it.path}" }, contentType = { "large_file" }) { f ->
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(ReelColors.SurfaceElevated).padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(f.name, color = ReelColors.TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${f.parentName} • ${StorageAnalyzer.formatBytes(f.sizeBytes)}", color = ReelColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { onTrashSingle(f.path) }, enabled = !trashing, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, "Move to Trash", tint = ReelColors.Danger, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun DuplicatesTab(
    report: StorageReport,
    selected: Set<String>,
    trashing: Boolean,
    onToggle: (DuplicateGroup, String) -> Unit,
    onSelectAllExtras: () -> Unit,
    onClearSelection: () -> Unit,
    onTrashSelected: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (report.duplicateGroups.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("No exact duplicates found across ${report.totalFiles} files.", color = ReelColors.TextSecondary, fontSize = 13.5.sp)
        }
        return
    }

    val selectedBytes = remember(report, selected) {
        report.duplicateGroups.sumOf { g -> g.files.count { it.path in selected } * g.sizeBytes }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Reclaimable: ${StorageAnalyzer.formatBytes(report.totalReclaimableBytes)}", color = ReelColors.AccentAmber, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FlatToggleChip("Select Extras", false, onClick = onSelectAllExtras)
                if (selected.isNotEmpty()) FlatToggleChip("Clear", false, onClick = onClearSelection)
            }
        }

        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(report.duplicateGroups, key = { it.hashHex }, contentType = { "dup_group" }) { group ->
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.SurfaceElevated).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("${group.files.size} exact copies • ${StorageAnalyzer.formatBytes(group.sizeBytes)} each", color = ReelColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    group.files.forEachIndexed { idx, file ->
                        val isChecked = file.path in selected
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { onToggle(group, file.path) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(if (isChecked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank, null, tint = if (isChecked) ReelColors.Danger else ReelColors.TextSecondary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(file.name, color = ReelColors.TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(file.parentPath, color = ReelColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (idx == 0 && !isChecked) Text("KEEP", color = ReelColors.AccentGreen, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (selected.isNotEmpty()) {
            Button(
                onClick = onTrashSelected,
                enabled = !trashing,
                colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Danger),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.DeleteOutline, null, tint = ReelColors.Background, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (trashing) "Moving to Trash…" else "Move ${selected.size} to Trash (Free ${StorageAnalyzer.formatBytes(selectedBytes)})", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun StatPill(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(label, color = ReelColors.TextSecondary, fontSize = 11.sp)
    }
}
