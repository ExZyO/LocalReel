package com.localreel.app.feature.browser

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** Byte-capped (24 MB) RAM-only thumbnail cache for encrypted Private Vault items (wiped immediately on lock). */
object VaultThumbCache {
    private const val MAX_BYTES = 24 * 1024 * 1024
    private val cache = object : LruCache<String, ImageBitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width * value.height * 4).coerceAtLeast(1)
    }
    fun get(key: String): ImageBitmap? = cache.get(key)
    fun put(key: String, bmp: ImageBitmap) { cache.put(key, bmp) }
    fun clear() { cache.evictAll() }
}

private val vaultDecodeSemaphore = Semaphore(3)

@Composable
fun VideoThumbImage(
    path: String,
    cacheKey: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    sizePx: Int = 360,
    enableCrossfade: Boolean = false,
    onLoaded: (() -> Unit)? = null
) {
    val context = LocalContext.current

    // 1. Remote HTTPS thumbnail (YouTube) via first-party Coil 3 OkHttpNetworkFetcher (HTTP/2 + disk/RAM cache + downsampling)
    val remoteUrl = when {
        cacheKey.startsWith("https://") || cacheKey.startsWith("http://") -> cacheKey
        path.startsWith("https://") || path.startsWith("http://") -> path
        else -> null
    }
    if (remoteUrl != null) {
        val req = remember(remoteUrl, sizePx, enableCrossfade) {
            ImageRequest.Builder(context)
                .data(remoteUrl)
                .memoryCacheKey("${remoteUrl}_$sizePx")
                .diskCacheKey(remoteUrl)
                .size(sizePx, sizePx)
                .precision(Precision.INEXACT)
                .crossfade(enableCrossfade)
                .build()
        }
        AsyncImage(
            model = req,
            contentDescription = null,
            contentScale = contentScale,
            onSuccess = { onLoaded?.invoke() },
            modifier = modifier
        )
        return
    }

    if (Formatters.isAudioOnly(path) || path.startsWith("yt://") || path.startsWith("yta://") || path.startsWith("net://")) return

    // 2. AES-256-CTR Encrypted Private Vault (.lrv) — RAM-only decode via VaultMediaDataSource
    if (path.endsWith(VaultCrypto.VAULT_EXT, ignoreCase = true)) {
        val vaultKey = "${cacheKey}_$sizePx"
        val vaultBmp by produceState<ImageBitmap?>(initialValue = VaultThumbCache.get(vaultKey), path, vaultKey, sizePx) {
            val cached = VaultThumbCache.get(vaultKey)
            value = cached
            if (cached == null && VaultCrypto.isVaultUnlocked) {
                value = decodeEncryptedVaultThumb(context, path, sizePx)?.also { VaultThumbCache.put(vaultKey, it) }
            }
        }
        LaunchedEffect(vaultBmp) {
            if (vaultBmp != null) onLoaded?.invoke()
        }
        vaultBmp?.let {
            Image(bitmap = it, contentDescription = null, contentScale = contentScale, modifier = modifier)
        }
        return
    }

    // 3. Standard local video file via Coil 3 VideoFrameDecoder
    val request = remember(path, cacheKey, sizePx, enableCrossfade) {
        ImageRequest.Builder(context)
            .data(File(path))
            .memoryCacheKey("${cacheKey}_$sizePx")
            .diskCacheKey(cacheKey)
            .size(sizePx, sizePx)
            .precision(Precision.INEXACT)
            .videoFramePercent(0.15)
            .crossfade(enableCrossfade)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = contentScale,
        onSuccess = { onLoaded?.invoke() },
        modifier = modifier
    )
}

private suspend fun decodeEncryptedVaultThumb(context: Context, path: String, maxDim: Int): ImageBitmap? =
    vaultDecodeSemaphore.withPermit {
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
    }

@Composable
fun WaveformPlaceholder(modifier: Modifier = Modifier) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width; val h = size.height
        path.reset()
        path.moveTo(w * 0.14f, h * 0.62f); path.lineTo(w * 0.30f, h * 0.34f); path.lineTo(w * 0.44f, h * 0.66f)
        path.lineTo(w * 0.60f, h * 0.30f); path.lineTo(w * 0.74f, h * 0.62f); path.lineTo(w * 0.86f, h * 0.44f)
        drawPath(path, ReelColors.PlaceholderWave, style = Stroke(w * 0.055f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
