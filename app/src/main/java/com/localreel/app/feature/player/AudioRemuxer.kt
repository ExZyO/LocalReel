package com.localreel.app.feature.player

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Extracts just the audio track of a misnamed video container (e.g. an MP4
 * renamed to .mp3) into a cached .m4a.
 *
 * Needed because Media3's Mp4Extractor parses the edit list (edts) of the
 * whole file before any track selection applies, so disabling the video
 * track cannot help: a corrupted/huge edit list OOMs in parseEdts before
 * playback starts. Android's MediaExtractor (stagefright) skips edts, so
 * copying the audio samples out with MediaMuxer sidesteps it entirely.
 * No re-encode: samples are copied as-is into an MP4 container.
 */
object AudioRemuxer {

    private const val SAMPLE_BUF_BYTES = 256 * 1024
    private const val MAX_CACHE_BYTES = 150L * 1024L * 1024L

    private val AUDIO_EXTS = setOf("mp3", "m4a", "m4b", "aac", "flac", "ogg", "opus", "wav")
    // Real .m4a/.m4b files are legitimately MP4 containers (ftyp) and may hold ALAC/FLAC/Opus
    // or iTunes ReplayGain/lyrics tags; exclude .m4a/.m4b from proactive remuxing.
    private val MISNAMED_PROACTIVE_EXTS = setOf("mp3", "aac", "flac", "ogg", "opus", "wav")

    fun isLocalPath(path: String): Boolean =
        !path.startsWith("content://") &&
            !path.startsWith("http://") &&
            !path.startsWith("https://") &&
            !path.startsWith("yt://") &&
            !path.startsWith("yta://") &&
            !path.startsWith("net://")

    fun isAudioExtension(path: String): Boolean =
        path.substringAfterLast('.', "").lowercase() in AUDIO_EXTS

    /** Fast, pure-string check for main-thread pre-filtering (zero disk I/O). */
    fun isMisnamedAudioCandidate(path: String): Boolean =
        isLocalPath(path) && path.substringAfterLast('.', "").lowercase() in MISNAMED_PROACTIVE_EXTS

    /**
     * True if the file is an MP4-family container. Walks the first few
     * top-level boxes instead of requiring ftyp first: some muxers emit
     * free/skip/wide (or even mdat/moov) before ftyp, and largesize
     * (size==1) boxes are legal. Requiring ftyp at offset 0 missed those
     * files, so they were handed to Mp4Extractor and died in parseEdts.
     */
    fun isMp4Container(file: File): Boolean = runCatching {
        val length = file.length()
        if (!file.isFile || length < 16L) return false
        val knownBoxes = setOf("ftyp", "styp", "free", "skip", "wide", "mdat", "moov", "pnot", "uuid", "sidx", "moof")
        RandomAccessFile(file, "r").use { raf ->
            var offset = 0L
            repeat(16) {
                if (offset + 8L > length) return@use false
                raf.seek(offset)
                val header = ByteArray(8)
                raf.readFully(header)
                val size32 = ((header[0].toLong() and 0xFF) shl 24) or
                    ((header[1].toLong() and 0xFF) shl 16) or
                    ((header[2].toLong() and 0xFF) shl 8) or
                    (header[3].toLong() and 0xFF)
                val boxType = String(header, 4, 4, Charsets.US_ASCII)
                if (boxType !in knownBoxes) return@use false
                val boxSize = when (size32) {
                    1L -> { // 64-bit largesize follows the type
                        if (offset + 16L > length) return@use false
                        raf.readLong()
                    }
                    0L -> length - offset // box extends to EOF
                    else -> size32
                }
                if (boxSize < 8L || offset + boxSize > length) return@use false
                if (boxType == "ftyp" || boxType == "styp") return@use boxSize in 16..512
                if (boxType == "moov" || boxType == "mdat" || boxType == "moof") return@use true
                offset += boxSize
            }
            false
        }
    }.getOrDefault(false)

    /**
     * Strict validation for cached remuxed .m4a files: walks all top-level boxes
     * cleanly to EOF and requires both ftyp and moov (catches truncated writes
     * whose ftyp header alone would pass isMp4Container).
     */
    fun isValidCachedM4a(file: File): Boolean = runCatching {
        val length = file.length()
        if (!file.isFile || length < 32L) return false
        var sawFtyp = false
        var sawMoov = false
        RandomAccessFile(file, "r").use { raf ->
            var offset = 0L
            var boxes = 0
            val header = ByteArray(8)
            while (offset < length && boxes < 64) {
                if (offset + 8L > length) return@use false
                raf.seek(offset)
                raf.readFully(header)
                val size32 = ((header[0].toLong() and 0xFF) shl 24) or
                    ((header[1].toLong() and 0xFF) shl 16) or
                    ((header[2].toLong() and 0xFF) shl 8) or
                    (header[3].toLong() and 0xFF)
                val boxType = String(header, 4, 4, Charsets.US_ASCII)
                val boxSize = when (size32) {
                    1L -> {
                        if (offset + 16L > length) return@use false
                        raf.readLong()
                    }
                    0L -> length - offset
                    else -> size32
                }
                if (boxSize < 8L || offset + boxSize > length) return@use false
                if (boxType == "ftyp" && boxSize in 16..512) sawFtyp = true
                if (boxType == "moov" && boxSize > 16L) sawMoov = true
                offset += boxSize
                boxes++
            }
            offset == length && sawFtyp && sawMoov
        }
    }.getOrDefault(false)

