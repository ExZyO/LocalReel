package com.localreel.app.feature.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.localreel.app.core.model.DspSettings
import com.localreel.app.feature.dsp.EqPresets
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Studio-grade 32-bit float Media3 AudioProcessor:
 * - Full Parametric EQ (up to 30 arbitrary bands: Low/High Shelf, Peaking, Low/High/Band Pass, exact Q & L/R routing)
 * - 10-Band Graphic EQ + Preamp (-15..+15 dB) + Tone Bass/Treble shelves
 * - Balance (L/R), Mono downmix, Mid/Side Stereo Expand
 * - Auto-Level AGC, Night Mode 4:1 Compressor, Auto-Skip Silence detector, toggleable Soft-Clipping Limiter
 */
@OptIn(UnstableApi::class)
class ReelAudioProcessor : BaseAudioProcessor() {

    @Volatile private var settings: DspSettings = DspSettings()
    @Volatile private var coeffsDirty: Boolean = true
    @Volatile private var resetPending: Boolean = false
    @Volatile var isCurrentlySilent: Boolean = false
        private set

    private var sampleRate: Int = 48_000
    private var channelCount: Int = 2
    private var isFloatPcm: Boolean = true
    private var frameScratch = FloatArray(MAX_CH)
    private var silentFrameCount: Int = 0

    private val b0 = FloatArray(MAX_FILTERS)
    private val b1 = FloatArray(MAX_FILTERS)
    private val b2 = FloatArray(MAX_FILTERS)
    private val a1 = FloatArray(MAX_FILTERS)
    private val a2 = FloatArray(MAX_FILTERS)
    private val filterChannel = IntArray(MAX_FILTERS) // 0=L+R, 1=L, 2=R
    private var activeFilterCount: Int = 0
    private var z1 = FloatArray(MAX_FILTERS * MAX_CH)
    private var z2 = FloatArray(MAX_FILTERS * MAX_CH)

    private var agcRms: Float = TARGET_RMS
    private var agcGain: Float = 1f
    private var compEnv: Float = 0f
    private var smoothedGain: Float = 1f

    fun updateSettings(next: DspSettings) {
        if (next != settings) {
            settings = next
            coeffsDirty = true
            if (!next.skipSilence) { silentFrameCount = 0; isCurrentlySilent = false }
        }
    }

    fun resetEnvelope() { isCurrentlySilent = false; resetPending = true }

