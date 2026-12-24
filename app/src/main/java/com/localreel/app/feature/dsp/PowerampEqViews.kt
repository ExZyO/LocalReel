package com.localreel.app.feature.dsp

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import com.localreel.app.core.model.ParametricBand
import com.localreel.app.core.ui.ReelColors
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

@Composable
fun PreampVerticalFader(
    preampDb: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.width(48.dp).fillMaxHeight().clip(RoundedCornerShape(16.dp))
            .background(ReelColors.Surface).padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Pre", color = ReelColors.TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        VerticalGainTrack(preampDb, enabled, ReelColors.Accent, onChange, Modifier.weight(1f))
        Spacer(Modifier.height(6.dp))
        Text(String.format(Locale.US, "%+.1f", preampDb), color = ReelColors.TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun ParametricBandStrip(
    bands: List<ParametricBand>,
    enabled: Boolean,
    onUpdateBand: (Int, ParametricBand) -> Unit,
    onDeleteBand: (Int) -> Unit,
    onAddBand: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxHeight().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        bands.forEachIndexed { idx, band ->
            val cardColor = remember(band.color, idx) {
                val argb = if (band.color != 0) band.color else EqPresets.BAND_PALETTE[idx % EqPresets.BAND_PALETTE.size]
                Color(argb).copy(alpha = 0.28f)
            }
            val accent = remember(band.color, idx) {
                val argb = if (band.color != 0) band.color else EqPresets.BAND_PALETTE[idx % EqPresets.BAND_PALETTE.size]
                Color(argb).copy(alpha = 0.95f)
            }
            val typeLabel = when (band.type) {
                0 -> "LS"; 1 -> "HS"; 2 -> "LP"; 4 -> "HP"; 5 -> "BP"; else -> "PK"
            }
            val chLabel = when (band.channels) { 1 -> "L"; 2 -> "R"; else -> "L+R" }

            Column(
                modifier = Modifier
                    .width(126.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(18.dp))
                    .background(cardColor)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = chLabel, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x55000000))
                            .clickable { onUpdateBand(idx, band.copy(channels = (band.channels + 1) % 3)) }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    Text(
                        text = typeLabel, color = ReelColors.AccentGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x55000000))
                            .clickable {
                                val nextType = when (band.type) { 0 -> 1; 1 -> 3; 3 -> 2; 2 -> 4; else -> 0 }
                                onUpdateBand(idx, band.copy(type = nextType))
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    if (bands.size > 2) {
                        Box(
                            modifier = Modifier.size(18.dp).clip(CircleShape).background(Color(0x55000000)).clickable { onDeleteBand(idx) },
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.Close, "Remove", tint = Color.White, modifier = Modifier.size(12.dp)) }
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxHeight()) {
                        VerticalGainTrack(band.gain, enabled, accent, { g -> onUpdateBand(idx, band.copy(gain = g)) }, Modifier.weight(1f))
                        Text(String.format(Locale.US, "%+.1f", band.gain), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxHeight()) {
                        val freqNorm = ((log10(band.frequency.coerceIn(20f, 20_000f) / 20f)) / 3f).coerceIn(0f, 1f)
                        val freqText = if (band.frequency >= 1000f) String.format(Locale.US, "%.1fK", band.frequency / 1000f) else "${band.frequency.toInt()}"
                        PowerampRotaryKnob(
                            value = freqNorm,
                            onValueChange = { norm -> onUpdateBand(idx, band.copy(frequency = (20f * 10f.pow(norm * 3f)).coerceIn(20f, 20_000f))) },
                            label = "", valueText = freqText, size = 48.dp, accentColor = accent, defaultValue = 0.56f, enabled = enabled
                        )

                        val qNorm = ((band.q.coerceIn(0.1f, 10f) - 0.1f) / 9.9f).coerceIn(0f, 1f)
                        PowerampRotaryKnob(
                            value = qNorm,
                            onValueChange = { norm -> onUpdateBand(idx, band.copy(q = (0.1f + norm * 9.9f).coerceIn(0.1f, 10f))) },
                            label = "", valueText = String.format(Locale.US, "Q %.2f", band.q), size = 44.dp, accentColor = accent, defaultValue = 0.06f, enabled = enabled
                        )
                    }
                }
            }
        }

        // Add Parametric Band card
        Box(
            modifier = Modifier.width(56.dp).fillMaxHeight().clip(RoundedCornerShape(18.dp))
                .background(ReelColors.Surface).clickable(onClick = onAddBand),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Add, "Add band", tint = ReelColors.Accent, modifier = Modifier.size(26.dp))
                Text("Band", color = ReelColors.TextSecondary, fontSize = 10.sp)
            }
        }
    }
}

@Composable
fun GraphicBandsStrip(
    bandsDb: List<Float>,
    enabled: Boolean,
    onBandChange: (Int, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(ReelColors.Surface).padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        bandsDb.forEachIndexed { idx, db ->
            Column(modifier = Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(String.format(Locale.US, "%+.0f", db), color = if (enabled && db != 0f) ReelColors.AccentGreen else ReelColors.TextSecondary, fontSize = 9.sp)
                Spacer(Modifier.height(4.dp))
                VerticalGainTrack(db, enabled, ReelColors.AccentGreen, { onBandChange(idx, it) }, Modifier.weight(1f))
                Spacer(Modifier.height(4.dp))
                Text(EqPresets.FREQ_LABELS[idx], color = ReelColors.TextSecondary, fontSize = 9.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
fun VerticalGainTrack(
    db: Float,
    enabled: Boolean,
    accent: Color,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var heightPx by remember { mutableIntStateOf(1) }
    val latestChange by rememberUpdatedState(onChange)
    val frac = ((db + 15f) / 30f).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .width(18.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(ReelColors.PlaceholderBg)
            .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { latestChange(0f) }) }
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    val ratio = 1f - (change.position.y / heightPx.toFloat()).coerceIn(0f, 1f)
                    latestChange((ratio * 30f - 15f).coerceIn(-15f, 15f))
                }
            },
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(frac)
                .background(if (enabled) accent else Color(0xFF3A445C), RoundedCornerShape(9.dp))
        )
    }
}
