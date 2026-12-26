package com.localreel.app.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localreel.app.core.ui.FlatToggleChip
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.data.prefs.PlayerCustomPrefs
import com.localreel.app.feature.player.HorizontalSwipeMode
import com.localreel.app.feature.player.StatusHudMode
import com.localreel.app.feature.player.StatusHudPosition

@Composable
fun SettingsPlayerSection(
    customPrefs: PlayerCustomPrefs,
    onOpenLayoutEditor: () -> Unit,
    onNotify: (String) -> Unit
) {
    val behavior by customPrefs.behavior.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Text("Player Layout, Gestures & HUD", color = ReelColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onOpenLayoutEditor,
                colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent),
                modifier = Modifier.weight(1f)
            ) {
                Text("Customize Player Layout & Style", color = ReelColors.Background, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }

        ChoiceRow("Horizontal Finger Swipe", "Choose whether sliding horizontally scrubs the timeline or exits the video.") {
            HorizontalSwipeMode.entries.forEach { mode ->
                FlatToggleChip(mode.label, behavior.horizontalSwipeMode == mode) {
                    customPrefs.updateBehavior { it.copy(horizontalSwipeMode = mode) }
                }
            }
        }

        ChoiceRow("Double-Tap Skip Time", "How many seconds left/right double-taps jump.") {
            listOf(5, 10, 15, 30).forEach { sec ->
                FlatToggleChip("${sec}s", behavior.doubleTapSeekSec == sec) {
                    customPrefs.updateBehavior { it.copy(doubleTapSeekSec = sec) }
                }
            }
        }

        ChoiceRow("Press-and-Hold Default Speed", "Starting speed when you press and hold the screen.") {
            listOf(1.5f, 2.0f, 2.5f, 3.0f).forEach { sp ->
                val label = if (sp % 1f == 0f) "${sp.toInt()}.0x" else "${sp}x"
                FlatToggleChip(label, kotlin.math.abs(behavior.holdSpeedDefault - sp) < 0.05f) {
                    customPrefs.updateBehavior { it.copy(holdSpeedDefault = sp) }
                }
            }
        }

        ChoiceRow("Hold-Speed Drag Sensitivity", "How far you drag horizontally while holding to step speeds.") {
            listOf(22 to "Fast", 32 to "Normal", 48 to "Precise").forEach { (dpVal, lbl) ->
                FlatToggleChip(lbl, behavior.holdSpeedStepDp == dpVal) {
                    customPrefs.updateBehavior { it.copy(holdSpeedStepDp = dpVal) }
                }
            }
        }

        ChoiceRow("Auto-Hide Player Controls", "Fade controls away automatically while video is playing.") {
            listOf(0 to "Off", 3 to "3s", 5 to "5s", 8 to "8s").forEach { (sec, lbl) ->
                FlatToggleChip(lbl, behavior.autoHideControlsSec == sec) {
                    customPrefs.updateBehavior { it.copy(autoHideControlsSec = sec) }
                }
            }
        }

        ChoiceRow("Fullscreen Status Mini-HUD", "Tiny corner clock and battery badge during playback.") {
            StatusHudMode.entries.forEach { mode ->
                FlatToggleChip(mode.label, behavior.statusHudMode == mode) {
                    customPrefs.updateBehavior { it.copy(statusHudMode = mode) }
                }
            }
        }

        if (behavior.statusHudMode != StatusHudMode.OFF) {
            MiniSwitchRow("Show Clock", behavior.statusHudShowClock) { on ->
                customPrefs.updateBehavior { it.copy(statusHudShowClock = on) }
            }
            MiniSwitchRow("Show Battery Percentage", behavior.statusHudShowBattery) { on ->
                customPrefs.updateBehavior { it.copy(statusHudShowBattery = on) }
            }
            ChoiceRow("Status Mini-HUD Corner", "") {
                StatusHudPosition.entries.forEach { pos ->
                    FlatToggleChip(pos.label, behavior.statusHudPosition == pos) {
                        customPrefs.updateBehavior { it.copy(statusHudPosition = pos) }
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    customPrefs.resetLayoutConfig()
                    customPrefs.resetControlStyle()
                    onNotify("Reset player layout & style to defaults")
                },
                colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated)
            ) { Text("Reset Layout & Style", color = ReelColors.TextPrimary, fontSize = 12.sp) }
        }
    }
}

@Composable
private fun ChoiceRow(title: String, subtitle: String, chips: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = ReelColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
        if (subtitle.isNotEmpty()) Text(subtitle, color = ReelColors.TextSecondary, fontSize = 11.5.sp)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) { chips() }
    }
}

@Composable
private fun MiniSwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, color = ReelColors.TextPrimary, fontSize = 13.sp)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
