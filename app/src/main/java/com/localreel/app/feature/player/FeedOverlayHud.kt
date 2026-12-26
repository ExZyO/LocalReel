package com.localreel.app.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.ScreenLockRotation
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.AspectMode
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters
import java.util.Locale

private val TopHudGradient = Brush.verticalGradient(listOf(Color(0x66000000), Color.Transparent))
private val BottomHudGradient = Brush.verticalGradient(listOf(Color.Transparent, Color(0xDC000000)))
private val HudChipShape = RoundedCornerShape(6.dp)
private val QuickChipTextStyle = androidx.compose.ui.text.TextStyle(
    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
)

@Composable
fun FeedOverlayHud(
    video: VideoItem, index: Int, totalCount: Int, sortOption: SortOption,
    isPaused: Boolean, playbackSpeed: Float, isMuted: Boolean, loopEnabled: Boolean,
    aspectMode: AspectMode, backgroundPlay: Boolean, mirrored: Boolean, nightMode: Boolean,
    skipSilence: Boolean, preferSw: Boolean, orientationLocked: Boolean, fromVault: Boolean,
    abLabel: String?, ruleRangeLabel: String?, sleepMinutesLeft: Int?, currentChapterTitle: String?,
    chapterCount: Int, chapterFractions: List<Float>, waveformBars: FloatArray?,
    positionMs: Long, durationMs: Long, isScrubbing: Boolean,
    onBack: () -> Unit, onHeaderDragExitProgress: (Float) -> Unit, onHeaderDragExitEnd: (Boolean) -> Unit, onOpenSort: () -> Unit, onEnterPip: () -> Unit,
    onToggleBackgroundPlay: () -> Unit, onOpenSpeed: () -> Unit, onOpenEq: () -> Unit,
    onToggleLoop: () -> Unit, onToggleMute: () -> Unit, onToggleNightMode: () -> Unit,
    onToggleSkipSilence: () -> Unit, onToggleMirror: () -> Unit, onCycleAbRepeat: () -> Unit,
    onOpenSleepTimer: () -> Unit, onOpenBookmarks: () -> Unit, onOpenChapters: () -> Unit,
    onOpenTrimExport: () -> Unit, onScreenshot: () -> Unit, onToggleDecoder: () -> Unit,
    onHideUi: () -> Unit, onLockTouch: () -> Unit, onRotateScreen: () -> Unit,
    onToggleLockRotation: () -> Unit, onCycleAspect: () -> Unit, onTogglePlayPause: () -> Unit,
    onStepFrame: (Int) -> Unit, onPrevNext: (Int) -> Unit, onLockInVault: () -> Unit,
    onRename: () -> Unit, onDelete: () -> Unit, onOpenRule: () -> Unit, onAddToPlaylist: () -> Unit, onOpenTracks: () -> Unit,
    onRateVideo: (Int) -> Unit, onOpenInfo: () -> Unit, onShare: () -> Unit,
    onOpenLyrics: () -> Unit = {}, onToggleStatsHud: () -> Unit = {}, onToggleFrameTools: () -> Unit = {}, onCaptureScreenshot: () -> Unit = {},
    onScrubStart: (Float) -> Unit, onScrubMove: (Float) -> Unit, onScrubFineModeChanged: (Boolean) -> Unit, onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier,
    castButton: @Composable () -> Unit = {},
    showStatsHud: Boolean = false,
    showFrameTools: Boolean = false
) {
    var menuOpen by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isLandscape = maxWidth > maxHeight

        val latestDragProgress by rememberUpdatedState(onHeaderDragExitProgress); val latestDragEnd by rememberUpdatedState(onHeaderDragExitEnd)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(TopHudGradient)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.displayCutout)
                .pointerInput(Unit) {
                    var dragY = 0f
                    var dragEngaged = false
                    detectVerticalDragGestures(
                        onDragStart = { dragY = 0f; dragEngaged = false },
                        onVerticalDrag = { change, amount ->
                            val nextY = (dragY + amount).coerceAtLeast(0f)
                            if (dragEngaged || nextY > 0f) {
                                dragEngaged = true
                                change.consume()
                                dragY = nextY
                                latestDragProgress((dragY / 320f).coerceIn(0f, 1f))
                            }
                        },
                        onDragEnd = {
                            if (dragEngaged) latestDragEnd(dragY > 130f)
                            dragY = 0f; dragEngaged = false
                        },
                        onDragCancel = {
                            if (dragEngaged) latestDragEnd(false)
                            dragY = 0f; dragEngaged = false
                        }
                    )
                }
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White) }
                Column(modifier = Modifier.weight(1f).clip(RoundedCornerShape(4.dp)).clickable(enabled = !fromVault, onClick = onRename).padding(horizontal = 4.dp, vertical = 2.dp)) {
                    Text(video.displayName, color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val chPart = currentChapterTitle?.let { " • $it" }.orEmpty()
                    val rulePart = ruleRangeLabel?.let { " • [$it]" }.orEmpty()
                    Text("${index + 1}/$totalCount • ${video.parentName}$chPart$rulePart", color = Color(0xCCFFFFFF), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    text = if (preferSw) "SW" else "HW+",
                    color = if (preferSw) ReelColors.AccentAmber else Color.White,
                    fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable(onClick = onToggleDecoder).padding(horizontal = 8.dp, vertical = 6.dp)
                )
                if (!fromVault) castButton()
                IconButton(onClick = onEnterPip) { Icon(Icons.Rounded.PictureInPictureAlt, "PiP", tint = Color.White, modifier = Modifier.size(20.dp)) }
                IconButton(onClick = onOpenSort) { Icon(Icons.AutoMirrored.Rounded.Sort, "Sort", tint = Color.White) }
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = Color.White) }
                    if (menuOpen) {
                    DropdownMenu(expanded = true, onDismissRequest = { menuOpen = false }, containerColor = ReelColors.SurfaceElevated) {
                        DropdownMenuItem(text = { Text("Audio & Subtitles", color = ReelColors.TextPrimary) }, onClick = { menuOpen = false; onOpenTracks() })
                        if (!fromVault) DropdownMenuItem(text = { Text("Start / End & Resume Rule", color = ReelColors.Accent) }, onClick = { menuOpen = false; onOpenRule() })
                        if (!fromVault) DropdownMenuItem(text = { Text("Add to Playlist", color = ReelColors.TextPrimary) }, onClick = { menuOpen = false; onAddToPlaylist() })
                        if (!fromVault) DropdownMenuItem(text = { Text("Trim / GIF / Frame Grab", color = ReelColors.Accent) }, onClick = { menuOpen = false; onOpenTrimExport() })
                        if (!fromVault) DropdownMenuItem(text = { Text("Lock in Private Vault", color = ReelColors.Accent) }, onClick = { menuOpen = false; onLockInVault() })
                        DropdownMenuItem(text = { Text("Media Info", color = ReelColors.TextPrimary) }, onClick = { menuOpen = false; onOpenInfo() })
                        if (!fromVault) DropdownMenuItem(text = { Text("Share", color = ReelColors.TextPrimary) }, onClick = { menuOpen = false; onShare() })
                        if (!fromVault) {
                            DropdownMenuItem(text = { Text("Rename", color = ReelColors.TextPrimary) }, onClick = { menuOpen = false; onRename() })
                            DropdownMenuItem(text = { Text("Move to Trash", color = ReelColors.Danger) }, onClick = { menuOpen = false; onDelete() })
                        }
                    }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                QuickChip(Icons.Rounded.Headphones, "BG Play", backgroundPlay, onToggleBackgroundPlay)
                QuickChip(Icons.Rounded.Speed, String.format(Locale.US, "%.2gx", playbackSpeed), playbackSpeed != 1f, onOpenSpeed)
                QuickChip(if (loopEnabled) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, if (loopEnabled) "Loop" else "Next", loopEnabled, onToggleLoop)
                QuickChip(Icons.Rounded.GraphicEq, "Skip Sil.", skipSilence, onToggleSkipSilence)
                QuickChip(Icons.Rounded.Equalizer, "EQ/DSP", false, onOpenEq)
                QuickChip(Icons.Rounded.Subtitles, "Lyrics", false, onOpenLyrics)
                QuickChip(Icons.Rounded.Info, "Stats", showStatsHud, onToggleStatsHud)
                QuickChip(Icons.Rounded.Tune, "Frame", showFrameTools, onToggleFrameTools)
                if (!fromVault) QuickChip(Icons.Rounded.ContentCut, "Trim/GIF", false, onOpenTrimExport)
                QuickChip(Icons.Rounded.CameraAlt, "Snap", false, onScreenshot)
                if (chapterCount > 0) QuickChip(Icons.AutoMirrored.Rounded.List, "Ch ($chapterCount)", false, onOpenChapters)
                if (!fromVault) QuickChip(Icons.Rounded.Bookmark, "Bookmark", false, onOpenBookmarks)
                QuickChip(Icons.Rounded.Repeat, abLabel ?: "A-B", abLabel != null, onCycleAbRepeat)
                QuickChip(Icons.Rounded.Bedtime, sleepMinutesLeft?.let { "${it}m" } ?: "Sleep", sleepMinutesLeft != null, onOpenSleepTimer)
                QuickChip(Icons.Rounded.Flip, "Mirror", mirrored, onToggleMirror)
                QuickChip(Icons.Rounded.Bedtime, "Night", nightMode, onToggleNightMode)
                QuickChip(if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, if (isMuted) "Muted" else "Mute", isMuted, onToggleMute)
                QuickChip(Icons.Rounded.ScreenLockRotation, "Rot Lock", orientationLocked, onToggleLockRotation)
                QuickChip(Icons.Rounded.VisibilityOff, "Hide UI", false, onHideUi)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(BottomHudGradient)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = if (isLandscape) 18.dp else 12.dp, vertical = 8.dp)
        ) {
            if (!fromVault && !isLandscape) {
                ScrubbableStarRating(rating = video.rating, onRate = onRateVideo)
                Spacer(Modifier.height(4.dp))
            }
            val safeDur = durationMs.coerceAtLeast(1L)
            val fraction = (positionMs.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(Formatters.formatDuration(positionMs).ifEmpty { "0:00" }, color = Color.White, fontSize = 11.5.sp)
                ReelScrubberBar(
                    fraction, isScrubbing, onScrubStart, onScrubMove, onScrubEnd,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                    chapterFractions = chapterFractions,
                    waveformBars = waveformBars,
                    fineScrubDurationMs = safeDur,
                    onFineModeChanged = onScrubFineModeChanged
                )
                Text(Formatters.formatDuration(durationMs).ifEmpty { video.durationLabel.ifEmpty { "0:00" } }, color = Color(0xCCFFFFFF), fontSize = 11.5.sp)
            }

            Spacer(Modifier.height(2.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onLockTouch) { Icon(Icons.Rounded.Lock, "Lock touch", tint = Color.White, modifier = Modifier.size(21.dp)) }
                    IconButton(onClick = onRotateScreen) { Icon(Icons.Rounded.ScreenRotation, "Rotate", tint = Color.White, modifier = Modifier.size(21.dp)) }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isPaused) Text("-1f", color = ReelColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { onStepFrame(-1) }.padding(horizontal = 8.dp, vertical = 6.dp))
                    IconButton(onClick = { onPrevNext(-1) }) { Icon(Icons.Rounded.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(28.dp)) }
                    IconButton(onClick = onTogglePlayPause) { Icon(if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, "Play/Pause", tint = Color.White, modifier = Modifier.size(34.dp)) }
                    IconButton(onClick = { onPrevNext(1) }) { Icon(Icons.Rounded.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(28.dp)) }
                    if (isPaused) Text("+1f", color = ReelColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { onStepFrame(1) }.padding(horizontal = 8.dp, vertical = 6.dp))
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onCycleAspect) { Icon(Icons.Rounded.AspectRatio, aspectMode.label, tint = if (aspectMode != AspectMode.FIT) ReelColors.Accent else Color.White, modifier = Modifier.size(21.dp)) }
                    if (!isLandscape && !fromVault) {
                        IconButton(onClick = onRename) { Icon(Icons.Rounded.Edit, "Rename", tint = Color.White, modifier = Modifier.size(19.dp)) }
                        IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, "Trash", tint = ReelColors.Danger, modifier = Modifier.size(19.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickChip(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clip(HudChipShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(icon, label, tint = if (active) ReelColors.Accent else Color.White.copy(alpha = 0.9f), modifier = Modifier.size(18.dp))
        Text(label, color = if (active) ReelColors.Accent else Color.White.copy(alpha = 0.85f), fontSize = 10.sp, lineHeight = 14.sp, style = QuickChipTextStyle, maxLines = 1, softWrap = false, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun ScrubbableStarRating(rating: Int, onRate: (Int) -> Unit) {
    val widthPxRef = remember { intArrayOf(1) }
    val latestOnRate by rememberUpdatedState(onRate)
    Row(
        modifier = Modifier
            .onSizeChanged { widthPxRef[0] = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val stars = ((change.position.x / widthPxRef[0].toFloat()) * 5f).toInt().coerceIn(0, 4) + 1
                    latestOnRate(stars)
                }
            },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 1..5) {
            val filled = i <= rating
            Icon(
                imageVector = if (filled) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                contentDescription = "Rate $i stars",
                tint = if (filled) ReelColors.AccentAmber else Color(0x88FFFFFF),
                modifier = Modifier.size(22.dp).clickable { onRate(if (rating == i) 0 else i) }
            )
        }
    }
}
