package com.localreel.app.feature.player

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.TextureView
import androidx.compose.runtime.Immutable
import com.localreel.app.core.util.StorageAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Pure-Kotlin exact frame-step math for Media3 SeekParameters.EXACT seeking.
 */
object FrameStepCalculator {

    private const val DEFAULT_FPS = 30f

    fun resolveFrameRate(rawFps: Float): Float =
        if (rawFps.isFinite() && rawFps in 1f..240f) rawFps else DEFAULT_FPS

    fun frameStepMs(frameRate: Float): Long =
        ceil(1000.0 / resolveFrameRate(frameRate).toDouble()).toLong().coerceAtLeast(1L)

    fun computeTargetMs(
        currentPosMs: Long,
        durationMs: Long,
        frameRate: Float,
        deltaFrames: Int
    ): Long {
        val safePos = currentPosMs.coerceAtLeast(0L)
        val step = frameStepMs(frameRate) * deltaFrames.toLong()
        val raw = (safePos + step).coerceAtLeast(0L)
        return if (durationMs > 0L) raw.coerceAtMost(durationMs) else raw
    }

    fun formatTimestampWithMs(positionMs: Long): String {
        val safe = positionMs.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val mins = (safe % 3_600_000L) / 60_000L
        val secs = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d.%03d", hours, mins, secs, millis)
        } else {
            String.format(Locale.US, "%02d:%02d.%03d", mins, secs, millis)
        }
    }
}

/**
 * Leak-free weak registry mapping active video paths to their live TextureView
 * so screenshots work identically across Local, Vault (.lrv), YouTube, SMB, and WebDAV.
 */
object FrameCaptureRegistry {
    private val refs = ConcurrentHashMap<String, WeakReference<TextureView>>()

    fun register(path: String, view: TextureView) {
        refs[path] = WeakReference(view)
    }

    fun unregister(path: String, view: TextureView) {
        val existing = refs[path]?.get()
        if (existing == null || existing === view) refs.remove(path)
    }

    fun get(path: String): TextureView? = refs[path]?.get()?.takeIf { it.isAvailable }
}

@Immutable
data class CapturedScreenshot(
    val fileName: String,
    val width: Int,
    val height: Int,
    val savedLocation: String,
    val contentUri: Uri?
)

/**
 * Instant, frame-accurate lossless PNG screenshot exporter.
 * Captures the exact displayed GPU frame from TextureView on Main, then writes to
 * Pictures/LocalReel via MediaStore (API 29+) or external storage (API 26–28) on IO.
 */
object FrameScreenshotEngine {

    private const val MAX_EDGE_PX = 3840
    private val MEDIA_EXT_REGEX = Regex("""(?i)\.(mp4|mkv|webm|mov|m4v|avi|ts|m2ts|3gp|flv|wmv|mpg|mpeg|lrv)$""")
    private val ILLEGAL_CHARS = Regex("""[^A-Za-z0-9._-]+""")

    fun buildFileName(displayName: String, positionMs: Long): String {
        val clean = displayName
            .replace(MEDIA_EXT_REGEX, "")
            .replace(ILLEGAL_CHARS, "_")
            .trim('_')
            .take(40)
            .ifBlank { "frame" }
        val safe = positionMs.coerceAtLeast(0L)
        val h = safe / 3_600_000L
        val m = (safe % 3_600_000L) / 60_000L
        val s = (safe % 60_000L) / 1_000L
        val ms = safe % 1_000L
        val stamp = String.format(Locale.US, "%02d-%02d-%02d-%03d", h, m, s, ms)
        return "LocalReel_${clean}_${stamp}.png"
    }

    fun computeCaptureDimensions(
        videoW: Int,
        videoH: Int,
        viewW: Int,
        viewH: Int,
        maxEdge: Int = MAX_EDGE_PX
    ): Pair<Int, Int> {
        val rawW = if (videoW > 0 && videoH > 0) videoW else viewW.coerceAtLeast(1)
        val rawH = if (videoW > 0 && videoH > 0) videoH else viewH.coerceAtLeast(1)
        val longest = maxOf(rawW, rawH)
        if (longest <= maxEdge) return rawW to rawH
        val scale = maxEdge.toFloat() / longest.toFloat()
        return (rawW * scale).roundToInt().coerceAtLeast(1) to (rawH * scale).roundToInt().coerceAtLeast(1)
    }

    suspend fun captureAndSave(
        context: Context,
        path: String,
        displayName: String,
        positionMs: Long,
        videoWidth: Int,
        videoHeight: Int
    ): Result<CapturedScreenshot> = runCatching {
        val bitmap = withContext(Dispatchers.Main.immediate) {
            val view = FrameCaptureRegistry.get(path)
                ?: error("Video frame surface is not ready")
            val (w, h) = computeCaptureDimensions(videoWidth, videoHeight, view.width, view.height)
            view.getBitmap(w, h) ?: error("Could not read current frame from surface")
        }

        val fileName = buildFileName(displayName, positionMs)
        val appCtx = context.applicationContext
        try {
            withContext(Dispatchers.IO) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    saveViaMediaStore(appCtx, bitmap, fileName)
                } else {
                    saveToLegacyPictures(appCtx, bitmap, fileName)
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun saveViaMediaStore(context: Context, bitmap: Bitmap, fileName: String): CapturedScreenshot {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/LocalReel")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore insert returned null")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG encode failed" }
            } ?: error("Failed to open output stream for screenshot")
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            return CapturedScreenshot(fileName, bitmap.width, bitmap.height, "Pictures/LocalReel/$fileName", uri)
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    @Suppress("DEPRECATION")
    private fun saveToLegacyPictures(context: Context, bitmap: Bitmap, fileName: String): CapturedScreenshot {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "LocalReel").apply { mkdirs() }
        val file = File(dir, fileName)
        FileOutputStream(file).use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG encode failed" }
        }
        StorageAccess.syncMediaStore(context, listOf(file.absolutePath))
        return CapturedScreenshot(fileName, bitmap.width, bitmap.height, file.absolutePath, null)
    }
}
