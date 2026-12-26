package com.localreel.app.feature.media

import android.util.LruCache
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

@Immutable
data class SponsorSegment(
    val uuid: String,
    val category: String,
    val startMs: Long,
    val endMs: Long
) {
    val label: String
        get() = when (category) {
            "sponsor" -> "Sponsor"
            "selfpromo" -> "Self-Promo"
            "interaction" -> "Interaction Reminder"
            "intro" -> "Intro"
            "outro" -> "Outro"
            "music_offtopic" -> "Non-Music"
            else -> "Segment"
        }
}

/**
 * Privacy-preserving k-anonymity SponsorBlock client.
 * Sends only the first 4 hex characters of SHA-256(videoId) to sponsor.ajay.app
 * and caches results per videoId in memory.
 */
object SponsorBlockClient {

    private const val API_BASE = "https://sponsor.ajay.app/api/skipSegments"
    private const val CATEGORIES_JSON = """["sponsor","selfpromo","interaction","intro","outro","music_offtopic"]"""
    private const val MAX_RESPONSE_BYTES = 512 * 1024
    private val cache = LruCache<String, List<SponsorSegment>>(128)

    fun clearCache() { cache.evictAll() }

    suspend fun fetchSegments(videoId: String): List<SponsorSegment> {
        cache.get(videoId)?.let { return it }
        return withContext(Dispatchers.IO) {
            val segments = runCatching {
                val prefix = sha256Prefix4(videoId)
                val cats = URLEncoder.encode(CATEGORIES_JSON, "UTF-8")
                val url = "$API_BASE/$prefix?categories=$cats"
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5_000
                    readTimeout = 6_000
                    setRequestProperty("User-Agent", "LocalReel-Android")
                }
                try {
                    when (conn.responseCode) {
                        200 -> {
                            val body = conn.inputStream.use { input ->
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
                            parseSkipSegmentsJson(videoId, body)
                        }
                        404 -> emptyList()
                        else -> return@withContext emptyList()
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull() ?: return@withContext emptyList()

            cache.put(videoId, segments)
            segments
        }
    }

    fun sha256Prefix4(videoId: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(videoId.toByteArray(Charsets.UTF_8))
        return "%02x%02x".format(digest[0], digest[1])
    }

    fun parseSkipSegmentsJson(targetVideoId: String, rawJson: String): List<SponsorSegment> {
        val root = runCatching { JSONArray(rawJson) }.getOrNull() ?: return emptyList()
        val result = ArrayList<SponsorSegment>()
        for (i in 0 until root.length()) {
            val entry = root.optJSONObject(i) ?: continue
            if (entry.optString("videoID") != targetVideoId) continue
            val segArr = entry.optJSONArray("segments") ?: continue
            for (j in 0 until segArr.length()) {
                val segObj = segArr.optJSONObject(j) ?: continue
                val action = segObj.optString("actionType", "skip")
                if (action != "skip") continue
                val bounds = segObj.optJSONArray("segment") ?: continue
                if (bounds.length() < 2) continue
                val startMs = (bounds.optDouble(0, -1.0) * 1000.0).toLong()
                val endMs = (bounds.optDouble(1, -1.0) * 1000.0).toLong()
                if (startMs < 0L || endMs <= startMs + 400L) continue
                val uuid = segObj.optString("UUID").ifBlank { "${targetVideoId}_${startMs}_${endMs}" }
                val cat = segObj.optString("category", "sponsor")
                result += SponsorSegment(uuid = uuid, category = cat, startMs = startMs, endMs = endMs)
            }
        }
        return result.sortedBy { it.startMs }
    }

    /** Returns the first unskipped segment whose [startMs, endMs - 300ms) window contains [positionMs]. */
    fun findActiveSegment(segments: List<SponsorSegment>, positionMs: Long, skippedUuids: Set<String>): SponsorSegment? {
        for (seg in segments) {
            if (seg.uuid in skippedUuids) continue
            if (positionMs >= seg.startMs && positionMs < seg.endMs - 300L) return seg
        }
        return null
    }
}
