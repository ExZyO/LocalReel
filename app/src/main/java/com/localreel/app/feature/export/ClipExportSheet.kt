package com.localreel.app.feature.export

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.ImeAction
import com.localreel.app.core.ui.formatTimeInput
import com.localreel.app.core.ui.parseTimeInputMs
import kotlinx.coroutines.delay
import com.localreel.app.core.ui.ReelSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
    onDismiss: () -> Unit,
    onPreviewFrom: (Long) -> Unit = {},
    // restorePlayback=true only when the sheet is going away, so the player
    // returns to whatever play/pause state it had before the preview.
    onPausePreview: (Boolean) -> Unit = {},
    canPreview: Boolean = true,
    isMuted: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val safeDur = durationMs.coerceAtLeast(1_000L)
    val exportSupported = MediaExportEngine.isLocalExportSupported(video.path)

    var startMs by remember(video.path, safeDur) { mutableLongStateOf(currentPosMs.coerceIn(0L, (safeDur - 1_000L).coerceAtLeast(0L))) }
    var endMs by remember(video.path, safeDur) { mutableLongStateOf((currentPosMs + 6_000L).coerceIn((startMs + 500L).coerceAtMost(safeDur), safeDur)) }
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var exportedFile by remember { mutableStateOf<File?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var startText by remember(video.path, safeDur) { mutableStateOf(formatTimeInput(startMs)) }
    var endText by remember(video.path, safeDur) { mutableStateOf(formatTimeInput(endMs)) }
    var editingStart by remember { mutableStateOf(false) }
    var editingEnd by remember { mutableStateOf(false) }
    var typedError by remember { mutableStateOf<String?>(null) }
    var typedErrorField by remember { mutableStateOf<String?>(null) }
    // Non-null while a preview is playing. The token distinguishes a fresh
    // preview from the previous one so stale position ticks / timeouts from
    // an earlier preview can never stop the new one.
    var previewWindow by remember { mutableStateOf<ClipPreviewWindow?>(null) }
    var previewToken by remember { mutableIntStateOf(0) }
    // True once the position ticker has reported a position inside the
    // preview window, proving the seek landed. Until then, a stale pre-seek
    // position past the end point must not auto-stop the preview.
    var previewSeekLanded by remember { mutableStateOf(false) }

    fun stopPreview(restorePlayback: Boolean = false) {
        if (previewWindow != null) { previewWindow = null; previewSeekLanded = false; onPausePreview(restorePlayback) }
    }
    fun clearFocusAndKeyboard() {
        editingStart = false; editingEnd = false
        focusManager.clearFocus(); keyboard?.hide()
    }
    // Keep typed fields in sync with the sliders unless the user is typing in them.
    LaunchedEffect(startMs) { if (!editingStart) startText = formatTimeInput(startMs) }
    LaunchedEffect(endMs) { if (!editingEnd) endText = formatTimeInput(endMs) }
    // Auto-pause preview at the end point (position ticker), but only after
    // the seek has been observed inside the window.
    LaunchedEffect(currentPosMs, previewWindow) {
        val window = previewWindow ?: return@LaunchedEffect
        if (currentPosMs < window.untilMs - 200L) previewSeekLanded = true
        else if (previewSeekLanded && currentPosMs >= window.untilMs - 150L) stopPreview()
    }
    // Generous timeout fallback in case position updates stall (slow speeds
    // included). Measured from the window itself, never the pre-seek position.
    LaunchedEffect(previewWindow) {
        val window = previewWindow ?: return@LaunchedEffect
        delay(clipPreviewTimeoutMs(window))
        if (previewWindow?.token == window.token) stopPreview()
    }
    // Casting starting mid-preview (or preview becoming unavailable) stops it.
    LaunchedEffect(canPreview) { if (!canPreview) stopPreview() }
    val latestPreviewWindow by rememberUpdatedState(previewWindow)
    val latestOnPausePreview by rememberUpdatedState(onPausePreview)
    DisposableEffect(Unit) {
        onDispose { if (latestPreviewWindow != null) latestOnPausePreview(true) }
    }

    // Returns true when both typed values are valid and applied. With
    // validateOrder=false (focus moving Start -> End) an end that is not yet
    // after the new start is not an error yet and nothing is applied, so the
    // user can finish typing the end time without a red flash.
    fun applyTypedTimes(validateOrder: Boolean = true): Boolean {
        val parsedStart = parseTimeInputMs(startText)
        val parsedEnd = parseTimeInputMs(endText)
        val error = typedClipRangeError(parsedStart, parsedEnd, safeDur, validateOrder)
        typedError = error
        typedErrorField = when {
            error == null -> null
            parsedStart == null || parsedStart < 0L || parsedStart > safeDur -> "start"
            else -> "end"
        }
        if (error != null || parsedStart == null || parsedEnd == null) return false
        if (!validateOrder && parsedEnd < parsedStart + 500L) return false
        stopPreview()
        startMs = parsedStart; endMs = parsedEnd
        startText = formatTimeInput(parsedStart); endText = formatTimeInput(parsedEnd)
        return true
    }
    // Applies typed times first, then previews from the (possibly just-typed)
    // start, or from 5s before the end, auto-pausing at the end point.
    fun previewFrom(endPreview: Boolean) {
        if (!canPreview) return
        if (!applyTypedTimes()) return
        clearFocusAndKeyboard()
        val fromMs = (if (endPreview) clipPreviewEndFromMs(startMs, endMs) else startMs).coerceIn(startMs, endMs)
        previewSeekLanded = false
        previewToken += 1
        previewWindow = ClipPreviewWindow(fromMs = fromMs, untilMs = endMs, token = previewToken)
        onPreviewFrom(fromMs)
    }

    ReelSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface, dismissible = busyLabel == null) {
        Column(
            modifier = Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Clip Trimmer, Screenshot & GIF", color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            val clipLenLabel = String.format(java.util.Locale.US, "%.1fs", ((endMs - startMs).coerceAtLeast(0L) / 1000.0))
            Text("Selected clip: ${Formatters.formatDuration(startMs).ifEmpty { "0:00" }} → ${Formatters.formatDuration(endMs).ifEmpty { "0:00" }} ($clipLenLabel)", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (!exportSupported) {
                Text("Clip trimming and GIF export require a local unencrypted video file.", color = ReelColors.TextSecondary, fontSize = 12.5.sp)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = startText,
                    onValueChange = { startText = it; typedError = null; typedErrorField = null },
                    singleLine = true,
                    label = { Text("Start time") },
                    placeholder = { Text("0:00") },
                    isError = typedErrorField == "start",
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.weight(1f).onFocusChanged { f ->
                        if (f.isFocused) editingStart = true
                        else if (editingStart) { editingStart = false; applyTypedTimes(validateOrder = false) }
                    }
                )
                OutlinedTextField(
                    value = endText,
                    onValueChange = { endText = it; typedError = null; typedErrorField = null },
                    singleLine = true,
                    label = { Text("End time") },
                    placeholder = { Text("0:06") },
                    isError = typedErrorField == "end",
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (applyTypedTimes()) clearFocusAndKeyboard() }),
                    modifier = Modifier.weight(1f).onFocusChanged { f ->
                        if (f.isFocused) editingEnd = true
                        else if (editingEnd) { editingEnd = false; applyTypedTimes(validateOrder = false) }
                    }
                )
            }
            Text("Type h:mm:ss, mm:ss or seconds, then Done. Preview plays the audio and stops at the end time.", color = ReelColors.TextSecondary, fontSize = 11.5.sp)
            typedError?.let { Text(it, color = ReelColors.Danger, fontSize = 12.sp) }
            if (!canPreview) {
                Text("Preview unavailable while casting.", color = ReelColors.TextSecondary, fontSize = 11.5.sp)
            } else if (isMuted) {
                Text("Player is muted — preview will play with sound.", color = ReelColors.TextSecondary, fontSize = 11.5.sp)
            }
            val previewEnabled = busyLabel == null && canPreview
            val previewContentColor = if (previewEnabled) ReelColors.Accent else ReelColors.TextSecondary
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { if (previewWindow != null) stopPreview() else previewFrom(endPreview = false) },
                    enabled = previewEnabled,
                    colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(if (previewWindow != null) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, contentDescription = null, tint = previewContentColor)
                    Spacer(Modifier.width(6.dp))
                    Text(if (previewWindow != null) "Stop" else "Start", color = previewContentColor, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = { if (previewWindow != null) stopPreview() else previewFrom(endPreview = true) },
                    enabled = previewEnabled,
                    colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(if (previewWindow != null) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, contentDescription = null, tint = previewContentColor)
                    Spacer(Modifier.width(6.dp))
                    Text(if (previewWindow != null) "Stop" else "Last 5s", color = previewContentColor, fontWeight = FontWeight.SemiBold)
                }
            }

            Text("Start Point", color = ReelColors.TextSecondary, fontSize = 12.sp)
            ReelScrubberBar(
                fraction = (startMs.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f),
                isDragging = true,
                onScrubStart = { f ->
                    stopPreview(); clearFocusAndKeyboard(); typedError = null; typedErrorField = null
                    val next = (f * safeDur).toLong().coerceAtMost((endMs - 500L).coerceAtLeast(0L))
                    startMs = next; startText = formatTimeInput(next); endText = formatTimeInput(endMs)
                },
                onScrubMove = { f -> startMs = (f * safeDur).toLong().coerceAtMost((endMs - 500L).coerceAtLeast(0L)) },
                onScrubEnd = {}
            )

            Text("End Point", color = ReelColors.TextSecondary, fontSize = 12.sp)
            ReelScrubberBar(
                fraction = (endMs.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f),
                isDragging = true,
                onScrubStart = { f ->
                    stopPreview(); clearFocusAndKeyboard(); typedError = null; typedErrorField = null
                    val next = (f * safeDur).toLong().coerceAtLeast((startMs + 500L).coerceAtMost(safeDur))
                    endMs = next; startText = formatTimeInput(startMs); endText = formatTimeInput(next)
                },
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
                            if (applyTypedTimes()) {
                                clearFocusAndKeyboard()
                                val exportStartMs = startMs; val exportEndMs = endMs
                                scope.launch {
                                    stopPreview(); busyLabel = "Trimming lossless MP4…"; progress = 0f; errorMsg = null; exportedFile = null
                                    MediaExportEngine.trimClipLossless(context, video.path, exportStartMs, exportEndMs) { progress = it }
                                        .onSuccess { exportedFile = it }
                                        .onFailure { errorMsg = it.message }
                                    busyLabel = null
                                }
                            }
                        },
                        enabled = exportSupported,
                        colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent),
                        modifier = Modifier.weight(1f)
                    ) { Text("Trim MP4", color = ReelColors.Background, fontWeight = FontWeight.SemiBold) }

                    Button(
                        onClick = {
                            if (applyTypedTimes()) {
                                clearFocusAndKeyboard()
                                val exportStartMs = startMs; val exportEndMs = endMs
                                scope.launch {
                                    stopPreview(); busyLabel = "Encoding Animated GIF…"; progress = 0f; errorMsg = null; exportedFile = null
                                    MediaExportEngine.exportAnimatedGif(context, video.path, exportStartMs, exportEndMs) { progress = it }
                                        .onSuccess { exportedFile = it }
                                        .onFailure { errorMsg = it.message }
                                    busyLabel = null
                                }
                            }
                        },
                        enabled = exportSupported,
                        colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated),
                        modifier = Modifier.weight(1f)
                    ) { Text("Export GIF", color = ReelColors.TextPrimary, fontWeight = FontWeight.SemiBold) }
                }

                Button(
                    onClick = {
                        clearFocusAndKeyboard()
                        scope.launch {
                            stopPreview(); busyLabel = "Saving PNG Frame…"; progress = 0.5f; errorMsg = null; exportedFile = null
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


/** One preview playback window; [token] makes each preview distinguishable. */
data class ClipPreviewWindow(val fromMs: Long, val untilMs: Long, val token: Int)

/** Fallback auto-stop delay for a preview, from the window length itself. */
fun clipPreviewTimeoutMs(window: ClipPreviewWindow): Long =
    ((window.untilMs - window.fromMs).coerceAtLeast(0L) * 4L) + 5_000L

/** Where "Preview End" starts: the last 5 seconds of the selection (or its start). */
fun clipPreviewEndFromMs(startMs: Long, endMs: Long): Long =
    (endMs - 5_000L).coerceAtLeast(startMs)

/** Validates typed start/end against each other and the media duration. Null = OK. */
fun typedClipRangeError(startMs: Long?, endMs: Long?, durationMs: Long, validateOrder: Boolean = true): String? = when {
    startMs == null -> "Invalid start time (use h:mm:ss, mm:ss or seconds)"
    endMs == null -> "Invalid end time (use h:mm:ss, mm:ss or seconds)"
    startMs < 0L -> "Start time cannot be negative"
    endMs < 0L -> "End time cannot be negative"
    startMs > durationMs -> "Start time is past the end of the media"
    endMs > durationMs -> "End time is past the end of the media"
    validateOrder && endMs < startMs + 500L -> "End time must be at least 0.5s after the start time"
    else -> null
}
