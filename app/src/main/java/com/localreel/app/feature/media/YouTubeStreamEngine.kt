package com.localreel.app.feature.media

import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

data class ResolvedYouTubeStream(
    val videoUrl: String?,
    val audioUrl: String?,
    val hlsManifestUrl: String?,
    val userAgent: String,
    val isAudioOnly: Boolean,
    val title: String = "",
    val channel: String = "",
    val durationMs: Long = 0L,
    val resolvedAtMs: Long = System.currentTimeMillis()
) {
    fun isFresh(): Boolean = System.currentTimeMillis() - resolvedAtMs < 40L * 60_000L
}

data class ExtractedYouTubePlaylist(
    val title: String,
    val sourceUrl: String,
    val items: List<VideoItem>
)

/**
 * Pure-Kotlin YouTube playlist & direct stream resolver using YouTube InnerTube API.
 * - Matches exact client User-Agent to ExoPlayer HTTP requests (prevents CDN HTTP 403s)
 * - Supports native HLS manifests (iOS client) + adaptive 1080p video/audio MergingMediaSource + audio-only
 * - Zero downloading, zero external fragile dependencies
 */
object YouTubeStreamEngine {

    const val YT_PREFIX = "yt://"
    const val YT_AUDIO_PREFIX = "yta://"
    private const val INNERTUBE_PLAYER_URL = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
    private const val INNERTUBE_BROWSE_URL = "https://www.youtube.com/youtubei/v1/browse?prettyPrint=false"
    private const val MAX_PLAYLIST_ITEMS = 150

    private val streamCache = ConcurrentHashMap<String, ResolvedYouTubeStream>()
    private val PLAYLIST_ID_REGEX = Regex("[?&]list=([A-Za-z0-9_-]{10,})")
    private val VIDEO_ID_REGEX = Regex("(?:[?&]v=|youtu\\.be/|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})")

    fun isYouTubePath(path: String): Boolean = path.startsWith(YT_PREFIX) || path.startsWith(YT_AUDIO_PREFIX)
    fun isYouTubeAudioOnlyPath(path: String): Boolean = path.startsWith(YT_AUDIO_PREFIX)
    fun invalidateCache(encodedPath: String) { streamCache.remove(encodedPath) }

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
    fun thumbUrlFor(videoId: String): String = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

    suspend fun extractPlaylistOrVideo(rawUrl: String, audioOnly: Boolean): Result<ExtractedYouTubePlaylist> =
        withContext(Dispatchers.IO) {
            runCatching {
                val listId = extractPlaylistId(rawUrl)
                if (listId != null) return@runCatching fetchPlaylistItems(listId, rawUrl.trim(), audioOnly)
                val videoId = extractVideoId(rawUrl) ?: error("Not a valid YouTube playlist or video URL")
                val resolved = resolvePlayableStream(encodePath(videoId, audioOnly)).getOrThrow()
                val item = buildVideoItem(videoId, resolved.title.ifBlank { "YouTube Video" }, resolved.channel.ifBlank { "YouTube" }, resolved.durationMs, audioOnly, 0)
                ExtractedYouTubePlaylist(item.displayName, "https://www.youtube.com/watch?v=$videoId", listOf(item))
            }
        }

    suspend fun resolvePlayableStream(encodedPath: String, forceRefresh: Boolean = false): Result<ResolvedYouTubeStream> =
        withContext(Dispatchers.IO) {
            if (!forceRefresh) streamCache[encodedPath]?.takeIf { it.isFresh() }?.let { return@withContext Result.success(it) }
            runCatching {
                val audioOnly = isYouTubeAudioOnlyPath(encodedPath)
                val videoId = extractVideoId(encodedPath) ?: error("Invalid YouTube video ID")

                val clients = listOf(
                    ClientProfile("IOS", "20.10.4", "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)", "iPhone16,2"),
                    ClientProfile("ANDROID", "20.10.38", "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip", "Pixel 8"),
                    ClientProfile("ANDROID_VR", "1.61.48", "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip", "Quest 3"),
                    ClientProfile("TVHTML5_SIMPLY_EMBEDDED_PLAYER", "2.0", WEB_UA, "SmartTV"),
                )

                var lastErr = "Unable to resolve YouTube stream"
                for (cp in clients) {
                    val clientObj = JSONObject().put("clientName", cp.name).put("clientVersion", cp.version).put("deviceModel", cp.deviceModel).put("hl", "en").put("gl", "US")
                    val body = JSONObject().put("videoId", videoId).put("contentCheckOk", true).put("racyCheckOk", true).put("context", JSONObject().put("client", clientObj))

                    val resp = runCatching { postJson(INNERTUBE_PLAYER_URL, body.toString(), cp.userAgent) }.getOrNull() ?: continue
                    val parsed = parsePlayerResponse(resp, audioOnly, cp.userAgent)
                    if (parsed != null) {
                        streamCache[encodedPath] = parsed
                        return@runCatching parsed
                    }
                    resp.optJSONObject("playabilityStatus")?.optString("reason")?.takeIf { it.isNotBlank() }?.let { lastErr = it }
                }
                error(lastErr)
            }
        }

