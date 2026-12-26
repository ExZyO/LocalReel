package com.localreel.app.feature.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.localreel.app.core.model.DspSettings
import com.localreel.app.feature.dsp.EqPresets
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

@OptIn(UnstableApi::class)
class ReelAudioProcessor : BaseAudioProcessor() {

    @Volatile private var settings: DspSettings = DspSettings()
    @Volatile private var replayGainDb: Float = 0f
    fun setReplayGainDb(gainDb: Float) { replayGainDb = gainDb.coerceIn(-18f, 18f) }
    @Volatile private var playbackSpeed: Float = 1f
    fun setPlaybackSpeed(speed: Float) { playbackSpeed = speed.coerceIn(0.25f, 4f) }
    @Volatile private var slowReverbAmount: Float = 0.45f
    fun setSlowReverbAmount(amount: Float) { slowReverbAmount = amount.coerceIn(0f, 1f) }
    private val coeffsDirty = AtomicBoolean(true)
    @Volatile private var resetPending: Boolean = false
    @Volatile private var silenceResetPending: Boolean = false
    @Volatile var isCurrentlySilent: Boolean = false
        private set

    private var sampleRate: Int = 48_000; private var channelCount: Int = 2; private var isFloatPcm: Boolean = true
    private var frameScratch = FloatArray(MAX_CH); private var silentFrameCount: Int = 0
    private var smoothAlpha: Float = 0.0014f; private var coeffSmooth: Float = 0.0035f
    private var agcAttack: Float = 0.00026f; private var agcRelease: Float = 0.00005f
    private var compAttack: Float = 0.0026f; private var compRelease: Float = 0.00015f
    private var bypassStateDirty: Boolean = false

    private val tb0 = FloatArray(MAX_FILTERS); private val tb1 = FloatArray(MAX_FILTERS); private val tb2 = FloatArray(MAX_FILTERS)
    private val ta1 = FloatArray(MAX_FILTERS); private val ta2 = FloatArray(MAX_FILTERS)
    private val b0 = FloatArray(MAX_FILTERS) { 1f }; private val b1 = FloatArray(MAX_FILTERS); private val b2 = FloatArray(MAX_FILTERS)
    private val a1 = FloatArray(MAX_FILTERS); private val a2 = FloatArray(MAX_FILTERS)
    private val filterChannel = IntArray(MAX_FILTERS)
    private var activeFilterCount: Int = 0; private var coeffsInitialized: Boolean = false
    private val z1 = FloatArray(MAX_FILTERS * MAX_CH); private val z2 = FloatArray(MAX_FILTERS * MAX_CH)

    private var agcRms: Float = TARGET_RMS; private var agcGain: Float = 1f
    private var compEnv: Float = 0f; private var smoothedGain: Float = 1f
    private var delayBuf = FloatArray(0); private var delayWritePos: Int = 0; private var delayBufFrames: Int = 0
    private val limiter = LookaheadLimiter()
    // Slow-mo smoothing reverb: 4 parallel feedback combs per channel.
    // Masks Sonic time-stretch artifacts when slowed; wet scales with slowdown.
    private var combBufs: Array<FloatArray> = emptyArray(); private var combPos: IntArray = IntArray(0)
    private var limiterActive: Boolean = false

    fun updateSettings(next: DspSettings) {
        if (next != settings) {
            settings = next
            coeffsDirty.set(true)
            if (!next.skipSilence) {
                isCurrentlySilent = false
                silenceResetPending = true
            }
        }
    }

    fun resetEnvelope() { isCurrentlySilent = false; resetPending = true }

    private fun performResetOnAudioThread() {
        resetPending = false; silenceResetPending = false; coeffsInitialized = false; bypassStateDirty = false
        agcRms = TARGET_RMS; agcGain = 1f; compEnv = 0f; smoothedGain = 1f
        silentFrameCount = 0; isCurrentlySilent = false; z1.fill(0f); z2.fill(0f)
        delayBuf.fill(0f); delayWritePos = 0
        combBufs.forEach { it.fill(0f) }; combPos.fill(0)
        limiter.reset()
    }

