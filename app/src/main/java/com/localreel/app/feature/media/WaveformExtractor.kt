package com.localreel.app.feature.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.LruCache
import com.localreel.app.core.util.VaultCrypto
import com.localreel.app.core.util.VaultMediaDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Fast 64-bar amplitude envelope extractor for Poweramp-style waveform seekbars.
 * Uses MediaExtractor packet-energy sampling (<15ms) backed by RAM + tiny 256-byte disk cache
 * for non-Vault local files (Private Vault waveforms are never persisted to disk).
 */
object WaveformExtractor {

    private const val BARS = 64
    private const val CACHE_DIR = "waveforms"
    private val cache = LruCache<String, FloatArray>(48)

    fun clearRamCache() { cache.evictAll() }

    suspend fun extractWaveform(path: String, context: Context? = null): FloatArray {
        val isVault = path.endsWith(VaultCrypto.VAULT_EXT, ignoreCase = true)
        val isLocalPersistable = !isVault && !path.startsWith("content://") &&
            !path.startsWith("yt://") && !path.startsWith("yta://") &&
            !path.startsWith("net://") && !path.startsWith("http://") && !path.startsWith("https://")
        val memKey = if (isLocalPersistable) localCacheKey(path) ?: path else path
        cache.get(memKey)?.let { return it }
        return withContext(Dispatchers.IO) {
            if (isLocalPersistable && context != null) {
                readDiskCache(context.applicationContext, memKey)?.let { loaded ->
                    cache.put(memKey, loaded)
                    return@withContext loaded
                }
            }
            val extracted = runCatching { samplePacketEnvelope(path, context) }.getOrNull()
            if (extracted != null) {
                cache.put(memKey, extracted)
                if (isLocalPersistable && context != null) {
                    writeDiskCache(context.applicationContext, memKey, extracted)
                }
                extracted
            } else {
                FloatArray(BARS) { i -> 0.28f + 0.45f * abs(kotlin.math.sin(i * 0.42f)) }
            }
        }
    }

    private fun localCacheKey(path: String): String? {
        val f = File(path)
        return if (f.isFile) "${path}_${f.lastModified()}_${f.length()}" else null
    }

    private fun diskCacheFile(context: Context, key: String): File {
        val dir = File(context.cacheDir, CACHE_DIR).apply { mkdirs() }
        val digest = MessageDigest.getInstance("SHA-1").digest(key.toByteArray(Charsets.UTF_8))
        val hex = buildString(digest.size * 2) { for (b in digest) append("%02x".format(b)) }
        return File(dir, "$hex.wf")
    }

    private fun readDiskCache(context: Context, key: String): FloatArray? = runCatching {
        val file = diskCacheFile(context, key)
        if (!file.isFile || file.length() != (BARS * 4).toLong()) return@runCatching null
        val bytes = file.readBytes()
        val bb = ByteBuffer.wrap(bytes)
        FloatArray(BARS) { bb.float.coerceIn(0.14f, 1f) }
    }.getOrNull()

    private fun writeDiskCache(context: Context, key: String, bars: FloatArray) {
        runCatching {
            val bb = ByteBuffer.allocate(BARS * 4)
            for (v in bars) bb.putFloat(v)
            val target = diskCacheFile(context, key)
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeBytes(bb.array())
            if (!tmp.renameTo(target)) { tmp.delete() }
        }
    }

    private fun samplePacketEnvelope(path: String, context: Context?): FloatArray? {
        val extractor = MediaExtractor()
        var vaultDs: VaultMediaDataSource? = null
        try {
            when {
                path.endsWith(VaultCrypto.VAULT_EXT, ignoreCase = true) -> {
                    val appCtx = context?.applicationContext ?: return null
                    if (!VaultCrypto.isVaultUnlocked) return null
                    val ds = VaultMediaDataSource(appCtx, File(path))
                    vaultDs = ds
                    extractor.setDataSource(ds)
                }
                path.startsWith("content://") -> {
                    val appCtx = context?.applicationContext ?: return null
                    extractor.setDataSource(appCtx, Uri.parse(path), null)
                }
                path.startsWith("yt://") || path.startsWith("yta://") || path.startsWith("net://") ||
                    path.startsWith("http://") || path.startsWith("https://") -> return null
                else -> extractor.setDataSource(path)
            }
            var audioTrack = -1
            var durationUs = 0L
            var maxInput = 0
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    durationUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
                    if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxInput = runCatching { fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0)
                    }
                    break
                }
            }
            if (audioTrack < 0 || durationUs <= 0L) return null
            extractor.selectTrack(audioTrack)

            val raw = FloatArray(BARS)
            var buf = ByteBuffer.allocate(maxOf(256 * 1024, maxInput).coerceAtMost(1024 * 1024))
            var maxVal = 1f

            for (i in 0 until BARS) {
                val targetUs = (durationUs * i) / BARS
                extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                var energy = 0f
                var samples = 0
                repeat(4) {
                    val read = try {
                        extractor.readSampleData(buf, 0)
                    } catch (_: IllegalArgumentException) {
                        if (buf.capacity() < 1024 * 1024) {
                            buf = ByteBuffer.allocate(1024 * 1024)
                            runCatching { extractor.readSampleData(buf, 0) }.getOrDefault(-1)
                        } else -1
                    }
                    if (read > 0) {
                        var sum = 0.0
                        val step = (read / 64).coerceAtLeast(1)
                        var idx = 0
                        while (idx < read) {
                            val v = buf.get(idx).toInt()
                            sum += v * v
                            idx += step
                        }
                        energy += sqrt(sum / (read / step).coerceAtLeast(1)).toFloat() * (0.4f + (read.coerceAtMost(4096) / 4096f))
                        samples++
                        extractor.advance()
                    }
                }
                val bar = if (samples > 0) energy / samples else 0.15f
                raw[i] = bar
                if (bar > maxVal) maxVal = bar
            }

            return FloatArray(BARS) { i -> (raw[i] / maxVal).coerceIn(0.14f, 1f) }
        } finally {
            runCatching { extractor.release() }
            runCatching { vaultDs?.close() }
        }
    }
}
