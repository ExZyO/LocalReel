package com.localreel.app.feature.media

import android.util.LruCache
import com.localreel.app.core.model.ChapterItem
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.Formatters
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

data class ResolvedYouTubeStream(
    val videoUrl: String?,
    val audioUrl: String?,
    val hlsManifestUrl: String?,
    val userAgent: String,
    val isAudioOnly: Boolean,
    val title: String = "",
    val channel: String = "",
    val durationMs: Long = 0L,
    val chapters: List<ChapterItem> = emptyList(),
    val resolvedAtMs: Long = System.currentTimeMillis()
) {
    fun isFresh(): Boolean = System.currentTimeMillis() - resolvedAtMs < 40L * 60_000L
}

data class ExtractedYouTubePlaylist(
    val title: String,
    val sourceUrl: String,
    val items: List<VideoItem>
)

internal data class VideoCandidate(val url: String, val height: Int, val mimeType: String, val bitrate: Int)
internal data class AudioCandidate(val url: String, val mimeType: String, val bitrate: Int)

/**
 * YouTube stream & playlist resolver powered by NewPipeExtractor v0.27.1.
 * Handles JS signature deciphering, n-param throttling deobfuscation, SABR workarounds,
 * adaptive 1080p video+audio MergingMediaSource, HLS live fallback, and chapter extraction.
 */
object YouTubeStreamEngine {

    const val YT_PREFIX = "yt://"
    const val YT_AUDIO_PREFIX = "yta://"
    private const val MAX_PLAYLIST_ITEMS = 150
    private const val MAX_VIDEO_HEIGHT = 1080

