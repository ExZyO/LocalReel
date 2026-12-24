package com.localreel.app.feature.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Zero-allocation 32-bit float Media3 AudioProcessor:
 * - Linked multi-channel Auto-Leveling (AGC) with noise gate
 * - Night Mode 4:1 dialogue compressor + makeup gain
 * - Clean soft-clipping Volume Boost (up to +15 dB, linear below 0.85)
 */
@OptIn(UnstableApi::class)
class ReelAudioProcessor : BaseAudioProcessor() {

    @Volatile private var boostPercent: Int = 0
    @Volatile private var autoLevel: Boolean = false
    @Volatile private var nightMode: Boolean = false

    private var sampleRate: Int = 48_000
    private var channelCount: Int = 2
    private var isFloatPcm: Boolean = true
    private var frameScratch = FloatArray(8)

    private var agcRms: Float = TARGET_RMS
    private var agcGain: Float = 1f
    private var compEnv: Float = 0f
    private var smoothedGain: Float = 1f

    fun updateSettings(boost: Int, autoLevel: Boolean, nightMode: Boolean) {
        this.boostPercent = boost.coerceIn(0, 100)
        this.autoLevel = autoLevel
        this.nightMode = nightMode
    }

    fun resetEnvelope() {
        agcRms = TARGET_RMS
        agcGain = 1f
        compEnv = 0f
        smoothedGain = 1f
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val enc = inputAudioFormat.encoding
        if (enc != C.ENCODING_PCM_FLOAT && enc != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        isFloatPcm = enc == C.ENCODING_PCM_FLOAT
        if (frameScratch.size < channelCount) {
            frameScratch = FloatArray(channelCount)
        }
        resetEnvelope()
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val boost = boostPercent
        val agcOn = autoLevel
        val nightOn = nightMode

        // Bit-transparent fast path when all DSP stages are off
        if (boost == 0 && !agcOn && !nightOn) {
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
        val boostGain = if (boost > 0) 10f.pow(boost * 0.0075f) else 1f

        val smoothAlpha = coeff(0.015f)
        val agcAttack = coeff(0.08f)
        val agcRelease = coeff(0.55f)
        val compAttack = coeff(0.008f)
        val compRelease = coeff(0.14f)

        val scratch = frameScratch

        for (f in 0 until frameCount) {
            var sumSq = 0f
            var peak = 0f

            for (c in 0 until channels) {
                val s = if (isFloatPcm) {
                    inputBuffer.getFloat()
                } else {
                    inputBuffer.getShort() / 32768f
                }
                scratch[c] = s
                sumSq += s * s
                val a = abs(s)
                if (a > peak) peak = a
            }

            val frameRms = sqrt(sumSq / channels)

            val desiredAgc = if (agcOn) {
                if (frameRms > NOISE_GATE_RMS) {
                    val alpha = if (frameRms > agcRms) agcAttack else agcRelease
                    agcRms += (frameRms - agcRms) * alpha
                    agcGain = (TARGET_RMS / agcRms.coerceAtLeast(0.018f)).coerceIn(0.55f, 3.2f)
                }
                agcGain
            } else {
                agcGain = 1f
                1f
            }

            val desiredComp = if (nightOn) {
                val cAlpha = if (peak > compEnv) compAttack else compRelease
                compEnv += (peak - compEnv) * cAlpha
                val reduced = if (compEnv > COMP_THRESHOLD) {
                    val over = compEnv - COMP_THRESHOLD
                    (COMP_THRESHOLD + over / COMP_RATIO) / compEnv
                } else {
                    1f
                }
                reduced * COMP_MAKEUP
            } else {
                compEnv = 0f
                1f
            }

            val targetGain = boostGain * desiredAgc * desiredComp
            smoothedGain += (targetGain - smoothedGain) * smoothAlpha

            for (c in 0 until channels) {
                val processed = softLimit(scratch[c] * smoothedGain)
                if (isFloatPcm) {
                    out.putFloat(processed)
                } else {
                    out.putShort((processed * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
                }
            }
        }

        out.flip()
    }

    private fun coeff(timeConstSec: Float): Float =
        (1f - exp(-1f / (sampleRate * timeConstSec))).coerceIn(0.00005f, 0.2f)

    private fun softLimit(x: Float): Float {
        val ax = abs(x)
        if (ax <= LIMIT_KNEE) return x
        val limited = LIMIT_KNEE + LIMIT_HEADROOM * tanh((ax - LIMIT_KNEE) / LIMIT_HEADROOM)
        return sign(x) * limited
    }

    private companion object {
        const val TARGET_RMS = 0.16f       // ~ -16 dBFS consistent speech/media target
        const val NOISE_GATE_RMS = 0.004f  // prevents boosting silence/hiss
        const val COMP_THRESHOLD = 0.16f
        const val COMP_RATIO = 4.0f
        const val COMP_MAKEUP = 1.65f
        const val LIMIT_KNEE = 0.85f
        const val LIMIT_HEADROOM = 0.145f  // smooth asymptote at 0.995
    }
}
