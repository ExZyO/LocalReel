package com.localreel.app.feature.media

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.localreel.app.core.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Thread-safe live scrub frame-preview extractor with quantized 500ms LRU bitmap caching.
 * Decodes small 240x136 keyframe thumbnails off the UI thread so scrubbing stays locked at 120Hz.
 */
class ScrubPreviewEngine {

    private val mutex = Mutex()
    private val cache = LruCache<Long, ImageBitmap>(36)
    private var retriever: MediaMetadataRetriever? = null
    private var loadedPath: String? = null

    suspend fun getFrame(path: String, positionMs: Long): ImageBitmap? {
        if (Formatters.isAudioOnly(path)) return null
        val bucket = (positionMs / 500L).coerceAtLeast(0L)
        if (loadedPath == path) {
            cache.get(bucket)?.let { return it }
        }

        return withContext(Dispatchers.IO) {
            mutex.withLock {
                if (loadedPath != path) {
                    releaseLocked()
                    cache.evictAll()
                    val r = MediaMetadataRetriever()
                    val ok = runCatching { r.setDataSource(path) }.isSuccess
                    if (!ok) {
                        runCatching { r.release() }
                        return@withLock null
                    }
                    retriever = r
                    loadedPath = path
                }
                cache.get(bucket)?.let { return@withLock it }

                val r = retriever ?: return@withLock null
                val timeUs = bucket * 500_000L
                val bmp = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        r.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 320)
                    } else {
                        r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { raw ->
                            val scale = 320f / maxOf(raw.width, raw.height).coerceAtLeast(1)
                            if (scale >= 1f) raw
                            else Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(16), (raw.height * scale).toInt().coerceAtLeast(16), true).also { raw.recycle() }
                        }
                    }
                }.getOrNull() ?: return@withLock null

                val img = bmp.asImageBitmap()
                cache.put(bucket, img)
                img
            }
        }
    }

    fun release() {
        runCatching { retriever?.release() }
        retriever = null
        loadedPath = null
        cache.evictAll()
    }

    private fun releaseLocked() {
        runCatching { retriever?.release() }
        retriever = null
        loadedPath = null
    }
}