    private val streamCache = LruCache<String, ResolvedYouTubeStream>(64)
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Result<ResolvedYouTubeStream>>>()
    private val _resolvedPaths = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 8)
    val resolvedPaths: kotlinx.coroutines.flow.SharedFlow<String> = _resolvedPaths
    private val PLAYLIST_ID_REGEX = Regex("[?&]list=([A-Za-z0-9_-]{10,})")
    private val VIDEO_ID_REGEX = Regex("(?:[?&]v=|youtu\\.be/|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})")

    fun isYouTubePath(path: String): Boolean = path.startsWith(YT_PREFIX) || path.startsWith(YT_AUDIO_PREFIX)
    fun isYouTubeAudioOnlyPath(path: String): Boolean = path.startsWith(YT_AUDIO_PREFIX)
    fun invalidateCache(encodedPath: String) { streamCache.remove(encodedPath) }
    fun clearCache() { streamCache.evictAll() }
    fun getCachedChapters(encodedPath: String): List<ChapterItem> = streamCache.get(encodedPath)?.chapters.orEmpty()

    fun extractVideoId(raw: String): String? {
        val clean = raw.removePrefix(YT_AUDIO_PREFIX).removePrefix(YT_PREFIX).trim()
        if (clean.matches(Regex("^[A-Za-z0-9_-]{11}$"))) return clean
        return VIDEO_ID_REGEX.find(clean)?.groupValues?.get(1)
    }

    fun extractPlaylistId(raw: String): String? {
        val clean = raw.trim()
        if (clean.matches(Regex("^(PL|OLAK|UU|LL|FL|RD)[A-Za-z0-9_-]{8,}$"))) return clean
        return PLAYLIST_ID_REGEX.find(clean)?.groupValues?.get(1)
    }

    fun encodePath(videoId: String, audioOnly: Boolean): String = (if (audioOnly) YT_AUDIO_PREFIX else YT_PREFIX) + videoId
    fun thumbUrlFor(videoId: String): String = "https://i.ytimg.com/vi/$videoId/mqdefault.jpg"

    suspend fun extractPlaylistOrVideo(rawUrl: String, audioOnly: Boolean): Result<ExtractedYouTubePlaylist> =
        withContext(Dispatchers.IO) {
            runCatching {
                NewPipeDownloader.ensureInitialized()
                val listId = extractPlaylistId(rawUrl)
                if (listId != null) return@runCatching fetchPlaylistItems(listId, rawUrl.trim(), audioOnly)

                val videoId = extractVideoId(rawUrl) ?: error("Not a valid YouTube playlist or video URL")
                val resolved = resolvePlayableStream(encodePath(videoId, audioOnly)).getOrThrow()
                val item = buildVideoItem(
                    videoId = videoId,
                    title = resolved.title.ifBlank { "YouTube Video" },
                    channel = resolved.channel.ifBlank { "YouTube" },
                    durMs = resolved.durationMs,
                    audioOnly = audioOnly,
                    order = 0
                )
                ExtractedYouTubePlaylist(item.displayName, "https://www.youtube.com/watch?v=$videoId", listOf(item))
            }
        }

    suspend fun resolvePlayableStream(encodedPath: String, forceRefresh: Boolean = false): Result<ResolvedYouTubeStream> =
        withContext(Dispatchers.IO) {
            if (!forceRefresh) {
                streamCache.get(encodedPath)?.takeIf { it.isFresh() }?.let { return@withContext Result.success(it) }
                inFlight[encodedPath]?.let { return@withContext it.await() }
            }
            val deferred = CompletableDeferred<Result<ResolvedYouTubeStream>>()
            val existing = if (!forceRefresh) inFlight.putIfAbsent(encodedPath, deferred) else null
            if (existing != null) return@withContext existing.await()

            val result = runCatching {
                NewPipeDownloader.ensureInitialized()
                val audioOnly = isYouTubeAudioOnlyPath(encodedPath)
                val videoId = extractVideoId(encodedPath) ?: error("Invalid YouTube video ID")
                val watchUrl = "https://www.youtube.com/watch?v=$videoId"
                val info = StreamInfo.getInfo(ServiceList.YouTube, watchUrl)

                val videoOnly = info.videoOnlyStreams.mapNotNull { s ->
                    if (!s.isUrl || s.deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP) return@mapNotNull null
                    val url = s.content.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    VideoCandidate(url, s.height, s.format?.mimeType.orEmpty(), s.bitrate)
                }
                val muxed = info.videoStreams.mapNotNull { s ->
                    if (!s.isUrl || s.deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP) return@mapNotNull null
                    val url = s.content.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    VideoCandidate(url, s.height, s.format?.mimeType.orEmpty(), s.bitrate)
                }
                val audios = info.audioStreams.mapNotNull { s ->
                    if (!s.isUrl || s.deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP) return@mapNotNull null
                    val url = s.content.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    AudioCandidate(url, s.format?.mimeType.orEmpty(), s.averageBitrate.coerceAtLeast(0))
                }
                val hls = info.hlsUrl.takeIf { it.isNotBlank() }
                val chapters = info.streamSegments.mapIndexed { idx, seg ->
                    val startMs = seg.startTimeSeconds.toLong().coerceAtLeast(0L) * 1000L
                    ChapterItem(
                        index = idx,
                        title = seg.title.ifBlank { "Chapter ${idx + 1}" },
                        startMs = startMs,
                        timeLabel = Formatters.formatDuration(startMs).ifEmpty { "0:00" }
                    )
                }

                val resolved = selectBestStreams(
                    videoOnly = videoOnly,
                    muxed = muxed,
                    audios = audios,
                    hlsUrl = hls,
                    audioOnly = audioOnly,
                    title = info.name.orEmpty(),
                    channel = info.uploaderName.orEmpty(),
                    durationMs = info.duration.coerceAtLeast(0L) * 1000L,
                    chapters = chapters
                ) ?: error("No playable stream found for $videoId")

                streamCache.put(encodedPath, resolved)
                _resolvedPaths.tryEmit(encodedPath)
                resolved
            }
            deferred.complete(result)
            inFlight.remove(encodedPath, deferred)
            result
        }

    internal fun selectBestStreams(
        videoOnly: List<VideoCandidate>,
        muxed: List<VideoCandidate>,
        audios: List<AudioCandidate>,
        hlsUrl: String?,
        audioOnly: Boolean,
        title: String,
        channel: String,
        durationMs: Long,
        chapters: List<ChapterItem> = emptyList(),
        userAgent: String = NewPipeDownloader.USER_AGENT
    ): ResolvedYouTubeStream? {
        val bestAudio = audios.maxByOrNull { a ->
            val codecBonus = when {
                a.mimeType.contains("webm", true) || a.mimeType.contains("opus", true) -> 40_000
                a.mimeType.contains("mp4", true) || a.mimeType.contains("m4a", true) -> 30_000
                else -> 0
            }
            a.bitrate + codecBonus
        }

        if (audioOnly) {
            val audioUrl = bestAudio?.url ?: muxed.maxByOrNull { it.height }?.url
            return when {
                audioUrl != null -> ResolvedYouTubeStream(null, audioUrl, null, userAgent, true, title, channel, durationMs, chapters)
                !hlsUrl.isNullOrBlank() -> ResolvedYouTubeStream(null, null, hlsUrl, userAgent, true, title, channel, durationMs, chapters)
                else -> null
            }
        }

        val bestVideo = videoOnly
            .filter { it.height in 144..MAX_VIDEO_HEIGHT }
            .maxByOrNull { v ->
                val codecBonus = when {
                    v.mimeType.contains("mp4", true) -> 200
                    v.mimeType.contains("webm", true) -> 150
                    else -> 0
                }
                v.height * 10 + codecBonus
            }

        if (bestVideo != null && bestAudio != null) {
            return ResolvedYouTubeStream(bestVideo.url, bestAudio.url, hlsUrl, userAgent, false, title, channel, durationMs, chapters)
        }
        val bestMuxed = muxed.filter { it.height <= MAX_VIDEO_HEIGHT }.maxByOrNull { it.height } ?: muxed.maxByOrNull { it.height }
        if (bestMuxed != null) {
            return ResolvedYouTubeStream(bestMuxed.url, null, hlsUrl, userAgent, false, title, channel, durationMs, chapters)
        }
        if (!hlsUrl.isNullOrBlank()) {
            return ResolvedYouTubeStream(null, null, hlsUrl, userAgent, false, title, channel, durationMs, chapters)
        }
        return null
    }

    private fun fetchPlaylistItems(listId: String, sourceUrl: String, audioOnly: Boolean): ExtractedYouTubePlaylist {
        val cleanId = listId.removePrefix("VL")
        val playlistUrl = "https://www.youtube.com/playlist?list=$cleanId"
        val info = PlaylistInfo.getInfo(ServiceList.YouTube, playlistUrl)
        val title = info.name.takeIf { !it.isNullOrBlank() } ?: "YouTube Playlist"

        val items = ArrayList<VideoItem>()
        val seenIds = HashSet<String>()

        fun collect(list: List<StreamInfoItem>) {
            for (s in list) {
                if (items.size >= MAX_PLAYLIST_ITEMS) break
                val vid = extractVideoId(s.url.orEmpty()) ?: continue
                if (!seenIds.add(vid)) continue
                items += buildVideoItem(
                    videoId = vid,
                    title = s.name.takeIf { !it.isNullOrBlank() } ?: "Video ${items.size + 1}",
                    channel = s.uploaderName.takeIf { !it.isNullOrBlank() } ?: "YouTube",
                    durMs = s.duration.coerceAtLeast(0L) * 1000L,
                    audioOnly = audioOnly,
                    order = items.size
                )
            }
        }

        collect(info.relatedItems)
        var nextPage = info.nextPage
        var pages = 0
        while (nextPage != null && items.size < MAX_PLAYLIST_ITEMS && pages++ < 4) {
            val more = runCatching { PlaylistInfo.getMoreItems(ServiceList.YouTube, playlistUrl, nextPage) }.getOrNull() ?: break
            collect(more.items)
            nextPage = more.nextPage
        }
        require(items.isNotEmpty()) { "Playlist is empty, private, or unavailable" }
        return ExtractedYouTubePlaylist(title, sourceUrl, items)
    }

    fun buildVideoItem(videoId: String, title: String, channel: String, durMs: Long, audioOnly: Boolean, order: Int): VideoItem {
        val path = encodePath(videoId, audioOnly)
        return VideoItem(
            path = path, parentPath = "youtube", parentName = channel, rootPath = "youtube",
            name = title, displayName = title, lastModified = System.currentTimeMillis(), sizeBytes = 0L,
            durationMs = durMs, customOrder = order, lastPositionMs = 0L, playCount = 0, lastPlayedAt = 0L, rating = 0,
            sizeLabel = if (audioOnly) "YT Audio" else "YT Stream", durationLabel = Formatters.formatDuration(durMs),
            modifiedLabel = if (audioOnly) "YouTube Audio" else "YouTube", thumbKey = thumbUrlFor(videoId), isNew = false
        )
    }
}
