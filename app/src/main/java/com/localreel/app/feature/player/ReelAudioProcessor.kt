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
 * Zero-allocation 32-bit float Media3 AudioProcessor:
 * - 10-band RBJ peaking biquad EQ + Bass/Treble tone shelves + AutoEQ
 * - Mid/Side Stereo Expand
 * - Auto-Leveling (AGC) + Night Mode 4:1 compressor + Soft-clipping Boost (+15 dB)
 * - Real-time RMS silence detector for Smart Auto-Skip Silence
 */
@OptIn(UnstableApi::class)
class ReelAudioProcessor : BaseAudioProcessor() {

    @Volatile private var settings: DspSettings = DspSettings()
    @Volatile private var coeffsDirty: Boolean = true
    @Volatile var isCurrentlySilent: Boolean = false
        private set

    private var sampleRate: Int = 48_000
    private var channelCount: Int = 2
    private var isFloatPcm: Boolean = true
    private var frameScratch = FloatArray(8)
    private var silentFrameCount: Int = 0

    private val b0 = FloatArray(NUM_FILTERS)
    private val b1 = FloatArray(NUM_FILTERS)
    private val b2 = FloatArray(NUM_FILTERS)
    private val a1 = FloatArray(NUM_FILTERS)
    private val a2 = FloatArray(NUM_FILTERS)
    private val activeFilter = BooleanArray(NUM_FILTERS)
    private var z1 = FloatArray(NUM_FILTERS * MAX_CH)
    private var z2 = FloatArray(NUM_FILTERS * MAX_CH)

    private var agcRms: Float = TARGET_RMS
    private var agcGain: Float = 1f
    private var compEnv: Float = 0f
    private var smoothedGain: Float = 1f

    fun updateSettings(next: DspSettings) {
        if (next != settings) {
            settings = next
            coeffsDirty = true
            if (!next.skipSilence) {
                silentFrameCount = 0
                isCurrentlySilent = false
            }
        }
    }

