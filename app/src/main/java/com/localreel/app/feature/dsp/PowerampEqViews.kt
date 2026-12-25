package com.localreel.app.feature.dsp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.animation.splineBasedDecay
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.ParametricBand
import com.localreel.app.core.ui.ReelColors
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

private val NeonGreen = Color(0xFF52FF00)
private val ChipBlack = Color(0xFF0E121E)
private val PreampCard = Color(0xFF131928)

/** Black rounded value chip under a control, e.g. "Gain / 4.0", "Freq / 80". */
@Composable
fun EqValueChip(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(10.dp)).background(ChipBlack)
            .padding(horizontal = 12.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, lineHeight = 14.sp)
        Text(value, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, lineHeight = 17.sp)
    }
}

@Composable
fun PreampVerticalFader(
    preampDb: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.width(64.dp).fillMaxHeight().clip(RoundedCornerShape(26.dp))
            .background(PreampCard).padding(top = 18.dp, bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        VerticalGainTrack(preampDb, enabled, NeonGreen, onChange, Modifier.weight(1f), thumbWidth = 34.dp, thumbHeight = 60.dp)
        Spacer(Modifier.height(12.dp))
        Text("Preamp", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(
            String.format(Locale.US, "%.1f", preampDb),
            color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold
        )
    }
}

/**
 * The EQ pages live in a HorizontalPager whose nested-scroll connection
 * pre-consumes horizontal deltas, so a plain horizontalScroll strip inside
 * it never moves (pager steals the drag / flips page). This connection sits
 * between the strip's scrollable and the pager: it consumes horizontal
 * scroll/fling first and applies it to the strip, leaving vertical deltas
 * for the page's verticalScroll and horizontal deltas at the strip's ends
 * for the pager (swipe past last band -> next page).
 */
@Composable
private fun Modifier.bandHorizontalNestedScroll(state: ScrollState): Modifier {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val connection = remember(state, scope, density) {
        val decay = splineBasedDecay<Float>(density)
        object : NestedScrollConnection {
            private fun canScroll(deltaX: Float): Boolean =
                if (deltaX > 0f) state.value > 0 else state.value < state.maxValue

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.x == 0f || !canScroll(available.x)) return Offset.Zero
                val consumedScroll = state.dispatchRawDelta(-available.x)
                return Offset(-consumedScroll, 0f)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (available.x == 0f || !canScroll(available.x)) return Velocity.Zero
                val distance = decay.calculateTargetValue(0f, -available.x)
                scope.launch { delay(60); runCatching { state.animateScrollBy(distance, tween(durationMillis = 450)) } }
                return Velocity(available.x, 0f)
            }
        }
    }
    return this.nestedScroll(connection)
}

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
        modifier = modifier.fillMaxHeight().bandHorizontalNestedScroll(scrollState).horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        bands.forEachIndexed { idx, band ->
            val cardColor = remember(band.color, idx) {
                val argb = if (band.color != 0) band.color else EqPresets.BAND_PALETTE[idx % EqPresets.BAND_PALETTE.size]
                Color(argb)
            }
            val typeLabel = when (band.type) {
                0 -> "LS"; 1 -> "HS"; 2 -> "LP"; 4 -> "HP"; 5 -> "BP"; else -> "PK"
            }
            val chLabel = when (band.channels) { 1 -> "L"; 2 -> "R"; else -> "L+R" }
            val freqNorm = ((log10(band.frequency.coerceIn(20f, 20_000f) / 20f)) / 3f).coerceIn(0f, 1f)
            val freqText = if (band.frequency >= 1000f) String.format(Locale.US, "%.2fK", band.frequency / 1000f) else "${band.frequency.toInt()}"
            val qNorm = ((band.q.coerceIn(0.1f, 10f) - 0.1f) / 9.9f).coerceIn(0f, 1f)

            Box(
                modifier = Modifier.width(232.dp).fillMaxHeight()
                    .clip(RoundedCornerShape(26.dp)).background(cardColor)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    // Gain fader column
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(66.dp).fillMaxHeight()
                    ) {
                        VerticalGainTrack(
                            band.gain, enabled, NeonGreen,
                            { g -> onUpdateBand(idx, band.copy(gain = g)) },
                            Modifier.weight(1f), thumbWidth = 36.dp, thumbHeight = 64.dp
                        )
                        Spacer(Modifier.height(12.dp))
                        Text("Gain", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, lineHeight = 15.sp)
                        Text(String.format(Locale.US, "%.1f", band.gain), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 15.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    // Channel/type pills + Q/Freq knobs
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
                            size = 78.dp, accentColor = if (band.frequency >= 1000f) NeonGreen else Color(0xFF3B82F6),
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

        // Add Parametric Band card
        Box(
            modifier = Modifier.width(64.dp).fillMaxHeight().clip(RoundedCornerShape(28.dp))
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
        modifier = Modifier.width(88.dp).height(32.dp).clip(RoundedCornerShape(16.dp))
            .background(ChipBlack).border(1.25.dp, Color(0xFF889BC0), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}


@Composable
private fun FilterTypePill(type: Int, onClick: () -> Unit) {
    Box(
        modifier = Modifier.width(88.dp).height(32.dp).clip(RoundedCornerShape(16.dp)).background(ChipBlack)
            .border(1.25.dp, Color(0xFF889BC0), RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(width = 48.dp, height = 18.dp)) {
            val w = size.width; val h = size.height; val baseY = h * 0.82f; val topY = h * 0.16f
            val path = Path().apply {
                when (type) {
                    0 -> { moveTo(0f, topY); lineTo(w*0.34f, topY); cubicTo(w*0.50f, topY, w*0.50f, baseY, w*0.68f, baseY); lineTo(w, baseY) }
                    1 -> { moveTo(0f, baseY); lineTo(w*0.32f, baseY); cubicTo(w*0.50f, baseY, w*0.50f, topY, w*0.66f, topY); lineTo(w, topY) }
                    2 -> { moveTo(0f, topY); lineTo(w*0.52f, topY); cubicTo(w*0.74f, topY, w*0.82f, h*0.45f, w, baseY) }
                    4 -> { moveTo(0f, baseY); cubicTo(w*0.18f, h*0.45f, w*0.26f, topY, w*0.48f, topY); lineTo(w, topY) }
                    5 -> { moveTo(0f, baseY); cubicTo(w*0.22f, baseY, w*0.28f, topY, w*0.50f, topY); cubicTo(w*0.72f, topY, w*0.78f, baseY, w, baseY) }
                    else -> { moveTo(0f, baseY); lineTo(w*0.18f, baseY); cubicTo(w*0.34f, baseY, w*0.38f, topY, w*0.50f, topY); cubicTo(w*0.62f, topY, w*0.66f, baseY, w*0.82f, baseY); lineTo(w, baseY) }
                }
            }
            drawPath(path, Color.White, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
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
        modifier = modifier.fillMaxHeight().bandHorizontalNestedScroll(scrollState).horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        bandsDb.forEachIndexed { idx, db ->
            val cardColor = Color(EqPresets.BAND_PALETTE[idx % EqPresets.BAND_PALETTE.size])
            Column(
                modifier = Modifier.width(76.dp).fillMaxHeight()
                    .clip(RoundedCornerShape(28.dp)).background(cardColor)
                    .padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                VerticalGainTrack(
                    db, enabled, NeonGreen, { onBandChange(idx, it) },
                    Modifier.weight(1f), thumbWidth = 32.dp, thumbHeight = 58.dp
                )
                Spacer(Modifier.height(10.dp))
                Text(String.format(Locale.US, "%.1f", db), color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, lineHeight = 14.sp)
                Text(
                    EqPresets.FREQ_LABELS[idx], color = Color.White,
                    fontSize = 14.sp, fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * Poweramp-style vertical fader: thin centre line, neon fill below the
 * thumb, large oval thumb with a dash. Drag (or tap-drag) to set,
 * double-tap resets to 0 dB. Range -15..+15 dB.
 */
@Composable
fun VerticalGainTrack(
    db: Float,
    enabled: Boolean,
    accent: Color,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    thumbWidth: Dp = 36.dp,
    thumbHeight: Dp = 64.dp
) {
    var heightPx by remember { mutableIntStateOf(1) }
    val latestChange by rememberUpdatedState(onChange)
    val frac = ((db + 15f) / 30f).coerceIn(0f, 1f)

    fun setFromY(y: Float) {
        val ratio = 1f - (y / heightPx.toFloat()).coerceIn(0f, 1f)
        latestChange((ratio * 30f - 15f).coerceIn(-15f, 15f))
    }

    BoxWithConstraints(
        modifier = modifier
            .width(56.dp)
            .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { latestChange(0f) }) }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { setFromY(it.y) },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        setFromY(change.position.y)
                    }
                )
            }
    ) {
        val trackH = maxHeight
        val thumbTop = (trackH - thumbHeight) * (1f - frac)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val top = thumbHeight.toPx() / 2f
            val bottom = size.height - thumbHeight.toPx() / 2f
            val thumbY = top + (bottom - top) * (1f - frac)
            // Centre line
            drawLine(
                Color(0xFF6B7280), Offset(cx, top), Offset(cx, bottom),
                strokeWidth = 3f, cap = StrokeCap.Round
            )
            // Neon fill below thumb
            if (enabled && thumbY < bottom) {
                drawLine(
                    accent, Offset(cx, thumbY), Offset(cx, bottom),
                    strokeWidth = 4f, cap = StrokeCap.Round
                )
            }
            // End ticks
            listOf(top, (top+bottom)/2f, bottom).forEach { y ->
                drawLine(Color(0xFF9CA3AF), Offset(cx - 26f, y), Offset(cx - 14f, y), strokeWidth = 3f)
                drawLine(Color(0xFF9CA3AF), Offset(cx + 14f, y), Offset(cx + 26f, y), strokeWidth = 3f)
            }
        }
        // Oval thumb
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = thumbTop)
                .size(thumbWidth, thumbHeight)
                .clip(RoundedCornerShape(thumbWidth / 2))
                .background(Color(0xFF141A2E))
                .border(2.dp, Color(0xFF5B6B8C), RoundedCornerShape(thumbWidth / 2)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier.width(18.dp).height(4.dp)
                    .clip(RoundedCornerShape(2.dp)).background(Color(0xFF8FA3C8))
            )
        }
    }
}
