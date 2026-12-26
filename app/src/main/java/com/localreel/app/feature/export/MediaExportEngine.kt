package com.localreel.app.feature.export

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import com.localreel.app.core.util.Formatters
import com.localreel.app.core.util.StorageAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext

object MediaExportEngine {

    private val MP4_SAFE_MIMES = setOf(
        "video/avc", "video/hevc", "video/mp4v-es", "video/3gpp",
        "audio/mp4a-latm", "audio/mpeg", "audio/3gpp", "audio/amr-wb", "audio/ac3", "audio/eac3"
    )

    fun isLocalExportSupported(path: String): Boolean =
        !StorageAccess.isVaultPath(path) &&
            !path.startsWith("yt://") && !path.startsWith("yta://") &&
            !path.startsWith("net://") && !path.startsWith("content://") &&
            !path.startsWith("http://") && !path.startsWith("https://")

    suspend fun captureFramePng(
        context: Context,
        videoPath: String,
        positionMs: Long,
        directBitmap: Bitmap? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (directBitmap == null) require(isLocalExportSupported(videoPath)) { "Frame export requires a local unencrypted video" }
            val bmp = directBitmap ?: extractFrame(videoPath, positionMs, 1920, 1920)
                ?: error("Could not grab video frame")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "LocalReel").apply { mkdirs() }
            val base = Formatters.stripExtension(File(videoPath).name).take(32)
            val outFile = File(dir, "${base}_${positionMs / 1000}s_${System.currentTimeMillis() % 10000}.png")
            try {
                FileOutputStream(outFile).use { fos ->
                    check(bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)) { "PNG write failed" }
                }
            } catch (t: Throwable) {
                runCatching { outFile.delete() }
                throw t
            } finally {
                if (directBitmap == null) bmp.recycle()
            }
            StorageAccess.syncMediaStore(context, listOf(outFile.absolutePath))
            outFile
        }
    }

    suspend fun trimClipLossless(
        context: Context,
        videoPath: String,
        startMs: Long,
        endMs: Long,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(isLocalExportSupported(videoPath)) { "Lossless MP4 trimming is only available for local unencrypted videos" }
            require(endMs > startMs + 300L) { "Clip must be at least 0.3s long" }
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "LocalReel").apply { mkdirs() }
            val base = Formatters.stripExtension(File(videoPath).name).take(32)
            val outFile = File(dir, "${base}_trim_${System.currentTimeMillis() % 100000}.mp4")

            val extractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            try {
                extractor.setDataSource(videoPath)
                muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

                val retriever = MediaMetadataRetriever()
                val rotation = runCatching {
                    retriever.setDataSource(videoPath)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                }.getOrDefault(0).also { runCatching { retriever.release() } }
                if (rotation in setOf(0, 90, 180, 270)) muxer.setOrientationHint(rotation)

                val trackMap = HashMap<Int, Int>()
                var maxBufSize = 1024 * 1024
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
                    if (mime in MP4_SAFE_MIMES) {
                        val dstTrack = runCatching { muxer.addTrack(fmt) }.getOrNull() ?: continue
                        extractor.selectTrack(i)
                        trackMap[i] = dstTrack
                        if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                            maxBufSize = maxOf(maxBufSize, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                        }
                    }
                }
                require(trackMap.isNotEmpty()) { "This video codec cannot be losslessly trimmed into MP4" }

                muxer.start()
                val startUs = startMs * 1000L
                val endUs = endMs * 1000L
                val spanUs = (endUs - startUs).coerceAtLeast(1L)
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

                var buffer = ByteBuffer.allocate(maxBufSize.coerceIn(1024 * 1024, 4 * 1024 * 1024))
                val info = MediaCodec.BufferInfo()
                val trackBaseUs = HashMap<Int, Long>()
                val trackLastPtsUs = HashMap<Int, Long>()
                val finishedTracks = HashSet<Int>()
                var lastPct = -1

                while (finishedTracks.size < trackMap.size) {
                    coroutineContext.ensureActive()
                    info.offset = 0
                    val size = try {
                        extractor.readSampleData(buffer, 0)
                    } catch (_: IllegalArgumentException) {
                        if (buffer.capacity() < 4 * 1024 * 1024) {
                            buffer = ByteBuffer.allocate(4 * 1024 * 1024)
                            extractor.readSampleData(buffer, 0)
                        } else throw IllegalArgumentException("Frame exceeds 4 MB trim buffer")
                    }
                    if (size < 0) break
                    val sampleTimeUs = extractor.sampleTime
                    val srcTrack = extractor.sampleTrackIndex
                    if (sampleTimeUs < 0L || srcTrack !in trackMap) {
                        if (!extractor.advance()) break
                        continue
                    }
                    if (sampleTimeUs > endUs) {
                        finishedTracks += srcTrack
                        if (!extractor.advance()) break
                        continue
                    }
                    val dstTrack = trackMap.getValue(srcTrack)
                    val baseUs = trackBaseUs.getOrPut(srcTrack) { sampleTimeUs }
                    val rawPts = (sampleTimeUs - baseUs).coerceAtLeast(0L)
                    val lastPts = trackLastPtsUs[srcTrack]
                    val safePts = if (lastPts != null && rawPts < lastPts) lastPts else rawPts
                    trackLastPtsUs[srcTrack] = safePts
                    info.size = size
                    info.presentationTimeUs = safePts
                    info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    muxer.writeSampleData(dstTrack, buffer, info)
                    val pct = (((sampleTimeUs - startUs) * 100L) / spanUs).toInt().coerceIn(0, 100)
                    if (pct != lastPct) {
                        lastPct = pct
                        withContext(Dispatchers.Main) { onProgress(pct / 100f) }
                    }
                    if (!extractor.advance()) break
                }
                muxer.stop()
            } catch (t: Throwable) {
                runCatching { outFile.delete() }
                if (t is CancellationException) throw t
                throw t
            } finally {
                runCatching { muxer?.release() }
                runCatching { extractor.release() }
            }

            StorageAccess.syncMediaStore(context, listOf(outFile.absolutePath))
            outFile
        }
    }

    suspend fun exportAnimatedGif(
        context: Context,
        videoPath: String,
        startMs: Long,
        endMs: Long,
        fps: Int = 10,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(isLocalExportSupported(videoPath)) { "GIF export is only available for local unencrypted videos" }
            val clampedEnd = minOf(endMs, startMs + 10_000L) // cap GIF length at 10s
            require(clampedEnd > startMs + 300L) { "GIF clip must be at least 0.3s" }

            val retriever = MediaMetadataRetriever()
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "LocalReel").apply { mkdirs() }
            val base = Formatters.stripExtension(File(videoPath).name).take(28)
            val outFile = File(dir, "${base}_${System.currentTimeMillis() % 100000}.gif")

            var first: Bitmap? = null
            try {
                retriever.setDataSource(videoPath)
                val firstBmp = getScaledFrame(retriever, startMs * 1000L, 360) ?: error("Unable to decode video frame")
                first = firstBmp
                val w = firstBmp.width
                val h = firstBmp.height
                val stepMs = (1000L / fps.coerceIn(5, 15)).coerceAtLeast(66L)
                val delayCentis = (stepMs / 10L).toInt().coerceAtLeast(6)
                val totalFrames = (((clampedEnd - startMs) / stepMs).toInt() + 1).coerceAtLeast(1)

                BufferedOutputStream(FileOutputStream(outFile), 32 * 1024).use { bos ->
                    val encoder = GifEncoder(bos, w, h)
                    encoder.start()
                    encoder.addFrame(firstBmp, delayCentis)
                    firstBmp.recycle(); first = null
                    withContext(Dispatchers.Main) { onProgress(1f / totalFrames) }

                    var frameIdx = 1
                    var t = startMs + stepMs
                    while (t <= clampedEnd) {
                        coroutineContext.ensureActive()
                        val bmp = getScaledFrame(retriever, t * 1000L, 360)
                        if (bmp != null) {
                            try { encoder.addFrame(bmp, delayCentis) } finally { bmp.recycle() }
                        }
                        frameIdx++
                        val p = (frameIdx.toFloat() / totalFrames.toFloat()).coerceIn(0f, 1f)
                        withContext(Dispatchers.Main) { onProgress(p) }
                        t += stepMs
                    }
                    encoder.finish()
                }
            } catch (t: Throwable) {
                runCatching { outFile.delete() }
                if (t is CancellationException) throw t
                throw t
            } finally {
                runCatching { first?.recycle() }
                runCatching { retriever.release() }
            }
            StorageAccess.syncMediaStore(context, listOf(outFile.absolutePath))
            outFile
        }
    }

    private fun extractFrame(path: String, posMs: Long, maxW: Int, maxH: Int): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(path)
            if (maxW > 0 && maxH > 0) getScaledFrame(r, posMs * 1000L, maxW)
            else r.getFrameAtTime(posMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { r.release() }
        }
    }

    private fun getScaledFrame(r: MediaMetadataRetriever, timeUs: Long, targetWidth: Int): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            r.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, targetWidth, targetWidth)
        } else {
            val raw = r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST) ?: return null
            val scale = targetWidth.toFloat() / maxOf(raw.width, raw.height).coerceAtLeast(1)
            if (scale >= 1f) raw
            else Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(16), (raw.height * scale).toInt().coerceAtLeast(16), true)
                .also { raw.recycle() }
        }
    }
}