    fun resetEnvelope() {
        agcRms = TARGET_RMS; agcGain = 1f; compEnv = 0f; smoothedGain = 1f
        silentFrameCount = 0; isCurrentlySilent = false
        z1.fill(0f); z2.fill(0f)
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

        val s = settings
        val anyEq = s.eqEnabled && s.bandsDb.any { abs(it) > 0.1f }
        val anyTone = s.bassBoost > 0.01f || s.trebleBoost > 0.01f
        val anyStereo = s.stereoExpand > 0.01f && channelCount == 2
        val anyDyn = s.volumeBoost > 0 || s.autoLevel || s.nightMode

        if (!anyEq && !anyTone && !anyStereo && !anyDyn && !s.skipSilence) {
            isCurrentlySilent = false
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }

        if (coeffsDirty) rebuildFilters(s)

        val channels = channelCount
        val bytesPerSample = if (isFloatPcm) 4 else 2
        val frameBytes = bytesPerSample * channels
        val frameCount = remaining / frameBytes
        if (frameCount <= 0) return

        val out = replaceOutputBuffer(frameCount * frameBytes)
        val boostGain = if (s.volumeBoost > 0) 10f.pow(s.volumeBoost * 0.0075f) else 1f
        val stereoWidth = 1f + s.stereoExpand * 0.75f
        val silenceHoldFrames = (sampleRate * 0.35f).toInt()

        val smoothAlpha = coeff(0.015f)
        val agcAttack = coeff(0.08f); val agcRelease = coeff(0.55f)
        val compAttack = coeff(0.008f); val compRelease = coeff(0.14f)
        val scratch = frameScratch
        val needProcessing = anyEq || anyTone || anyStereo || anyDyn

        for (f in 0 until frameCount) {
            var sumSq = 0f; var peak = 0f
            for (c in 0 until channels) {
                var sample = if (isFloatPcm) inputBuffer.getFloat() else inputBuffer.getShort() / 32768f
                if (anyEq || anyTone) sample = processFilters(sample, c)
                scratch[c] = sample
            }

            if (anyStereo) {
                val mid = 0.5f * (scratch[0] + scratch[1])
                val side = 0.5f * (scratch[0] - scratch[1]) * stereoWidth
                scratch[0] = mid + side; scratch[1] = mid - side
            }

            for (c in 0 until channels) {
                val v = scratch[c]
                sumSq += v * v
                val av = abs(v)
                if (av > peak) peak = av
            }

            val frameRms = sqrt(sumSq / channels)
            if (s.skipSilence) {
                if (frameRms < SILENCE_SKIP_RMS) {
                    if (silentFrameCount < silenceHoldFrames) silentFrameCount++
                } else {
                    silentFrameCount = 0
                }
            }

            if (needProcessing) {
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
                    val processed = softLimit(scratch[c] * smoothedGain)
                    if (isFloatPcm) out.putFloat(processed)
                    else out.putShort((processed * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
                }
            } else {
                for (c in 0 until channels) {
                    val v = scratch[c]
                    if (isFloatPcm) out.putFloat(v)
                    else out.putShort((v * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
                }
            }
        }
        isCurrentlySilent = s.skipSilence && silentFrameCount >= silenceHoldFrames
        out.flip()
    }

    private fun processFilters(input: Float, ch: Int): Float {
        var x = input
        for (i in 0 until NUM_FILTERS) {
            if (!activeFilter[i]) continue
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
        val nyquist = sampleRate * 0.45f
        for (i in 0 until 10) {
            val db = if (s.eqEnabled) s.bandsDb.getOrElse(i) { 0f } else 0f
            val freq = EqPresets.FREQ_HZ[i]
            if (abs(db) < 0.1f || freq >= nyquist) activeFilter[i] = false
            else { setPeakingEq(i, freq, 1.41f, db); activeFilter[i] = true }
        }
        if (s.bassBoost > 0.01f) { setShelf(10, 110f, s.bassBoost * 9f, false); activeFilter[10] = true } else activeFilter[10] = false
        if (s.trebleBoost > 0.01f && 6500f < nyquist) { setShelf(11, 6500f, s.trebleBoost * 9f, true); activeFilter[11] = true } else activeFilter[11] = false
    }

    private fun setPeakingEq(idx: Int, freq: Float, q: Float, gainDb: Float) {
        val a = 10.0.pow(gainDb / 40.0); val w0 = 2.0 * PI * freq / sampleRate
        val cosW = cos(w0); val alpha = sin(w0) / (2.0 * q); val a0 = 1.0 + alpha / a
        b0[idx] = ((1.0 + alpha * a) / a0).toFloat(); b1[idx] = ((-2.0 * cosW) / a0).toFloat()
        b2[idx] = ((1.0 - alpha * a) / a0).toFloat(); a1[idx] = ((-2.0 * cosW) / a0).toFloat()
        a2[idx] = ((1.0 - alpha / a) / a0).toFloat()
    }

    private fun setShelf(idx: Int, freq: Float, gainDb: Float, isHigh: Boolean) {
        val a = 10.0.pow(gainDb / 40.0); val w0 = 2.0 * PI * freq / sampleRate
        val cosW = cos(w0); val alpha = sin(w0) / 2.0 * sqrt(2.0); val t = 2.0 * sqrt(a) * alpha
        if (!isHigh) {
            val a0 = (a + 1) + (a - 1) * cosW + t
            b0[idx] = (a * ((a + 1) - (a - 1) * cosW + t) / a0).toFloat()
            b1[idx] = (2 * a * ((a - 1) - (a + 1) * cosW) / a0).toFloat()
            b2[idx] = (a * ((a + 1) - (a - 1) * cosW - t) / a0).toFloat()
            a1[idx] = (-2 * ((a - 1) + (a + 1) * cosW) / a0).toFloat()
            a2[idx] = (((a + 1) + (a - 1) * cosW - t) / a0).toFloat()
        } else {
            val a0 = (a + 1) - (a - 1) * cosW + t
            b0[idx] = (a * ((a + 1) + (a - 1) * cosW + t) / a0).toFloat()
            b1[idx] = (-2 * a * ((a - 1) + (a + 1) * cosW) / a0).toFloat()
            b2[idx] = (a * ((a + 1) + (a - 1) * cosW - t) / a0).toFloat()
            a1[idx] = (2 * ((a - 1) - (a + 1) * cosW) / a0).toFloat()
            a2[idx] = (((a + 1) - (a - 1) * cosW - t) / a0).toFloat()
        }
    }

    private fun coeff(timeConstSec: Float): Float = (1f - exp(-1f / (sampleRate * timeConstSec))).coerceIn(0.00005f, 0.2f)

    private fun softLimit(x: Float): Float {
        val ax = abs(x)
        if (ax <= LIMIT_KNEE) return x
        return sign(x) * (LIMIT_KNEE + LIMIT_HEADROOM * tanh((ax - LIMIT_KNEE) / LIMIT_HEADROOM))
    }

    private companion object {
        const val NUM_FILTERS = 12; const val MAX_CH = 8
        const val TARGET_RMS = 0.16f; const val NOISE_GATE_RMS = 0.004f
        const val SILENCE_SKIP_RMS = 0.016f // ~ -36 dBFS
        const val COMP_THRESHOLD = 0.16f; const val COMP_RATIO = 4.0f; const val COMP_MAKEUP = 1.65f
        const val LIMIT_KNEE = 0.85f; const val LIMIT_HEADROOM = 0.145f
    }
}
