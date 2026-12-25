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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.AudioRouteState
import com.localreel.app.core.model.AudioRouteType
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.data.prefs.AppPrefs
import java.util.Locale
import kotlin.math.roundToInt

private val PowerampCardBg = Color(0xFF131928)
private val PowerampPillActive = Color(0xFF435375)
private val PowerampPillBorder = Color(0xFF7B8AA8)
private val BalanceRightCoral = Color(0xFFFF6B6B)
private val BalanceLeftViolet = Color(0xFF8B7CFF)
private val StereoLime = Color(0xFF65FF2E)
private val VolumeTeal = Color(0xFF14F1D9)
private val VolumeLime = Color(0xFF52FF00)
private val BoostCyan = Color(0xFF14D9FF)
private val BoostAmber = Color(0xFFFFB020)

@Composable
fun VolumeBalancePage(dsp: DspSettings, prefs: AppPrefs, bottomPadding: Dp = 144.dp) {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var sysVolNorm by remember { mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) / maxVol.toFloat()) }
    var lastNonZeroBoost by remember { mutableIntStateOf(if (dsp.volumeBoost > 0) dsp.volumeBoost else 25) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = bottomPadding + 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top row: Balance & Stereo Expand (108dp dials)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Top
        ) {
            PowerampRotaryKnob(
                value = ((dsp.balance + 1f) / 2f).coerceIn(0f, 1f),
                onValueChange = { n -> prefs.updateDsp { it.copy(balance = (n * 2f - 1f).coerceIn(-1f, 1f)) } },
                label = "Balance",
                valueText = String.format(Locale.US, "%.2f", dsp.balance),
                size = 108.dp,
                accentColor = BalanceRightCoral,
                negativeAccentColor = BalanceLeftViolet,
                defaultValue = 0.5f,
                bipolar = true
            )
            PowerampRotaryKnob(
                value = dsp.stereoExpand,
                onValueChange = { v -> prefs.updateDsp { it.copy(stereoExpand = v) } },
                label = "Stereo Expand",
                valueText = "${(dsp.stereoExpand * 100).roundToInt()}%",
                size = 108.dp,
                accentColor = StereoLime,
                defaultValue = 0f
            )
        }

        Spacer(Modifier.height(18.dp))

        // Mid row: Boost toggle pill | 118dp Boost dial | + / - step pills (Poweramp Tempo row geometry)
        Box(modifier = Modifier.fillMaxWidth()) {
            PowerampActionPill(
                label = "Boost",
                active = dsp.volumeBoost > 0,
                width = 76.dp,
                height = 38.dp,
                modifier = Modifier.align(Alignment.TopStart).padding(top = 2.dp),
                onClick = {
                    if (dsp.volumeBoost > 0) {
                        lastNonZeroBoost = dsp.volumeBoost
                        prefs.updateDsp { it.copy(volumeBoost = 0) }
                    } else {
                        prefs.updateDsp { it.copy(volumeBoost = lastNonZeroBoost.coerceIn(5, 100)) }
                    }
                }
            )

            PowerampRotaryKnob(
                value = (dsp.volumeBoost / 100f).coerceIn(0f, 1f),
                onValueChange = { norm ->
                    val pct = (norm * 100f).roundToInt().coerceIn(0, 100)
                    if (pct > 0) lastNonZeroBoost = pct
                    prefs.updateDsp { it.copy(volumeBoost = pct) }
                },
                label = "",
                valueText = "+${dsp.volumeBoost}%",
                size = 118.dp,
                accentColor = BoostCyan,
                accentEndColor = BoostAmber,
                defaultValue = 0f,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
            )

            Column(
                modifier = Modifier.align(Alignment.CenterEnd).padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PowerampActionPill(
                    label = "+",
                    active = false,
                    width = 54.dp,
                    height = 34.dp,
                    onClick = {
                        val next = (dsp.volumeBoost + 5).coerceAtMost(100)
                        if (next > 0) lastNonZeroBoost = next
                        prefs.updateDsp { it.copy(volumeBoost = next) }
                    }
                )
                PowerampActionPill(
                    label = "−",
                    active = false,
                    width = 54.dp,
                    height = 34.dp,
                    onClick = {
                        val next = (dsp.volumeBoost - 5).coerceAtLeast(0)
                        if (next > 0) lastNonZeroBoost = next
                        prefs.updateDsp { it.copy(volumeBoost = next) }
                    }
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // Mono (left) + Reset (right) flanking above the Volume hero dial
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PowerampActionPill(
                label = "Mono",
                active = dsp.mono,
                width = 76.dp,
                height = 38.dp,
                onClick = { prefs.updateDsp { it.copy(mono = !it.mono) } }
            )
            PowerampActionPill(
                label = "Reset",
                active = false,
                width = 76.dp,
                height = 38.dp,
                onClick = { prefs.updateDsp { DspSettings() } }
            )
        }

        // Bottom hero: 156dp Master Volume dial with Poweramp cyan-to-lime sweep arc
        PowerampRotaryKnob(
            value = sysVolNorm.coerceIn(0f, 1f),
            onValueChange = { norm ->
                val clamped = norm.coerceIn(0f, 1f)
                sysVolNorm = clamped
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (clamped * maxVol).roundToInt(), 0)
            },
            label = "Volume",
            valueText = "${(sysVolNorm * 100).roundToInt()}%",
            size = 156.dp,
            accentColor = VolumeTeal,
            accentEndColor = VolumeLime,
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
        // Active output device + profile pill card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(PowerampCardBg)
                .border(1.dp, Color(0xFF28324A), RoundedCornerShape(18.dp))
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

        // Poweramp Page 3 inspired rotary + pills control block (Audio Sync Delay + ReplayGain)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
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

            HorizontalDivider(color = Color(0xFF232C42))

            // ReplayGain Poweramp-style pill row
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
                    Text("FLAC / MP3 / Opus tags", color = Color(0xFF8F9CB5), fontSize = 11.5.sp)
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

        // Dynamics switches card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(PowerampCardBg)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DspSwitchRow("Per-Device Auto Profiles", "Save separate EQ & DSP per Speaker / Bluetooth / Wired / USB DAC.", perDevice, prefs::setPerDeviceProfiles)
            HorizontalDivider(color = Color(0xFF232C42))
            DspSwitchRow("Smart Auto-Skip Silence", "Speeds dead silence to 2.5x and snaps back on speech.", dsp.skipSilence) { on -> prefs.updateDsp { it.copy(skipSilence = on) } }
            HorizontalDivider(color = Color(0xFF232C42))
            DspSwitchRow("Auto-Level Volume (AGC)", "Evens out loud and quiet clips automatically while scrolling.", dsp.autoLevel) { on -> prefs.updateDsp { it.copy(autoLevel = on) } }
            HorizontalDivider(color = Color(0xFF232C42))
            DspSwitchRow("Night Mode (4:1 Compressor)", "Lifts quiet voices and tames sudden loud peaks.", dsp.nightMode) { on -> prefs.updateDsp { it.copy(nightMode = on) } }
        }

        // Import / Export card in matching Poweramp pill styling
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(PowerampCardBg)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Poweramp & LocalReel Import / Export", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Import Poweramp Parametric/Graphic EQ (.json), Poweramp Backups (.poweramp-backup for ratings, history & bookmarks), or LocalReel backups.",
                color = Color(0xFF8F9CB5),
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
fun DspModePill(label: String, active: Boolean, onClick: () -> Unit) {
    PowerampActionPill(label = label, active = active, height = 34.dp, onClick = onClick)
}

@Composable
private fun PowerampActionPill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    height: Dp = 38.dp,
    onClick: () -> Unit
) {
    val sizeMod = if (width != null) modifier.size(width = width, height = height) else modifier.height(height)
    Box(
        modifier = sizeMod
            .clip(RoundedCornerShape(height / 2))
            .background(if (active) PowerampPillActive else Color(0xFF151B2A))
            .border(
                width = if (active) 0.dp else 1.25.dp,
                color = if (active) Color.Transparent else PowerampPillBorder,
                shape = RoundedCornerShape(height / 2)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = if (width == null) 14.dp else 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) Color.White else Color(0xFFD8E0F0),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun DspSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Color(0xFF8F9CB5), fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