    fun parsePlayerResponse(root: JSONObject, audioOnly: Boolean, userAgent: String = WEB_UA): ResolvedYouTubeStream? {
        val sd = root.optJSONObject("streamingData") ?: return null
        val details = root.optJSONObject("videoDetails")
        val title = details?.optString("title").orEmpty()
        val channel = details?.optString("author").orEmpty()
        val durMs = (details?.optString("lengthSeconds")?.toLongOrNull() ?: 0L) * 1000L
        val hlsUrl = sd.optString("hlsManifestUrl").takeIf { it.isNotBlank() }

        val adaptive = sd.optJSONArray("adaptiveFormats") ?: JSONArray()
        val muxed = sd.optJSONArray("formats") ?: JSONArray()

        var bestAudioUrl: String? = null; var bestAudioScore = -1
        var bestVideoUrl: String? = null; var bestVideoScore = -1

        for (i in 0 until adaptive.length()) {
            val f = adaptive.optJSONObject(i) ?: continue
            val url = extractFormatUrl(f) ?: continue
            val mime = f.optString("mimeType")
            if (mime.startsWith("audio/")) {
                val codecBonus = if (mime.contains("opus", true) || mime.contains("mp4a", true)) 50_000 else 0
                val score = f.optInt("bitrate", 0) + codecBonus
                if (score > bestAudioScore) { bestAudioScore = score; bestAudioUrl = url }
            } else if (mime.startsWith("video/")) {
                val h = f.optInt("height", 0)
                if (h in 144..1080) {
                    val hwBonus = when { mime.contains("avc1", true) -> 200; mime.contains("vp9", true) -> 150; else -> 0 }
                    val score = h * 10 + hwBonus
                    if (score > bestVideoScore) { bestVideoScore = score; bestVideoUrl = url }
                }
            }
        }

        if (audioOnly) {
            val fallback = (0 until muxed.length()).firstNotNullOfOrNull { muxed.optJSONObject(it)?.optString("url")?.takeIf { u -> u.isNotBlank() } }
            val audio = bestAudioUrl ?: fallback
            return if (audio != null || hlsUrl != null) ResolvedYouTubeStream(null, audio, if (audio == null) hlsUrl else null, userAgent, true, title, channel, durMs) else null
        }

        if (bestVideoUrl != null && bestAudioUrl != null) {
            return ResolvedYouTubeStream(bestVideoUrl, bestAudioUrl, hlsUrl, userAgent, false, title, channel, durMs)
        }
        if (hlsUrl != null) {
            return ResolvedYouTubeStream(null, null, hlsUrl, userAgent, false, title, channel, durMs)
        }

        var bestMuxUrl: String? = null; var bestMuxH = -1
        for (i in 0 until muxed.length()) {
            val f = muxed.optJSONObject(i) ?: continue
            val url = extractFormatUrl(f) ?: continue
            val h = f.optInt("height", 0)
            if (h >= bestMuxH) { bestMuxH = h; bestMuxUrl = url }
        }
        return bestMuxUrl?.let { ResolvedYouTubeStream(it, null, null, userAgent, false, title, channel, durMs) }
    }

