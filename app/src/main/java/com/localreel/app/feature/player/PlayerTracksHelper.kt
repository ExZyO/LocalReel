package com.localreel.app.feature.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.localreel.app.core.model.MediaTechInfo
import com.localreel.app.core.model.TrackChoice
import com.localreel.app.core.util.Formatters
import java.util.Locale

@OptIn(UnstableApi::class)
object PlayerTracksHelper {

    fun getTracks(player: ExoPlayer?, trackType: Int): List<TrackChoice> {
        player ?: return emptyList()
        val result = ArrayList<TrackChoice>()
        player.currentTracks.groups.forEachIndexed { gIdx, group ->
            if (group.type != trackType) return@forEachIndexed
            for (tIdx in 0 until group.length) {
                if (!group.isTrackSupported(tIdx)) continue
                val fmt = group.getTrackFormat(tIdx)
                val lang = fmt.language?.let { Locale.forLanguageTag(it).displayLanguage }?.ifBlank { null }
                val rawLabel = fmt.label?.ifBlank { null }
                val spec = when (trackType) {
                    C.TRACK_TYPE_AUDIO -> buildList {
                        fmt.sampleMimeType?.substringAfter("/")?.uppercase(Locale.ROOT)?.let(::add)
                        if (fmt.channelCount > 0) add("${fmt.channelCount}ch")
                        if (fmt.sampleRate > 0) add("${fmt.sampleRate / 1000}kHz")
                    }.joinToString(" • ")
                    else -> fmt.sampleMimeType?.substringAfter("/")?.uppercase(Locale.ROOT).orEmpty()
                }
                val title = listOfNotNull(rawLabel ?: lang, spec.ifBlank { null })
                    .joinToString(" — ")
                    .ifBlank { "Track ${result.size + 1}" }
                result += TrackChoice(gIdx, tIdx, title, group.isTrackSelected(tIdx))
            }
        }
        return result
    }

    fun selectTrack(player: ExoPlayer?, trackType: Int, choice: TrackChoice?) {
        player ?: return
        val builder = player.trackSelectionParameters.buildUpon().clearOverridesOfType(trackType)
        if (choice == null) builder.setTrackTypeDisabled(trackType, true)
        else {
            val group = player.currentTracks.groups.getOrNull(choice.groupIndex) ?: return
            builder.setTrackTypeDisabled(trackType, false)
            builder.addOverride(TrackSelectionOverride(group.mediaTrackGroup, choice.trackIndex))
        }
        player.trackSelectionParameters = builder.build()
    }

    @OptIn(UnstableApi::class)
    fun extractMediaInfo(player: ExoPlayer?, preferSoftware: Boolean): MediaTechInfo {
        val v = player?.videoFormat; val a = player?.audioFormat
        val res = if (v != null && v.width > 0 && v.height > 0) "${v.width} × ${v.height}" else "—"
        val fps = if (v != null && v.frameRate > 0f) String.format(Locale.US, "%.2f fps", v.frameRate) else "—"
        val vCodec = v?.codecs ?: v?.sampleMimeType?.substringAfter("/")?.uppercase(Locale.ROOT) ?: "—"
        val aCodec = a?.codecs ?: a?.sampleMimeType?.substringAfter("/")?.uppercase(Locale.ROOT) ?: "—"
        val aSpec = buildList {
            if (a != null && a.sampleRate > 0) add("${a.sampleRate} Hz")
            if (a != null && a.channelCount > 0) add("${a.channelCount} ch")
        }.joinToString(" • ").ifBlank { "—" }

        return MediaTechInfo(
            res, fps, vCodec, Formatters.formatBitrate(v?.bitrate ?: -1),
            aCodec, aSpec, Formatters.formatBitrate(a?.bitrate ?: -1),
            if (preferSoftware) "SW (NextLib FFmpeg)" else "HW+ (MediaCodec + FFmpeg)"
        )
    }
}
