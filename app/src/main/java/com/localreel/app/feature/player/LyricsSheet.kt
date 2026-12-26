package com.localreel.app.feature.player

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import com.localreel.app.core.ui.ReelSheet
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.feature.media.LyricsDocument
import com.localreel.app.feature.media.LyricsEngine
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSheet(
    mediaPath: String,
    trackTitle: String,
    durationMs: Long,
    positionMs: Long,
    embeddedLyrics: LyricsDocument?,
    onSeekTo: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var doc by remember(mediaPath) { mutableStateOf(LyricsEngine.getCached(mediaPath) ?: embeddedLyrics) }
    var loadingLocal by remember(mediaPath) { mutableStateOf(doc == null) }
    var fetchingOnline by remember(mediaPath) { mutableStateOf(false) }
    var errorMsg by remember(mediaPath) { mutableStateOf<String?>(null) }

    LaunchedEffect(mediaPath, embeddedLyrics) {
        if (doc == null) {
            loadingLocal = true
            doc = LyricsEngine.loadLocalSidecar(mediaPath) ?: embeddedLyrics
            loadingLocal = false
        }
    }

    val currentDoc = doc
    val activeIdx = remember(currentDoc, positionMs) {
        if (currentDoc != null && currentDoc.isSynced) LyricsEngine.activeLineIndex(currentDoc.lines, positionMs) else -1
    }

    LaunchedEffect(activeIdx) {
        if (activeIdx >= 0 && !listState.isScrollInProgress) {
            runCatching { listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0)) }
        }
    }

    fun searchOnline() {
        if (fetchingOnline) return
        scope.launch {
            fetchingOnline = true; errorMsg = null
            LyricsEngine.fetchFromLrcLib(mediaPath, trackTitle, durationMs)
                .onSuccess { found ->
                    if (found != null) doc = found else errorMsg = "No lyrics found on LRCLIB for \"$trackTitle\""
                }
                .onFailure { err -> errorMsg = err.message ?: "LRCLIB lookup failed" }
            fetchingOnline = false
        }
    }

    ReelSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp, max = 560.dp).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(trackTitle, color = ReelColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val subtitle = when {
                        currentDoc != null -> "${currentDoc.source} • ${if (currentDoc.isSynced) "Synced (tap line to seek)" else "Unsynced"}"
                        else -> "Lyrics"
                    }
                    Text(subtitle, color = ReelColors.TextSecondary, fontSize = 11.5.sp)
                }
                IconButton(onClick = ::searchOnline, enabled = !fetchingOnline) {
                    Icon(Icons.Rounded.Search, "Fetch from LRCLIB", tint = ReelColors.Accent)
                }
            }

            when {
                loadingLocal || fetchingOnline -> Box(modifier = Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(color = ReelColors.Accent, strokeWidth = 2.5.dp, modifier = Modifier.size(30.dp))
                        Text(if (fetchingOnline) "Searching LRCLIB…" else "Checking local .lrc…", color = ReelColors.TextSecondary, fontSize = 13.sp)
                    }
                }
                currentDoc == null -> Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.Lyrics, null, tint = ReelColors.Accent, modifier = Modifier.size(40.dp))
                    Text(errorMsg ?: "No local .lrc or embedded lyrics found.", color = ReelColors.TextSecondary, fontSize = 13.sp)
                    Button(onClick = ::searchOnline, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent)) {
                        Text("Search LRCLIB Online", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
                    }
                }
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(currentDoc.lines, key = { idx, line -> "${idx}_${line.timeMs}" }, contentType = { _, _ -> "lyric_line" }) { idx, line ->
                        val isActive = idx == activeIdx
                        val bg = if (isActive) ReelColors.SurfaceElevated else ReelColors.Surface
                        Text(
                            text = line.text,
                            color = if (isActive) ReelColors.Accent else ReelColors.TextPrimary.copy(alpha = if (currentDoc.isSynced) 0.72f else 0.92f),
                            fontSize = if (isActive) 17.sp else 15.sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(bg)
                                .clickable(enabled = currentDoc.isSynced && line.timeMs >= 0L) { onSeekTo(line.timeMs) }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
