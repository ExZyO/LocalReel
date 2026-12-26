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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.path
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

private val GitHubIcon: ImageVector by lazy {
    ImageVector.Builder(name = "GitHub", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            addPathNodes("M12 .5C5.65.5.5 5.65.5 12c0 5.08 3.29 9.39 7.86 10.91.58.11.79-.25.79-.55v-2.15c-3.2.7-3.87-1.36-3.87-1.36-.52-1.33-1.28-1.68-1.28-1.68-1.04-.71.08-.7.08-.7 1.15.08 1.76 1.19 1.76 1.19 1.03 1.76 2.69 1.25 3.35.96.1-.75.4-1.25.72-1.54-2.55-.29-5.23-1.28-5.23-5.68 0-1.26.45-2.28 1.19-3.09-.12-.29-.52-1.46.11-3.05 0 0 .97-.31 3.17 1.18a11 11 0 0 1 5.78 0c2.2-1.49 3.17-1.18 3.17-1.18.63 1.59.23 2.76.11 3.05.74.81 1.19 1.83 1.19 3.09 0 4.41-2.69 5.38-5.25 1.27c.41.36.78 1.06 0 2.14v3.17c0 .31.21.67.8.55A11.51 11.51 0 0 0 23.5 12C23.5 5.65 18.35.5 12 .5z")
        }
    }.build()
}

private object SettingsUpdateCache {
    const val TTL_MS = 5L * 60L * 1000L
    var repo: String = ""
    var fetchedAtMs: Long = 0L
    var release: GitHubReleaseInfo? = null
    var builds: List<GitHubRunInfo> = emptyList()
}

