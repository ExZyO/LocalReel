package com.localreel.app.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.util.Formatters
import com.localreel.app.data.db.PlaybackRuleEntity
import java.util.Locale

data class PlaybackRuleTarget(
    val title: String,
    val scopeLabel: String,
    val targetKey: String?,
    val targetType: String,
    val batchVideoPaths: List<String> = emptyList(),
    val existing: PlaybackRuleEntity? = null,
    val currentPositionMs: Long? = null
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaybackRuleDialog(
    target: PlaybackRuleTarget,
    onDismiss: () -> Unit,
    onSave: (startFromBeginning: Int, clipStartMs: Long?, clipEndMs: Long?) -> Unit
) {
    val init = target.existing
    var startMode by remember(target) { mutableIntStateOf(init?.startFromBeginning ?: PlaybackRuleEntity.INHERIT) }
    var startText by remember(target) { mutableStateOf(init?.clipStartMs?.takeIf { it >= 0L }?.let(::formatTimeInput) ?: "") }
    var endText by remember(target) { mutableStateOf(init?.clipEndMs?.takeIf { it > 0L }?.let(::formatTimeInput) ?: "") }
    var errorMsg by remember(target) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ReelColors.SurfaceElevated,
        title = {
            Column {
                Text("Start / End & Resume Rule", color = ReelColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("${target.scopeLabel}: ${target.title}", color = ReelColors.Accent, fontSize = 12.sp)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Resume Behavior", color = ReelColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    FlatToggleChip("Inherit", startMode == PlaybackRuleEntity.INHERIT) { startMode = PlaybackRuleEntity.INHERIT }
                    FlatToggleChip("Beginning", startMode == PlaybackRuleEntity.FROM_BEGINNING) { startMode = PlaybackRuleEntity.FROM_BEGINNING }
                    FlatToggleChip("Resume", startMode == PlaybackRuleEntity.RESUME) { startMode = PlaybackRuleEntity.RESUME }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = startText,
                        onValueChange = { startText = it; errorMsg = null },
                        singleLine = true,
                        label = { Text("Start at X (e.g. 0:15)") },
                        placeholder = { Text("0:00 (default)") },
                        modifier = Modifier.weight(1f)
                    )
                    if (target.currentPositionMs != null) {
                        TextButton(onClick = { startText = formatTimeInput(target.currentPositionMs); errorMsg = null }) {
                            Text("Now", color = ReelColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = endText,
                        onValueChange = { endText = it; errorMsg = null },
                        singleLine = true,
                        label = { Text("End at Y (e.g. 1:45)") },
                        placeholder = { Text("Full length") },
                        modifier = Modifier.weight(1f)
                    )
                    if (target.currentPositionMs != null) {
                        TextButton(onClick = { endText = formatTimeInput(target.currentPositionMs); errorMsg = null }) {
                            Text("Now", color = ReelColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Text(
                    text = "Accepts seconds (15), mm:ss (1:30), or hh:mm:ss. Leave blank for no limit. Precedence: Video > Folder > Playlist > Global.",
                    color = ReelColors.TextSecondary,
                    fontSize = 11.sp
                )
                errorMsg?.let { Text(it, color = ReelColors.Danger, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onSave(PlaybackRuleEntity.INHERIT, null, null) }) {
                    Text("Clear", color = ReelColors.Danger)
                }
                TextButton(
                    onClick = {
                        val sTrim = startText.trim()
                        val eTrim = endText.trim()
                        val parsedStart = if (sTrim.isEmpty()) null else parseTimeInputMs(sTrim)
                        val parsedEnd = if (eTrim.isEmpty()) null else parseTimeInputMs(eTrim)
                        when {
                            sTrim.isNotEmpty() && parsedStart == null -> errorMsg = "Invalid Start time format (use mm:ss or seconds)"
                            eTrim.isNotEmpty() && parsedEnd == null -> errorMsg = "Invalid End time format (use mm:ss or seconds)"
                            parsedEnd != null && parsedEnd <= (parsedStart ?: 0L) + 300L -> errorMsg = "End time must be after Start time"
                            else -> onSave(startMode, parsedStart, parsedEnd)
                        }
                    }
                ) { Text("Save", color = ReelColors.Accent, fontWeight = FontWeight.Bold) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = ReelColors.TextSecondary) }
        }
    )
}

fun formatTimeInput(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

fun parseTimeInputMs(raw: String): Long? {
    val clean = raw.trim()
    if (clean.isEmpty()) return null
    val parts = clean.split(":")
    val maxSeconds = 30.0 * 86_400.0
    return when (parts.size) {
        1 -> parts[0].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 && it <= maxSeconds }?.let { (it * 1000.0).toLong() }
        2 -> {
            val m = parts[0].toLongOrNull()?.takeIf { it in 0L..100_000L } ?: return null
            val s = parts[1].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 && it < 60.0 } ?: return null
            ((m * 60.0 + s) * 1000.0).toLong()
        }
        3 -> {
            val h = parts[0].toLongOrNull()?.takeIf { it in 0L..10_000L } ?: return null
            val m = parts[1].toLongOrNull()?.takeIf { it in 0L..59L } ?: return null
            val s = parts[2].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 && it < 60.0 } ?: return null
            ((h * 3600.0 + m * 60.0 + s) * 1000.0).toLong()
        }
        else -> null
    }
}

fun formatRuleSummary(startMs: Long?, endMs: Long?): String? {
    if (startMs == null && endMs == null) return null
    val s = startMs?.let { Formatters.formatDuration(it).ifEmpty { "0:00" } } ?: "0:00"
    val e = endMs?.let { Formatters.formatDuration(it) } ?: "End"
    return "$s–$e"
}
