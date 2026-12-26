package com.localreel.app.feature.dsp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.model.ParametricBand
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class ColoredBandCurve(val color: Color, val db: FloatArray)

/**
 * Evaluates true combined magnitude response (dB) and per-band curves of Poweramp
 * Parametric or Graphic biquad filters across 64 log-spaced points from 20Hz to 20kHz.
 */
object EqCurveMath {
    private const val FS = 48_000.0
    private val EVAL_FREQS = DoubleArray(64) { i -> 20.0 * 1000.0.pow(i / 63.0) }
    private val EVAL_W = DoubleArray(64) { i -> 2.0 * PI * EVAL_FREQS[i] / FS }
    private val EVAL_COS_W = DoubleArray(64) { i -> cos(EVAL_W[i]) }
    private val EVAL_COS_2W = DoubleArray(64) { i -> cos(2.0 * EVAL_W[i]) }
    private val EVAL_SIN_W = DoubleArray(64) { i -> sin(EVAL_W[i]) }
    private val EVAL_SIN_2W = DoubleArray(64) { i -> sin(2.0 * EVAL_W[i]) }

    fun evaluateDsp(dsp: DspSettings): FloatArray {
        val bands = buildList {
            if (dsp.eqEnabled) {
                if (dsp.parametricMode) addAll(dsp.parametricBands)
                else dsp.bandsDb.forEachIndexed { idx, g ->
                    if (abs(g) > 0.05f) add(ParametricBand(3, 0, EqPresets.FREQ_HZ[idx], 1.41f, g, 0))
                }
            }
            if (dsp.toneEnabled && dsp.bassBoost > 0.01f) add(ParametricBand(0, 0, 110f, 0.707f, dsp.bassBoost * 9f, 0))
            if (dsp.toneEnabled && dsp.trebleBoost > 0.01f) add(ParametricBand(1, 0, 6500f, 0.707f, dsp.trebleBoost * 9f, 0))
        }
        return evaluateBands(bands, if (dsp.eqEnabled) dsp.preampDb else 0f)
    }

    /** Individual per-band curves for Poweramp's multi-colored parametric overlay. */
    fun evaluateDspBandCurves(dsp: DspSettings): List<ColoredBandCurve> {
        if (!dsp.eqEnabled || !dsp.parametricMode) return emptyList()
        return evaluatePerBand(dsp.parametricBands.ifEmpty { EqPresets.DEFAULT_PARAMETRIC_BANDS })
    }

    fun evaluatePreset(preset: EqPreset): FloatArray {
        val bands = if (preset.parametric) preset.parametricBands
        else preset.bandsDb.mapIndexedNotNull { i, g ->
            if (abs(g) > 0.05f) ParametricBand(3, 0, EqPresets.FREQ_HZ[i], 1.41f, g, 0) else null
        }
        return evaluateBands(bands, preset.preampDb)
    }

    /** Individual per-band curves for parametric preset mini previews. */
    fun evaluatePresetBandCurves(preset: EqPreset): List<ColoredBandCurve> {
        if (!preset.parametric) return emptyList()
        return evaluatePerBand(preset.parametricBands)
    }

    private fun evaluatePerBand(bands: List<ParametricBand>): List<ColoredBandCurve> {
        val result = ArrayList<ColoredBandCurve>(bands.size)
        bands.forEachIndexed { idx, b ->
            if (b.frequency < 15f || b.frequency >= FS * 0.48) return@forEachIndexed
            if ((b.type == 0 || b.type == 1 || b.type == 3) && abs(b.gain) < 0.05f) return@forEachIndexed
            val argb = if (b.color != 0) b.color else EqPresets.BAND_PALETTE[idx % EqPresets.BAND_PALETTE.size]
            val curve = FloatArray(EVAL_FREQS.size)
            accumulateBand(b, curve)
            result.add(ColoredBandCurve(Color(argb), curve))
        }
        return result
    }

    private fun evaluateBands(bands: List<ParametricBand>, preampDb: Float): FloatArray {
        val out = FloatArray(EVAL_FREQS.size) { preampDb }
        if (bands.isEmpty()) return out
        for (b in bands) accumulateBand(b, out)
        return out
    }

