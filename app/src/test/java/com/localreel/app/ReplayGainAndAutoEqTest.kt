package com.localreel.app

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Metadata
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import com.localreel.app.core.model.AudioRouteType
import com.localreel.app.core.model.DspSettings
import com.localreel.app.feature.dsp.AutoEqDatabase
import com.localreel.app.feature.dsp.AutoEqParser
import com.localreel.app.feature.player.ReelAudioProcessor
import com.localreel.app.feature.player.ReplayGainParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(UnstableApi::class)
class ReplayGainAndAutoEqTest {

    @Test
    fun parsesVorbisId3AndOpusR128ReplayGain() {
        val vorbisMeta = Metadata(
            VorbisComment("REPLAYGAIN_TRACK_GAIN", "-6.50 dB"),
            VorbisComment("REPLAYGAIN_TRACK_PEAK", "0.985"),
            VorbisComment("REPLAYGAIN_ALBUM_GAIN", "-4.20 dB")
        )
        val rg = ReplayGainParser.extractFromMetadata(vorbisMeta)
        assertEquals(-6.5f, ReplayGainParser.resolveGainDb(rg, ReplayGainParser.MODE_TRACK, true), 0.01f)
        assertEquals(-4.2f, ReplayGainParser.resolveGainDb(rg, ReplayGainParser.MODE_ALBUM, true), 0.01f)
        assertEquals(0f, ReplayGainParser.resolveGainDb(rg, ReplayGainParser.MODE_OFF, true), 0.01f)

        val id3Meta = Metadata(
            TextInformationFrame("TXXX", "replaygain_track_gain", listOf("+6.0 dB")),
            TextInformationFrame("TXXX", "replaygain_track_peak", listOf("0.80"))
        )
        val id3Rg = ReplayGainParser.extractFromMetadata(id3Meta)
        val clippedSafe = ReplayGainParser.resolveGainDb(id3Rg, ReplayGainParser.MODE_TRACK, preventClipping = true)
        assertTrue("Expected clip-safe gain near +1.85 dB, got $clippedSafe", clippedSafe in 1.7f..1.95f)
        assertEquals(6.0f, ReplayGainParser.resolveGainDb(id3Rg, ReplayGainParser.MODE_TRACK, preventClipping = false), 0.01f)

        val mp4Meta = Metadata(InternalFrame("com.apple.iTunes", "REPLAYGAIN_TRACK_GAIN", "-3.25 dB"))
        assertEquals(-3.25f, ReplayGainParser.resolveGainDb(ReplayGainParser.extractFromMetadata(mp4Meta), ReplayGainParser.MODE_TRACK, false), 0.01f)

        val opusRg = ReplayGainParser.parseTags(mapOf("R128_TRACK_GAIN" to "-1280"))
        assertEquals(0.0f, ReplayGainParser.resolveGainDb(opusRg, ReplayGainParser.MODE_TRACK, false), 0.01f)
    }

    @Test
    fun processorAppliesReplayGainSmoothly() {
        val proc = ReelAudioProcessor()
        proc.configure(AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_FLOAT))
        proc.flush(AudioProcessor.StreamMetadata.DEFAULT)
        proc.updateSettings(DspSettings(replayGainMode = ReplayGainParser.MODE_TRACK, limiterEnabled = false))
        proc.setReplayGainDb(-6.02f)

        val buf = ByteBuffer.allocateDirect(4000 * 4).order(ByteOrder.nativeOrder()).apply {
            repeat(4000) { putFloat(0.6f) }; flip()
        }
        proc.queueInput(buf)
        val out = proc.output
        val samples = FloatArray(out.remaining() / 4) { out.getFloat() }
        assertTrue("Expected ~0.30 after -6 dB ReplayGain, got ${samples.last()}", samples.last() in 0.28f..0.32f)
    }

    @Test
    fun parsesEqualizerApoParametricEqTxtAndAutoEqIsParametric() {
        val txt = """
            Preamp: -5.8 dB
            Filter 1: ON LSC Fc 105 Hz Gain 5.5 dB Q 0.71
            Filter 2: ON PK Fc 210 Hz Gain -4.2 dB Q 0.90
            Filter 3: OFF PK Fc 500 Hz Gain 3.0 dB Q 1.00
            Filter 4: ON HSC Fc 10000 Hz Gain 2.0 dB Q 0.71
        """.trimIndent()
        assertTrue(AutoEqParser.looksLikeParametricEqTxt(txt))
        val parsed = AutoEqParser.parseParametricEqTxt("Sony_WH-1000XM5_PEQ.txt", txt)
        assertNotNull(parsed)
        val p = requireNotNull(parsed)
        assertTrue(p.parametric)
        assertEquals(-5.8f, p.preampDb, 0.01f)
        assertEquals(3, p.parametricBands.size)
        assertEquals(0, p.parametricBands[0].type)
        assertEquals(3, p.parametricBands[1].type)
        assertEquals(1, p.parametricBands[2].type)

        val xm5 = requireNotNull(AutoEqDatabase.matchForRoute(AudioRouteType.BLUETOOTH, "WH-1000XM5"))
        assertTrue("XM5 AutoEQ should now be true parametric PEQ", xm5.parametric)
        assertTrue(xm5.preampDb < 0f)
        assertNull(AutoEqDatabase.matchForRoute(AudioRouteType.SPEAKER, "Phone Speaker"))
    }

    @Test
    fun parsesSlopeShelvesBwOctAndMatchesMultiModelBluetoothNames() {
        val txt = """
            Preamp: -4.2 dB
            Filter: ON LSC 6 dB Fc 95 Hz Gain 3.5 dB Q 0.71
            Filter 2: ON PK Fc 1500 Hz Gain -2.0 dB BW Oct 1.0
        """.trimIndent()
        val parsed = requireNotNull(AutoEqParser.parseParametricEqTxt("Oratory_Custom.txt", txt))
        assertEquals(2, parsed.parametricBands.size)
        assertEquals(0, parsed.parametricBands[0].type)
        assertEquals(95f, parsed.parametricBands[0].frequency, 0.1f)
        assertEquals(1.414f, parsed.parametricBands[1].q, 0.02f)

        assertEquals("Sennheiser HD 650 / 6XX (AutoEQ)", AutoEqDatabase.matchForRoute(AudioRouteType.USB_DAC, "Sennheiser HD 650")?.name)
        assertEquals("Sennheiser HD 650 / 6XX (AutoEQ)", AutoEqDatabase.matchForRoute(AudioRouteType.USB_DAC, "Massdrop HD 6XX")?.name)
        assertEquals("Apple AirPods Pro 2 (AutoEQ)", AutoEqDatabase.matchForRoute(AudioRouteType.BLUETOOTH, "Alex's AirPods Pro")?.name)
        assertEquals("Nothing Ear (2024) (AutoEQ)", AutoEqDatabase.matchForRoute(AudioRouteType.BLUETOOTH, "Nothing Ear")?.name)
    }
}
