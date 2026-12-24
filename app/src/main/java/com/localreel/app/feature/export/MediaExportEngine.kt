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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

object MediaExportEngine {

    suspend fun captureFramePng(
        context: Context,
        videoPath: String,
        positionMs: Long,
        directBitmap: Bitmap? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val bmp = directBitmap ?: extractFrame(videoPath, positionMs, 0, 0)
                ?: error("Could not grab video frame")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "LocalReel").apply { mkdirs() }
            val base = Formatters.stripExtension(File(videoPath).name).take(32)
            val outFile = File(dir, "${base}_${positionMs / 1000}s_${System.currentTimeMillis() % 10000}.png")
            FileOutputStream(outFile).use { fos ->
                check(bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)) { "PNG write failed" }
            }
            if (directBitmap == null) bmp.recycle()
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
                var maxBufSize = 256 * 1024
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                        extractor.selectTrack(i)
                        trackMap[i] = muxer.addTrack(fmt)
                        if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                            maxBufSize = maxOf(maxBufSize, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                        }
                    }
                }
                require(trackMap.isNotEmpty()) { "No muxable video/audio tracks found" }

                muxer.start()
                val startUs = startMs * 1000L
                val endUs = endMs * 1000L
                val spanUs = (endUs - startUs).coerceAtLeast(1L)
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

                val buffer = ByteBuffer.allocate(maxBufSize.coerceAtMost(4 * 1024 * 1024))
                val info = MediaCodec.BufferInfo()
                var baseTimeUs = -1L

                while (true) {
                    info.offset = 0
                    info.size = extractor.readSampleData(buffer, 0)
                    if (info.size < 0) break
                    val sampleTimeUs = extractor.sampleTime
                    if (sampleTimeUs < 0L) { extractor.advance(); continue }
                    if (sampleTimeUs > endUs) break
                    val srcTrack = extractor.sampleTrackIndex
                    val dstTrack = trackMap[srcTrack]
                    if (dstTrack != null) {
                        if (baseTimeUs < 0L) baseTimeUs = sampleTimeUs
                        info.presentationTimeUs = (sampleTimeUs - baseTimeUs).coerceAtLeast(0L)
                        info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                        muxer.writeSampleData(dstTrack, buffer, info)
                        onProgress(((sampleTimeUs - startUs).toFloat() / spanUs.toFloat()).coerceIn(0f, 1f))
                    }
                    extractor.advance()
                }
                muxer.stop()
            } catch (t: Throwable) {
                runCatching { outFile.delete() }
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
            val clampedEnd = minOf(endMs, startMs + 10_000L) // cap GIF length at 10s
            require(clampedEnd > startMs + 300L) { "GIF clip must be at least 0.3s" }

            val retriever = MediaMetadataRetriever()
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "LocalReel").apply { mkdirs() }
            val base = Formatters.stripExtension(File(videoPath).name).take(28)
            val outFile = File(dir, "${base}_${System.currentTimeMillis() % 100000}.gif")

            try {
                retriever.setDataSource(videoPath)
                val first = getScaledFrame(retriever, startMs * 1000L, 360) ?: error("Unable to decode video frame")
                val w = first.width
                val h = first.height
                val stepMs = (1000L / fps.coerceIn(5, 15)).coerceAtLeast(66L)
                val delayCentis = (stepMs / 10L).toInt().coerceAtLeast(6)
                val totalFrames = (((clampedEnd - startMs) / stepMs).toInt() + 1).coerceAtLeast(1)

                BufferedOutputStream(FileOutputStream(outFile), 32 * 1024).use { bos ->
                    val encoder = GifEncoder(bos, w, h)
                    encoder.start()
                    encoder.addFrame(first, delayCentis)
                    first.recycle()
                    onProgress(1f / totalFrames)

                    var frameIdx = 1
                    var t = startMs + stepMs
                    while (t <= clampedEnd) {
                        val bmp = getScaledFrame(retriever, t * 1000L, 360)
                        if (bmp != null) {
                            encoder.addFrame(bmp, delayCentis)
                            bmp.recycle()
                        }
                        frameIdx++
                        onProgress((frameIdx.toFloat() / totalFrames.toFloat()).coerceIn(0f, 1f))
                        t += stepMs
                    }
                    encoder.finish()
                }
            } catch (t: Throwable) {
                runCatching { outFile.delete() }
                throw t
            } finally {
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
