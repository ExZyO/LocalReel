package com.localreel.app.feature.player

import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.localreel.app.core.model.AudioRouteState
import com.localreel.app.core.model.DspSettings
import java.util.Locale
import kotlin.math.abs

@Immutable
data class PlaybackStatsSnapshot(
    val sourceLabel: String,
    val videoLine: String,
    val decoderLine: String,
    val audioLine: String,
    val dspLine: String,
    val routeLine: String,
    val bufferLine: String,
    val droppedFrames: Int,
    val renderedFrames: Int,
    val fps: Float
)

/**
 * Collects live mpv-style telemetry from ExoPlayer, DecoderCounters, AudioRouteState, and DSP state.
 * Only invoked while the Stats HUD is visible (0 overhead during normal playback).
 */
@OptIn(UnstableApi::class)
object PlaybackStatsEngine {

    fun captureSnapshot(
        player: ExoPlayer?,
        path: String,
        preferSwDecoder: Boolean,
        routeState: AudioRouteState,
        dsp: DspSettings,
        libassActive: Boolean
    ): PlaybackStatsSnapshot {
        val source = classifySource(path)
        if (player == null) {
            return PlaybackStatsSnapshot(
                sourceLabel = source,
                videoLine = "Idle",
                decoderLine = if (preferSwDecoder) "SW (FFmpeg)" else "HW (Auto)",
                audioLine = "—",
                dspLine = formatDspSummary(dsp),
                routeLine = routeState.deviceName,
                bufferLine = "0.0 s buf",
                droppedFrames = 0,
                renderedFrames = 0,
                fps = 0f
            )
        }

        val vf = player.videoFormat
        val af = player.audioFormat
        val vCounters = player.videoDecoderCounters?.also { it.ensureUpdated() }

        val fps = vf?.frameRate?.takeIf { it > 0f && it < 500f } ?: 0f
        val videoLine = if (vf != null) {
            buildList {
                if (vf.width > 0 && vf.height > 0) add("${vf.width}×${vf.height}")
                if (fps > 0f) add(String.format(Locale.US, "%.2f fps", fps))
                add(formatCodecLabel(vf.sampleMimeType, vf.codecs))
                formatColorTransfer(vf.colorInfo)?.let(::add)
                val br = vf.bitrate.takeIf { it > 0 } ?: vf.averageBitrate.takeIf { it > 0 } ?: 0
                if (br > 0) add(formatBitrate(br))
            }.joinToString(" • ")
        } else {
            "Audio Only"
        }

        val dropped = vCounters?.droppedBufferCount ?: 0
        val rendered = vCounters?.renderedOutputBufferCount ?: 0
        val decMode = if (preferSwDecoder) "SW Preferred" else "HW / NextLib"
        val subTag = if (libassActive) "ASS: libass" else "Subs: Text"
        val decoderLine = "$decMode • Dropped $dropped / $rendered • $subTag"

        val audioLine = if (af != null) {
            buildList {
                add(formatCodecLabel(af.sampleMimeType, af.codecs))
                if (af.sampleRate > 0) add(String.format(Locale.US, "%.1f kHz", af.sampleRate / 1000f))
                if (af.channelCount > 0) add("${af.channelCount}ch")
                val br = af.bitrate.takeIf { it > 0 } ?: af.averageBitrate.takeIf { it > 0 } ?: 0
                if (br > 0) add(formatBitrate(br))
            }.joinToString(" • ")
        } else {
            "No audio track"
        }

        val pos = player.currentPosition.coerceAtLeast(0L)
        val bufAheadSec = (player.bufferedPosition - pos).coerceAtLeast(0L) / 1000f
        val speed = player.playbackParameters.speed
        val bufferLine = buildList {
            add(String.format(Locale.US, "+%.1fs buf", bufAheadSec))
            add(String.format(Locale.US, "%.2f×", speed))
            if (dsp.audioDelayMs != 0) add("Delay ${dsp.audioDelayMs}ms")
        }.joinToString(" • ")

        return PlaybackStatsSnapshot(
            sourceLabel = source,
            videoLine = videoLine,
            decoderLine = decoderLine,
            audioLine = audioLine,
            dspLine = formatDspSummary(dsp),
            routeLine = "${routeState.deviceName} (${routeState.route.name})",
            bufferLine = bufferLine,
            droppedFrames = dropped,
            renderedFrames = rendered,
            fps = fps
        )
    }