    override fun onFlush() { performResetOnAudioThread() }
    override fun onReset() {
        performResetOnAudioThread()
        delayBuf = FloatArray(0); delayBufFrames = 0; combBufs = emptyArray(); combPos = IntArray(0)
        limiter.release(); limiterActive = false
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val enc = inputAudioFormat.encoding
        if (enc != C.ENCODING_PCM_FLOAT && enc != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        if (inputAudioFormat.channelCount !in 1..MAX_CH) return AudioProcessor.AudioFormat.NOT_SET
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        channelCount = inputAudioFormat.channelCount
        isFloatPcm = enc == C.ENCODING_PCM_FLOAT
        if (frameScratch.size < channelCount) frameScratch = FloatArray(channelCount)
        limiter.configure(sampleRate, channelCount)
        combBufs = emptyArray(); combPos = IntArray(0)
        smoothAlpha = coeff(0.015f); coeffSmooth = coeff(0.006f)
        agcAttack = coeff(0.08f); agcRelease = coeff(0.55f)
        compAttack = coeff(0.008f); compRelease = coeff(0.14f)
        coeffsDirty.set(true); performResetOnAudioThread()
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        if (resetPending) performResetOnAudioThread()
        if (silenceResetPending) {
            silenceResetPending = false
            silentFrameCount = 0
        }

        // Clear dirty flag BEFORE reading settings so concurrent Main-thread updates are never lost.
        val needsRebuild = coeffsDirty.compareAndSet(true, false)
        val s = settings
        if (needsRebuild) rebuildFilters(s)

        val anyFilter = activeFilterCount > 0
        val anyPreamp = s.eqEnabled && abs(s.preampDb) > 0.05f
        val anySpatial = (s.stereoExpand > 0.01f || abs(s.balance) > 0.01f || s.mono) && channelCount == 2
        val anyDyn = s.volumeBoost > 0 || s.autoLevel || s.nightMode
        val rgDb = if (s.replayGainMode != ReplayGainParser.MODE_OFF) replayGainDb else 0f
        val anyRg = abs(rgDb) > 0.05f
        val delayFrames = ((s.audioDelayMs.coerceIn(0, 500) * sampleRate) / 1000).coerceAtLeast(0)

        val slowFactor = ((0.96f - playbackSpeed) / 0.36f).coerceIn(0f, 1f)
        val slowWet = slowFactor * 0.45f * slowReverbAmount
        if (!anyFilter && !anyPreamp && !anySpatial && !anyDyn && !anyRg && !s.skipSilence && delayFrames == 0 && slowWet <= 0.01f) {
            isCurrentlySilent = false
            if (limiterActive) { limiter.reset(); limiterActive = false }
            if (bypassStateDirty) {
                z1.fill(0f); z2.fill(0f)
                if (delayBuf.isNotEmpty()) { delayBuf.fill(0f); delayWritePos = 0 }
                if (combBufs.isNotEmpty()) { combBufs.forEach { it.fill(0f) }; combPos.fill(0) }
                agcRms = TARGET_RMS; agcGain = 1f; compEnv = 0f; smoothedGain = 1f
                bypassStateDirty = false
            }
            val out = replaceOutputBuffer(remaining); out.put(inputBuffer); out.flip(); return
        }
        bypassStateDirty = true

        val channels = channelCount; val bytesPerSample = if (isFloatPcm) 4 else 2
        val frameBytes = bytesPerSample * channels; val frameCount = remaining / frameBytes
        if (frameCount <= 0) return
        if (delayFrames > 0) ensureDelayBuffer(channels)
        if (slowWet > 0.01f) ensureCombBuffers(channels)
        if (s.limiterEnabled && !limiterActive) { limiter.reset(); limiterActive = true }
        else if (!s.limiterEnabled && limiterActive) { limiter.reset(); limiterActive = false }

        val out = replaceOutputBuffer(frameCount * frameBytes)
        val preampGain = if (anyPreamp) 10f.pow(s.preampDb / 20f) else 1f
        val boostGain = if (s.volumeBoost > 0) 10f.pow(s.volumeBoost * 0.0075f) else 1f
        val rgGain = if (anyRg) 10f.pow(rgDb / 20f) else 1f
        val stereoWidth = 1f + s.stereoExpand * 0.75f
        val leftBal = (1f - s.balance.coerceAtLeast(0f)).coerceIn(0f, 1f)
        val rightBal = (1f + s.balance.coerceAtMost(0f)).coerceIn(0f, 1f)
        val silenceHoldFrames = (sampleRate * 0.35f).toInt()
        val needRms = s.skipSilence || s.autoLevel
        val needPeak = s.nightMode
        val scratch = frameScratch

        for (f in 0 until frameCount) {
            if (anyFilter) smoothCoefficients(coeffSmooth)
            var sumSq = 0f; var peak = 0f
            for (c in 0 until channels) {
                var sample = (if (isFloatPcm) inputBuffer.getFloat() else inputBuffer.getShort() / 32768f) * preampGain
                if (!sample.isFinite()) sample = 0f
                if (anyFilter) sample = processFilters(sample, c)
                scratch[c] = sample
            }
            if (anySpatial) {
                if (s.mono) { val m = 0.5f * (scratch[0] + scratch[1]); scratch[0] = m; scratch[1] = m }
                else if (s.stereoExpand > 0.01f) {
                    val mid = 0.5f * (scratch[0] + scratch[1]); val side = 0.5f * (scratch[0] - scratch[1]) * stereoWidth
                    scratch[0] = mid + side; scratch[1] = mid - side
                }
                scratch[0] *= leftBal; scratch[1] *= rightBal
            }
            if (needRms || needPeak) {
                for (c in 0 until channels) {
                    val v = scratch[c]
                    if (needRms) sumSq += v * v
                    if (needPeak) { val av = abs(v); if (av > peak) peak = av }
                }
            }

            val frameRms = if (needRms) sqrt(sumSq / channels) else 0f
            if (s.skipSilence) {
                if (frameRms < SILENCE_SKIP_RMS) { if (silentFrameCount < silenceHoldFrames) silentFrameCount++ } else silentFrameCount = 0
            }

            val desiredAgc = if (s.autoLevel) {
                if (frameRms > NOISE_GATE_RMS) {
                    agcRms += (frameRms - agcRms) * (if (frameRms > agcRms) agcAttack else agcRelease)
                    agcGain = (TARGET_RMS / agcRms.coerceAtLeast(0.018f)).coerceIn(0.55f, 3.2f)
                }
                agcGain
            } else { agcGain = 1f; 1f }

            val desiredComp = if (s.nightMode) {
                compEnv += (peak - compEnv) * (if (peak > compEnv) compAttack else compRelease)
                (if (compEnv > COMP_THRESHOLD) (COMP_THRESHOLD + (compEnv - COMP_THRESHOLD) / COMP_RATIO) / compEnv else 1f) * COMP_MAKEUP
            } else { compEnv = 0f; 1f }

            smoothedGain += (rgGain * boostGain * desiredAgc * desiredComp - smoothedGain) * smoothAlpha

            var framePeakAfterGain = 0f
            for (c in 0 until channels) {
                val v = scratch[c] * smoothedGain; scratch[c] = v
                if (s.limiterEnabled) { val av = abs(v); if (av > framePeakAfterGain) framePeakAfterGain = av }
            }

            if (slowWet > 0.01f && combBufs.isNotEmpty()) {
                framePeakAfterGain = 0f
                for (c in 0 until channels) {
                    var wetSum = 0f
                    for (k in 0 until 4) {
                        val idx = c * 4 + k; val buf = combBufs[idx]; val pos = combPos[idx]
                        val delayed = buf[pos]
                        buf[pos] = scratch[c] + delayed * 0.72f
                        combPos[idx] = if (pos + 1 >= buf.size) 0 else pos + 1
                        wetSum += delayed
                    }
                    scratch[c] = scratch[c] * (1f - slowWet) + (wetSum * 0.25f) * slowWet
                    if (s.limiterEnabled) { val av = abs(scratch[c]); if (av > framePeakAfterGain) framePeakAfterGain = av }
                }
            }
            if (s.limiterEnabled) limiter.processFrame(scratch, channels, framePeakAfterGain)

            val readPos = if (delayFrames > 0) {
                val rp = delayWritePos - delayFrames
                if (rp < 0) rp + delayBufFrames else rp
            } else 0
            for (c in 0 until channels) {
                var finalSample = if (s.limiterEnabled) scratch[c] else scratch[c].coerceIn(-1f, 1f)
                if (!finalSample.isFinite()) finalSample = 0f
                if (delayFrames > 0) {
                    val delayed = delayBuf[readPos * channels + c]
                    delayBuf[delayWritePos * channels + c] = finalSample
                    finalSample = delayed
                }
                if (isFloatPcm) out.putFloat(finalSample)
                else out.putShort(limiter.quantize16Bit(finalSample))
            }
            if (delayFrames > 0) delayWritePos = if (delayWritePos + 1 >= delayBufFrames) 0 else delayWritePos + 1
        }
        isCurrentlySilent = s.skipSilence && silentFrameCount >= silenceHoldFrames
        out.flip()
    }

    private fun ensureCombBuffers(channels: Int) {
        if (combBufs.size != channels * 4) {
            val combMs = intArrayOf(29, 31, 37, 41)
            combBufs = Array(channels * 4) { FloatArray((sampleRate * combMs[it % 4] / 1000).coerceAtLeast(1)) }
            combPos = IntArray(channels * 4)
        }
    }

    private fun ensureDelayBuffer(channels: Int) {
        val neededFrames = (sampleRate / 2) + 64
        if (delayBufFrames != neededFrames || delayBuf.size != neededFrames * channels) {
            delayBufFrames = neededFrames; delayBuf = FloatArray(neededFrames * channels); delayWritePos = 0
        }
    }

    private fun smoothCoefficients(alpha: Float) {
        for (i in 0 until activeFilterCount) {
            b0[i] += (tb0[i] - b0[i]) * alpha; b1[i] += (tb1[i] - b1[i]) * alpha; b2[i] += (tb2[i] - b2[i]) * alpha
            a1[i] += (ta1[i] - a1[i]) * alpha; a2[i] += (ta2[i] - a2[i]) * alpha
        }
    }

    private fun processFilters(input: Float, ch: Int): Float {
        var x = input
        for (i in 0 until activeFilterCount) {
            val route = filterChannel[i]
            if (route == 1 && ch != 0) continue
            if (route == 2 && ch != 1) continue
            val idx = i * MAX_CH + ch
            val y = b0[i] * x + z1[idx]
            val nz1 = b1[i] * x - a1[i] * y + z2[idx]
            val nz2 = b2[i] * x - a2[i] * y
            if (y.isFinite() && nz1.isFinite() && nz2.isFinite()) {
                z1[idx] = nz1; z2[idx] = nz2; x = y
            } else {
                z1[idx] = 0f; z2[idx] = 0f; x = 0f
            }
        }
        return x
    }

    private fun rebuildFilters(s: DspSettings) {
        var count = 0; val nyquist = sampleRate * 0.47f
        if (s.eqEnabled) {
            if (s.parametricMode) {
                for (band in s.parametricBands) {
                    if (count >= MAX_FILTERS - 2) break
                    if (band.frequency >= nyquist || band.frequency < 15f) continue
                    if ((band.type == 0 || band.type == 1 || band.type == 3) && abs(band.gain) < 0.05f) continue
                    configureFilter(count++, band.type, band.frequency, band.q.coerceIn(0.1f, 12f), band.gain, band.channels)
                }
            } else {
                for (i in 0 until 10) {
                    if (count >= MAX_FILTERS - 2) break
                    val db = s.bandsDb.getOrElse(i) { 0f }; val freq = EqPresets.FREQ_HZ[i]
                    if (abs(db) < 0.05f || freq >= nyquist) continue
                    configureFilter(count++, 3, freq, 1.41f, db, 0)
                }
            }
        }
        if (s.toneEnabled && s.bassBoost > 0.01f && count < MAX_FILTERS) configureFilter(count++, 0, 110f, 0.707f, s.bassBoost * 9f, 0)
        if (s.toneEnabled && s.trebleBoost > 0.01f && 6500f < nyquist && count < MAX_FILTERS) configureFilter(count++, 1, 6500f, 0.707f, s.trebleBoost * 9f, 0)
        val prevCount = activeFilterCount; activeFilterCount = count
        if (!coeffsInitialized || count != prevCount) {
            for (i in 0 until count) { b0[i] = tb0[i]; b1[i] = tb1[i]; b2[i] = tb2[i]; a1[i] = ta1[i]; a2[i] = ta2[i] }
            if (count != prevCount) { z1.fill(0f); z2.fill(0f) }
            coeffsInitialized = true
        }
    }

    private fun configureFilter(idx: Int, type: Int, freq: Float, q: Float, gainDb: Float, channel: Int) {
        filterChannel[idx] = channel
        val a = 10.0.pow(gainDb / 40.0); val w0 = 2.0 * PI * freq / sampleRate
        val cosW = cos(w0); val sinW = sin(w0); val alpha = sinW / (2.0 * q); val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
        val nb0: Double; val nb1: Double; val nb2: Double; val na0: Double; val na1: Double; val na2: Double
        when (type) {
            0 -> { na0 = (a + 1) + (a - 1) * cosW + twoSqrtAAlpha; nb0 = a * ((a + 1) - (a - 1) * cosW + twoSqrtAAlpha); nb1 = 2 * a * ((a - 1) - (a + 1) * cosW); nb2 = a * ((a + 1) - (a - 1) * cosW - twoSqrtAAlpha); na1 = -2 * ((a - 1) + (a + 1) * cosW); na2 = (a + 1) + (a - 1) * cosW - twoSqrtAAlpha }
            1 -> { na0 = (a + 1) - (a - 1) * cosW + twoSqrtAAlpha; nb0 = a * ((a + 1) + (a - 1) * cosW + twoSqrtAAlpha); nb1 = -2 * a * ((a - 1) + (a + 1) * cosW); nb2 = a * ((a + 1) + (a - 1) * cosW - twoSqrtAAlpha); na1 = 2 * ((a - 1) - (a + 1) * cosW); na2 = (a + 1) - (a - 1) * cosW - twoSqrtAAlpha }
            2 -> { na0 = 1 + alpha; nb0 = (1 - cosW) / 2; nb1 = 1 - cosW; nb2 = (1 - cosW) / 2; na1 = -2 * cosW; na2 = 1 - alpha }
            4 -> { na0 = 1 + alpha; nb0 = (1 + cosW) / 2; nb1 = -(1 + cosW); nb2 = (1 + cosW) / 2; na1 = -2 * cosW; na2 = 1 - alpha }
            5 -> { na0 = 1 + alpha; nb0 = alpha; nb1 = 0.0; nb2 = -alpha; na1 = -2 * cosW; na2 = 1 - alpha }
            else -> { na0 = 1 + alpha / a; nb0 = 1 + alpha * a; nb1 = -2 * cosW; nb2 = 1 - alpha * a; na1 = -2 * cosW; na2 = 1 - alpha / a }
        }
        tb0[idx] = (nb0 / na0).toFloat(); tb1[idx] = (nb1 / na0).toFloat(); tb2[idx] = (nb2 / na0).toFloat()
        ta1[idx] = (na1 / na0).toFloat(); ta2[idx] = (na2 / na0).toFloat()
    }

    private fun coeff(timeConstSec: Float): Float = (1f - exp(-1f / (sampleRate * timeConstSec))).coerceIn(0.00005f, 0.25f)

    private companion object {
        const val MAX_FILTERS = 32; const val MAX_CH = 8
        const val TARGET_RMS = 0.16f; const val NOISE_GATE_RMS = 0.004f; const val SILENCE_SKIP_RMS = 0.016f
        const val COMP_THRESHOLD = 0.16f; const val COMP_RATIO = 4.0f; const val COMP_MAKEUP = 1.65f
    }
}
