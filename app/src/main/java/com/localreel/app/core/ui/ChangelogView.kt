package com.localreel.app.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.GitHubReleaseInfo
import com.localreel.app.core.util.Formatters
import com.localreel.app.core.util.UpdateManager
import kotlinx.coroutines.launch

private sealed interface ChangelogLine {
    data class Heading(val text: String) : ChangelogLine
    data class Bullet(val text: String) : ChangelogLine
    data class Body(val text: String) : ChangelogLine
}

@Composable
fun ChangelogView(
    rawMarkdown: String,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 220.dp,
    scrollable: Boolean = true
) {
    val parsed = remember(rawMarkdown) { parseChangelog(rawMarkdown) }
    if (parsed.isEmpty()) return

    Column(
        modifier = if (scrollable) {
            modifier.fillMaxWidth().heightIn(max = maxHeight).verticalScroll(rememberScrollState())
        } else {
            modifier.fillMaxWidth()
        },
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        parsed.forEach { item ->
            when (item) {
                is ChangelogLine.Heading -> {
                    Spacer(Modifier.height(2.dp))
                    Text(item.text, color = ReelColors.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
                is ChangelogLine.Bullet -> {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Text("•", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(7.dp))
                        Text(item.text, color = ReelColors.TextPrimary, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f))
                    }
                }
                is ChangelogLine.Body -> {
                    Text(item.text, color = ReelColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
                }
            }
        }
    }
}

@Composable
fun UpdateAvailableDialog(
    release: GitHubReleaseInfo,
    installedVersion: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableFloatStateOf(-1f) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (progress < 0f) onDismiss() },
        containerColor = ReelColors.SurfaceElevated,
        title = {
            Column {
                Text("Update Available", color = ReelColors.AccentGreen, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("v$installedVersion → ${release.tagName}", color = ReelColors.TextSecondary, fontSize = 12.sp)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ChangelogView(rawMarkdown = release.body, maxHeight = 240.dp)
                if (progress >= 0f) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = ReelColors.AccentGreen)
                    Text("Downloading APK… ${(progress * 100).toInt()}%", color = ReelColors.TextSecondary, fontSize = 12.sp)
                }
                errorMsg?.let { Text(it, color = ReelColors.Danger, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            val url = release.apkUrl
            if (url != null) {
                TextButton(
                    enabled = progress < 0f,
                    onClick = {
                        scope.launch {
                            progress = 0f; errorMsg = null
                            val res = UpdateManager.downloadAndInstallApk(context, url, release.apkName ?: "LocalReel.apk") { progress = it }
                            progress = -1f
                            res.onSuccess { onDismiss() }
                                .onFailure { errorMsg = it.message ?: "Download failed" }
                        }
                    }
                ) {
                    val sz = if (release.apkSizeBytes > 0L) " (${Formatters.formatSize(release.apkSizeBytes)})" else ""
                    Text("Update Now$sz", color = ReelColors.Accent, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(enabled = progress < 0f, onClick = onDismiss) {
                Text("Later", color = ReelColors.TextSecondary)
            }
        }
    )
}

private fun parseChangelog(raw: String): List<ChangelogLine> {
    val result = ArrayList<ChangelogLine>()
    val commitHashRegex = Regex("\\s*\\(`?[0-9a-fA-F]{7,10}`?\\)\\s*$")
    val mdLinkRegex = Regex("\\[([^\\]]+)]\\([^)]+\\)")

    for (rawLine in raw.lines()) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        if (line.startsWith("_Recommended APK", ignoreCase = true)) continue
        if (line.startsWith("**Full Changelog", ignoreCase = true)) continue
        if (line.equals("## What's New", ignoreCase = true) || line.equals("# What's New", ignoreCase = true)) continue

        fun cleanInline(s: String): String = s
            .replace(commitHashRegex, "")
            .replace(mdLinkRegex, "$1")
            .replace("**", "")
            .replace("__", "")
            .replace("`", "")
            .trim()
            .removePrefix("_").removeSuffix("_").trim()

        when {
            line.startsWith("###") || line.startsWith("##") || line.startsWith("#") -> {
                val h = cleanInline(line.trimStart('#').trim())
                if (h.isNotEmpty() && !h.equals("Commits", ignoreCase = true)) result += ChangelogLine.Heading(h)
            }
            line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ") -> {
                val b = cleanInline(line.substring(2))
                if (b.isNotEmpty()) result += ChangelogLine.Bullet(b)
            }
            else -> {
                val t = cleanInline(line)
                if (t.isNotEmpty()) result += ChangelogLine.Body(t)
            }
        }
    }
    return result
}
