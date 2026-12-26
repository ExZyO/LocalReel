package com.localreel.app.feature.dsp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localreel.app.core.model.AudioRouteState
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.ui.reelPagerTransform
import com.localreel.app.core.util.PowerampImporter
import com.localreel.app.data.prefs.AppPrefs
import kotlinx.coroutines.launch

@Composable
fun EqualizerScreen(
    prefs: AppPrefs,
    routeState: AudioRouteState,
    onRequestImportFile: () -> Unit = {},
    onNotify: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    activeTrackPath: String? = null,
    trackEqStore: PerTrackEqStore? = null,
    bottomDockPadding: Dp = 144.dp,
    onScrollInProgressChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dsp by prefs.dspSettings.collectAsStateWithLifecycle()
    val userPresets by prefs.userPresets.collectAsStateWithLifecycle()
    val perDevice by prefs.perDeviceProfiles.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })
    var showPresets by remember { mutableStateOf(false) }
    val emptyAssignments = remember { kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap()) }
    val trackAssignments by (trackEqStore?.assignments ?: emptyAssignments).collectAsStateWithLifecycle()

    val curveDb = remember(dsp) { EqCurveMath.evaluateDsp(dsp) }
    val bandCurves = remember(dsp) { EqCurveMath.evaluateDspBandCurves(dsp) }

    Column(modifier = modifier.fillMaxSize().background(ReelColors.Background)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(3) { i ->
                val sel = pagerState.currentPage == i
                IconButton(onClick = { scope.launch { pagerState.animateScrollToPage(i) } }) {
                    PowerampTabIcon(index = i, selected = sel)
                }
            }
        }

        if (activeTrackPath != null && trackEqStore != null) {
            val assigned = trackAssignments[activeTrackPath]
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
                com.localreel.app.core.ui.FlatToggleChip(if (assigned == null) "Pin to Track" else "Track: $assigned ✕", assigned != null) {
                    if (assigned == null) {
                        val allNames = (userPresets + EqPresets.BUILT_IN + AutoEqDatabase.PROFILES).map { it.name.lowercase() }.toSet()
                        val targetName = if (dsp.presetName.equals("Custom", ignoreCase = true) || dsp.presetName.lowercase() !in allNames) {
                            val trackBase = activeTrackPath.substringAfterLast('/').substringBeforeLast('.').take(24).ifBlank { "Track" }
                            val savedName = "Track: $trackBase"
                            prefs.saveUserPreset(EqPreset(savedName, dsp.bandsDb, dsp.parametricMode, dsp.preampDb, dsp.parametricBands, dsp.bassBoost, dsp.trebleBoost, dsp.stereoExpand, "User", true))
                            prefs.updateDsp { it.copy(presetName = savedName) }
                            savedName
                        } else {
                            dsp.presetName
                        }
                        trackEqStore.assignPreset(activeTrackPath, targetName)
                        onNotify("Pinned \"$targetName\" to this track")
                    } else {
                        trackEqStore.clearTrack(activeTrackPath)
                        onNotify("Unpinned track EQ")
                    }
                }
            }
        }

        LaunchedEffect(pagerState.isScrollInProgress) {
            onScrollInProgressChanged(pagerState.isScrollInProgress)
        }

        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
            Box(modifier = Modifier.fillMaxSize().reelPagerTransform { (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction }) {
                when (page) {
                    0 -> EqMainPage(
                        dsp = dsp, curveDb = curveDb, bandCurves = bandCurves, prefs = prefs, bottomDockPadding = bottomDockPadding,
                        onOpenPresets = { showPresets = true },
                        onSaveAsUserPreset = {
                            val name = if (dsp.presetName == "Flat" || dsp.presetName == "Custom") "Custom ${userPresets.size + 1}" else dsp.presetName
                            prefs.saveUserPreset(EqPreset(name, dsp.bandsDb, dsp.parametricMode, dsp.preampDb, dsp.parametricBands, dsp.bassBoost, dsp.trebleBoost, dsp.stereoExpand, "User", true))
                            onNotify("Saved preset \"$name\"")
                        },
                        onScrollInProgressChanged = onScrollInProgressChanged
                    )
                    1 -> VolumeBalancePage(dsp = dsp, prefs = prefs, bottomPadding = bottomDockPadding)
                    2 -> DynamicsImportPage(
                        dsp = dsp, perDevice = perDevice, routeState = routeState, prefs = prefs, bottomPadding = bottomDockPadding,
                        onImportClick = onRequestImportFile,
                        onExportEqJson = {
                            scope.launch {
                                val json = PowerampImporter.exportDspToPowerampJson(dsp)
                                val safe = dsp.presetName.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "LocalReel_EQ" }
                                PowerampImporter.saveTextToDownloads(context, "$safe.json", json)
                                    .onSuccess { onNotify("Exported Downloads/LocalReel/${it.name}") }
                                    .onFailure { onNotify(it.message ?: "Export failed") }
                            }
                        },
                        onExportFullBackup = {
                            scope.launch {
                                val app = context.applicationContext as com.localreel.app.LocalReelApp
                                val fullJson = com.localreel.app.core.util.FullBackupManager.exportFullBackupJson(prefs, app.database.videoDao(), app.database.bookmarkDao(), app.database.playbackRuleDao(), app.database.playlistDao())
                                PowerampImporter.saveTextToDownloads(context, "LocalReel-full-backup.json", fullJson)
                                    .onSuccess { onNotify("Backup saved: Downloads/LocalReel/${it.name}") }
                                    .onFailure { onNotify(it.message ?: "Backup failed") }
                            }
                        }
                    )
                }
            }
        }
    }

    if (showPresets) {
        PresetPickerSheet(
            activeName = dsp.presetName, userPresets = userPresets,
            onSelect = { preset -> prefs.updateDsp { EqPresets.applyPreset(it, preset) } },
            onDeleteUser = prefs::deleteUserPreset,
            onImportJsonClick = onRequestImportFile,
            onDismiss = { showPresets = false }
        )
    }
}

private val TabSliderXFracs = floatArrayOf(0.22f, 0.50f, 0.78f)
private val TabSliderYFracs = floatArrayOf(0.34f, 0.68f, 0.42f)

@Composable
private fun PowerampTabIcon(index: Int, selected: Boolean) {
    val tint = if (selected) Color.White else Color(0xFF6B7894)
    Canvas(modifier = Modifier.size(24.dp)) {
        val w = size.width; val h = size.height; val sw = 2.dp.toPx()
        when (index) {
            0 -> {
                for (idx in 0 until 3) {
                    val x = w * TabSliderXFracs[idx]
                    drawLine(tint, Offset(x, h * 0.14f), Offset(x, h * 0.86f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawCircle(tint, radius = 2.8.dp.toPx(), center = Offset(x, h * TabSliderYFracs[idx]))
                }
            }
            1 -> {
                drawCircle(color = tint, radius = w * 0.38f, style = if (selected) Fill else Stroke(width = sw))
                drawCircle(color = if (selected) ReelColors.Background else tint, radius = 2.2.dp.toPx(), center = Offset(w * 0.50f, h * 0.30f))
            }
            else -> {
                drawRoundRect(color = tint, topLeft = Offset(w * 0.10f, h * 0.20f), size = Size(w * 0.80f, h * 0.60f), cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()), style = Stroke(width = sw))
                drawCircle(color = tint, radius = h * 0.19f, style = Stroke(width = sw))
            }
        }
    }
}
