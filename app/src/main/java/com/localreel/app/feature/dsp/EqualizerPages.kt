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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.localreel.app.core.model.DspSettings
import com.localreel.app.data.prefs.AppPrefs
import java.util.Locale
import kotlin.math.roundToInt

internal val PowerampCardBg = Color(0xFF131928)
internal val PowerampPillActive = Color(0xFF435375)
internal val PowerampPillBorder = Color(0xFF7B8AA8)
private val BalanceRightCoral = Color(0xFFFF6B6B)
private val BalanceLeftViolet = Color(0xFF8B7CFF)
internal val StereoLime = Color(0xFF65FF2E)
internal val VolumeTeal = Color(0xFF14F1D9)
private val VolumeLime = Color(0xFF52FF00)
internal val BoostCyan = Color(0xFF14D9FF)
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
fun DspModePill(label: String, active: Boolean, onClick: () -> Unit) {
    PowerampActionPill(label = label, active = active, height = 34.dp, onClick = onClick)
}

@Composable
internal fun PowerampActionPill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    height: Dp = 38.dp,
    onClick: () -> Unit
) {
    val shape = remember(height) { RoundedCornerShape(height / 2) }
    val sizeMod = if (width != null) modifier.size(width = width, height = height) else modifier.height(height)
    Box(
        modifier = sizeMod
            .clip(shape)
            .background(if (active) PowerampPillActive else Color(0xFF151B2A))
            .border(
                width = if (active) 0.dp else 1.25.dp,
                color = if (active) Color.Transparent else PowerampPillBorder,
                shape = shape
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