private fun normalizeRepoSlug(raw: String): String {
    val cleaned = raw.trim()
        .removePrefix("https://github.com/")
        .removePrefix("http://github.com/")
        .removePrefix("github.com/")
        .trim('/')
    return cleaned.ifBlank { "ExZyO/LocalReel" }
}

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
    var showLayoutEditor by remember { mutableStateOf(false) }
    var confirmClearRules by remember { mutableStateOf(false) }
    val app = remember(context) { context.applicationContext as com.localreel.app.LocalReelApp }
    val customPrefs = app.playerCustomPrefs
    val layoutConfig by customPrefs.layoutConfig.collectAsStateWithLifecycle()
    val controlStyle by customPrefs.controlStyle.collectAsStateWithLifecycle()
    var exportingBackup by remember { mutableStateOf(false) }

    var repoDraft by remember(repoSlug) { mutableStateOf(repoSlug) }
    var checking by remember { mutableStateOf(false) }
    var releaseInfo by remember { mutableStateOf(SettingsUpdateCache.release) }
    var builds by remember { mutableStateOf(SettingsUpdateCache.builds) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableFloatStateOf(-1f) }

    fun refreshGitHub(force: Boolean = true) {
        scope.launch {
            val targetRepo = normalizeRepoSlug(repoDraft)
            val now = System.currentTimeMillis()
            if (!force && SettingsUpdateCache.repo == targetRepo &&
                SettingsUpdateCache.fetchedAtMs > 0L &&
                now - SettingsUpdateCache.fetchedAtMs < SettingsUpdateCache.TTL_MS
            ) {
                releaseInfo = SettingsUpdateCache.release
                builds = SettingsUpdateCache.builds
                return@launch
            }
            checking = true; statusText = null; prefs.setGithubRepo(targetRepo)
            var relResult: GitHubReleaseInfo? = releaseInfo
            var buildsResult: List<GitHubRunInfo> = builds
            var anySuccess = false
            UpdateManager.fetchLatestRelease(targetRepo)
                .onSuccess { relResult = it; releaseInfo = it; anySuccess = true }
                .onFailure { statusText = "Release check: ${it.message}" }
            UpdateManager.fetchRecentBuilds(targetRepo)
                .onSuccess { buildsResult = it; builds = it; anySuccess = true }
                .onFailure { if (statusText == null) statusText = "Build check: ${it.message}" }
            if (anySuccess) {
                SettingsUpdateCache.repo = targetRepo
                SettingsUpdateCache.fetchedAtMs = System.currentTimeMillis()
                SettingsUpdateCache.release = relResult
                SettingsUpdateCache.builds = buildsResult
            }
            checking = false
        }
    }

    LaunchedEffect(Unit) { refreshGitHub(force = false) }

    androidx.compose.foundation.layout.Box(modifier = modifier.fillMaxSize()) {
    Column(
        modifier = Modifier.fillMaxSize().background(ReelColors.Background).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp).padding(bottom = 148.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings & GitHub Updater", color = ReelColors.TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text("Installed version: v$installedVersion", color = ReelColors.TextSecondary, fontSize = 13.sp)
        Button(onClick = {
            val repo = normalizeRepoSlug(repoDraft)
            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/$repo"))) }
        }, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated), modifier = Modifier.fillMaxWidth()) {
            Icon(GitHubIcon, contentDescription = "GitHub", tint = ReelColors.TextPrimary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(8.dp))
            Text("Open GitHub Repository", color = ReelColors.TextPrimary, fontWeight = FontWeight.SemiBold)
        }

        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                if (rel.body.isNotBlank()) ChangelogView(rawMarkdown = rel.body, scrollable = false)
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

        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Playback & Library Defaults", color = ReelColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            SettingSwitch("Always Start Videos from Beginning", "Start videos at 0:00 instead of resuming. Override per video, folder, playlist, or selected items.", startFromBeginning, prefs::setStartFromBeginning)
            if (customRuleCount > 0) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("$customRuleCount custom Start/End/Resume rule(s) active", color = ReelColors.Accent, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(end = 8.dp))
                    Button(
                        onClick = { confirmClearRules = true },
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

        SettingsPlayerSection(customPrefs = customPrefs, onOpenLayoutEditor = { showLayoutEditor = true }, onNotify = onNotify)

        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Poweramp & LocalReel Backup / EQ Import", color = ReelColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("Import Poweramp Parametric/Graphic EQ (.json), Poweramp Backups (.poweramp-backup for ratings, bookmarks & play history), or LocalReel backups.", color = ReelColors.TextSecondary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onImportPoweramp, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent)) {
                    Text("Import File", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    enabled = !exportingBackup,
                    onClick = {
                        scope.launch {
                            exportingBackup = true
                            try {
                                val app = context.applicationContext as com.localreel.app.LocalReelApp
                                val res = runCatching {
                                    val fullJson = com.localreel.app.core.util.FullBackupManager.exportFullBackupJson(prefs, app.database.videoDao(), app.database.bookmarkDao(), app.database.playbackRuleDao(), app.database.playlistDao())
                                    com.localreel.app.core.util.PowerampImporter.saveTextToDownloads(context, "LocalReel-full-backup.json", fullJson).getOrThrow()
                                }
                                res.onSuccess { onNotify("Saved Downloads/LocalReel/${it.name}") }
                                    .onFailure { onNotify(it.message ?: "Export failed") }
                            } finally {
                                exportingBackup = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated)
                ) { Text(if (exportingBackup) "Exporting…" else "Export Backup", color = ReelColors.TextPrimary) }
            }
        }
    }
    if (showStorageInsights) {
        com.localreel.app.feature.browser.StorageInsightsSheet(rootFolders = rootFolders, showHidden = showHidden, respectNomedia = respectNomedia, onTrashPaths = onTrashFiles, onDismiss = { showStorageInsights = false })
    }
    if (showLayoutEditor) {
        com.localreel.app.feature.player.PlayerLayoutEditor(
            layoutConfig = layoutConfig,
            controlStyle = controlStyle,
            initialLandscape = false,
            onLayoutChange = customPrefs::setLayoutConfig,
            onStyleChange = customPrefs::setControlStyle,
            onResetAll = { customPrefs.resetLayoutConfig(); customPrefs.resetControlStyle() },
            onNotify = onNotify,
            onDone = { showLayoutEditor = false }
        )
    }
    }
    if (confirmClearRules) {
        AlertDialog(
            onDismissRequest = { confirmClearRules = false },
            containerColor = ReelColors.SurfaceElevated,
            title = { Text("Clear all playback rules?", color = ReelColors.TextPrimary) },
            text = { Text("Remove all $customRuleCount custom Start/End and Resume rules across videos, folders, and playlists?", color = ReelColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearRules = false
                    scope.launch { playbackRules.clearAll(); onNotify("Cleared all custom playback rules") }
                }) { Text("Clear All", color = ReelColors.Danger, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { confirmClearRules = false }) { Text("Cancel", color = ReelColors.TextSecondary) } }
        )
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
