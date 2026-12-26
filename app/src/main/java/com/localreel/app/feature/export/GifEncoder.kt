package com.localreel.app.feature.export

import android.graphics.Bitmap
import java.io.OutputStream

/**
 * Compact, self-contained GIF89a animated encoder with 256-color (6x6x6 RGB cube + 40-step gray)
 * global palette and variable-width LZW compression. Zero native or third-party dependencies.
 */
class GifEncoder(private val out: OutputStream, private val width: Int, private val height: Int) {

    private var started = false
    private val pixelsBuf = IntArray(width * height)
    private val indexBuf = ByteArray(width * height)
    private val tableKeys = IntArray(HASH_SIZE) { -1 }
    private val tableVals = IntArray(HASH_SIZE)

    fun start() {
        if (started) return
        started = true
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeShort(width)
        writeShort(height)
        out.write(0xF7) // Global Color Table flag + 8-bit color + 256 entries
        out.write(0)    // Background color index
        out.write(0)    // Pixel aspect ratio
        writeGlobalPalette()
        // Netscape 2.0 infinite loop extension
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 0x0B))
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(0x03, 0x01, 0x00, 0x00, 0x00))
    }

    fun addFrame(bitmap: Bitmap, delayCentis: Int) {
        val scaled = if (bitmap.width == width && bitmap.height == height) bitmap
        else Bitmap.createScaledBitmap(bitmap, width, height, true)
        scaled.getPixels(pixelsBuf, 0, width, 0, 0, width, height)
        if (scaled !== bitmap) scaled.recycle()

        for (i in pixelsBuf.indices) {
            val c = pixelsBuf[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            indexBuf[i] = quantizeColor(r, g, b).toByte()
        }

        // Graphic Control Extension
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 0x04, 0x04))
        writeShort(delayCentis.coerceAtLeast(2))
        out.write(0) // Transparent index unused
        out.write(0)

        // Image Descriptor
        out.write(0x2C)
        writeShort(0); writeShort(0)
        writeShort(width); writeShort(height)
        out.write(0) // Use global color table, non-interlaced

        writeLzwRaster(indexBuf)
    }

    fun finish() {
        if (!started) return
        out.write(0x3B)
        out.flush()
    }

    private fun writeGlobalPalette() {
        // 0..215: 6x6x6 RGB cube
        for (r in 0..5) {
            for (g in 0..5) {
                for (b in 0..5) {
                    out.write(r * 51); out.write(g * 51); out.write(b * 51)
                }
            }
        }
        // 216..255: 40-step grayscale ramp
        for (i in 0 until 40) {
            val v = (i * 255) / 39
            out.write(v); out.write(v); out.write(v)
        }
    }

    private fun quantizeColor(r: Int, g: Int, b: Int): Int {
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        if (maxC - minC < 10) {
            return 216 + ((r * 39 + 127) / 255).coerceIn(0, 39)
        }
        val ri = (r * 5 + 127) / 255
        val gi = (g * 5 + 127) / 255
        val bi = (b * 5 + 127) / 255
        return ri * 36 + gi * 6 + bi
    }

    private fun writeLzwRaster(indices: ByteArray) {
        val minCodeSize = 8
        out.write(minCodeSize)

        val clearCode = 1 shl minCodeSize // 256
        val eoiCode = clearCode + 1       // 257
        val maxTableSize = 4096

        val subBlock = ByteArray(255)
        var subLen = 0
        var bitBuf = 0
        var bitCount = 0

        fun emitCode(code: Int, widthBits: Int) {
            bitBuf = bitBuf or (code shl bitCount)
            bitCount += widthBits
            while (bitCount >= 8) {
                subBlock[subLen++] = (bitBuf and 0xFF).toByte()
                bitBuf = bitBuf ushr 8
                bitCount -= 8
                if (subLen == 255) {
                    out.write(255); out.write(subBlock, 0, 255); subLen = 0
                }
            }
        }

        tableKeys.fill(-1)
        var codeSize = minCodeSize + 1
        var nextCode = eoiCode + 1

        emitCode(clearCode, codeSize)
        var prefix = indices[0].toInt() and 0xFF

        for (i in 1 until indices.size) {
            val k = indices[i].toInt() and 0xFF
            val key = (prefix shl 8) or k
            var slot = ((key * 2654435761L).toInt() ushr 19) and HASH_MASK
            var found = -1
            while (true) {
                val existingKey = tableKeys[slot]
                if (existingKey == key) {
                    found = tableVals[slot]
                    break
                }
                if (existingKey == -1) break
                slot = (slot + 1) and HASH_MASK
            }
            if (found != -1) {
                prefix = found
            } else {
                emitCode(prefix, codeSize)
                if (nextCode < maxTableSize) {
                    tableKeys[slot] = key
                    tableVals[slot] = nextCode++
                    if (nextCode > (1 shl codeSize) && codeSize < 12) codeSize++
                } else {
                    emitCode(clearCode, codeSize)
                    tableKeys.fill(-1)
                    codeSize = minCodeSize + 1
                    nextCode = eoiCode + 1
                }
                prefix = k
            }
        }

        emitCode(prefix, codeSize)
        emitCode(eoiCode, codeSize)
        if (bitCount > 0) {
            subBlock[subLen++] = (bitBuf and 0xFF).toByte()
        }
        if (subLen > 0) {
            out.write(subLen); out.write(subBlock, 0, subLen)
        }
        out.write(0) // Block terminator
    }

    private fun writeShort(v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    private companion object {
        const val HASH_SIZE = 8192
        const val HASH_MASK = HASH_SIZE - 1
    }
}
