package com.localreel.app.feature.media

import android.util.LruCache
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

@Immutable
data class LyricLine(
    val timeMs: Long,
    val text: String
)

@Immutable
data class LyricsDocument(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val source: String
)

/**
 * Synced & unsynced lyrics engine:
 *  1. Local `.lrc` sidecar next to the media file (zero network, instant)
 *  2. Embedded Media3 Vorbis/FLAC (`LYRICS`/`SYNCEDLYRICS`) or ID3 `USLT`/`TXXX` tags
 *  3. On-demand LRCLIB (`lrclib.net/api/search`) lookup with duration matching
 */
@OptIn(UnstableApi::class)
object LyricsEngine {

    private const val LRCLIB_SEARCH = "https://lrclib.net/api/search?q="
    private const val MAX_DURATION_DIFF_SEC = 8.0

    private val TIME_TAG_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val OFFSET_TAG_REGEX = Regex("""(?i)\[offset:\s*([+-]?\d+)\s*]""")
    private val META_TAG_REGEX = Regex("""^\s*\[[a-zA-Z]{1,10}:.*]\s*$""")
    private val WORD_TAG_REGEX = Regex("""<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>""")
    private val MEDIA_EXT_REGEX = Regex("""(?i)\.(mp4|mkv|webm|mov|m4v|avi|mp3|flac|m4a|m4b|aac|opus|ogg|wav|wma|mka)$""")
    private val NOISE_TOKENS = Regex("""(?i)\b(official\s*(music\s*)?video|lyric\s*video|audio|hd|4k|1080p|720p|remastered|mv|hq)\b""")
    private val BRACKET_NOISE = Regex("""[\[(](official|lyric|audio|video|hd|4k|mv|hq|remastered)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)

    private const val MAX_RESPONSE_BYTES = 1024 * 1024
    private val cache = LruCache<String, LyricsDocument>(64)

    fun getCached(mediaPath: String): LyricsDocument? = cache.get(mediaPath)
    fun clearCache(mediaPath: String) { cache.remove(mediaPath) }
    fun clearAllCache() { cache.evictAll() }

    suspend fun loadLocalSidecar(mediaPath: String): LyricsDocument? {
        cache.get(mediaPath)?.let { return it }
        if (mediaPath.startsWith("yt://") || mediaPath.startsWith("yta://") ||
            mediaPath.startsWith("net://") || mediaPath.startsWith("content://") ||
            mediaPath.endsWith(".lrv", ignoreCase = true)
        ) return null

        return withContext(Dispatchers.IO) {
            val mediaFile = File(mediaPath)
            val parent = mediaFile.parentFile ?: return@withContext null
            val stem = mediaFile.nameWithoutExtension
            val candidate = listOf(File(parent, "$stem.lrc"), File(parent, "$stem.LRC"))
                .firstOrNull { it.exists() && it.isFile && it.length() in 1L..512_000L }
                ?: return@withContext null

            val raw = runCatching { candidate.readText(Charsets.UTF_8) }.getOrNull() ?: return@withContext null
            parseLrc(raw, source = "Local .lrc")?.also { cache.put(mediaPath, it) }
        }
    }

    fun extractFromMetadata(metadata: Metadata): LyricsDocument? {
        for (i in 0 until metadata.length()) {
            val raw: String? = when (val entry = metadata.get(i)) {
                is VorbisComment -> {
                    val k = entry.key.uppercase()
                    if (k == "LYRICS" || k == "SYNCEDLYRICS" || k == "UNSYNCEDLYRICS") entry.value else null
                }
                is TextInformationFrame -> {
                    val id = entry.id.uppercase()
                    val desc = entry.description?.uppercase().orEmpty()
                    if (id == "USLT" || (id == "TXXX" && (desc == "LYRICS" || desc == "SYNCEDLYRICS"))) {
                        entry.values.firstOrNull()
                    } else null
                }
                else -> null
            }
            if (!raw.isNullOrBlank()) {
                parseLrc(raw, source = "Embedded")?.let { return it }
            }
        }
        return null
    }

    suspend fun fetchFromLrcLib(mediaPath: String, title: String, durationMs: Long): Result<LyricsDocument?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val query = cleanQueryTitle(title)
                require(query.isNotBlank()) { "Track title is empty" }
                val url = LRCLIB_SEARCH + URLEncoder.encode(query, "UTF-8")
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5_000
                    readTimeout = 7_000
                    setRequestProperty("User-Agent", "LocalReel-Android (https://github.com/ExZyO/LocalReel)")
                }
                val body = try {
                    check(conn.responseCode in 200..299) { "LRCLIB HTTP ${conn.responseCode}" }
                    conn.inputStream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8 * 1024)
                        var total = 0
                        while (true) {
                            val n = input.read(buf); if (n <= 0) break
                            total += n
                            if (total > MAX_RESPONSE_BYTES) break
                            out.write(buf, 0, n)
                        }
                        out.toString(Charsets.UTF_8.name())
                    }
                } finally {
                    conn.disconnect()
                }
                val doc = selectBestLrcLibMatch(body, durationMs)
                if (doc != null) cache.put(mediaPath, doc)
                doc
            }
        }

    fun cleanQueryTitle(rawTitle: String): String = rawTitle
        .replace(MEDIA_EXT_REGEX, "")
        .replace(BRACKET_NOISE, " ")
        .replace(NOISE_TOKENS, " ")
        .replace('_', ' ')
        .replace(Regex("""\s+"""), " ")
        .trim()

    fun selectBestLrcLibMatch(rawJson: String, targetDurationMs: Long): LyricsDocument? {
        val arr = runCatching { JSONArray(rawJson) }.getOrNull() ?: return null
        val targetSec = targetDurationMs / 1000.0
        var bestDoc: LyricsDocument? = null
        var bestScore = Double.NEGATIVE_INFINITY

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optBoolean("instrumental", false)) continue
            val synced = obj.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
            val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
            val rawLyrics = synced ?: plain ?: continue

            val itemSec = obj.optDouble("duration", -1.0)
            val durPenalty = if (targetSec > 5.0 && itemSec > 0.0) {
                val diff = abs(itemSec - targetSec)
                if (diff > MAX_DURATION_DIFF_SEC) continue
                -diff
            } else 0.0

            val score = (if (synced != null) 100.0 else 0.0) + durPenalty
            if (score > bestScore) {
                val parsed = parseLrc(rawLyrics, source = "LRCLIB") ?: continue
                bestScore = score
                bestDoc = parsed
            }
        }
        return bestDoc
    }

    fun parseLrc(rawText: String, source: String): LyricsDocument? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return null

        val offsetMs = OFFSET_TAG_REGEX.find(trimmed)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val syncedLines = ArrayList<LyricLine>()
        val plainLines = ArrayList<LyricLine>()

        for (rawLine in trimmed.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val matches = TIME_TAG_REGEX.findAll(line).toList()
            if (matches.isNotEmpty()) {
                val text = line.replace(TIME_TAG_REGEX, "").replace(WORD_TAG_REGEX, "").trim()
                if (text.isEmpty()) continue
                for (m in matches) {
                    val mins = m.groupValues[1].toLongOrNull() ?: continue
                    val secs = m.groupValues[2].toLongOrNull() ?: continue
                    val fracStr = m.groupValues[3]
                    val fracMs = when (fracStr.length) {
                        0 -> 0L
                        1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                        2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                        else -> fracStr.take(3).toLongOrNull() ?: 0L
                    }
                    // LRC spec: positive [offset:ms] shifts timestamps earlier
                    val ts = (mins * 60_000L + secs * 1_000L + fracMs - offsetMs).coerceAtLeast(0L)
                    syncedLines += LyricLine(ts, text)
                }
            } else if (!META_TAG_REGEX.matches(line)) {
                plainLines += LyricLine(-1L, line)
            }
        }

        return when {
            syncedLines.isNotEmpty() -> LyricsDocument(syncedLines.sortedBy { it.timeMs }, isSynced = true, source = source)
            plainLines.isNotEmpty() -> LyricsDocument(plainLines, isSynced = false, source = source)
            else -> null
        }
    }

    /** Binary search returning the index of the latest lyric line at or before [positionMs], or -1. */
    fun activeLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty() || positionMs < lines.first().timeMs) return -1
        var lo = 0
        var hi = lines.lastIndex
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }
}
