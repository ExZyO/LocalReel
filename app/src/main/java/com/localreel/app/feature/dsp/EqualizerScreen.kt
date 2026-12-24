package com.localreel.app.feature.dsp

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localreel.app.core.model.AudioRouteState
import com.localreel.app.core.model.AudioRouteType
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.data.prefs.AppPrefs
import com.localreel.app.feature.player.ReelScrubberBar
import java.util.Locale

@Composable
fun EqualizerScreen(
    prefs: AppPrefs,
    routeState: AudioRouteState,
    modifier: Modifier = Modifier
) {
    val dsp by prefs.dspSettings.collectAsStateWithLifecycle()
    val perDevice by prefs.perDeviceProfiles.collectAsStateWithLifecycle()
    var showAutoEqDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ReelColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .padding(bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("32-Bit Float Audio DSP", color = ReelColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("10-Band EQ • AutoEQ • Per-Device Profiles", color = ReelColors.TextSecondary, fontSize = 12.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("EQ", color = if (dsp.eqEnabled) ReelColors.AccentGreen else ReelColors.TextSecondary, fontWeight = FontWeight.Bold)
                Switch(checked = dsp.eqEnabled, onCheckedChange = { on -> prefs.updateDsp { it.copy(eqEnabled = on) } })
            }
        }

        // Active Output Route & AutoEQ Picker Card
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ReelColors.Surface).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                val icon = when (routeState.route) {
                    AudioRouteType.SPEAKER -> Icons.Rounded.Speaker
                    AudioRouteType.USB_DAC -> Icons.Rounded.Usb
                    else -> Icons.Rounded.Headphones
                }
                Icon(icon, null, tint = ReelColors.Accent, modifier = Modifier.size(22.dp))
                Column {
                    Text(routeState.deviceName, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Profile: ${dsp.presetName}", color = ReelColors.AccentGreen, fontSize = 11.5.sp)
                }
            }
            Text(
                text = "AutoEQ DB",
                color = ReelColors.Background,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(ReelColors.Accent)
                    .clickable { showAutoEqDialog = true }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            )
        }

        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EqPresets.BUILT_IN.forEach { preset ->
                FilterChip(
                    selected = dsp.presetName == preset.name,
                    onClick = { prefs.updateDsp { EqPresets.applyPreset(it, preset) } },
                    label = { Text(preset.name, fontSize = 12.sp) }
                )
            }
        }

        // Poweramp-style vertical 10-band EQ faders
        Row(
            modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(18.dp)).background(ReelColors.Surface).padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            dsp.bandsDb.forEachIndexed { idx, db ->
                VerticalBandFader(
                    label = EqPresets.FREQ_LABELS[idx],
                    db = db,
                    enabled = dsp.eqEnabled,
                    onChange = { newDb ->
                        prefs.updateDsp { cur ->
                            val next = cur.bandsDb.toMutableList(); next[idx] = newDb
                            cur.copy(eqEnabled = true, presetName = "Custom", bandsDb = next)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(ReelColors.Surface).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LabeledFloatBar("Bass Shelf (110 Hz)", "${(dsp.bassBoost * 100).toInt()}%", dsp.bassBoost) { v -> prefs.updateDsp { it.copy(bassBoost = v) } }
            LabeledFloatBar("Treble Shelf (6.5 kHz)", "${(dsp.trebleBoost * 100).toInt()}%", dsp.trebleBoost) { v -> prefs.updateDsp { it.copy(trebleBoost = v) } }
            LabeledFloatBar("Stereo Expand (M/S)", "${(dsp.stereoExpand * 100).toInt()}%", dsp.stereoExpand) { v -> prefs.updateDsp { it.copy(stereoExpand = v) } }
            LabeledFloatBar("Soft-Limiter Boost", "${100 + dsp.volumeBoost}%", dsp.volumeBoost / 100f) { v -> prefs.updateDsp { it.copy(volumeBoost = (v * 100f).toInt()) } }
        }

        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(ReelColors.Surface).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DspToggle("Auto-Switch Per Output Device", "Save separate EQ/DSP profiles for Speaker, Bluetooth, Wired & USB DAC.", perDevice, prefs::setPerDeviceProfiles)
            HorizontalDivider(color = ReelColors.PlaceholderWave)
            DspToggle("Smart Auto-Skip Silence", "Automatically speeds up dead silence to 2.5x and snaps back on speech.", dsp.skipSilence) { on -> prefs.updateDsp { it.copy(skipSilence = on) } }
            HorizontalDivider(color = ReelColors.PlaceholderWave)
            DspToggle("Auto-Level Volume (AGC)", "Evens out loud and quiet clips automatically while scrolling.", dsp.autoLevel) { on -> prefs.updateDsp { it.copy(autoLevel = on) } }
            HorizontalDivider(color = ReelColors.PlaceholderWave)
            DspToggle("Night Mode (4:1 Compressor)", "Lifts quiet voices and tames sudden loud peaks.", dsp.nightMode) { on -> prefs.updateDsp { it.copy(nightMode = on) } }
        }

        Text(
            text = "Reset Profile to Flat",
            color = ReelColors.Danger,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.End).clip(RoundedCornerShape(10.dp)).clickable { prefs.updateDsp { DspSettings() } }.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }

    if (showAutoEqDialog) {
        AutoEqPickerDialog(
            onSelect = { preset ->
                prefs.updateDsp { EqPresets.applyPreset(it, preset) }
                showAutoEqDialog = false
            },
            onDismiss = { showAutoEqDialog = false }
        )
    }
}

