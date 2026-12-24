package com.localreel.app

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.util.UnstableApi
import com.localreel.app.core.model.DspSettings
import com.localreel.app.feature.player.FrameScreenshotEngine
import com.localreel.app.feature.player.FrameStepCalculator
import com.localreel.app.feature.player.PlaybackStatsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class PlaybackToolsTest {

    @Test
    fun calculatesExactFrameStepsAndFormatsMillisecondTimestamps() {
        assertEquals(42L, FrameStepCalculator.frameStepMs(23.976f))
        assertEquals(34L, FrameStepCalculator.frameStepMs(30f))
        assertEquals(17L, FrameStepCalculator.frameStepMs(60f))
        assertEquals(34L, FrameStepCalculator.frameStepMs(-1f))

        assertEquals(1042L, FrameStepCalculator.computeTargetMs(1000L, 10_000L, 23.976f, +1))
        assertEquals(958L, FrameStepCalculator.computeTargetMs(1000L, 10_000L, 23.976f, -1))
        assertEquals(0L, FrameStepCalculator.computeTargetMs(10L, 10_000L, 24f, -1))
        assertEquals(10_000L, FrameStepCalculator.computeTargetMs(9_990L, 10_000L, 24f, +1))

        assertEquals("00:00.000", FrameStepCalculator.formatTimestampWithMs(0L))
        assertEquals("01:23.450", FrameStepCalculator.formatTimestampWithMs(83_450L))
        assertEquals("1:02:03.005", FrameStepCalculator.formatTimestampWithMs(3_723_005L))
    }

    @Test
    fun buildsSafeScreenshotFileNamesAndCappedDimensions() {
        assertEquals(
            "LocalReel_Episode_01_1080p_Final_00-01-23-450.png",
            FrameScreenshotEngine.buildFileName("Episode 01 [1080p] / Final?.mkv", 83_450L)
        )
        assertEquals(
            "LocalReel_Mr._Brightside_00-00-01-000.png",
            FrameScreenshotEngine.buildFileName("Mr. Brightside", 1_000L)
        )

        assertEquals(1920 to 1080, FrameScreenshotEngine.computeCaptureDimensions(1920, 1080, 1080, 608))
        assertEquals(3840 to 2160, FrameScreenshotEngine.computeCaptureDimensions(7680, 4320, 1080, 608))
        assertEquals(1080 to 1920, FrameScreenshotEngine.computeCaptureDimensions(0, 0, 1080, 1920))
    }

    @Test
    fun formatsStatsCodecsColorSpaceSourcesAndDspSummary() {
        assertEquals("HEVC", PlaybackStatsEngine.formatCodecLabel("video/hevc", "hvc1.1.6.L120"))
        assertEquals("AV1", PlaybackStatsEngine.formatCodecLabel("video/av01", "av01.0.08M.08"))
        assertEquals("OPUS", PlaybackStatsEngine.formatCodecLabel("audio/opus", "opus"))
        assertEquals("8.5 Mbps", PlaybackStatsEngine.formatBitrate(8_500_000))
        assertEquals("320 kbps", PlaybackStatsEngine.formatBitrate(320_000))

        assertEquals("HDR10 (PQ)", PlaybackStatsEngine.formatColorTransfer(ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_ST2084).build()))
        assertEquals("HLG HDR", PlaybackStatsEngine.formatColorTransfer(ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_HLG).build()))
        assertNull(PlaybackStatsEngine.formatColorTransfer(null))

        assertEquals("Vault (AES-256-CTR)", PlaybackStatsEngine.classifySource("/data/vault/clip.lrv"))
        assertEquals("SMB Share", PlaybackStatsEngine.classifySource("net://smb/nas01/movie.mkv"))
        assertEquals("YouTube Video", PlaybackStatsEngine.classifySource("yt://dQw4w9WgXcQ"))

        assertEquals("Bit-Transparent Bypass", PlaybackStatsEngine.formatDspSummary(DspSettings()))
        val activeDsp = PlaybackStatsEngine.formatDspSummary(
            DspSettings(eqEnabled = true, parametricMode = true, presetName = "Sony WH-1000XM5 (AutoEQ)", replayGainMode = 1, limiterEnabled = true)
        )
        assertTrue(activeDsp.contains("PEQ: Sony WH-1000XM5 (AutoEQ)"))
        assertTrue(activeDsp.contains("RG:Track"))
        assertTrue(activeDsp.contains("Lim 2.5ms"))
    }
}
