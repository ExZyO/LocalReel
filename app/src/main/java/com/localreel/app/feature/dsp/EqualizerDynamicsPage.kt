package com.localreel.app.feature.dsp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.AudioRouteState
import com.localreel.app.core.model.AudioRouteType
import com.localreel.app.core.model.DspSettings
import com.localreel.app.data.prefs.AppPrefs
import kotlin.math.roundToInt

private val DynamicsCardShape = RoundedCornerShape(22.dp)
private val RouteCardShape = RoundedCornerShape(18.dp)
private val DividerColor = Color(0xFF232C42)
private val SubTextColor = Color(0xFF8F9CB5)

@Composable
fun DynamicsImportPage(
    dsp: DspSettings,
    perDevice: Boolean,
    routeState: AudioRouteState,
    prefs: AppPrefs,
    onImportClick: () -> Unit,
    onExportEqJson: () -> Unit,
    onExportFullBackup: () -> Unit,
    bottomPadding: Dp = 144.dp
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = bottomPadding + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RouteCardShape)
                .background(PowerampCardBg)
                .border(1.dp, Color(0xFF28324A), RouteCardShape)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val icon = when (routeState.route) {
                AudioRouteType.SPEAKER -> Icons.Rounded.Speaker
                AudioRouteType.USB_DAC -> Icons.Rounded.Usb
                else -> Icons.Rounded.Headphones
            }
            Icon(icon, null, tint = VolumeTeal, modifier = Modifier.size(22.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(routeState.deviceName, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("Active profile: ${dsp.presetName}", color = StereoLime, fontSize = 12.sp)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(DynamicsCardShape)
                .background(PowerampCardBg)
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                PowerampRotaryKnob(
                    value = (dsp.audioDelayMs / 500f).coerceIn(0f, 1f),
                    onValueChange = { norm ->
                        val ms = ((norm * 500f) / 5f).roundToInt() * 5
                        prefs.updateDsp { it.copy(audioDelayMs = ms.coerceIn(0, 500)) }
                    },
                    label = "Audio Delay",
                    valueText = "${dsp.audioDelayMs} ms",
                    size = 88.dp,
                    accentColor = BoostCyan,
                    defaultValue = 0f
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Sync Step", color = Color(0xFFB8C4DC), fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PowerampActionPill("-25", false, width = 56.dp, height = 34.dp) {
                            prefs.updateDsp { it.copy(audioDelayMs = (it.audioDelayMs - 25).coerceAtLeast(0)) }
                        }
                        PowerampActionPill("0", dsp.audioDelayMs == 0, width = 46.dp, height = 34.dp) {
                            prefs.updateDsp { it.copy(audioDelayMs = 0) }
                        }
                        PowerampActionPill("+25", false, width = 56.dp, height = 34.dp) {
                            prefs.updateDsp { it.copy(audioDelayMs = (it.audioDelayMs + 25).coerceAtMost(500)) }
                        }
                    }
                }
            }

            HorizontalDivider(color = DividerColor)

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ReplayGain", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("FLAC / MP3 / Opus tags", color = SubTextColor, fontSize = 11.5.sp)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PowerampActionPill("Off", dsp.replayGainMode == 0, height = 36.dp, modifier = Modifier.weight(1f)) {
                        prefs.updateDsp { it.copy(replayGainMode = 0) }
                    }
                    PowerampActionPill("Track", dsp.replayGainMode == 1, height = 36.dp, modifier = Modifier.weight(1f)) {
                        prefs.updateDsp { it.copy(replayGainMode = 1) }
                    }
                    PowerampActionPill("Album", dsp.replayGainMode == 2, height = 36.dp, modifier = Modifier.weight(1f)) {
                        prefs.updateDsp { it.copy(replayGainMode = 2) }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(DynamicsCardShape)
                .background(PowerampCardBg)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DspSwitchRow("Per-Device Auto Profiles", "Save separate EQ & DSP per Speaker / Bluetooth / Wired / USB DAC.", perDevice, prefs::setPerDeviceProfiles)
            HorizontalDivider(color = DividerColor)
            DspSwitchRow("Smart Auto-Skip Silence", "Speeds dead silence to 2.5x and snaps back on speech.", dsp.skipSilence) { on -> prefs.updateDsp { it.copy(skipSilence = on) } }
            HorizontalDivider(color = DividerColor)
            DspSwitchRow("Auto-Level Volume (AGC)", "Evens out loud and quiet clips automatically while scrolling.", dsp.autoLevel) { on -> prefs.updateDsp { it.copy(autoLevel = on) } }
            HorizontalDivider(color = DividerColor)
            DspSwitchRow("Night Mode (4:1 Compressor)", "Lifts quiet voices and tames sudden loud peaks.", dsp.nightMode) { on -> prefs.updateDsp { it.copy(nightMode = on) } }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(DynamicsCardShape)
                .background(PowerampCardBg)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Poweramp & LocalReel Import / Export", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Import Poweramp Parametric/Graphic EQ (.json), Poweramp Backups (.poweramp-backup for ratings, history & bookmarks), or LocalReel backups.",
                color = SubTextColor,
                fontSize = 12.sp
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .clip(RoundedCornerShape(21.dp))
                    .background(PowerampPillActive)
                    .clickable(onClick = onImportClick),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.FileUpload, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import Poweramp EQ / Backup", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .border(1.dp, PowerampPillBorder, RoundedCornerShape(19.dp))
                        .clickable(onClick = onExportEqJson),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.FileDownload, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Export EQ JSON", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .border(1.dp, PowerampPillBorder, RoundedCornerShape(19.dp))
                        .clickable(onClick = onExportFullBackup),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Export Backup", color = VolumeTeal, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun DspSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = SubTextColor, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
