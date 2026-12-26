package com.localreel.app.core.util

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.VideoItem
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

object ExternalMediaResolver {

    suspend fun buildRequestFromUri(context: Context, uri: Uri): FeedLaunchRequest? = withContext(Dispatchers.IO) {
        val uriText = Uri.decode(uri.toString())
        if (StorageAccess.isVaultPath(uriText)) return@withContext null

        val resolvedPath = resolveLocalPath(context, uri)
        if (resolvedPath != null) {
            val targetFile = runCatching { File(resolvedPath).canonicalFile }.getOrNull() ?: File(resolvedPath)
            if (StorageAccess.isVaultPath(targetFile.absolutePath)) return@withContext null
            if (targetFile.exists() && targetFile.isFile) {
                val parent = targetFile.parentFile
                val siblings = if (uri.scheme.equals("file", ignoreCase = true)) {
                    parent?.listFiles()
                        .orEmpty()
                        .filter { Formatters.isMediaFile(it) && !StorageAccess.isVaultPath(it.absolutePath) }
                        .sortedBy { it.name.lowercase(Locale.ROOT) }
                } else {
                    listOf(targetFile)
                }
                val list = (if (siblings.any { it.absolutePath == targetFile.absolutePath }) siblings else listOf(targetFile))
                    .mapIndexed { idx, file -> fileToVideoItem(file, idx) }
                val startIdx = list.indexOfFirst { it.path == targetFile.absolutePath }.coerceAtLeast(0)
                return@withContext FeedLaunchRequest(
                    videos = list.toImmutableList(),
                    startIndex = startIdx,
                    sortOption = SortOption.NAME,
                    sortDescending = false,
                    shuffleSeed = 1L
                )
            }
        }

        // Scoped content:// URI fallback (plays directly via Media3 without copying)
        val displayName = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "External Media"
        val item = VideoItem(
            path = uri.toString(),
            parentPath = "",
            parentName = "External",
            rootPath = "",
            name = displayName,
            displayName = Formatters.stripExtension(displayName),
            lastModified = System.currentTimeMillis(),
            sizeBytes = 0L,
            durationMs = 0L,
            customOrder = 0,
            lastPositionMs = 0L,
            playCount = 0,
            lastPlayedAt = 0L,
            rating = 0,
            sizeLabel = "",
            durationLabel = "",
            modifiedLabel = "",
            thumbKey = uri.toString(),
            isNew = false
        )
        FeedLaunchRequest(
            videos = listOf(item).toImmutableList(),
            startIndex = 0,
            sortOption = SortOption.NAME,
            sortDescending = false,
            shuffleSeed = 1L
        )
    }

    private fun resolveLocalPath(context: Context, uri: Uri): String? {
        if (uri.scheme.equals("file", ignoreCase = true)) return uri.path
        if (!uri.scheme.equals("content", ignoreCase = true)) return null

        // 1. Try MediaStore _data column
        runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
                val col = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                if (col >= 0 && c.moveToFirst()) {
                    val p = c.getString(col)
                    if (!p.isNullOrBlank() && File(p).exists()) return p
                }
            }
        }

        // 2. Decode common ExternalStorageProvider / FileProvider primary paths
        val decoded = Uri.decode(uri.path.orEmpty())
        val root = StorageAccess.rootStoragePath().trimEnd('/')
        if (decoded.contains("primary:")) {
            val candidate = "$root/${decoded.substringAfter("primary:").trimStart('/')}"
            if (File(candidate).exists()) return candidate
        }
        val idx = decoded.indexOf("/storage/emulated/")
        if (idx >= 0) {
            val candidate = decoded.substring(idx)
            if (File(candidate).exists()) return candidate
        }
        return null
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            val col = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (col >= 0 && c.moveToFirst()) c.getString(col) else null
        }
    }.getOrNull()

    private fun fileToVideoItem(file: File, order: Int): VideoItem = VideoItem(
        path = file.absolutePath,
        parentPath = file.parent.orEmpty(),
        parentName = file.parentFile?.name.orEmpty(),
        rootPath = file.parent.orEmpty(),
        name = file.name,
        displayName = Formatters.stripExtension(file.name),
        lastModified = file.lastModified(),
        sizeBytes = file.length(),
        durationMs = 0L,
        customOrder = order,
        lastPositionMs = 0L,
        playCount = 0,
        lastPlayedAt = 0L,
        rating = 0,
        sizeLabel = Formatters.formatSize(file.length()),
        durationLabel = "",
        modifiedLabel = Formatters.formatDate(file.lastModified()),
        thumbKey = "${file.absolutePath}_${file.lastModified()}",
        isNew = false
    )
}
