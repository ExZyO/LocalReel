package com.localreel.app.feature.player

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Extracts just the audio track of a misnamed video container (e.g. an MP4
 * renamed to .mp3) into a cached .m4a.
 *
 * Needed because Media3's Mp4Extractor parses the edit list (edts) of the
 * whole file before any track selection applies, so disabling the video
 * track cannot help: a corrupted/huge edit list OOMs in parseEdts before
 * playback starts. Android's MediaExtractor (stagefright) skips edts, so
 * copying the audio samples out with MediaMuxer sidesteps it entirely.
 * No re-encode: samples are copied as-is (AAC/AMR in an MP4 container).
 */
object AudioRemuxer {

    private val AUDIO_EXTS = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav")

    fun isAudioExtension(path: String): Boolean =
        path.substringAfterLast('.', "").lowercase() in AUDIO_EXTS

    /** True if the file starts with an MP4-family ftyp/styp box. */
    fun isMp4Container(file: File): Boolean = runCatching {
        if (!file.isFile || file.length() < 12L) return false
        RandomAccessFile(file, "r").use { raf ->
            val header = ByteArray(12)
            raf.readFully(header)
            val boxType = String(header, 4, 4, Charsets.US_ASCII)
            boxType == "ftyp" || boxType == "styp"
        }
    }.getOrDefault(false)

    /**
     * Audio-extension file that is really an MP4 container: remux before
     * handing it to ExoPlayer, so the original never reaches Mp4Extractor.
     */
    fun shouldRemuxProactively(path: String): Boolean =
        isAudioExtension(path) && isMp4Container(File(path))

    fun cacheFileName(path: String, sizeBytes: Long, lastModified: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$path|$sizeBytes|$lastModified".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32) + ".m4a"
    }

    /**
     * Returns the cached remuxed .m4a for [path], creating it if needed,
     * or null if there is no muxable audio track. Result is cached by
     * path+size+mtime, so repeat plays are instant.
     */
    suspend fun remuxAudioTrack(cacheDir: File, path: String): File? = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(path)
            if (!source.isFile) return@runCatching null
            val dir = File(cacheDir, "remux").apply { mkdirs() }
            val out = File(dir, cacheFileName(path, source.length(), source.lastModified()))
            if (out.isFile && out.length() > 0L) return@runCatching out

            val tmp = File(dir, out.name + ".tmp").apply { delete() }
            val extractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            try {
                extractor.setDataSource(path)
                var audioTrack = -1
                var audioFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    if (format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                        audioTrack = i; audioFormat = format; break
                    }
                }
                if (audioTrack < 0 || audioFormat == null) return@runCatching null

                extractor.selectTrack(audioTrack)
                muxer = MediaMuxer(tmp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val muxTrack = muxer.addTrack(audioFormat)
                muxer.start()

                // AAC frame = 1024 samples; used to keep timestamps monotonic
                // even if the source edit list made sample times jump around.
                val sampleRate = runCatching { audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(0)
                val frameDurUs = if (sampleRate > 0) 1024L * 1_000_000L / sampleRate else 21_333L
                val buffer = ByteBuffer.allocate(2 * 1024 * 1024)
                val info = MediaCodec.BufferInfo()
                var lastPtsUs = -frameDurUs
                var wroteAny = false
                while (true) {
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    val ptsUs = maxOf(extractor.sampleTime, lastPtsUs + frameDurUs).coerceAtLeast(0L)
                    info.set(0, size, ptsUs, extractor.sampleFlags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    muxer.writeSampleData(muxTrack, buffer, info)
                    lastPtsUs = ptsUs
                    wroteAny = true
                    if (!extractor.advance()) break
                }
                muxer.stop()
                if (!wroteAny || !tmp.renameTo(out)) {
                    tmp.delete()
                    return@runCatching null
                }
                out
            } finally {
                runCatching { muxer?.release() }
                extractor.release()
                if (tmp.exists() && !out.exists()) tmp.delete()
            }
        }.getOrNull()
    }
}