    private fun fetchPlaylistItems(listId: String, sourceUrl: String, audioOnly: Boolean): ExtractedYouTubePlaylist {
        val cleanId = listId.removePrefix("VL"); val items = ArrayList<VideoItem>(); val seenIds = HashSet<String>(); var title = "YouTube Playlist"
        val hdrs = mapOf("X-YouTube-Client-Name" to "1", "X-YouTube-Client-Version" to "2.20251201.00.00")
        val client = JSONObject().put("clientName", "WEB").put("clientVersion", "2.20251201.00.00").put("hl", "en").put("gl", "US")
        val body = JSONObject().put("browseId", "VL$cleanId").put("context", JSONObject().put("client", client))
        val root = runCatching { postJson(INNERTUBE_BROWSE_URL, body.toString(), WEB_UA, hdrs) }.getOrNull()
        if (root != null) {
            findPlaylistTitle(root).takeIf { it.isNotBlank() }?.let { title = it }
            var cont: String? = extractPlaylistRenderers(root, items, seenIds, audioOnly); var pages = 0
            while (cont != null && items.size < MAX_PLAYLIST_ITEMS && pages++ < 4) {
                val nextRoot = runCatching { postJson(INNERTUBE_BROWSE_URL, JSONObject().put("continuation", cont).put("context", JSONObject().put("client", client)).toString(), WEB_UA, hdrs) }.getOrNull() ?: break
                cont = extractPlaylistRenderers(nextRoot, items, seenIds, audioOnly)
            }
        }
        if (items.isEmpty()) {
            val initialJson = runCatching { getText("https://www.youtube.com/playlist?list=$cleanId&hl=en") }.getOrNull()?.let(::extractYtInitialDataJson)
            if (initialJson != null) { findPlaylistTitle(initialJson).takeIf { it.isNotBlank() }?.let { title = it }; extractPlaylistRenderers(initialJson, items, seenIds, audioOnly) }
        }
        require(items.isNotEmpty()) { "Playlist is empty, private, or unavailable" }
        return ExtractedYouTubePlaylist(title, sourceUrl, items.take(MAX_PLAYLIST_ITEMS))
    }

    private fun extractYtInitialDataJson(html: String): JSONObject? {
        val markers = listOf("var ytInitialData = ", "window[\"ytInitialData\"] = ")
        val start = markers.firstNotNullOfOrNull { m -> html.indexOf(m).takeIf { it >= 0 }?.plus(m.length) } ?: return null
        val end = html.indexOf(";</script>", start).takeIf { it > start } ?: return null
        return runCatching { JSONObject(html.substring(start, end)) }.getOrNull()
    }