    private fun performResetOnAudioThread() {
        resetPending = false; agcRms = TARGET_RMS; agcGain = 1f; compEnv = 0f; smoothedGain = 1f
        silentFrameCount = 0; isCurrentlySilent = false; z1.fill(0f); z2.fill(0f)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val enc = inputAudioFormat.encoding
        if (enc != C.ENCODING_PCM_FLOAT && enc != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        channelCount = inputAudioFormat.channelCount.coerceIn(1, MAX_CH)
        isFloatPcm = enc == C.ENCODING_PCM_FLOAT
        if (frameScratch.size < channelCount) frameScratch = FloatArray(channelCount)
        coeffsDirty = true
        resetEnvelope()
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        if (resetPending) performResetOnAudioThread()
        val s = settings
        if (coeffsDirty) rebuildFilters(s)

        val anyFilter = activeFilterCount > 0
        val anyPreamp = s.eqEnabled && abs(s.preampDb) > 0.05f
        val anySpatial = (s.stereoExpand > 0.01f || abs(s.balance) > 0.01f || s.mono) && channelCount == 2
        val anyDyn = s.volumeBoost > 0 || s.autoLevel || s.nightMode

        if (!anyFilter && !anyPreamp && !anySpatial && !anyDyn && !s.skipSilence) {
            isCurrentlySilent = false
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }

        val channels = channelCount
        val bytesPerSample = if (isFloatPcm) 4 else 2
        val frameBytes = bytesPerSample * channels
        val frameCount = remaining / frameBytes
        if (frameCount <= 0) return

        val out = replaceOutputBuffer(frameCount * frameBytes)
        val preampGain = if (anyPreamp) 10f.pow(s.preampDb / 20f) else 1f
        val boostGain = if (s.volumeBoost > 0) 10f.pow(s.volumeBoost * 0.0075f) else 1f
        val stereoWidth = 1f + s.stereoExpand * 0.75f
        val leftBal = (1f - s.balance.coerceAtLeast(0f)).coerceIn(0f, 1f)
        val rightBal = (1f + s.balance.coerceAtMost(0f)).coerceIn(0f, 1f)
        val silenceHoldFrames = (sampleRate * 0.35f).toInt()

        val smoothAlpha = coeff(0.015f)
        val agcAttack = coeff(0.08f); val agcRelease = coeff(0.55f)
        val compAttack = coeff(0.008f); val compRelease = coeff(0.14f)
        val scratch = frameScratch

        for (f in 0 until frameCount) {
            var sumSq = 0f; var peak = 0f
            for (c in 0 until channels) {
                var sample = (if (isFloatPcm) inputBuffer.getFloat() else inputBuffer.getShort() / 32768f) * preampGain
                if (anyFilter) sample = processFilters(sample, c)
                scratch[c] = sample
            }

            if (anySpatial) {
                if (s.mono) {
                    val m = 0.5f * (scratch[0] + scratch[1])
                    scratch[0] = m; scratch[1] = m
                } else if (s.stereoExpand > 0.01f) {
                    val mid = 0.5f * (scratch[0] + scratch[1])
                    val side = 0.5f * (scratch[0] - scratch[1]) * stereoWidth
                    scratch[0] = mid + side; scratch[1] = mid - side
                }
                scratch[0] *= leftBal; scratch[1] *= rightBal
            }

            for (c in 0 until channels) {
                val v = scratch[c]
                sumSq += v * v
                val av = abs(v); if (av > peak) peak = av
            }

            val frameRms = sqrt(sumSq / channels)
            if (s.skipSilence) {
                if (frameRms < SILENCE_SKIP_RMS) { if (silentFrameCount < silenceHoldFrames) silentFrameCount++ }
                else silentFrameCount = 0
            }

            val desiredAgc = if (s.autoLevel) {
                if (frameRms > NOISE_GATE_RMS) {
                    val alpha = if (frameRms > agcRms) agcAttack else agcRelease
                    agcRms += (frameRms - agcRms) * alpha
                    agcGain = (TARGET_RMS / agcRms.coerceAtLeast(0.018f)).coerceIn(0.55f, 3.2f)
                }
                agcGain
            } else { agcGain = 1f; 1f }

            val desiredComp = if (s.nightMode) {
                val cAlpha = if (peak > compEnv) compAttack else compRelease
                compEnv += (peak - compEnv) * cAlpha
                val reduced = if (compEnv > COMP_THRESHOLD) (COMP_THRESHOLD + (compEnv - COMP_THRESHOLD) / COMP_RATIO) / compEnv else 1f
                reduced * COMP_MAKEUP
            } else { compEnv = 0f; 1f }

            val targetGain = boostGain * desiredAgc * desiredComp
            smoothedGain += (targetGain - smoothedGain) * smoothAlpha

            for (c in 0 until channels) {
                val scaled = scratch[c] * smoothedGain
                val finalSample = if (s.limiterEnabled) softLimit(scaled) else scaled.coerceIn(-1f, 1f)
                if (isFloatPcm) out.putFloat(finalSample)
                else out.putShort((finalSample * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
            }
        }
        isCurrentlySilent = s.skipSilence && silentFrameCount >= silenceHoldFrames
        out.flip()
    }

    private fun processFilters(input: Float, ch: Int): Float {
        var x = input
        for (i in 0 until activeFilterCount) {
            val route = filterChannel[i]
            if (route == 1 && ch != 0) continue
            if (route == 2 && ch != 1) continue
            val idx = i * MAX_CH + ch
            val y = b0[i] * x + z1[idx]
            z1[idx] = b1[i] * x - a1[i] * y + z2[idx]
            z2[idx] = b2[i] * x - a2[i] * y
            x = y
        }
        return x
    }

    private fun rebuildFilters(s: DspSettings) {
        coeffsDirty = false
        var count = 0
        val nyquist = sampleRate * 0.47f

        if (s.eqEnabled) {
            if (s.parametricMode) {
                for (band in s.parametricBands) {
                    if (count >= MAX_FILTERS - 2) break
                    if (band.frequency >= nyquist || band.frequency < 15f) continue
                    if ((band.type == 0 || band.type == 1 || band.type == 3) && abs(band.gain) < 0.05f) continue
                    configureFilter(count, band.type, band.frequency, band.q.coerceIn(0.1f, 12f), band.gain, band.channels)
                    count++
                }
            } else {
                for (i in 0 until 10) {
                    if (count >= MAX_FILTERS - 2) break
                    val db = s.bandsDb.getOrElse(i) { 0f }
                    val freq = EqPresets.FREQ_HZ[i]
                    if (abs(db) < 0.05f || freq >= nyquist) continue
                    configureFilter(count, 3, freq, 1.41f, db, 0)
                    count++
                }
            }
        }

        if (s.toneEnabled && s.bassBoost > 0.01f && count < MAX_FILTERS) {
            configureFilter(count++, 0, 110f, 0.707f, s.bassBoost * 9f, 0)
        }
        if (s.toneEnabled && s.trebleBoost > 0.01f && 6500f < nyquist && count < MAX_FILTERS) {
            configureFilter(count++, 1, 6500f, 0.707f, s.trebleBoost * 9f, 0)
        }
        activeFilterCount = count
    }

    private fun configureFilter(idx: Int, type: Int, freq: Float, q: Float, gainDb: Float, channel: Int) {
        filterChannel[idx] = channel
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freq / sampleRate
        val cosW = cos(w0)
        val sinW = sin(w0)
        val alpha = sinW / (2.0 * q)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val nb0: Double; val nb1: Double; val nb2: Double; val na0: Double; val na1: Double; val na2: Double
        when (type) {
            0 -> { // Low Shelf
                na0 = (a + 1) + (a - 1) * cosW + twoSqrtAAlpha
                nb0 = a * ((a + 1) - (a - 1) * cosW + twoSqrtAAlpha)
                nb1 = 2 * a * ((a - 1) - (a + 1) * cosW)
                nb2 = a * ((a + 1) - (a - 1) * cosW - twoSqrtAAlpha)
                na1 = -2 * ((a - 1) + (a + 1) * cosW)
                na2 = (a + 1) + (a - 1) * cosW - twoSqrtAAlpha
            }
            1 -> { // High Shelf
                na0 = (a + 1) - (a - 1) * cosW + twoSqrtAAlpha
                nb0 = a * ((a + 1) + (a - 1) * cosW + twoSqrtAAlpha)
                nb1 = -2 * a * ((a - 1) + (a + 1) * cosW)
                nb2 = a * ((a + 1) + (a - 1) * cosW - twoSqrtAAlpha)
                na1 = 2 * ((a - 1) - (a + 1) * cosW)
                na2 = (a + 1) - (a - 1) * cosW - twoSqrtAAlpha
            }
            2 -> { // Low Pass
                na0 = 1 + alpha; nb0 = (1 - cosW) / 2; nb1 = 1 - cosW; nb2 = (1 - cosW) / 2; na1 = -2 * cosW; na2 = 1 - alpha
            }
            4 -> { // High Pass
                na0 = 1 + alpha; nb0 = (1 + cosW) / 2; nb1 = -(1 + cosW); nb2 = (1 + cosW) / 2; na1 = -2 * cosW; na2 = 1 - alpha
            }
            5 -> { // Band Pass
                na0 = 1 + alpha; nb0 = alpha; nb1 = 0.0; nb2 = -alpha; na1 = -2 * cosW; na2 = 1 - alpha
            }
            else -> { // 3 = Peaking
                na0 = 1 + alpha / a; nb0 = 1 + alpha * a; nb1 = -2 * cosW; nb2 = 1 - alpha * a; na1 = -2 * cosW; na2 = 1 - alpha / a
            }
        }
        b0[idx] = (nb0 / na0).toFloat(); b1[idx] = (nb1 / na0).toFloat(); b2[idx] = (nb2 / na0).toFloat()
        a1[idx] = (na1 / na0).toFloat(); a2[idx] = (na2 / na0).toFloat()
    }

    private fun coeff(timeConstSec: Float): Float = (1f - exp(-1f / (sampleRate * timeConstSec))).coerceIn(0.00005f, 0.2f)

    private fun softLimit(x: Float): Float {
        val ax = abs(x)
        if (ax <= LIMIT_KNEE) return x
        return sign(x) * (LIMIT_KNEE + LIMIT_HEADROOM * tanh((ax - LIMIT_KNEE) / LIMIT_HEADROOM))
    }

    private companion object {
        const val MAX_FILTERS = 32; const val MAX_CH = 8
        const val TARGET_RMS = 0.16f; const val NOISE_GATE_RMS = 0.004f; const val SILENCE_SKIP_RMS = 0.016f
        const val COMP_THRESHOLD = 0.16f; const val COMP_RATIO = 4.0f; const val COMP_MAKEUP = 1.65f
        const val LIMIT_KNEE = 0.85f; const val LIMIT_HEADROOM = 0.145f
    }
}
