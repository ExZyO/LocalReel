package com.localreel.app.feature.player

import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Zero-allocation 2.5 ms lookahead soft-knee limiter + 16-bit TPDF dither for the audio thread.
 * - O(1) monotonic sliding-window peak deque catches bass transients before they hit the output
 * - C1-smooth quadratic soft knee (0.80 -> 0.96 ceiling) + tanh safety headroom (zero hard-clip crunch)
 * - Lock-free xorshift32 TPDF dither in (-1, +1) LSB eliminates 16-bit rounding distortion
 */
internal class LookaheadLimiter {

    private var sampleRate: Int = 48_000
    private var channels: Int = 2
    private var lookaheadFrames: Int = 120
    private var ringBuf = FloatArray(120 * 2)
    private var writePos: Int = 0

    private var dqCap: Int = 122
    private var dqIdx = LongArray(122)
    private var dqVal = FloatArray(122)
    private var dqHead: Int = 0
    private var dqTail: Int = 0
    private var frameSeq: Long = 0L

    private var gain: Float = 1f
    private var attackAlpha: Float = 0.04f
    private var releaseAlpha: Float = 0.0003f
    private var ditherState: Int = 0x6D2B79F5

    fun configure(sampleRate: Int, channelCount: Int) {
        this.sampleRate = sampleRate.coerceAtLeast(8_000)
        this.channels = channelCount.coerceIn(1, 8)
        val needed = (this.sampleRate * LOOKAHEAD_SEC).roundToInt().coerceIn(1, MAX_LOOKAHEAD_FRAMES)
        if (lookaheadFrames != needed || ringBuf.size != needed * this.channels) {
            lookaheadFrames = needed
            ringBuf = FloatArray(needed * this.channels)
            dqCap = needed + 2
            dqIdx = LongArray(dqCap)
            dqVal = FloatArray(dqCap)
        }
        attackAlpha = coeff(LOOKAHEAD_SEC * 0.20f)
        releaseAlpha = coeff(RELEASE_SEC)
        reset()
    }

    fun reset() {
        gain = 1f; writePos = 0; dqHead = 0; dqTail = 0; frameSeq = 0L
        ringBuf.fill(0f)
    }

    fun release() {
        reset()
        ringBuf = FloatArray(0); dqIdx = LongArray(0); dqVal = FloatArray(0)
        lookaheadFrames = 0
    }

    fun processFrame(frame: FloatArray, channelCount: Int, framePeak: Float) {
        if (lookaheadFrames <= 0 || ringBuf.size < lookaheadFrames * channelCount) {
            configure(sampleRate, channelCount)
        }
        val safePeak = if (framePeak.isFinite() && framePeak >= 0f) framePeak else 0f
        val winPeak = pushWindowPeak(safePeak)
        val target = softKneeGain(winPeak)
        gain += (target - gain) * (if (target < gain) attackAlpha else releaseAlpha)
        if (!gain.isFinite()) gain = 1f

        val base = writePos * channelCount
        val g = gain
        for (c in 0 until channelCount) {
            val delayed = ringBuf[base + c]
            val incoming = frame[c]
            ringBuf[base + c] = if (incoming.isFinite()) incoming else 0f
            frame[c] = softCeiling(delayed * g)
        }
        writePos = if (writePos + 1 >= lookaheadFrames) 0 else writePos + 1
    }

    /** Triangular-PDF dither in (-1.0, +1.0) LSB for 16-bit PCM quantization. */
    fun nextDitherLsb(): Float {
        var x = ditherState
        x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5)
        val r1 = (x ushr 8) * INV_24_BIT
        x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5)
        val r2 = (x ushr 8) * INV_24_BIT
        ditherState = x
        return r1 - r2
    }

    fun quantize16Bit(sample: Float): Short {
        val safe = if (sample.isFinite()) sample.coerceIn(-1f, 1f) else 0f
        return (safe * 32767f + nextDitherLsb()).roundToInt().coerceIn(-32768, 32767).toShort()
    }

    private fun pushWindowPeak(peak: Float): Float {
        frameSeq++
        val minIdx = frameSeq - lookaheadFrames
        while (dqHead != dqTail && dqIdx[dqHead] <= minIdx) dqHead = (dqHead + 1) % dqCap
        while (dqHead != dqTail) {
            val prev = if (dqTail == 0) dqCap - 1 else dqTail - 1
            if (dqVal[prev] <= peak) dqTail = prev else break
        }
        dqIdx[dqTail] = frameSeq; dqVal[dqTail] = peak
        dqTail = (dqTail + 1) % dqCap
        return dqVal[dqHead]
    }

    private fun coeff(tauSec: Float): Float =
        (1f - exp(-1f / (sampleRate * tauSec))).coerceIn(0.00005f, 0.25f)

    internal companion object {
        const val LOOKAHEAD_SEC = 0.0025f
        const val RELEASE_SEC = 0.065f
        const val MAX_LOOKAHEAD_FRAMES = 512
        const val LIMIT_CEIL = 0.96f
        const val HEADROOM = 1f - LIMIT_CEIL
        const val KNEE_START = 0.80f
        const val KNEE_END = 2f * LIMIT_CEIL - KNEE_START // 1.12f (C1 smooth)
        const val KNEE_SPAN = KNEE_END - KNEE_START
        private const val INV_24_BIT = 1f / 16_777_216f

        fun softKneeGain(peak: Float): Float = when {
            peak <= KNEE_START -> 1f
            peak >= KNEE_END -> LIMIT_CEIL / peak
            else -> {
                val over = peak - KNEE_START
                (peak - (over * over) / (2f * KNEE_SPAN)) / peak
            }
        }

        fun softCeiling(v: Float): Float = when {
            v > LIMIT_CEIL -> LIMIT_CEIL + HEADROOM * tanh(((v - LIMIT_CEIL) / HEADROOM).toDouble()).toFloat()
            v < -LIMIT_CEIL -> -LIMIT_CEIL + HEADROOM * tanh(((v + LIMIT_CEIL) / HEADROOM).toDouble()).toFloat()
            else -> v
        }
    }
}
