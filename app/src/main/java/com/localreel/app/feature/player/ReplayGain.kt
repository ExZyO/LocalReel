package com.localreel.app.feature.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Metadata
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import com.localreel.app.core.model.DspSettings
import kotlin.math.log10

/**
 * Auxio-inspired ReplayGain & Opus R128 metadata parser for Media3.
 * Supports Vorbis/FLAC/Opus comments, ID3v2 TXXX frames, and MP4/iTunes freeform atoms.
 */
data class ReplayGainAdjustment(
    val trackGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumGainDb: Float? = null,
    val albumPeak: Float? = null
) {
    val isEmpty: Boolean get() = trackGainDb == null && albumGainDb == null

    fun merge(other: ReplayGainAdjustment): ReplayGainAdjustment = ReplayGainAdjustment(
        trackGainDb = other.trackGainDb ?: trackGainDb,
        trackPeak = other.trackPeak ?: trackPeak,
        albumGainDb = other.albumGainDb ?: albumGainDb,
        albumPeak = other.albumPeak ?: albumPeak
    )
}

@OptIn(UnstableApi::class)
object ReplayGainParser {
    const val MODE_OFF = 0
    const val MODE_TRACK = 1
    const val MODE_ALBUM = 2

    private const val R128_TO_RG_OFFSET_DB = 5f // RFC 7845 (-23 LUFS) -> ReplayGain (-18 LUFS)
    private const val MAX_GAIN_DB = 18f

    fun extractFromTracks(tracks: Tracks): ReplayGainAdjustment {
        var acc = ReplayGainAdjustment()
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSelected(i)) continue
                val meta = group.getTrackFormat(i).metadata ?: continue
                acc = acc.merge(extractFromMetadata(meta))
            }
        }
        return acc
    }

    fun extractFromMetadata(metadata: Metadata): ReplayGainAdjustment {
        val tags = LinkedHashMap<String, String>(8)
        for (i in 0 until metadata.length()) {
            when (val entry = metadata.get(i)) {
                is VorbisComment -> tags[entry.key.uppercase()] = entry.value
                is TextInformationFrame -> {
                    if (entry.id.equals("TXXX", ignoreCase = true)) {
                        val desc = entry.description?.uppercase()?.takeIf { it.isNotBlank() }
                        val value = entry.values.firstOrNull()?.takeIf { it.isNotBlank() }
                        if (desc != null && value != null) tags[desc] = value
                    }
                }
                is InternalFrame -> {
                    val desc = entry.description.uppercase()
                    if (desc.isNotBlank() && entry.text.isNotBlank()) tags[desc] = entry.text
                }
            }
        }
        return parseTags(tags)
    }

    fun parseTags(rawTags: Map<String, String>): ReplayGainAdjustment {
        if (rawTags.isEmpty()) return ReplayGainAdjustment()
        val tags = rawTags.entries.associate { (k, v) -> k.trim().uppercase() to v.trim() }

        val rgTrack = parseGainDb(tags["REPLAYGAIN_TRACK_GAIN"])
            ?: parseR128GainDb(tags["R128_TRACK_GAIN"])
        val rgAlbum = parseGainDb(tags["REPLAYGAIN_ALBUM_GAIN"])
            ?: parseR128GainDb(tags["R128_ALBUM_GAIN"])
        val rgTrackPeak = parsePeak(tags["REPLAYGAIN_TRACK_PEAK"])
        val rgAlbumPeak = parsePeak(tags["REPLAYGAIN_ALBUM_PEAK"])
        return ReplayGainAdjustment(rgTrack, rgTrackPeak, rgAlbum, rgAlbumPeak)
    }

    fun resolveGainDb(adj: ReplayGainAdjustment, mode: Int, preventClipping: Boolean): Float {
        if (mode == MODE_OFF || adj.isEmpty) return 0f
        val rawGain = when (mode) {
            MODE_ALBUM -> adj.albumGainDb ?: adj.trackGainDb
            else -> adj.trackGainDb ?: adj.albumGainDb
        } ?: return 0f
        val peak = when (mode) {
            MODE_ALBUM -> adj.albumPeak ?: adj.trackPeak
            else -> adj.trackPeak ?: adj.albumPeak
        }

        var gain = rawGain.coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB)
        if (preventClipping && peak != null && peak > 0.0001f) {
            val maxSafeGain = (20.0 * log10(0.99 / peak.toDouble())).toFloat()
            if (gain > maxSafeGain) gain = maxSafeGain
        }
        return gain.coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB)
    }

    private fun parseGainDb(raw: String?): Float? {
        raw ?: return null
        val cleaned = raw.lowercase().replace("db", "").replace(',', '.').trim()
        return cleaned.toFloatOrNull()?.takeIf { it.isFinite() }
    }

    private fun parseR128GainDb(raw: String?): Float? {
        val q78 = raw?.trim()?.toIntOrNull() ?: return null
        return (q78 / 256f) + R128_TO_RG_OFFSET_DB
    }

    private fun parsePeak(raw: String?): Float? {
        raw ?: return null
        return raw.replace(',', '.').trim().toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
    }
}

@OptIn(UnstableApi::class)
internal class ReplayGainTracker {
    private val map = HashMap<ExoPlayer, ReplayGainAdjustment>(4)

    fun onTracks(player: ExoPlayer, tracks: Tracks, proc: ReelAudioProcessor?, dsp: DspSettings, muted: Boolean) {
        val rg = ReplayGainParser.extractFromTracks(tracks)
        if (!rg.isEmpty) {
            map[player] = (map[player] ?: ReplayGainAdjustment()).merge(rg)
            apply(player, proc, dsp, muted)
        }
    }

    fun onMetadata(player: ExoPlayer, meta: Metadata, proc: ReelAudioProcessor?, dsp: DspSettings, muted: Boolean) {
        val rg = ReplayGainParser.extractFromMetadata(meta)
        if (!rg.isEmpty) {
            map[player] = (map[player] ?: ReplayGainAdjustment()).merge(rg)
            apply(player, proc, dsp, muted)
        }
    }

    fun apply(player: ExoPlayer, proc: ReelAudioProcessor?, dsp: DspSettings, muted: Boolean) {
        val db = if (muted) 0f else ReplayGainParser.resolveGainDb(
            map[player] ?: ReplayGainAdjustment(),
            dsp.replayGainMode,
            preventClipping = !dsp.limiterEnabled
        )
        proc?.setReplayGainDb(db)
    }

    fun reset(player: ExoPlayer) { map.remove(player) }
    fun clear() { map.clear() }
}
