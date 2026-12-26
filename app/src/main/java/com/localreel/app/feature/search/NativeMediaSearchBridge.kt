package com.localreel.app.feature.search

import androidx.annotation.Keep
import java.nio.ByteBuffer

/**
 * Stateless JNI bridge to LocalReel's ARM64 NEON SIMD catalog scanner (`liblocalreel_search.so`).
 * Falls back transparently to pure-Kotlin zero-decode UTF-8 BMH when unavailable (e.g. JVM unit tests).
 */
@Keep
object NativeMediaSearchBridge {

    val isAvailable: Boolean = try {
        System.loadLibrary("localreel_search")
        true
    } catch (_: Throwable) {
        false
    }

    /**
     * Scans a batch of catalog entries inside [mappedBuffer] for all ASCII tokens in [packedTokens].
     * Output layout in [outPackedHits]: 3 ints per stored hit: `[entryIndex, charStart, charEnd]`.
     * Returns `(storedHitsWritten shl 32) or (totalMatches and 0xFFFFFFFFL)`, or `-1L` on invalid args.
     */
    external fun scanEntriesMultiTokenAscii(
        mappedBuffer: ByteBuffer,
        entryOffsets: LongArray,
        entryLengths: IntArray,
        entryIndices: IntArray,
        packedTokens: ByteArray,
        tokenOffsets: IntArray,
        tokenLengths: IntArray,
        caseSensitive: Boolean,
        maxHits: Int,
        outPackedHits: IntArray
    ): Long

    external fun prefetchMappedBuffer(mappedBuffer: ByteBuffer)

    fun prefetchSafely(mappedBuffer: ByteBuffer?) {
        if (!isAvailable || mappedBuffer == null) return
        runCatching { prefetchMappedBuffer(mappedBuffer) }
    }
}
