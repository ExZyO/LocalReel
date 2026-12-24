package com.localreel.app.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localreel.app.core.model.GitHubReleaseInfo
import com.localreel.app.core.model.GitHubRunInfo
import com.localreel.app.core.ui.ChangelogView
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.core.util.UpdateManager
import com.localreel.app.data.prefs.AppPrefs
import com.localreel.app.data.scanner.PlaybackRuleStore
import kotlinx.coroutines.launch

@Composable
fun SettingsUpdateScreen(prefs: AppPrefs, playbackRules: PlaybackRuleStore, onManageFolders: () -> Unit, onRescan: () -> Unit, onImportPoweramp: () -> Unit = {}, onNotify: (String) -> Unit = {}, modifier: Modifier = Modifier, onTrashFiles: suspend (List<String>) -> Int = { 0 }) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installedVersion = remember { StorageAccess.getInstalledVersion(context) }

    val repoSlug by prefs.githubRepo.collectAsStateWithLifecycle()
    val startFromBeginning by prefs.startFromBeginning.collectAsStateWithLifecycle()
    val customRuleCount = playbackRules.rules.collectAsStateWithLifecycle().value.size
    val backgroundPlay by prefs.backgroundPlay.collectAsStateWithLifecycle()
    val sponsorBlock by prefs.sponsorBlockEnabled.collectAsStateWithLifecycle()
    val libassSubtitles by prefs.libassSubtitles.collectAsStateWithLifecycle()
    val edgeGestures by prefs.edgeGestures.collectAsStateWithLifecycle()
    val edgeLandscapeOnly by prefs.edgeLandscapeOnly.collectAsStateWithLifecycle()
    val preferSw by prefs.preferSoftwareDecoder.collectAsStateWithLifecycle()
    val showHidden by prefs.showHiddenFiles.collectAsStateWithLifecycle()
    val respectNomedia by prefs.respectNomedia.collectAsStateWithLifecycle()
    val rootFolders by prefs.rootFolders.collectAsStateWithLifecycle()
    var showStorageInsights by remember { mutableStateOf(false) }

    var repoDraft by remember(repoSlug) { mutableStateOf(repoSlug) }
    var checking by remember { mutableStateOf(false) }
    var releaseInfo by remember { mutableStateOf<GitHubReleaseInfo?>(null) }
    var builds by remember { mutableStateOf<List<GitHubRunInfo>>(emptyList()) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableFloatStateOf(-1f) }

    fun refreshGitHub() {
        scope.launch {
            checking = true; statusText = null; prefs.setGithubRepo(repoDraft)
            val targetRepo = repoDraft.trim().ifBlank { "ExZyO/LocalReel" }
            UpdateManager.fetchLatestRelease(targetRepo).onSuccess { releaseInfo = it }.onFailure { statusText = "Release check: ${it.message}" }
            UpdateManager.fetchRecentBuilds(targetRepo).onSuccess { builds = it }.onFailure { if (statusText == null) statusText = "Build check: ${it.message}" }
            checking = false
        }
    }

    LaunchedEffect(Unit) { refreshGitHub() }

    Column(
        modifier = modifier.fillMaxSize().background(ReelColors.Background).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp).padding(bottom = 148.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings & GitHub Updater", color = ReelColors.TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text("Installed version: v$installedVersion", color = ReelColors.TextSecondary, fontSize = 13.sp)

        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("In-App GitHub Updater", color = ReelColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(value = repoDraft, onValueChange = { repoDraft = it }, singleLine = true, label = { Text("GitHub Repo (owner/repo)") }, modifier = Modifier.fillMaxWidth())
            Button(onClick = { refreshGitHub() }, enabled = !checking, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated)) {
                Icon(Icons.Rounded.Refresh, null, tint = ReelColors.TextPrimary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(if (checking) "Checking…" else "Check Status & Updates", color = ReelColors.TextPrimary)
            }

            if (checking) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ReelColors.Accent)
            statusText?.let { Text(it, color = ReelColors.Danger, fontSize = 12.sp) }

            releaseInfo?.let { rel ->
                val cmp = UpdateManager.compareVersions(rel.tagName, installedVersion)
                val hasUpdate = cmp > 0
                val isSameVersion = cmp == 0
                HorizontalDivider(color = ReelColors.PlaceholderWave)
                Text(
                    text = when {
                        hasUpdate -> "Update Available: ${rel.tagName}"
                        isSameVersion -> "Up to date (${rel.tagName})"
                        else -> "Latest Release: ${rel.tagName} (Installed v$installedVersion is newer)"
                    },
                    color = if (hasUpdate) ReelColors.AccentGreen else ReelColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp
                )
                if (rel.body.isNotBlank()) ChangelogView(rawMarkdown = rel.body, maxHeight = 200.dp)
                if (downloadProgress >= 0f) {
                    LinearProgressIndicator(progress = { downloadProgress }, modifier = Modifier.fillMaxWidth(), color = ReelColors.AccentGreen)
                    Text("Downloading APK… ${(downloadProgress * 100).toInt()}%", color = ReelColors.TextSecondary, fontSize = 12.sp)
                } else if (rel.apkUrl != null) {
                    val btnBg = if (hasUpdate) ReelColors.Accent else ReelColors.SurfaceElevated
                    val btnFg = if (hasUpdate) ReelColors.Background else ReelColors.TextPrimary
                    Button(
                        onClick = {
                            scope.launch {
                                downloadProgress = 0f
                                val res = UpdateManager.downloadAndInstallApk(context, rel.apkUrl, rel.apkName ?: "LocalReel.apk") { downloadProgress = it }
                                downloadProgress = -1f
                                res.onFailure { statusText = "Install error: ${it.message}" }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = btnBg)
                    ) {
                        Icon(Icons.Rounded.CloudDownload, null, tint = btnFg, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        val sizeStr = if (rel.apkSizeBytes > 0L) " (${Formatters.formatSize(rel.apkSizeBytes)})" else ""
                        val actionLabel = if (isSameVersion) "Reinstall ${rel.tagName}$sizeStr" else "Download ${rel.tagName}$sizeStr"
                        Text(actionLabel, color = btnFg, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (builds.isNotEmpty()) {
                HorizontalDivider(color = ReelColors.PlaceholderWave)
                Text("Recent GitHub Actions Builds", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                builds.forEach { run ->
                    val (icon, tint) = when {
                        run.status != "completed" -> Icons.Rounded.HourglassTop to ReelColors.AccentAmber
                        run.conclusion == "success" -> Icons.Rounded.CheckCircle to ReelColors.AccentGreen
                        else -> Icons.Rounded.Error to ReelColors.Danger
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(run.title, color = ReelColors.TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${run.conclusion ?: run.status} • ${run.updatedAt}", color = ReelColors.TextSecondary, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Playback & Library Defaults", color = ReelColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            SettingSwitch("Always Start Videos from Beginning", "Start videos at 0:00 instead of resuming. Override per video, folder, playlist, or selected items.", startFromBeginning, prefs::setStartFromBeginning)
            if (customRuleCount > 0) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("$customRuleCount custom Start/End/Resume rule(s) active", color = ReelColors.Accent, fontSize = 12.sp)
                    Button(
                        onClick = { scope.launch { playbackRules.clearAll(); onNotify("Cleared all custom playback rules") } },
                        colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated)
                    ) { Text("Clear Rules", color = ReelColors.Danger, fontSize = 12.sp) }
                }
            }
            SettingSwitch("Background Play Default", "Keep audio playing when closing app or turning off screen.", backgroundPlay, prefs::setBackgroundPlay)
            SettingSwitch("SponsorBlock Auto-Skip", "Skip sponsors, intros & self-promo on YouTube streams.", sponsorBlock, prefs::setSponsorBlockEnabled)
            SettingSwitch("Styled ASS/SSA Subtitles (libass)", "Render anime fonts, positioning & karaoke effects natively.", libassSubtitles, prefs::setLibassSubtitles)
            SettingSwitch("Edge Brightness & Volume Swipes", "Drag outer bezel edges for brightness (left) and volume/boost (right).", edgeGestures, prefs::setEdgeGestures)
            if (edgeGestures) {
                SettingSwitch("Landscape-Only Edge Swipes", "Disable edge brightness/volume in portrait so vertical scrolling is completely uninterrupted.", edgeLandscapeOnly, prefs::setEdgeLandscapeOnly)
            }
            SettingSwitch("Prefer Software Decoder (SW)", "Use NextLib FFmpeg software decoder before hardware MediaCodec.", preferSw, prefs::setPreferSoftwareDecoder)
            SettingSwitch("Show Hidden Files & Folders", "Include dot-prefixed folders when scanning.", showHidden) { prefs.setShowHiddenFiles(it); onRescan() }
            SettingSwitch("Recognize .nomedia", "Skip folders containing a .nomedia marker file.", respectNomedia) { prefs.setRespectNomedia(it); onRescan() }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onManageFolders, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated)) { Text("Manage Folders", color = ReelColors.TextPrimary) }
                Button(onClick = onRescan, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated)) { Text("Rescan Now", color = ReelColors.Accent) }
            }
            Button(onClick = { showStorageInsights = true }, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated), modifier = Modifier.fillMaxWidth()) { Text("Storage Stats & Duplicate Finder", color = ReelColors.Accent, fontWeight = FontWeight.SemiBold) }
        }

        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Poweramp & LocalReel Backup / EQ Import", color = ReelColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("Import Poweramp Parametric/Graphic EQ (.json), Poweramp Backups (.poweramp-backup for ratings, bookmarks & play history), or LocalReel backups.", color = ReelColors.TextSecondary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onImportPoweramp, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent)) {
                    Text("Import File", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = {
                        scope.launch {
                            val app = context.applicationContext as com.localreel.app.LocalReelApp
                            val fullJson = com.localreel.app.core.util.FullBackupManager.exportFullBackupJson(prefs, app.database.videoDao(), app.database.bookmarkDao(), app.database.playbackRuleDao(), app.database.playlistDao())
                            com.localreel.app.core.util.PowerampImporter.saveTextToDownloads(context, "LocalReel-full-backup.json", fullJson)
                                .onSuccess { onNotify("Saved Downloads/LocalReel/${it.name}") }
                                .onFailure { onNotify(it.message ?: "Export failed") }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated)
                ) { Text("Export Backup", color = ReelColors.TextPrimary) }
            }
        }
    }
    if (showStorageInsights) {
        com.localreel.app.feature.browser.StorageInsightsSheet(rootFolders = rootFolders, showHidden = showHidden, respectNomedia = respectNomedia, onTrashPaths = onTrashFiles, onDismiss = { showStorageInsights = false })
    }

}

@Composable
private fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = ReelColors.TextSecondary, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
