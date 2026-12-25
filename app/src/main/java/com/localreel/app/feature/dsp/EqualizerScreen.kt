package com.localreel.app.feature.dsp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachPointerEventScope
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import kotlin.math.roundToInt

@Composable
fun EqualizerScreen(
    prefs: AppPrefs,
    routeState: AudioRouteState,
    onRequestImportFile: () -> Unit = {},
    onNotify: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    activeTrackPath: String? = null,
    trackEqStore: PerTrackEqStore? = null,
    // Dock clearance applied inside each page (not outer padding), so the
    // pager stays edge-to-edge behind the frosted dock. Browser passes the
    // live dock height (144dp with mini-player, 82dp without); player sheet 0.
    bottomDockPadding: Dp = 144.dp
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
    val bandCurves = remember(dsp) { EqCurveMath.evaluateDspBandCurves(dsp) }

    // Edge-to-edge: NO outer bottom padding, content extends under the dock.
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
                    if (assigned == null) trackEqStore.assignPreset(activeTrackPath, dsp.presetName) else trackEqStore.clearTrack(activeTrackPath)
                }
            }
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
                    }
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

@Composable
private fun EqMainPage(
    dsp: DspSettings,
    curveDb: FloatArray,
    bandCurves: List<ColoredBandCurve>,
    prefs: AppPrefs,
    bottomDockPadding: Dp,
    onOpenPresets: () -> Unit,
    onSaveAsUserPreset: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    val bandScrollState = rememberScrollState()
    val scrubScope = rememberCoroutineScope()
    val maxScroll = bandScrollState.maxValue
    val viewportPx = bandScrollState.viewportSize
    val scrollFraction = if (maxScroll > 0) (bandScrollState.value.toFloat() / maxScroll.toFloat()).coerceIn(0f, 1f) else 0f
    val viewportFraction = if (maxScroll > 0 && viewportPx > 0) {
        (viewportPx.toFloat() / (viewportPx + maxScroll).toFloat()).coerceIn(0.14f, 0.36f)
    } else 0f
    // No verticalScroll: band strip flexes via weight(1f) so page 1 fits
    // S24 Ultra with or without the mini-player dock.
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp).padding(top = 2.dp, bottom = bottomDockPadding + 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    modifier = Modifier.weight(1f), scrollState = bandScrollState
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
                    modifier = Modifier.weight(1f), scrollState = bandScrollState
                )
            }
        }

        // Poweramp scrubbable curve: consumes down + moves before
        // HorizontalPager sees them, scrubbing bands 1:1 with viewport pill.
        EqFrequencyCurveGraph(
            curveDb = curveDb,
            enabled = dsp.eqEnabled || dsp.toneEnabled,
            bandCurves = bandCurves,
            scrollFraction = scrollFraction,
            viewportFraction = viewportFraction,
            modifier = Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 4.dp)
                .pointerInput(bandScrollState) {
                    awaitEachPointerEventScope {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        fun scrubToX(x: Float) {
                            val max = bandScrollState.maxValue
                            if (max <= 0 || size.width <= 0) return
                            val vp = bandScrollState.viewportSize
                            val fracW = if (vp > 0) (vp.toFloat() / (vp + max).toFloat()).coerceIn(0.14f, 0.36f) else 0.22f
                            val thumbW = size.width * fracW
                            val usable = (size.width - thumbW).coerceAtLeast(1f)
                            val frac = ((x - thumbW / 2f) / usable).coerceIn(0f, 1f)
                            scrubScope.launch { bandScrollState.scrollTo((frac * max).roundToInt()) }
                        }
                        scrubToX(down.position.x)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) { change.consume(); break }
                            change.consume()
                            scrubToX(change.position.x)
                        }
                    }
                }
        )

        Text(
            text = buildString {
                append(if (dsp.parametricMode) "EQ PARAM ${(if (dsp.parametricBands.isEmpty()) EqPresets.DEFAULT_PARAMETRIC_BANDS.size else dsp.parametricBands.size)}" else "EQ GRAPHIC 10")
                if (dsp.toneEnabled) append("  TON")
                if (dsp.limiterEnabled) append("  LMT")
                if (!dsp.eqEnabled) append("  OFF")
            },
            color = Color(0xFFD5DDF0), fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                    prefs.updateDsp { cur ->
                        if (cur.parametricMode) cur.copy(parametricMode = false)
                        else cur.copy(eqEnabled = true, parametricMode = true, parametricBands = cur.parametricBands.ifEmpty { EqPresets.DEFAULT_PARAMETRIC_BANDS })
                    }
                }.padding(vertical = 1.dp), textAlign = TextAlign.Center
        )

        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                EqTogglePill("Equ", dsp.eqEnabled) { prefs.updateDsp { it.copy(eqEnabled = !it.eqEnabled) } }
                EqTogglePill("Tone", dsp.toneEnabled) { prefs.updateDsp { it.copy(toneEnabled = !it.toneEnabled) } }
                EqTogglePill("Limit", dsp.limiterEnabled) { prefs.updateDsp { it.copy(limiterEnabled = !it.limiterEnabled) } }
            }
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(19.dp))
                            .border(1.25.dp, Color(0xFF7B8DB0), RoundedCornerShape(19.dp))
                            .clickable(onClick = onOpenPresets).padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(dsp.presetName, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box {
                        Box(
                            modifier = Modifier.size(38.dp).clip(CircleShape)
                                .border(1.25.dp, Color(0xFF7B8DB0), CircleShape)
                                .clickable { showMenu = true },
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.MoreVert, "EQ options", tint = ReelColors.TextPrimary, modifier = Modifier.size(19.dp)) }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(text = { Text(if (dsp.parametricMode) "Switch to Graphic 10B" else "Switch to Parametric") }, onClick = {
                                showMenu = false
                                prefs.updateDsp { cur ->
                                    if (cur.parametricMode) cur.copy(parametricMode = false)
                                    else cur.copy(eqEnabled = true, parametricMode = true, parametricBands = cur.parametricBands.ifEmpty { EqPresets.DEFAULT_PARAMETRIC_BANDS })
                                }
                            })
                            DropdownMenuItem(text = { Text("Save Preset") }, onClick = { showMenu = false; onSaveAsUserPreset() })
                            DropdownMenuItem(text = { Text("Reset Flat") }, onClick = {
                                showMenu = false
                                prefs.updateDsp { cur -> cur.copy(presetName = "Flat", preampDb = 0f, bandsDb = List(cur.bandsDb.size) { 0f }, parametricBands = cur.parametricBands.map { it.copy(gain = 0f) }, bassBoost = 0f, trebleBoost = 0f) }
                            })
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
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
        modifier = Modifier.size(width = 72.dp, height = 38.dp).clip(RoundedCornerShape(19.dp))
            .background(if (active) Color(0xFF435375) else Color(0xFF1A2030))
            .border(width = if (active) 0.dp else 1.dp, color = if (active) Color.Transparent else Color(0xFF475569), shape = RoundedCornerShape(19.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (active) Color.White else Color(0xFFCBD5E1), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ToneKnob(label: String, value: Float, enabled: Boolean, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(modifier = Modifier.width(44.dp).padding(top = 6.dp)) {
            Text(label, color = ReelColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, lineHeight = 15.sp)
            Text("${(value * 100).toInt()}%", color = ReelColors.TextSecondary, fontSize = 12.sp, lineHeight = 15.sp)
        }
        PowerampRotaryKnob(
            value, onChange, "", "", size = 76.dp,
            accentColor = ReelColors.Accent, enabled = enabled
        )
    }
}

@Composable
private fun PowerampTabIcon(index: Int, selected: Boolean) {
    val tint = if (selected) Color.White else Color(0xFF6B7894)
    Canvas(modifier = Modifier.size(24.dp)) {
        val w = size.width; val h = size.height; val sw = 2.dp.toPx()
        when (index) {
            0 -> {
                val xs = listOf(w * 0.22f, w * 0.50f, w * 0.78f)
                val ys = listOf(h * 0.34f, h * 0.68f, h * 0.42f)
                xs.forEachIndexed { idx, x ->
                    drawLine(tint, Offset(x, h * 0.14f), Offset(x, h * 0.86f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawCircle(tint, radius = 2.8.dp.toPx(), center = Offset(x, ys[idx]))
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
