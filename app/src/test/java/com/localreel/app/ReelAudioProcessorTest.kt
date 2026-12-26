package com.localreel.app

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.localreel.app.core.model.AudioRouteType
import com.localreel.app.core.model.DspSettings
import com.localreel.app.feature.dsp.AutoEqDatabase
import com.localreel.app.feature.player.ReelAudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

@OptIn(UnstableApi::class)
class ReelAudioProcessorTest {

    private fun makeFloatBuffer(samples: FloatArray): ByteBuffer =
        ByteBuffer.allocateDirect(samples.size * 4).order(ByteOrder.nativeOrder()).apply {
            samples.forEach { putFloat(it) }; flip()
        }

    private fun makePcm16Buffer(samples: ShortArray): ByteBuffer =
        ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder()).apply {
            samples.forEach { putShort(it) }; flip()
        }

    private fun drainFloats(proc: ReelAudioProcessor): FloatArray {
        val out = proc.output
        return FloatArray(out.remaining() / 4) { out.getFloat() }
    }

    private fun drainShorts(proc: ReelAudioProcessor): ShortArray {
        val out = proc.output
        return ShortArray(out.remaining() / 2) { out.getShort() }
    }

    @Test
    fun lookaheadLimiterCatchesBassDropBeforeClipping() {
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
        assertEquals(0f, out[0], 0.0001f)
        assertTrue("Final sample should settle smoothly near 0.96f", out.last() in 0.90f..0.97f)

        proc.flush(AudioProcessor.StreamMetadata.DEFAULT)
        proc.queueInput(makeFloatBuffer(FloatArray(400) { 0f }))
        for (s in drainFloats(proc)) assertEquals(0f, s, 0.0001f)
    }

    @Test
    fun tpdfDitherQuantizes16BitCleanlyWithoutOverflow() {
        val proc = ReelAudioProcessor()
        proc.configure(AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_16BIT))
        proc.flush(AudioProcessor.StreamMetadata.DEFAULT)
        proc.updateSettings(DspSettings(eqEnabled = true, preampDb = 0.2f, limiterEnabled = false))

        val input = ShortArray(1024) { 100 }
        proc.queueInput(makePcm16Buffer(input))
        val out = drainShorts(proc)
        assertEquals(1024, out.size)
        assertTrue("TPDF dither should produce multi-level LSB variation", out.toSet().size >= 2)
        val mean = out.map { it.toDouble() }.average()
        assertTrue("Dithered mean $mean should stay close to ~102.3", abs(mean - 102.33) < 1.5)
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
        for (s in drainFloats(proc)) assertEquals("Stale delayed audio leaked across seek flush!", 0f, s, 0.0001f)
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

    @Test
    fun autoEqMatchesBluetoothAndSpeakerRoutes() {
        assertEquals("Sony WH-1000XM5 (AutoEQ)", AutoEqDatabase.matchForRoute(AudioRouteType.BLUETOOTH, "WH-1000XM5")?.name)
        assertEquals("Sony WH-1000XM5 (AutoEQ)", AutoEqDatabase.matchForRoute(AudioRouteType.BLUETOOTH, "LE_WH-1000XM5")?.name)
        assertEquals("Sony WF-1000XM5 (AutoEQ)", AutoEqDatabase.matchForRoute(AudioRouteType.BLUETOOTH, "WF-1000XM5")?.name)
        assertNull(AutoEqDatabase.matchForRoute(AudioRouteType.SPEAKER, "Phone Speaker"))
        assertNull(AutoEqDatabase.matchForRoute(AudioRouteType.BLUETOOTH, "Unknown Car BT"))

        val xm5 = requireNotNull(AutoEqDatabase.matchForRoute(AudioRouteType.BLUETOOTH, "WH-1000XM5"))
        val dsp = AutoEqDatabase.toDefaultDsp(xm5)
        assertTrue(dsp.eqEnabled)
        assertTrue("Auto preamp should compensate +2.0 dB peak boost", dsp.preampDb <= -2.0f)
    }

    @Test
    fun handlesNonFiniteInputAndRejectsExcessiveChannelCount() {
        val proc = ReelAudioProcessor()
        assertEquals(
            AudioProcessor.AudioFormat.NOT_SET,
            proc.configure(AudioProcessor.AudioFormat(48_000, 12, C.ENCODING_PCM_FLOAT))
        )

        proc.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        proc.flush(AudioProcessor.StreamMetadata.DEFAULT)
        proc.updateSettings(DspSettings(eqEnabled = true, preampDb = 3f, limiterEnabled = true))

        val bad = floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 0.25f, 0.25f, 0.25f)
        proc.queueInput(makeFloatBuffer(bad))
        val out = drainFloats(proc)
        assertEquals(bad.size, out.size)
        for (s in out) assertTrue("Expected finite sample, got $s", s.isFinite())
    }
}