    private fun getText(urlStr: String): String {
        val c = (URL(urlStr).openConnection() as HttpURLConnection).apply { requestMethod = "GET"; connectTimeout = 15_000; readTimeout = 20_000; instanceFollowRedirects = true; setRequestProperty("User-Agent", WEB_UA); setRequestProperty("Accept-Language", "en-US,en;q=0.9") }
        return try { check(c.responseCode in 200..299); c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
    }

    private fun findPlaylistTitle(root: JSONObject): String {
        val t1 = root.optJSONObject("header")?.optJSONObject("playlistHeaderRenderer")?.optJSONObject("title")?.optString("simpleText")
        if (!t1.isNullOrBlank()) return t1
        return root.optJSONObject("metadata")?.optJSONObject("playlistMetadataRenderer")?.optString("title").orEmpty()
    }

    fun extractPlaylistRenderers(node: Any?, out: MutableList<VideoItem>, seenIds: MutableSet<String>, audioOnly: Boolean): String? {
        var nextToken: String? = null
        when (node) {
            is JSONObject -> {
                val lockup = node.optJSONObject("lockupViewModel")
                if (lockup != null) {
                    val vid = lockup.optString("contentId")
                    val type = lockup.optString("contentType")
                    if (vid.length == 11 && (type.isBlank() || type.contains("VIDEO")) && seenIds.add(vid)) {
                        val meta = lockup.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")
                        val title = meta?.optJSONObject("title")?.optString("content").orEmpty().ifBlank { "Video ${out.size + 1}" }
                        val rows = meta?.optJSONObject("metadata")?.optJSONObject("contentMetadataViewModel")?.optJSONArray("metadataRows")
                        val channel = rows?.optJSONObject(0)?.optJSONArray("metadataParts")?.optJSONObject(0)
                            ?.optJSONObject("text")?.optString("content").orEmpty().ifBlank { "YouTube" }
                        out += buildVideoItem(vid, title, channel, lockupDurationMs(lockup), audioOnly, out.size)
                    }
                    return null
                }
                val pvr = node.optJSONObject("playlistVideoRenderer") ?: node.optJSONObject("playlistPanelVideoRenderer")
                if (pvr != null) {
                    val vid = pvr.optString("videoId")
                    if (vid.length == 11 && seenIds.add(vid)) {
                        val title = readRunsOrSimple(pvr.optJSONObject("title")).ifBlank { "Video ${out.size + 1}" }
                        val channel = readRunsOrSimple(pvr.optJSONObject("shortBylineText")).ifBlank { "YouTube" }
                        val durMs = (pvr.optString("lengthSeconds").toLongOrNull() ?: 0L) * 1000L
                        out += buildVideoItem(vid, title, channel, durMs, audioOnly, out.size)
                    }
                    return null
                }
                val cont = node.optJSONObject("continuationCommand")?.optString("token")
                if (!cont.isNullOrBlank()) nextToken = cont
                val keys = node.keys()
                while (keys.hasNext()) {
                    val child = extractPlaylistRenderers(node.opt(keys.next()), out, seenIds, audioOnly)
                    if (child != null && nextToken == null) nextToken = child
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val child = extractPlaylistRenderers(node.opt(i), out, seenIds, audioOnly)
                    if (child != null && nextToken == null) nextToken = child
                }
            }
        }
        return nextToken
    }

    private fun lockupDurationMs(lockup: JSONObject): Long {
        val overlays = lockup.optJSONObject("contentImage")?.optJSONObject("thumbnailViewModel")?.optJSONArray("overlays") ?: return 0L
        for (i in 0 until overlays.length()) {
            val badges = overlays.optJSONObject(i)?.optJSONObject("thumbnailBottomOverlayViewModel")?.optJSONArray("badges") ?: continue
            for (j in 0 until badges.length()) {
                val text = badges.optJSONObject(j)?.optJSONObject("thumbnailBadgeViewModel")?.optString("text").orEmpty()
                val parts = text.split(":").mapNotNull { it.toLongOrNull() }
                if (parts.size in 2..3 && parts.size == text.count { it == ':' } + 1) {
                    return parts.fold(0L) { acc, v -> acc * 60 + v } * 1000L
                }
            }
        }
        return 0L
    }

    private fun lockupDurationMs(lockup: JSONObject): Long {
        val overlays = lockup.optJSONObject("contentImage")?.optJSONObject("thumbnailViewModel")?.optJSONArray("overlays") ?: return 0L
        for (i in 0 until overlays.length()) {
            val badges = overlays.optJSONObject(i)?.optJSONObject("thumbnailBottomOverlayViewModel")?.optJSONArray("badges") ?: continue
            for (j in 0 until badges.length()) {
                val text = badges.optJSONObject(j)?.optJSONObject("thumbnailBadgeViewModel")?.optString("text").orEmpty()
                val parts = text.split(":").mapNotNull { it.toLongOrNull() }
                if (parts.size in 2..3 && parts.size == text.count { it == ':' } + 1) {
                    return parts.fold(0L) { acc, v -> acc * 60 + v } * 1000L
                }
            }
        }
        return 0L
    }

    private fun readRunsOrSimple(obj: JSONObject?): String {
        obj ?: return ""
        val simple = obj.optString("simpleText")
        if (simple.isNotBlank()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString { for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text").orEmpty()) }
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

    private fun postJson(urlStr: String, body: String, userAgent: String, extraHeaders: Map<String, String> = emptyMap()): JSONObject {
        val c = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 15_000; readTimeout = 20_000
            setRequestProperty("Content-Type", "application/json"); setRequestProperty("User-Agent", userAgent); setRequestProperty("Origin", "https://www.youtube.com")
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val text = (if (c.responseCode in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(c.responseCode in 200..299) { "YouTube API HTTP ${c.responseCode}" }
            return JSONObject(text)
        } finally { c.disconnect() }
    }

    private fun extractFormatUrl(fmt: JSONObject): String? {
        fmt.optString("url").takeIf { it.isNotBlank() }?.let { return it }
        val cipher = fmt.optString("signatureCipher").ifBlank { fmt.optString("cipher") }
        if (cipher.isBlank()) return null
        val params = cipher.split("&").mapNotNull { part ->
            val eq = part.indexOf('='); if (eq <= 0) null
            else part.substring(0, eq) to runCatching { URLDecoder.decode(part.substring(eq + 1), "UTF-8") }.getOrDefault("")
        }.toMap()
        val baseUrl = params["url"]?.takeIf { it.isNotBlank() } ?: return null
        // Only accept unscrambled sig params (s= requires JS deciphering)
        if (params.containsKey("s")) return null
        val sig = params["sig"]
        val sp = params["sp"].orEmpty().ifBlank { "signature" }
        return if (!sig.isNullOrBlank()) "$baseUrl&$sp=$sig" else baseUrl
    }

    private data class ClientProfile(val name: String, val version: String, val userAgent: String, val deviceModel: String)
    private const val WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
}