@Composable
private fun AutoEqPickerDialog(onSelect: (EqPreset) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query) {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) AutoEqDatabase.PROFILES else AutoEqDatabase.PROFILES.filter {
            it.name.lowercase(Locale.ROOT).contains(q) || it.category.lowercase(Locale.ROOT).contains(q)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ReelColors.SurfaceElevated,
        title = { Text("AutoEQ Headphone Database", color = ReelColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true, placeholder = { Text("Search Sony, AirPods, HD 600, IEM…") }, modifier = Modifier.fillMaxWidth())
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(filtered, key = { it.name }) { preset ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onSelect(preset) }.padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(preset.name, color = ReelColors.TextPrimary, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                            Text(preset.category, color = ReelColors.Accent, fontSize = 11.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = ReelColors.TextSecondary) } }
    )
}

@Composable
private fun VerticalBandFader(label: String, db: Float, enabled: Boolean, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    var heightPx by remember { mutableIntStateOf(1) }
    val frac = ((db + 12f) / 24f).coerceIn(0f, 1f)
    Column(modifier = modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(String.format(Locale.US, "%+.0f", db), color = if (enabled && db != 0f) ReelColors.AccentGreen else ReelColors.TextSecondary, fontSize = 9.5.sp)
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .weight(1f).width(18.dp).clip(RoundedCornerShape(9.dp)).background(ReelColors.PlaceholderBg)
                .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
                .pointerInput(Unit) {
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val ratio = 1f - (change.position.y / heightPx.toFloat()).coerceIn(0f, 1f)
                        onChange((ratio * 24f - 12f).coerceIn(-12f, 12f))
                    }
                },
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(modifier = Modifier.fillMaxWidth().fillMaxHeight(frac).background(if (enabled) ReelColors.AccentGreen else Color(0xFF3A445C), RoundedCornerShape(9.dp)))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = ReelColors.TextSecondary, fontSize = 9.5.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun LabeledFloatBar(title: String, valueLabel: String, fraction: Float, onChange: (Float) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(valueLabel, color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        ReelScrubberBar(fraction, isDragging = true, onScrubStart = onChange, onScrubMove = onChange, onScrubEnd = {})
    }
}

@Composable
private fun DspToggle(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = ReelColors.TextSecondary, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
