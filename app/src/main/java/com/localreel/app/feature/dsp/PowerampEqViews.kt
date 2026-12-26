package com.localreel.app.feature.dsp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.ParametricBand
import com.localreel.app.core.ui.ReelColors
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

private val BandCardShape = RoundedCornerShape(26.dp)
private val GraphicCardShape = RoundedCornerShape(28.dp)
private val PillShape = RoundedCornerShape(16.dp)

@Composable
fun ParametricBandStrip(
    bands: List<ParametricBand>,
    enabled: Boolean,
    onUpdateBand: (Int, ParametricBand) -> Unit,
    onDeleteBand: (Int) -> Unit,
    onAddBand: () -> Unit,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState()
) {
    Row(
        modifier = modifier.fillMaxHeight().bandHorizontalScrollGuard(scrollState).horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        bands.forEachIndexed { idx, band ->
            val cardColor = remember(band.color, idx) {
                val argb = if (band.color != 0) band.color else EqPresets.BAND_PALETTE[idx % EqPresets.BAND_PALETTE.size]
                Color(argb)
            }
            val chLabel = when (band.channels) { 1 -> "L"; 2 -> "R"; else -> "L+R" }
            val freqNorm = ((log10(band.frequency.coerceIn(20f, 20_000f) / 20f)) / 3f).coerceIn(0f, 1f)
            val freqText = if (band.frequency >= 1000f) String.format(Locale.US, "%.2fK", band.frequency / 1000f) else "${band.frequency.toInt()}"
            val qNorm = ((band.q.coerceIn(0.1f, 10f) - 0.1f) / 9.9f).coerceIn(0f, 1f)

            Box(
                modifier = Modifier.width(232.dp).fillMaxHeight()
                    .clip(BandCardShape).background(cardColor)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(66.dp).fillMaxHeight()
                    ) {
                        VerticalGainTrack(
                            band.gain, enabled, EqNeonGreen,
                            { g -> onUpdateBand(idx, band.copy(gain = g)) },
                            Modifier.weight(1f), thumbWidth = 36.dp, thumbHeight = 64.dp
                        )
                        Spacer(Modifier.height(12.dp))
                        Text("Gain", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, lineHeight = 15.sp)
                        Text(String.format(Locale.US, "%.1f", band.gain), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 15.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    ) {
                        BandPill(chLabel) { onUpdateBand(idx, band.copy(channels = (band.channels + 1) % 3)) }
                        FilterTypePill(band.type) {
                            val nextType = when (band.type) { 0 -> 1; 1 -> 3; 3 -> 2; 2 -> 4; else -> 0 }
                            onUpdateBand(idx, band.copy(type = nextType))
                        }
                        PowerampRotaryKnob(
                            value = qNorm,
                            onValueChange = { norm -> onUpdateBand(idx, band.copy(q = (0.1f + norm * 9.9f).coerceIn(0.1f, 10f))) },
                            label = "Q", valueText = String.format(Locale.US, "%.2f", band.q),
                            size = 78.dp, accentColor = Color(0xFF29B6F6),
                            defaultValue = 0.06f, enabled = enabled, valueChip = true, faceColor = Color(0xFF141C2E)
                        )
                        PowerampRotaryKnob(
                            value = freqNorm,
                            onValueChange = { norm -> onUpdateBand(idx, band.copy(frequency = (20f * 10f.pow(norm * 3f)).coerceIn(20f, 20_000f))) },
                            label = "", valueText = "",
                            size = 78.dp, accentColor = if (band.frequency >= 1000f) EqNeonGreen else Color(0xFF3B82F6),
                            defaultValue = 0.56f, enabled = enabled, valueChip = false, faceColor = Color(0xFF141C2E)
                        )
                        Text("Freq", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, lineHeight = 15.sp)
                        Text(freqText, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 15.sp)
                    }
                }
                if (bands.size > 2) {
                    Box(
                        modifier = Modifier.align(Alignment.TopEnd).size(24.dp).clip(CircleShape)
                            .background(Color(0x55000000)).clickable { onDeleteBand(idx) },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Close, "Remove", tint = Color.White, modifier = Modifier.size(14.dp)) }
                }
            }
        }

        Box(
            modifier = Modifier.width(64.dp).fillMaxHeight().clip(GraphicCardShape)
                .background(ReelColors.Surface).clickable(onClick = onAddBand),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Add, "Add band", tint = ReelColors.Accent, modifier = Modifier.size(30.dp))
                Text("Band", color = ReelColors.TextSecondary, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun BandPill(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier.width(88.dp).height(32.dp).clip(PillShape)
            .background(EqChipBlack).border(1.25.dp, Color(0xFF889BC0), PillShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

@Composable
private fun FilterTypePill(type: Int, onClick: () -> Unit) {
    val iconPath = remember { Path() }
    Box(
        modifier = Modifier.width(88.dp).height(32.dp).clip(PillShape).background(EqChipBlack)
            .border(1.25.dp, Color(0xFF889BC0), PillShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(width = 48.dp, height = 18.dp)) {
            val w = size.width; val h = size.height; val baseY = h * 0.82f; val topY = h * 0.16f
            iconPath.reset()
            when (type) {
                0 -> { iconPath.moveTo(0f, topY); iconPath.lineTo(w * 0.34f, topY); iconPath.cubicTo(w * 0.50f, topY, w * 0.50f, baseY, w * 0.68f, baseY); iconPath.lineTo(w, baseY) }
                1 -> { iconPath.moveTo(0f, baseY); iconPath.lineTo(w * 0.32f, baseY); iconPath.cubicTo(w * 0.50f, baseY, w * 0.50f, topY, w * 0.66f, topY); iconPath.lineTo(w, topY) }
                2 -> { iconPath.moveTo(0f, topY); iconPath.lineTo(w * 0.52f, topY); iconPath.cubicTo(w * 0.74f, topY, w * 0.82f, h * 0.45f, w, baseY) }
                4 -> { iconPath.moveTo(0f, baseY); iconPath.cubicTo(w * 0.18f, h * 0.45f, w * 0.26f, topY, w * 0.48f, topY); iconPath.lineTo(w, topY) }
                5 -> { iconPath.moveTo(0f, baseY); iconPath.cubicTo(w * 0.22f, baseY, w * 0.28f, topY, w * 0.50f, topY); iconPath.cubicTo(w * 0.72f, topY, w * 0.78f, baseY, w, baseY) }
                else -> { iconPath.moveTo(0f, baseY); iconPath.lineTo(w * 0.18f, baseY); iconPath.cubicTo(w * 0.34f, baseY, w * 0.38f, topY, w * 0.50f, topY); iconPath.cubicTo(w * 0.62f, topY, w * 0.66f, baseY, w * 0.82f, baseY); iconPath.lineTo(w, baseY) }
            }
            drawPath(iconPath, Color.White, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun GraphicBandsStrip(
    bandsDb: List<Float>,
    enabled: Boolean,
    onBandChange: (Int, Float) -> Unit,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState()
) {
    Row(
        modifier = modifier.fillMaxHeight().bandHorizontalScrollGuard(scrollState).horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        bandsDb.forEachIndexed { idx, db ->
            val cardColor = Color(EqPresets.BAND_PALETTE[idx % EqPresets.BAND_PALETTE.size])
            Column(
                modifier = Modifier.width(76.dp).fillMaxHeight()
                    .clip(GraphicCardShape).background(cardColor)
                    .padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                VerticalGainTrack(
                    db, enabled, EqNeonGreen, { onBandChange(idx, it) },
                    Modifier.weight(1f), thumbWidth = 32.dp, thumbHeight = 58.dp
                )
                Spacer(Modifier.height(10.dp))
                Text(String.format(Locale.US, "%.1f", db), color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, lineHeight = 14.sp)
                Text(EqPresets.FREQ_LABELS[idx], color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