    fun classifySource(path: String): String = when {
        path.startsWith("yt://") -> "YouTube Video"
        path.startsWith("yta://") -> "YouTube Audio"
        path.startsWith("net://smb/") -> "SMB Share"
        path.startsWith("net://webdav/") -> "WebDAV"
        path.endsWith(".lrv", ignoreCase = true) -> "Vault (AES-256-CTR)"
        path.startsWith("content://") -> "External URI"
        else -> "Local Storage"
    }

    fun formatCodecLabel(mimeType: String?, codecs: String?): String {
        val m = mimeType?.lowercase(Locale.ROOT).orEmpty()
        val c = codecs?.lowercase(Locale.ROOT).orEmpty()
        return when {
            m.contains("hevc") || c.startsWith("hvc1") || c.startsWith("hev1") -> "HEVC"
            m.contains("av01") || c.startsWith("av01") -> "AV1"
            m.contains("x-vnd.on2.vp9") || c.startsWith("vp09") || c.startsWith("vp9") -> "VP9"
            m.contains("avc") || c.startsWith("avc1") -> "H.264"
            m.contains("opus") -> "OPUS"
            m.contains("flac") -> "FLAC"
            m.contains("mp4a") || m.contains("aac") -> "AAC"
            m.contains("eac3") -> "E-AC3"
            m.contains("ac3") -> "AC3"
            m.contains("dts") -> "DTS"
            m.contains("truehd") -> "TrueHD"
            m.contains("mpeg") -> "MP3"
            m.contains("/") -> m.substringAfter("/").uppercase(Locale.ROOT)
            else -> "Unknown"
        }
    }

    fun formatBitrate(bps: Int): String = when {
        bps >= 1_000_000 -> String.format(Locale.US, "%.1f Mbps", bps / 1_000_000f)
        bps >= 1_000 -> String.format(Locale.US, "%d kbps", bps / 1_000)
        else -> "$bps bps"
    }

    fun formatColorTransfer(colorInfo: ColorInfo?): String? {
        if (colorInfo == null || colorInfo.colorTransfer == Format.NO_VALUE) return null
        return when (colorInfo.colorTransfer) {
            C.COLOR_TRANSFER_ST2084 -> "HDR10 (PQ)"
            C.COLOR_TRANSFER_HLG -> "HLG HDR"
            C.COLOR_TRANSFER_SDR -> "SDR"
            else -> null
        }
    }

    fun formatDspSummary(dsp: DspSettings): String {
        val active = ArrayList<String>(5)
        if (dsp.eqEnabled) {
            val mode = if (dsp.parametricMode) "PEQ" else "GEQ"
            active += "$mode: ${dsp.presetName}"
        }
        if (dsp.toneEnabled && (dsp.bassBoost > 0.01f || dsp.trebleBoost > 0.01f)) active += "Tone"
        if (dsp.volumeBoost > 0) active += "+${dsp.volumeBoost}% Boost"
        if (dsp.autoLevel) active += "AGC"
        if (dsp.nightMode) active += "Night"
        if (dsp.replayGainMode == 1) active += "RG:Track"
        else if (dsp.replayGainMode == 2) active += "RG:Album"
        if (dsp.stereoExpand > 0.01f || abs(dsp.balance) > 0.01f || dsp.mono) active += if (dsp.mono) "Mono" else "Spatial"
        if (active.isEmpty() && !dsp.skipSilence && dsp.audioDelayMs == 0) return "Bit-Transparent Bypass"
        if (dsp.limiterEnabled) active += "Lim 2.5ms"
        return active.joinToString(" • ")
    }
}