    private fun accumulateBand(b: ParametricBand, target: FloatArray) {
        if (b.frequency < 15f || b.frequency >= FS * 0.48) return
        if ((b.type == 0 || b.type == 1 || b.type == 3) && abs(b.gain) < 0.05f) return
        val c = biquadCoeffs(b.type, b.frequency.toDouble(), b.q.toDouble().coerceIn(0.1, 12.0), b.gain.toDouble())
        for (i in EVAL_FREQS.indices) {
            val cosW = EVAL_COS_W[i]; val cos2W = EVAL_COS_2W[i]
            val sinW = EVAL_SIN_W[i]; val sin2W = EVAL_SIN_2W[i]
            val numRe = c[0] + c[1] * cosW + c[2] * cos2W
            val numIm = -(c[1] * sinW + c[2] * sin2W)
            val denRe = 1.0 + c[3] * cosW + c[4] * cos2W
            val denIm = -(c[3] * sinW + c[4] * sin2W)
            val magSq = ((numRe * numRe + numIm * numIm) / (denRe * denRe + denIm * denIm).coerceAtLeast(1e-12)).coerceAtLeast(1e-8)
            target[i] += (10.0 * log10(magSq)).toFloat()
        }
    }

    private fun biquadCoeffs(type: Int, freq: Double, q: Double, gainDb: Double): DoubleArray {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freq / FS
        val cosW = cos(w0); val sinW = sin(w0); val alpha = sinW / (2.0 * q); val t = 2.0 * sqrt(a) * alpha
        val b0: Double; val b1: Double; val b2: Double; val a0: Double; val a1: Double; val a2: Double
        when (type) {
            0 -> { // Low Shelf
                a0 = (a + 1) + (a - 1) * cosW + t; b0 = a * ((a + 1) - (a - 1) * cosW + t)
                b1 = 2 * a * ((a - 1) - (a + 1) * cosW); b2 = a * ((a + 1) - (a - 1) * cosW - t)
                a1 = -2 * ((a - 1) + (a + 1) * cosW); a2 = (a + 1) + (a - 1) * cosW - t
            }
            1 -> { // High Shelf
                a0 = (a + 1) - (a - 1) * cosW + t; b0 = a * ((a + 1) + (a - 1) * cosW + t)
                b1 = -2 * a * ((a - 1) + (a + 1) * cosW); b2 = a * ((a + 1) + (a - 1) * cosW - t)
                a1 = 2 * ((a - 1) - (a + 1) * cosW); a2 = (a + 1) - (a - 1) * cosW - t
            }
            2 -> { // Low Pass
                a0 = 1 + alpha; b0 = (1 - cosW) / 2; b1 = 1 - cosW; b2 = (1 - cosW) / 2; a1 = -2 * cosW; a2 = 1 - alpha
            }
            4 -> { // High Pass
                a0 = 1 + alpha; b0 = (1 + cosW) / 2; b1 = -(1 + cosW); b2 = (1 + cosW) / 2; a1 = -2 * cosW; a2 = 1 - alpha
            }
            5 -> { // Band Pass
                a0 = 1 + alpha; b0 = alpha; b1 = 0.0; b2 = -alpha; a1 = -2 * cosW; a2 = 1 - alpha
            }
            else -> { // Peaking Bell
                a0 = 1 + alpha / a; b0 = 1 + alpha * a; b1 = -2 * cosW; b2 = 1 - alpha * a; a1 = -2 * cosW; a2 = 1 - alpha / a
            }
        }
        return doubleArrayOf(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }
}

private val GraphicNeon = Color(0xFF52FF00)
private val SumWhite = Color(0xFFF4F7FC)
private val DisabledLine = Color(0xFF5A6780)

@Composable
fun EqFrequencyCurveGraph(
    curveDb: FloatArray,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    mini: Boolean = false,
    bandCurves: List<ColoredBandCurve> = emptyList(),
    scrollFraction: Float = 0f,
    viewportFraction: Float = 0f,
    scrollState: ScrollState? = null
) {
    val linePath = remember { Path() }
    val fillPath = remember { Path() }
    Canvas(modifier = modifier) {
        val midY = size.height / 2f
        val maxDb = 15f
        val verticalSpan = size.height * (if (mini) 0.44f else 0.45f)

        // Subtle 0 dB reference line
        drawLine(
            color = if (mini) Color(0x22FFFFFF) else Color(0x2EFFFFFF),
            start = Offset(0f, midY),
            end = Offset(size.width, midY),
            strokeWidth = if (mini) 1f else 1.25f
        )

        if (curveDb.isEmpty()) return@Canvas

        fun buildSmoothPaths(samples: FloatArray) {
            linePath.reset()
            fillPath.reset()
            val n = samples.size
            val stepX = size.width / (n - 1).coerceAtLeast(1)
            var prevX = 0f
            var prevY = midY - (samples[0].coerceIn(-maxDb, maxDb) / maxDb) * verticalSpan
            linePath.moveTo(prevX, prevY)
            fillPath.moveTo(0f, midY)
            fillPath.lineTo(prevX, prevY)

            for (i in 1 until n) {
                val x = i * stepX
                val y = midY - (samples[i].coerceIn(-maxDb, maxDb) / maxDb) * verticalSpan
                val midX = (prevX + x) * 0.5f
                val midPointY = (prevY + y) * 0.5f
                linePath.quadraticTo(prevX, prevY, midX, midPointY)
                fillPath.quadraticTo(prevX, prevY, midX, midPointY)
                prevX = x
                prevY = y
            }
            linePath.lineTo(prevX, prevY)
            fillPath.lineTo(prevX, prevY)
            fillPath.lineTo(size.width, midY)
            fillPath.close()
        }

        val hasPerBand = bandCurves.isNotEmpty()
        if (hasPerBand) {
            val bandStroke = (if (mini) 1.05.dp else 1.4.dp).toPx()
            val fillAlpha = when {
                !enabled -> 0.08f
                mini -> 0.22f
                else -> 0.24f
            }
            val strokeAlpha = if (enabled) 0.92f else 0.35f
            for (bc in bandCurves) {
                if (bc.db.isEmpty()) continue
                buildSmoothPaths(bc.db)
                drawPath(fillPath, color = bc.color.copy(alpha = fillAlpha))
                drawPath(
                    path = linePath,
                    color = bc.color.copy(alpha = strokeAlpha),
                    style = Stroke(width = bandStroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }

        buildSmoothPaths(curveDb)
        if (!hasPerBand && enabled) {
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        GraphicNeon.copy(alpha = if (mini) 0.20f else 0.24f),
                        GraphicNeon.copy(alpha = 0.03f),
                        GraphicNeon.copy(alpha = if (mini) 0.20f else 0.24f)
                    )
                )
            )
        }

        val mainStroke = when {
            mini && hasPerBand -> 1.25.dp.toPx()
            mini -> 1.45.dp.toPx()
            hasPerBand -> 2.0.dp.toPx()
            else -> 2.1.dp.toPx()
        }
        val mainColor = when {
            !enabled -> DisabledLine
            hasPerBand -> SumWhite
            else -> GraphicNeon
        }
        drawPath(
            path = linePath,
            color = mainColor,
            style = Stroke(width = mainStroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Poweramp sliding viewport thumb over the curve (read in draw phase so scrolling causes 0 recompositions).
        val liveVpFrac: Float
        val liveScrollFrac: Float
        if (scrollState != null) {
            val max = scrollState.maxValue
            val vp = scrollState.viewportSize
            liveScrollFrac = if (max > 0) (scrollState.value.toFloat() / max.toFloat()).coerceIn(0f, 1f) else 0f
            liveVpFrac = if (max > 0 && vp > 0) (vp.toFloat() / (vp + max).toFloat()).coerceIn(0.14f, 0.36f) else 0f
        } else {
            liveScrollFrac = scrollFraction
            liveVpFrac = viewportFraction
        }
        if (!mini && liveVpFrac > 0f) {
            val thumbW = (size.width * liveVpFrac).coerceIn(size.width * 0.14f, size.width * 0.36f)
            val left = (size.width - thumbW) * liveScrollFrac.coerceIn(0f, 1f)
            drawRoundRect(
                color = Color(0x28FFFFFF),
                topLeft = Offset(left, 2.dp.toPx()),
                size = Size(thumbW, size.height - 4.dp.toPx()),
                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
            )
        }
    }
}
