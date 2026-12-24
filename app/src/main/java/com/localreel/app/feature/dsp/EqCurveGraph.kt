package com.localreel.app.feature.dsp

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.model.ParametricBand
import com.localreel.app.core.ui.ReelColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Evaluates true combined magnitude response (dB) of Poweramp Parametric or Graphic biquad filters
 * across 48 log-spaced points from 20Hz to 20kHz.
 */
object EqCurveMath {
    private const val FS = 48_000.0
    private val EVAL_FREQS = DoubleArray(48) { i -> 20.0 * 1000.0.pow(i / 47.0) }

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

    fun evaluatePreset(preset: EqPreset): FloatArray {
        val bands = if (preset.parametric) preset.parametricBands
        else preset.bandsDb.mapIndexedNotNull { i, g -> if (abs(g) > 0.05f) ParametricBand(3, 0, EqPresets.FREQ_HZ[i], 1.41f, g, 0) else null }
        return evaluateBands(bands, preset.preampDb)
    }

    private fun evaluateBands(bands: List<ParametricBand>, preampDb: Float): FloatArray {
        val out = FloatArray(EVAL_FREQS.size) { preampDb }
        if (bands.isEmpty()) return out

        for (b in bands) {
            if (b.frequency < 15f || b.frequency >= FS * 0.48) continue
            if ((b.type == 0 || b.type == 1 || b.type == 3) && abs(b.gain) < 0.05f) continue
            val c = biquadCoeffs(b.type, b.frequency.toDouble(), b.q.toDouble().coerceIn(0.1, 12.0), b.gain.toDouble())
            for (i in EVAL_FREQS.indices) {
                val w = 2.0 * PI * EVAL_FREQS[i] / FS
                val cosW = cos(w); val cos2W = cos(2.0 * w)
                val sinW = sin(w); val sin2W = sin(2.0 * w)
                val numRe = c[0] + c[1] * cosW + c[2] * cos2W
                val numIm = -(c[1] * sinW + c[2] * sin2W)
                val denRe = 1.0 + c[3] * cosW + c[4] * cos2W
                val denIm = -(c[3] * sinW + c[4] * sin2W)
                val magSq = ((numRe * numRe + numIm * numIm) / (denRe * denRe + denIm * denIm).coerceAtLeast(1e-12)).coerceAtLeast(1e-8)
                out[i] += (10.0 * log10(magSq)).toFloat()
            }
        }
        return out
    }

    private fun biquadCoeffs(type: Int, freq: Double, q: Double, gainDb: Double): DoubleArray {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freq / FS
        val cosW = cos(w0); val sinW = sin(w0); val alpha = sinW / (2.0 * q); val t = 2.0 * sqrt(a) * alpha
        val b0: Double; val b1: Double; val b2: Double; val a0: Double; val a1: Double; val a2: Double
        when (type) {
            0 -> {
                a0 = (a + 1) + (a - 1) * cosW + t; b0 = a * ((a + 1) - (a - 1) * cosW + t)
                b1 = 2 * a * ((a - 1) - (a + 1) * cosW); b2 = a * ((a + 1) - (a - 1) * cosW - t)
                a1 = -2 * ((a - 1) + (a + 1) * cosW); a2 = (a + 1) + (a - 1) * cosW - t
            }
            1 -> {
                a0 = (a + 1) - (a - 1) * cosW + t; b0 = a * ((a + 1) + (a - 1) * cosW + t)
                b1 = -2 * a * ((a - 1) + (a + 1) * cosW); b2 = a * ((a + 1) + (a - 1) * cosW - t)
                a1 = 2 * ((a - 1) - (a + 1) * cosW); a2 = (a + 1) - (a - 1) * cosW - t
            }
            2 -> { a0 = 1 + alpha; b0 = (1 - cosW) / 2; b1 = 1 - cosW; b2 = (1 - cosW) / 2; a1 = -2 * cosW; a2 = 1 - alpha }
            4 -> { a0 = 1 + alpha; b0 = (1 + cosW) / 2; b1 = -(1 + cosW); b2 = (1 + cosW) / 2; a1 = -2 * cosW; a2 = 1 - alpha }
            else -> { a0 = 1 + alpha / a; b0 = 1 + alpha * a; b1 = -2 * cosW; b2 = 1 - alpha * a; a1 = -2 * cosW; a2 = 1 - alpha / a }
        }
        return doubleArrayOf(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }
}

@Composable
fun EqFrequencyCurveGraph(
    curveDb: FloatArray,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    mini: Boolean = false
) {
    val lineBrush = remember(enabled) {
        if (enabled) Brush.horizontalGradient(listOf(Color(0xFF3B82F6), Color(0xFF34D399), Color(0xFFFBBF24)))
        else Brush.horizontalGradient(listOf(Color(0xFF475569), Color(0xFF64748B)))
    }
    Canvas(modifier = modifier) {
        val midY = size.height / 2f
        val maxDb = 15f
        if (!mini) {
            drawLine(Color(0x33FFFFFF), Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1f)
        }
        if (curveDb.isEmpty()) return@Canvas

        val path = Path()
        val fillPath = Path()
        val stepX = size.width / (curveDb.size - 1).coerceAtLeast(1)
        curveDb.forEachIndexed { idx, db ->
            val x = idx * stepX
            val y = (midY - (db.coerceIn(-maxDb, maxDb) / maxDb) * (size.height * 0.44f))
            if (idx == 0) {
                path.moveTo(x, y)
                fillPath.moveTo(x, midY)
                fillPath.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(size.width, midY)
        fillPath.close()

        if (!mini && enabled) {
            drawPath(fillPath, Brush.horizontalGradient(listOf(Color(0x283B82F6), Color(0x2834D399), Color(0x28FBBF24))))
        }
        drawPath(path, brush = lineBrush, style = Stroke(width = if (mini) 2.2f else 3.2f, cap = StrokeCap.Round))
    }
}
