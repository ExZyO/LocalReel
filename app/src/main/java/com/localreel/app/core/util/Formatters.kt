package com.localreel.app.core.util

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {
    private val MEDIA_EXTENSIONS = hashSetOf(
        "mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp", "ts", "flv", "wmv", "mpg", "mpeg",
        "mp3", "flac", "m4a", "opus", "ogg", "wav", "aac"
    )

    private val AUDIO_ONLY_EXTENSIONS = hashSetOf(
        "mp3", "flac", "m4a", "opus", "ogg", "wav", "aac"
    )

    private val dateFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
    }

    fun isMediaFile(file: File): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        return file.extension.lowercase(Locale.ROOT) in MEDIA_EXTENSIONS
    }

    fun isAudioOnly(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in AUDIO_ONLY_EXTENSIONS
    }

    fun stripExtension(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) fileName.substring(0, dot) else fileName
    }

    fun formatDuration(ms: Long): String {
        if (ms <= 0L) return ""
        val totalSec = ms / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    fun formatPreciseTime(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val base = formatDuration(clamped).ifEmpty { "0:00" }
        val tenths = (clamped % 1000L) / 100L
        return "$base.$tenths"
    }

    fun formatSignedDelta(deltaMs: Long): String {
        val sign = if (deltaMs >= 0L) "+" else "-"
        val absMs = kotlin.math.abs(deltaMs)
        val sec = absMs / 1000L
        val m = sec / 60L
        val s = sec % 60L
        return String.format(Locale.US, "%s%02d:%02d", sign, m, s)
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }

    fun formatBitrate(bps: Int): String {
        if (bps <= 0) return "—"
        return if (bps >= 1_000_000) String.format(Locale.US, "%.2f Mbps", bps / 1_000_000.0)
        else String.format(Locale.US, "%d kbps", bps / 1000)
    }

    fun formatDate(epochMs: Long): String = dateFormatter.get()?.format(Date(epochMs)).orEmpty()

    fun indexBucket(name: String): Char {
        val first = name.trimStart().firstOrNull()?.uppercaseChar() ?: return '#'
        return if (first in 'A'..'Z') first else '#'
    }
}
