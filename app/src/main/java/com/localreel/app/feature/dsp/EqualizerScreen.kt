package com.localreel.app.feature.dsp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localreel.app.core.model.AudioRouteState
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.model.ParametricBand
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
    trackEqStore: PerTrackEqStore? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dsp by prefs.dspSettings.collectAsStateWithLifecycle()
    val userPresets by prefs.userPresets.collectAsStateWithLifecycle()
    val perDevice by prefs.perDeviceProfiles.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })
    var showPresets by remember { mutableStateOf(false) }
    val trackAssignments by (trackEqStore?.assignments ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap())).collectAsStateWithLifecycle()

    val curveDb = remember(dsp) { EqCurveMath.evaluateDsp(dsp) }

    Column(modifier = modifier.fillMaxSize().background(ReelColors.Background).padding(bottom = 136.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(Icons.Rounded.Equalizer to "EQ", Icons.Rounded.Tune to "Volume", Icons.Rounded.AutoAwesome to "DSP").forEachIndexed { i, (ic, desc) ->
                val sel = pagerState.currentPage == i
                IconButton(onClick = { scope.launch { pagerState.animateScrollToPage(i) } }) {
                    Icon(ic, desc, tint = if (sel) ReelColors.Accent else ReelColors.TextSecondary, modifier = Modifier.size(if (sel) 26.dp else 22.dp))
                }
            }
        }

        if (activeTrackPath != null && trackEqStore != null) {
            val assigned = trackAssignments[activeTrackPath]
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
                com.localreel.app.core.ui.FlatToggleChip(if (assigned == null) "Pin to Track" else "Track: $assigned ✕", assigned != null) {
                    if (assigned == null) trackEqStore.assignPreset(activeTrackPath, dsp.presetName) else trackEqStore.clearTrack(activeTrackPath)
                }
            }
        }
        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
            Box(modifier = Modifier.fillMaxSize().reelPagerTransform { (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction }) {
            when (page) {
                0 -> EqMainPage(
                    dsp = dsp, curveDb = curveDb, prefs = prefs,
                    onOpenPresets = { showPresets = true },
                    onSaveAsUserPreset = {
                        val name = if (dsp.presetName == "Flat" || dsp.presetName == "Custom") "Custom ${userPresets.size + 1}" else dsp.presetName
                        prefs.saveUserPreset(EqPreset(name, dsp.bandsDb, dsp.parametricMode, dsp.preampDb, dsp.parametricBands, dsp.bassBoost, dsp.trebleBoost, dsp.stereoExpand, "User", true))
                        onNotify("Saved preset \"$name\"")
                    }
                )
                1 -> VolumeBalancePage(dsp = dsp, prefs = prefs)
                2 -> DynamicsImportPage(
                    dsp = dsp, perDevice = perDevice, routeState = routeState, prefs = prefs,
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

@Composable
private fun EqMainPage(
    dsp: DspSettings,
    curveDb: FloatArray,
    prefs: AppPrefs,
    onOpenPresets: () -> Unit,
    onSaveAsUserPreset: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DspModePill("Parametric", dsp.parametricMode) {
                    prefs.updateDsp { cur ->
                        cur.copy(eqEnabled = true, parametricMode = true, parametricBands = cur.parametricBands.ifEmpty { EqPresets.DEFAULT_PARAMETRIC_BANDS })
                    }
                }
                DspModePill("Graphic 10B", !dsp.parametricMode) { prefs.updateDsp { it.copy(parametricMode = false) } }
            }
            Text(
                text = "Save Preset", color = ReelColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onSaveAsUserPreset).padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        Row(modifier = Modifier.fillMaxWidth().height(440.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PreampVerticalFader(dsp.preampDb, dsp.eqEnabled, { p -> prefs.updateDsp { it.copy(preampDb = p) } })
            if (dsp.parametricMode) {
                ParametricBandStrip(
                    bands = dsp.parametricBands.ifEmpty { EqPresets.DEFAULT_PARAMETRIC_BANDS }, enabled = dsp.eqEnabled,
                    onUpdateBand = { idx, updated ->
                        prefs.updateDsp { cur ->
                            val list = cur.parametricBands.ifEmpty { EqPresets.DEFAULT_PARAMETRIC_BANDS }.toMutableList()
                            if (idx in list.indices) list[idx] = updated
                            cur.copy(eqEnabled = true, presetName = "Custom", parametricBands = list)
                        }
                    },
                    onDeleteBand = { idx ->
                        prefs.updateDsp { cur ->
                            val list = cur.parametricBands.toMutableList()
                            if (list.size > 2 && idx in list.indices) list.removeAt(idx)
                            cur.copy(presetName = "Custom", parametricBands = list)
                        }
                    },
                    onAddBand = {
                        prefs.updateDsp { cur ->
                            val list = cur.parametricBands.ifEmpty { EqPresets.DEFAULT_PARAMETRIC_BANDS }.toMutableList()
                            if (list.size < 24) list += ParametricBand(3, 0, 1000f, 0.707f, 0f, EqPresets.BAND_PALETTE[list.size % EqPresets.BAND_PALETTE.size])
                            cur.copy(eqEnabled = true, presetName = "Custom", parametricBands = list)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            } else {
                GraphicBandsStrip(
                    bandsDb = dsp.bandsDb, enabled = dsp.eqEnabled,
                    onBandChange = { idx, db ->
                        prefs.updateDsp { cur ->
                            val next = cur.bandsDb.toMutableList(); next[idx] = db
                            cur.copy(eqEnabled = true, presetName = "Custom", bandsDb = next)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        EqFrequencyCurveGraph(
            curveDb = curveDb, enabled = dsp.eqEnabled || dsp.toneEnabled,
            modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp, vertical = 4.dp)
        )

        Text(
            text = buildString {
                append(if (dsp.parametricMode) "EQ PARAM ${(if (dsp.parametricBands.isEmpty()) EqPresets.DEFAULT_PARAMETRIC_BANDS.size else dsp.parametricBands.size)}" else "EQ GRAPHIC 10")
                if (dsp.toneEnabled) append("  TON")
                if (dsp.limiterEnabled) append("  LMT")
                if (!dsp.eqEnabled) append("  OFF")
            },
            color = ReelColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                EqTogglePill("Equ", dsp.eqEnabled) { prefs.updateDsp { it.copy(eqEnabled = !it.eqEnabled) } }
                EqTogglePill("Tone", dsp.toneEnabled) { prefs.updateDsp { it.copy(toneEnabled = !it.toneEnabled) } }
                EqTogglePill("Limit", dsp.limiterEnabled) { prefs.updateDsp { it.copy(limiterEnabled = !it.limiterEnabled) } }
            }
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(29.dp))
                        .border(1.5.dp, Color(0xFF8FA3C8), RoundedCornerShape(29.dp))
                        .clickable(onClick = onOpenPresets).padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(dsp.presetName, color = ReelColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    ToneKnob("Bass", dsp.bassBoost, dsp.toneEnabled) { v -> prefs.updateDsp { it.copy(toneEnabled = true, bassBoost = v) } }
                    ToneKnob("Treble", dsp.trebleBoost, dsp.toneEnabled) { v -> prefs.updateDsp { it.copy(toneEnabled = true, trebleBoost = v) } }
                }
            }
        }
    }
}

@Composable
private fun EqTogglePill(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(width = 104.dp, height = 54.dp).clip(RoundedCornerShape(27.dp))
            .background(if (active) Color(0xFF44557A) else ReelColors.SurfaceElevated)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ToneKnob(label: String, value: Float, enabled: Boolean, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column {
            Text(label, color = ReelColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text("${(value * 100).toInt()}%", color = ReelColors.TextSecondary, fontSize = 16.sp)
        }
        PowerampRotaryKnob(
            value, onChange, "", "", size = 104.dp,
            accentColor = ReelColors.Accent, enabled = enabled
        )
    }
}
