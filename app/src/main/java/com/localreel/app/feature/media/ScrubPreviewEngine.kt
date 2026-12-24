package com.localreel.app.feature.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.localreel.app.core.util.Formatters
import com.localreel.app.core.util.VaultCrypto
import com.localreel.app.core.util.VaultMediaDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class ScrubPreviewEngine(private val context: Context) {

    private val mutex = Mutex()
    private val cache = LruCache<Long, ImageBitmap>(36)
    private var retriever: MediaMetadataRetriever? = null
    private var vaultSource: VaultMediaDataSource? = null
    private var loadedPath: String? = null

    suspend fun getFrame(path: String, positionMs: Long): ImageBitmap? {
        if (Formatters.isAudioOnly(path) || YouTubeStreamEngine.isYouTubePath(path) || path.startsWith("http://") || path.startsWith("https://")) return null
        val bucket = (positionMs / 500L).coerceAtLeast(0L)
        if (loadedPath == path) cache.get(bucket)?.let { return it }

        return withContext(Dispatchers.IO) {
            mutex.withLock {
                if (loadedPath != path) {
                    releaseLocked(); cache.evictAll()
                    val r = MediaMetadataRetriever()
                    val ok = runCatching {
                        if (path.endsWith(VaultCrypto.VAULT_EXT, ignoreCase = true)) {
                            val ds = VaultMediaDataSource(context.applicationContext, File(path))
                            vaultSource = ds; r.setDataSource(ds)
                        } else r.setDataSource(path)
                    }.isSuccess
                    if (!ok) { runCatching { r.release() }; runCatching { vaultSource?.close() }; vaultSource = null; return@withLock null }
                    retriever = r; loadedPath = path
                }
                cache.get(bucket)?.let { return@withLock it }

                val r = retriever ?: return@withLock null
                val timeUs = bucket * 500_000L
                val bmp = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        r.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 320)
                    } else {
                        r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { raw ->
                            val s = 320f / maxOf(raw.width, raw.height).coerceAtLeast(1)
                            if (s >= 1f) raw else Bitmap.createScaledBitmap(raw, (raw.width * s).toInt().coerceAtLeast(16), (raw.height * s).toInt().coerceAtLeast(16), true).also { raw.recycle() }
                        }
                    }
                }.getOrNull() ?: return@withLock null

                bmp.asImageBitmap().also { cache.put(bucket, it) }
            }
        }
    }

    fun release() { releaseLocked(); cache.evictAll() }
    private fun releaseLocked() { runCatching { retriever?.release() }; runCatching { vaultSource?.close() }; retriever = null; vaultSource = null; loadedPath = null }
}
