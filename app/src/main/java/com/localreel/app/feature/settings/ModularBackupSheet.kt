package com.localreel.app.feature.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.LocalReelApp
import com.localreel.app.core.ui.FlatToggleChip
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.BackupInspection
import com.localreel.app.core.util.BackupModule
import com.localreel.app.core.util.BackupSelection
import com.localreel.app.core.util.FullBackupManager
import com.localreel.app.core.util.PowerampImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val PLAYER_MODULES = setOf(
    BackupModule.PLAYBACK_SETTINGS,
    BackupModule.PLAYER_LAYOUT,
    BackupModule.PLAYER_STYLE,
    BackupModule.PLAYER_GESTURES_HUD
)
private val AUDIO_MODULES = setOf(
    BackupModule.AUDIO_DSP_PROFILES,
    BackupModule.USER_EQ_PRESETS,
    BackupModule.PER_TRACK_EQ
)

@Composable
fun SettingsBackupCard(
    app: LocalReelApp,
    onRescan: () -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showExportSheet by remember { mutableStateOf(false) }
    var deviceDetails by remember { mutableStateOf<Map<BackupModule, String>>(emptyMap()) }
    var pendingExportSelection by remember { mutableStateOf<BackupSelection?>(null) }

    var pendingRestoreRaw by remember { mutableStateOf<String?>(null) }
    var pendingRestoreInspection by remember { mutableStateOf<BackupInspection?>(null) }
    var busy by remember { mutableStateOf(false) }

    val createBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        val sel = pendingExportSelection
        pendingExportSelection = null
        if (uri == null || sel == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            val res = runCatching {
                val json = FullBackupManager.exportFullBackupJson(
                    prefs = app.prefs,
                    videoDao = app.database.videoDao(),
                    bookmarkDao = app.database.bookmarkDao(),
                    ruleDao = app.database.playbackRuleDao(),
                    playlistDao = app.database.playlistDao(),
                    customPrefs = app.playerCustomPrefs,
                    trackEq = app.trackEq,
                    networkServers = app.networkServers,
                    selection = sel
                )
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("Could not open selected save location")
                }
            }
            busy = false
            res.onSuccess { onNotify("Saved modular backup (${sel.modules.size} section(s))") }
                .onFailure { onNotify("Backup failed: ${it.message}") }
        }
    }

    val openImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            val readResult = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val buf = ByteArray(16 * 1024)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (true) {
                            val n = stream.read(buf)
                            if (n <= 0) break
                            total += n
                            require(total <= 25 * 1024 * 1024) { "File exceeds 25 MB limit" }
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    } ?: error("Could not read selected file")
                }
            }
            val bytes = readResult.getOrElse { err ->
                busy = false
                onNotify("Import failed: ${err.message}")
                return@launch
            }
            val isZip = bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
            val text = if (!isZip) bytes.toString(Charsets.UTF_8).trim() else ""
            val isLocalReelBackup = !isZip && text.startsWith("{") && runCatching { JSONObject(text).optString("app") == "LocalReel" }.getOrDefault(false)

            if (isLocalReelBackup) {
                val inspected = runCatching { FullBackupManager.inspectBackup(text) }
                busy = false
                inspected.onSuccess { info ->
                    pendingRestoreRaw = text
                    pendingRestoreInspection = info
                }.onFailure { onNotify("Invalid backup file: ${it.message}") }
            } else {
                val res = PowerampImporter.importFromUri(
                    context, uri, app.prefs, app.database.videoDao(), app.database.bookmarkDao(),
                    app.database.playbackRuleDao(), app.database.playlistDao()
                )
                busy = false
                res.onSuccess(onNotify).onFailure { onNotify("Import failed: ${it.message}") }
            }
        }
    }

    LaunchedEffect(showExportSheet) {
        if (showExportSheet) {
            deviceDetails = FullBackupManager.inspectCurrentDevice(
                app.prefs, app.database.videoDao(), app.database.bookmarkDao(),
                app.database.playbackRuleDao(), app.database.playlistDao(),
                app.trackEq, app.networkServers
            )
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Modular Backup, Restore & EQ Import", color = ReelColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text("Choose exact settings, player layouts, button styles, gestures, EQ profiles, playlists, ratings, and WebDAV/SMB servers to back up anywhere or restore selectively. Also imports Poweramp & AutoEQ files.", color = ReelColors.TextSecondary, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                enabled = !busy,
                onClick = { showExportSheet = true },
                colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent),
                modifier = Modifier.weight(1f)
            ) { Text(if (busy) "Working…" else "Backup / Export", color = ReelColors.Background, fontWeight = FontWeight.SemiBold) }
            Button(
                enabled = !busy,
                onClick = { openImportLauncher.launch(arrayOf("*/*")) },
                colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated),
                modifier = Modifier.weight(1f)
            ) { Text("Restore / Import", color = ReelColors.TextPrimary, fontWeight = FontWeight.SemiBold) }
        }
    }

    if (showExportSheet) {
        ModularBackupPickerSheet(
            isRestore = false,
            availableModules = BackupModule.entries,
            moduleDetails = deviceDetails,
            showPasswordToggle = true,
            confirmLabel = "Choose Save Location…",
            onConfirm = { selection ->
                showExportSheet = false
                pendingExportSelection = selection
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                createBackupLauncher.launch("LocalReel-backup-$stamp.json")
            },
            onDismiss = { showExportSheet = false }
        )
    }

    val restoreRaw = pendingRestoreRaw
    val restoreInfo = pendingRestoreInspection
    if (restoreRaw != null && restoreInfo != null) {
        ModularBackupPickerSheet(
            isRestore = true,
            availableModules = BackupModule.entries.filter { it in restoreInfo.availableModules },
            moduleDetails = restoreInfo.moduleDetails,
            showPasswordToggle = restoreInfo.hasNetworkPasswords,
            confirmLabel = "Restore Selected",
            onConfirm = { selection ->
                pendingRestoreRaw = null
                pendingRestoreInspection = null
                scope.launch {
                    busy = true
                    val res = runCatching {
                        FullBackupManager.restoreFullBackupJson(
                            raw = restoreRaw,
                            prefs = app.prefs,
                            videoDao = app.database.videoDao(),
                            bookmarkDao = app.database.bookmarkDao(),
                            ruleDao = app.database.playbackRuleDao(),
                            playlistDao = app.database.playlistDao(),
                            customPrefs = app.playerCustomPrefs,
                            trackEq = app.trackEq,
                            networkServers = app.networkServers,
                            selection = selection,
                            onBeforeVideoStatsRestore = {
                                val roots = app.prefs.rootFolders.value
                                if (roots.isNotEmpty()) {
                                    app.repository.syncRoots(roots, app.prefs.showHiddenFiles.value, app.prefs.respectNomedia.value)
                                }
                            }
                        )
                    }
                    busy = false
                    res.onSuccess { msg ->
                        if (BackupModule.LIBRARY_SETTINGS in selection.modules ||
                            BackupModule.VIDEO_STATS in selection.modules ||
                            BackupModule.BOOKMARKS in selection.modules ||
                            BackupModule.PLAYLISTS in selection.modules
                        ) {
                            onRescan()
                        }
                        onNotify(msg)
                    }.onFailure { onNotify("Restore failed: ${it.message}") }
                }
            },
            onDismiss = { pendingRestoreRaw = null; pendingRestoreInspection = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModularBackupPickerSheet(
    isRestore: Boolean,
    availableModules: List<BackupModule>,
    moduleDetails: Map<BackupModule, String>,
    showPasswordToggle: Boolean,
    confirmLabel: String,
    onConfirm: (BackupSelection) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selected by remember(availableModules) { mutableStateOf(availableModules.toSet()) }
    var includePasswords by remember { mutableStateOf(true) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = ReelColors.Surface) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (isRestore) "Modular Restore" else "Modular Backup",
                color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold
            )
            Text(
                text = if (isRestore) "Select which sections from this backup file to restore:" else "Select which sections to include, then choose where to save:",
                color = ReelColors.TextSecondary, fontSize = 12.sp
            )

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FlatToggleChip("Select All (${availableModules.size})", selected.size == availableModules.size) { selected = availableModules.toSet() }
                FlatToggleChip("Clear", selected.isEmpty()) { selected = emptySet() }
                val playerAvail = availableModules.filter { it in PLAYER_MODULES }.toSet()
                if (playerAvail.isNotEmpty()) FlatToggleChip("Player Only", selected == playerAvail) { selected = playerAvail }
                val audioAvail = availableModules.filter { it in AUDIO_MODULES }.toSet()
                if (audioAvail.isNotEmpty()) FlatToggleChip("Audio/EQ Only", selected == audioAvail) { selected = audioAvail }
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(availableModules, key = { it.name }) { mod ->
                    val checked = mod in selected
                    Column(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .background(if (checked) ReelColors.SurfaceElevated else ReelColors.Background.copy(alpha = 0.5f))
                            .clickable { selected = if (checked) selected - mod else selected + mod }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { on -> selected = if (on) selected + mod else selected - mod },
                                colors = CheckboxDefaults.colors(checkedColor = ReelColors.Accent, checkmarkColor = ReelColors.Background)
                            )
                            Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                                Text(mod.title, color = ReelColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(moduleDetails[mod] ?: mod.subtitle, color = ReelColors.TextSecondary, fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (mod == BackupModule.NETWORK_SERVERS && checked && showPasswordToggle) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(start = 32.dp, top = 2.dp)
                                    .clickable { includePasswords = !includePasswords }
                            ) {
                                Checkbox(
                                    checked = includePasswords,
                                    onCheckedChange = { includePasswords = it },
                                    colors = CheckboxDefaults.colors(checkedColor = ReelColors.AccentAmber, checkmarkColor = ReelColors.Background)
                                )
                                Column {
                                    Text(if (isRestore) "Restore saved server passwords" else "Include saved server passwords", color = ReelColors.AccentAmber, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    Text(if (isRestore) "Uncheck to keep passwords blank until re-entered" else "Keep backup file private if enabled", color = ReelColors.TextSecondary, fontSize = 10.5.sp)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onDismiss, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated), modifier = Modifier.weight(1f)) {
                    Text("Cancel", color = ReelColors.TextPrimary)
                }
                Button(
                    enabled = selected.isNotEmpty(),
                    onClick = { onConfirm(BackupSelection(selected, includePasswords)) },
                    colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent),
                    modifier = Modifier.weight(1.4f)
                ) {
                    Text("$confirmLabel (${selected.size})", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