    /**
     * Audio-extension file (excluding genuine .m4a/.m4b) whose header is an MP4 container.
     * Prefer calling [shouldRemuxProactivelyAsync] from main-thread callers.
     */
    fun shouldRemuxProactively(path: String): Boolean =
        isMisnamedAudioCandidate(path) && isMp4Container(File(path))

    suspend fun shouldRemuxProactivelyAsync(path: String): Boolean {
        if (!isMisnamedAudioCandidate(path)) return false
        return withContext(Dispatchers.IO) { isMp4Container(File(path)) }
    }

    fun cacheFileName(path: String, sizeBytes: Long, lastModified: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$path|$sizeBytes|$lastModified".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32) + ".m4a"
    }

    /**
     * Preserves true extractor timestamps (including short frames like 20ms Opus
     * or 512-sample AAC-LD) while only synthesizing a monotonic step when raw PTS
     * stalls or goes backward.
     */
    internal fun nextMonotonicPtsUs(
        rawPtsUs: Long,
        lastPtsUs: Long,
        frameDurUs: Long,
        hasPrevious: Boolean
    ): Long = when {
        !hasPrevious -> rawPtsUs.coerceAtLeast(0L)
        rawPtsUs > lastPtsUs -> rawPtsUs
        else -> lastPtsUs + frameDurUs
    }

    internal fun pruneCacheIfNeeded(dir: File, maxBytes: Long = MAX_CACHE_BYTES, keep: File? = null) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".m4a") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        val keepPath = keep?.absolutePath
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= maxBytes) break
            if (f.absolutePath == keepPath) continue
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    /**
     * Returns the cached remuxed .m4a for [path], creating it if needed,
     * or null if there is no muxable audio track. Result is cached by
     * path+size+mtime, so repeat plays are instant.
     */
    suspend fun remuxAudioTrack(cacheDir: File, path: String): File? = withContext(Dispatchers.IO) {
        try {
            val source = File(path)
            if (!source.isFile) return@withContext null
            val dir = File(cacheDir, "remux").apply { mkdirs() }
            val out = File(dir, cacheFileName(path, source.length(), source.lastModified()))
            if (out.isFile && out.length() > 0L) {
                // Never trust a cache entry blindly: a truncated/bad .m4a
                // left by an older build would source-error on every play.
                if (isValidCachedM4a(out)) return@withContext out
                out.delete()
            }

            val tmp = File(dir, "${out.name}.${System.nanoTime()}.tmp")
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
                if (audioTrack < 0 || audioFormat == null) return@withContext null

                extractor.selectTrack(audioTrack)
                muxer = MediaMuxer(tmp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                // MediaMuxer rejects some extractor format keys (duration,
                // rotation, language, ...); hand it a clean audio format
                // carrying only what the muxer needs, incl. codec config.
                val muxFormat = runCatching {
                    val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
                    val rate = audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    val channels = audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    MediaFormat.createAudioFormat(mime, rate, channels).apply {
                        for (key in listOf("csd-0", "csd-1", "csd-2")) {
                            audioFormat.getByteBuffer(key)?.duplicate()?.let { setByteBuffer(key, it) }
                        }
                        if (audioFormat.containsKey(MediaFormat.KEY_BIT_RATE)) {
                            setInteger(MediaFormat.KEY_BIT_RATE, audioFormat.getInteger(MediaFormat.KEY_BIT_RATE))
                        }
                        if (audioFormat.containsKey(MediaFormat.KEY_AAC_PROFILE)) {
                            setInteger(MediaFormat.KEY_AAC_PROFILE, audioFormat.getInteger(MediaFormat.KEY_AAC_PROFILE))
                        }
                        if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                        }
                    }
                }.getOrDefault(audioFormat)
                val muxTrack = muxer.addTrack(muxFormat)
                muxer.start()

                val sampleRate = runCatching { audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(0)
                val frameDurUs = if (sampleRate > 0) 1024L * 1_000_000L / sampleRate else 21_333L
                val maxInput = runCatching { audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0)
                val buffer = ByteBuffer.allocate(maxOf(SAMPLE_BUF_BYTES, maxInput).coerceAtMost(4 * 1024 * 1024))
                val info = MediaCodec.BufferInfo()
                var lastPtsUs = 0L
                var wroteAny = false

                while (true) {
                    coroutineContext.ensureActive()
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    if (size > 0) {
                        val ptsUs = nextMonotonicPtsUs(extractor.sampleTime, lastPtsUs, frameDurUs, wroteAny)
                        val flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else 0
                        info.set(0, size, ptsUs, flags)
                        muxer.writeSampleData(muxTrack, buffer, info)
                        lastPtsUs = ptsUs
                        wroteAny = true
                    }
                    if (!extractor.advance()) break
                }

                if (!wroteAny) return@withContext null
                muxer.stop()
                if (!tmp.renameTo(out)) {
                    if (out.isFile && out.length() > 0L) return@withContext out
                    return@withContext null
                }
                pruneCacheIfNeeded(dir, MAX_CACHE_BYTES, keep = out)
                out
            } finally {
                runCatching { muxer?.release() }
                extractor.release()
                if (tmp.exists()) tmp.delete()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }
}
