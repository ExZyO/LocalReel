package com.localreel.app

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.audio.AudioProcessor
import com.localreel.app.core.model.DspSettings
import com.localreel.app.feature.player.ReelAudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

@OptIn(UnstableApi::class)
class ReelAudioProcessorTest {

    private fun makeFloatBuffer(samples: FloatArray): ByteBuffer =
        ByteBuffer.allocateDirect(samples.size * 4).order(ByteOrder.nativeOrder()).apply {
            samples.forEach { putFloat(it) }
            flip()
        }

    private fun drainFloats(proc: ReelAudioProcessor): FloatArray {
        val out = proc.output
        val count = out.remaining() / 4
        return FloatArray(count) { out.getFloat() }
    }

    @Test
    fun limiterClampsHotSignalSafelyBelowUnity() {
        val proc = ReelAudioProcessor()
        proc.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        proc.flush(AudioProcessor.StreamMetadata.DEFAULT)
        proc.updateSettings(DspSettings(eqEnabled = true, preampDb = 15f, limiterEnabled = true))

        val input = FloatArray(2000) { 0.8f }
        proc.queueInput(makeFloatBuffer(input))
        val out = drainFloats(proc)
        assertEquals(2000, out.size)
        for (sample in out) {
            assertTrue("Sample $sample exceeded 1.0f ceiling", abs(sample) <= 1.0f)
        }
        assertTrue("Final sample should be smoothly limited near 0.96f", out.last() in 0.85f..0.98f)
    }

    @Test
    fun audioDelayShiftsSignalAndFlushClearsStaleBuffer() {
        val proc = ReelAudioProcessor()
        proc.configure(AudioProcessor.AudioFormat(10_000, 1, C.ENCODING_PCM_FLOAT))
        proc.flush(AudioProcessor.StreamMetadata.DEFAULT)
        proc.updateSettings(DspSettings(audioDelayMs = 50, limiterEnabled = false))

        proc.queueInput(makeFloatBuffer(FloatArray(600) { 0.5f }))
        val firstOut = drainFloats(proc)
        assertEquals(600, firstOut.size)
        assertEquals(0f, firstOut[0], 0.0001f)
        assertEquals(0f, firstOut[499], 0.0001f)
        assertTrue("Delayed audio should appear after 500 frames", firstOut[550] > 0.45f)

        proc.flush(AudioProcessor.StreamMetadata.DEFAULT)
        proc.queueInput(makeFloatBuffer(FloatArray(600) { 0f }))
        val afterSeek = drainFloats(proc)
        for (s in afterSeek) {
            assertEquals("Stale delayed audio leaked across seek flush!", 0f, s, 0.0001f)
        }
    }

    @Test
    fun skipSilenceDetectsSustainedSilenceAndResetsOnSound() {
        val proc = ReelAudioProcessor()
        proc.configure(AudioProcessor.AudioFormat(10_000, 1, C.ENCODING_PCM_FLOAT))
        proc.flush(AudioProcessor.StreamMetadata.DEFAULT)
        proc.updateSettings(DspSettings(skipSilence = true))

        proc.queueInput(makeFloatBuffer(FloatArray(4_000) { 0f }))
        drainFloats(proc)
        assertTrue("Should flag silence after 400ms", proc.isCurrentlySilent)

        proc.queueInput(makeFloatBuffer(FloatArray(200) { 0.4f }))
        drainFloats(proc)
        assertFalse("Should clear silence immediately on sound", proc.isCurrentlySilent)
    }
}
