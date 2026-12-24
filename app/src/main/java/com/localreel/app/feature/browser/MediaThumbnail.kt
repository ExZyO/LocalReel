package com.localreel.app.feature.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import coil3.video.videoFramePercent
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters
import com.localreel.app.core.util.VaultCrypto
import com.localreel.app.core.util.VaultMediaDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object VaultThumbCache {
    private val cache = LruCache<String, ImageBitmap>(48)
    fun get(key: String): ImageBitmap? = cache.get(key)
    fun put(key: String, bmp: ImageBitmap) { cache.put(key, bmp) }
    fun clear() { cache.evictAll() }
}

object RemoteThumbCache {
    private val cache = LruCache<String, ImageBitmap>(64)
    fun get(key: String): ImageBitmap? = cache.get(key)
    fun put(key: String, bmp: ImageBitmap) { cache.put(key, bmp) }
}

@Composable
fun VideoThumbImage(
    path: String,
    cacheKey: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    sizePx: Int = 360,
    enableCrossfade: Boolean = true
) {
    val context = LocalContext.current

    // 1. Remote HTTPS thumbnail (YouTube streams) with persistent disk cache + downscaled decode
    val remoteUrl = when {
        cacheKey.startsWith("https://") || cacheKey.startsWith("http://") -> cacheKey
        path.startsWith("https://") || path.startsWith("http://") -> path
        else -> null
    }
    if (remoteUrl != null) {
        val memKey = "${remoteUrl}_$sizePx"
        val remoteBmp by produceState<ImageBitmap?>(initialValue = RemoteThumbCache.get(memKey), remoteUrl, sizePx) {
            if (value == null) value = fetchRemoteThumbCached(context, remoteUrl, sizePx)?.also { RemoteThumbCache.put(memKey, it) }
        }
        remoteBmp?.let { Image(bitmap = it, contentDescription = null, contentScale = contentScale, modifier = modifier) }
        return
    }

    if (Formatters.isAudioOnly(path) || path.startsWith("yt://") || path.startsWith("yta://")) return

    // 2. AES-256-CTR Encrypted Private Vault (.lrv) — RAM-only decode
    if (path.endsWith(VaultCrypto.VAULT_EXT, ignoreCase = true)) {
        val vaultBmp by produceState<ImageBitmap?>(initialValue = VaultThumbCache.get(cacheKey), path, cacheKey, sizePx) {
            if (value == null) value = decodeEncryptedVaultThumb(context, path, sizePx)?.also { VaultThumbCache.put(cacheKey, it) }
        }
        vaultBmp?.let { Image(bitmap = it, contentDescription = null, contentScale = contentScale, modifier = modifier) }
        return
    }

    // 3. Local video file via Coil 3 VideoFrameDecoder
    val request = remember(path, cacheKey, sizePx, enableCrossfade) {
        ImageRequest.Builder(context)
            .data(File(path))
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .size(sizePx, sizePx)
            .precision(Precision.INEXACT)
            .videoFramePercent(0.15)
            .crossfade(enableCrossfade)
            .build()
    }
    AsyncImage(model = request, contentDescription = null, contentScale = contentScale, modifier = modifier)
}

private suspend fun fetchRemoteThumbCached(context: Context, urlStr: String, maxDim: Int): ImageBitmap? =
    withContext(Dispatchers.IO) {
        runCatching {
            val cacheDir = File(context.applicationContext.cacheDir, "yt_thumbs").apply { mkdirs() }
            val hash = MessageDigest.getInstance("SHA-256").digest(urlStr.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
            val diskFile = File(cacheDir, "$hash.jpg")

            val bytes = if (diskFile.exists() && diskFile.length() > 128L) {
                diskFile.readBytes()
            } else {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000; readTimeout = 8_000; instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "LocalReel-Android")
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    conn.inputStream.use { it.readBytes() }.also { raw ->
                        if (raw.size > 128) runCatching { diskFile.writeBytes(raw) }
                    }
                } finally { conn.disconnect() }
            }
            decodeDownscaled(bytes, maxDim)?.asImageBitmap()
        }.getOrNull()
    }

private fun decodeDownscaled(bytes: ByteArray, maxDim: Int): Bitmap? {
    val target = maxDim.coerceAtLeast(96)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (bounds.outWidth / sample > target * 2 || bounds.outHeight / sample > target * 2) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

private suspend fun decodeEncryptedVaultThumb(context: Context, path: String, maxDim: Int): ImageBitmap? =
    withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.exists()) return@withContext null
        val r = MediaMetadataRetriever()
        val ds = runCatching { VaultMediaDataSource(context.applicationContext, file) }.getOrNull() ?: return@withContext null
        try {
            r.setDataSource(ds)
            val durMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val timeUs = (durMs * 150L).coerceAtLeast(0L)
            val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                r.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, maxDim, maxDim)
            } else {
                r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { raw ->
                    val s = maxDim.toFloat() / maxOf(raw.width, raw.height).coerceAtLeast(1)
                    if (s >= 1f) raw else Bitmap.createScaledBitmap(raw, (raw.width * s).toInt().coerceAtLeast(16), (raw.height * s).toInt().coerceAtLeast(16), true).also { raw.recycle() }
                }
            }
            bmp?.asImageBitmap()
        } catch (_: Throwable) { null } finally { runCatching { r.release() }; runCatching { ds.close() } }
    }

@Composable
fun WaveformPlaceholder(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width; val h = size.height
        val path = Path().apply {
            moveTo(w * 0.14f, h * 0.62f); lineTo(w * 0.30f, h * 0.34f); lineTo(w * 0.44f, h * 0.66f)
            lineTo(w * 0.60f, h * 0.30f); lineTo(w * 0.74f, h * 0.62f); lineTo(w * 0.86f, h * 0.44f)
        }
        drawPath(path, ReelColors.PlaceholderWave, style = Stroke(w * 0.055f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
