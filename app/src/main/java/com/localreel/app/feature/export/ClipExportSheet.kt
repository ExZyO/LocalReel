package com.localreel.app.feature.export

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import com.localreel.app.core.ui.ReelSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.feature.player.ReelScrubberBar
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipExportSheet(
    video: VideoItem,
    currentPosMs: Long,
    durationMs: Long,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val safeDur = durationMs.coerceAtLeast(1_000L)
    val exportSupported = MediaExportEngine.isLocalExportSupported(video.path)

    var startMs by remember(video.path, safeDur) { mutableLongStateOf(currentPosMs.coerceIn(0L, (safeDur - 1_000L).coerceAtLeast(0L))) }
    var endMs by remember(video.path, safeDur) { mutableLongStateOf((currentPosMs + 6_000L).coerceIn((startMs + 500L).coerceAtMost(safeDur), safeDur)) }
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var exportedFile by remember { mutableStateOf<File?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    ReelSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface, dismissible = busyLabel == null) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Clip Trimmer, Screenshot & GIF", color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            val clipLenLabel = String.format(java.util.Locale.US, "%.1fs", ((endMs - startMs).coerceAtLeast(0L) / 1000.0))
            Text("Selected clip: ${Formatters.formatDuration(startMs).ifEmpty { "0:00" }} → ${Formatters.formatDuration(endMs).ifEmpty { "0:00" }} ($clipLenLabel)", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (!exportSupported) {
                Text("Clip trimming and GIF export require a local unencrypted video file.", color = ReelColors.TextSecondary, fontSize = 12.5.sp)
            }

            Text("Start Point", color = ReelColors.TextSecondary, fontSize = 12.sp)
            ReelScrubberBar(
                fraction = (startMs.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f),
                isDragging = true,
                onScrubStart = { f -> startMs = (f * safeDur).toLong().coerceAtMost((endMs - 500L).coerceAtLeast(0L)) },
                onScrubMove = { f -> startMs = (f * safeDur).toLong().coerceAtMost((endMs - 500L).coerceAtLeast(0L)) },
                onScrubEnd = {}
            )

            Text("End Point", color = ReelColors.TextSecondary, fontSize = 12.sp)
            ReelScrubberBar(
                fraction = (endMs.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f),
                isDragging = true,
                onScrubStart = { f -> endMs = (f * safeDur).toLong().coerceAtLeast((startMs + 500L).coerceAtMost(safeDur)) },
                onScrubMove = { f -> endMs = (f * safeDur).toLong().coerceAtLeast((startMs + 500L).coerceAtMost(safeDur)) },
                onScrubEnd = {}
            )

            if (busyLabel != null) {
                Text("$busyLabel (${(progress * 100).toInt()}%)", color = ReelColors.AccentGreen, fontSize = 13.sp)
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = ReelColors.AccentGreen)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            scope.launch {
                                busyLabel = "Trimming lossless MP4…"; progress = 0f; errorMsg = null; exportedFile = null
                                MediaExportEngine.trimClipLossless(context, video.path, startMs, endMs) { progress = it }
                                    .onSuccess { exportedFile = it }
                                    .onFailure { errorMsg = it.message }
                                busyLabel = null
                            }
                        },
                        enabled = exportSupported,
                        colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent),
                        modifier = Modifier.weight(1f)
                    ) { Text("Trim MP4", color = ReelColors.Background, fontWeight = FontWeight.SemiBold) }

                    Button(
                        onClick = {
                            scope.launch {
                                busyLabel = "Encoding Animated GIF…"; progress = 0f; errorMsg = null; exportedFile = null
                                MediaExportEngine.exportAnimatedGif(context, video.path, startMs, endMs) { progress = it }
                                    .onSuccess { exportedFile = it }
                                    .onFailure { errorMsg = it.message }
                                busyLabel = null
                            }
                        },
                        enabled = exportSupported,
                        colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated),
                        modifier = Modifier.weight(1f)
                    ) { Text("Export GIF", color = ReelColors.TextPrimary, fontWeight = FontWeight.SemiBold) }
                }

                Button(
                    onClick = {
                        scope.launch {
                            busyLabel = "Saving PNG Frame…"; progress = 0.5f; errorMsg = null; exportedFile = null
                            MediaExportEngine.captureFramePng(context, video.path, currentPosMs)
                                .onSuccess { exportedFile = it }
                                .onFailure { errorMsg = it.message }
                            busyLabel = null
                        }
                    },
                    enabled = exportSupported,
                    colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Grab Full-Res PNG Frame at ${Formatters.formatDuration(currentPosMs).ifEmpty { "0:00" }}", color = ReelColors.Accent) }
            }

            errorMsg?.let { Text("Export error: $it", color = ReelColors.Danger, fontSize = 12.sp) }

            exportedFile?.let { file ->
                Spacer(Modifier.height(4.dp))
                Text("Saved: ${file.name}", color = ReelColors.AccentGreen, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                TextButton(onClick = { StorageAccess.shareFile(context, file.absolutePath) }) {
                    Text("Share Exported File", color = ReelColors.Accent, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
