package com.localreel.app.feature.dsp

import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.AudioRouteState
import com.localreel.app.core.model.AudioRouteType
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.data.prefs.AppPrefs
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun VolumeBalancePage(dsp: DspSettings, prefs: AppPrefs) {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var sysVolNorm by remember { mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) / maxVol.toFloat()) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            PowerampRotaryKnob(
                value = ((dsp.balance + 1f) / 2f).coerceIn(0f, 1f),
                onValueChange = { n -> prefs.updateDsp { it.copy(balance = (n * 2f - 1f).coerceIn(-1f, 1f)) } },
                label = "Balance", valueText = String.format(Locale.US, "%+.2f", dsp.balance),
                size = 86.dp, defaultValue = 0.5f, bipolar = true
            )
            PowerampRotaryKnob(
                value = dsp.stereoExpand,
                onValueChange = { v -> prefs.updateDsp { it.copy(stereoExpand = v) } },
                label = "Stereo Expand", valueText = "${(dsp.stereoExpand * 100).toInt()}%",
                size = 86.dp, accentColor = ReelColors.Accent
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            DspModePill("Mono", dsp.mono) { prefs.updateDsp { it.copy(mono = !it.mono) } }
            DspModePill("Reset All", false) { prefs.updateDsp { DspSettings() } }
        }

        val combinedNorm = ((sysVolNorm + dsp.volumeBoost / 100f) / 2f).coerceIn(0f, 1f)
        PowerampRotaryKnob(
            value = combinedNorm,
            onValueChange = { norm ->
                val scaled = norm * 2f
                val base = scaled.coerceIn(0f, 1f)
                val boost = ((scaled - 1f).coerceIn(0f, 1f) * 100f).roundToInt()
                sysVolNorm = base
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (base * maxVol).roundToInt(), 0)
                prefs.updateDsp { it.copy(volumeBoost = boost) }
            },
            label = "Master Volume + Boost",
            valueText = "${(sysVolNorm * 100).toInt() + dsp.volumeBoost}%",
            size = 124.dp,
            accentColor = if (dsp.volumeBoost > 0) ReelColors.AccentAmber else ReelColors.AccentGreen,
            defaultValue = 0.5f
        )
    }
}

@Composable
fun DynamicsImportPage(
    dsp: DspSettings,
    perDevice: Boolean,
    routeState: AudioRouteState,
    prefs: AppPrefs,
    onImportClick: () -> Unit,
    onExportEqJson: () -> Unit,
    onExportFullBackup: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface).border(1.dp, ReelColors.Border, RoundedCornerShape(8.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val icon = when (routeState.route) { AudioRouteType.SPEAKER -> Icons.Rounded.Speaker; AudioRouteType.USB_DAC -> Icons.Rounded.Usb; else -> Icons.Rounded.Headphones }
            Icon(icon, null, tint = ReelColors.Accent, modifier = Modifier.size(24.dp))
            Column {
                Text(routeState.deviceName, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("Active profile: ${dsp.presetName}", color = ReelColors.AccentGreen, fontSize = 11.5.sp)
            }
        }

        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface).border(1.dp, ReelColors.Border, RoundedCornerShape(8.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DspSwitchRow("Per-Device Auto Profiles", "Save separate EQ & DSP per Speaker / Bluetooth / Wired / USB DAC.", perDevice, prefs::setPerDeviceProfiles)
            HorizontalDivider(color = ReelColors.PlaceholderWave)
            DspSwitchRow("Smart Auto-Skip Silence", "Speeds dead silence to 2.5x and snaps back on speech.", dsp.skipSilence) { on -> prefs.updateDsp { it.copy(skipSilence = on) } }
            HorizontalDivider(color = ReelColors.PlaceholderWave)
            DspSwitchRow("Auto-Level Volume (AGC)", "Evens out loud and quiet clips automatically while scrolling.", dsp.autoLevel) { on -> prefs.updateDsp { it.copy(autoLevel = on) } }
            HorizontalDivider(color = ReelColors.PlaceholderWave)
            DspSwitchRow("Night Mode (4:1 Compressor)", "Lifts quiet voices and tames sudden loud peaks.", dsp.nightMode) { on -> prefs.updateDsp { it.copy(nightMode = on) } }
            HorizontalDivider(color = ReelColors.PlaceholderWave)
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("ReplayGain", color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("Normalize loudness from FLAC/MP3/Opus tags", color = ReelColors.TextSecondary, fontSize = 12.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DspModePill("Off", dsp.replayGainMode == 0) { prefs.updateDsp { it.copy(replayGainMode = 0) } }
                    DspModePill("Track", dsp.replayGainMode == 1) { prefs.updateDsp { it.copy(replayGainMode = 1) } }
                    DspModePill("Album", dsp.replayGainMode == 2) { prefs.updateDsp { it.copy(replayGainMode = 2) } }
                }
            }
            HorizontalDivider(color = ReelColors.PlaceholderWave)
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Audio Sync Delay", color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("${dsp.audioDelayMs} ms (for Bluetooth / LDAC sync)", color = ReelColors.TextSecondary, fontSize = 12.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DspModePill("-25", false) { prefs.updateDsp { it.copy(audioDelayMs = (it.audioDelayMs - 25).coerceAtLeast(0)) } }
                    DspModePill("0", dsp.audioDelayMs == 0) { prefs.updateDsp { it.copy(audioDelayMs = 0) } }
                    DspModePill("+25", false) { prefs.updateDsp { it.copy(audioDelayMs = (it.audioDelayMs + 25).coerceAtMost(500)) } }
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface).border(1.dp, ReelColors.Border, RoundedCornerShape(8.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Poweramp & LocalReel Import / Export", color = ReelColors.Accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text("Import Poweramp Parametric/Graphic EQ (.json), Poweramp Backups (.poweramp-backup for ratings, history & bookmarks), or LocalReel backups.", color = ReelColors.TextSecondary, fontSize = 12.sp)
            Button(onClick = onImportClick, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent), modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.FileUpload, null, tint = ReelColors.Background, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import Poweramp EQ / Backup", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onExportEqJson, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.FileDownload, null, tint = ReelColors.TextPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Export EQ JSON", color = ReelColors.TextPrimary, fontSize = 12.sp)
                }
                Button(onClick = onExportFullBackup, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated), modifier = Modifier.weight(1f)) {
                    Text("Export Backup", color = ReelColors.Accent, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun DspModePill(label: String, active: Boolean, onClick: () -> Unit) {
    com.localreel.app.core.ui.FlatToggleChip(label = label, selected = active, onClick = onClick)
}

@Composable
private fun DspSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = ReelColors.TextSecondary, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
