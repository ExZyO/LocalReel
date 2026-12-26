package com.localreel.app.core.util

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.model.ParametricBand
import com.localreel.app.data.db.BookmarkDao
import com.localreel.app.data.db.BookmarkEntity
import com.localreel.app.data.db.VideoDao
import com.localreel.app.data.prefs.AppPrefs
import com.localreel.app.feature.dsp.EqPreset
import com.localreel.app.feature.dsp.EqPresets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

object PowerampImporter {

    fun parsePowerampEqJson(rawJson: String): List<EqPreset> {
        val trimmed = rawJson.trim()
        val array = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> {
                val obj = JSONObject(trimmed)
                if (obj.has("presets")) obj.getJSONArray("presets")
                else JSONArray().put(obj)
            }
            else -> error("Not a valid JSON preset file")
        }

        val presets = ArrayList<EqPreset>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name", "Imported Preset ${i + 1}").ifBlank { "Imported Preset ${i + 1}" }
            val preamp = obj.optDouble("preamp", 0.0).toFloat().coerceIn(-15f, 15f)
            val isParam = obj.optBoolean("parametric", false)
            val bandsArr = obj.optJSONArray("bands") ?: JSONArray()

            val parsedBands = ArrayList<ParametricBand>(bandsArr.length())
            for (b in 0 until bandsArr.length()) {
                val bo = bandsArr.optJSONObject(b) ?: continue
                parsedBands += ParametricBand(
                    type = bo.optInt("type", 3),
                    channels = bo.optInt("channels", 0),
                    frequency = bo.optDouble("frequency", 1000.0).toFloat().coerceIn(20f, 20_000f),
                    q = bo.optDouble("q", 0.707).toFloat().coerceIn(0.1f, 12f),
                    gain = bo.optDouble("gain", 0.0).toFloat().coerceIn(-15f, 15f),
                    color = bo.optInt("color", 0)
                )
            }

            if (isParam || parsedBands.size != 10) {
                presets += EqPreset(
                    name = name,
                    parametric = true,
                    preampDb = preamp,
                    parametricBands = parsedBands,
                    category = "User",
                    isUser = true
                )
            } else {
                presets += EqPreset(
                    name = name,
                    parametric = false,
                    preampDb = preamp,
                    bandsDb = parsedBands.map { it.gain },
                    category = "User",
                    isUser = true
                )
            }
        }
        return presets
    }

    fun exportDspToPowerampJson(dsp: DspSettings): String {
        val bandsArr = JSONArray()
        if (dsp.parametricMode && dsp.parametricBands.isNotEmpty()) {
            dsp.parametricBands.forEach { b ->
                bandsArr.put(
                    JSONObject()
                        .put("type", b.type)
                        .put("channels", b.channels)
                        .put("frequency", b.frequency.toDouble())
                        .put("q", b.q.toDouble())
                        .put("gain", b.gain.toDouble())
                        .put("color", b.color)
                )
            }
        } else {
            val freqs = floatArrayOf(32f, 64f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
            dsp.bandsDb.forEachIndexed { idx, gain ->
                bandsArr.put(
                    JSONObject()
                        .put("type", 3)
                        .put("channels", 0)
                        .put("frequency", freqs.getOrElse(idx) { 1000f }.toDouble())
                        .put("q", 1.41)
                        .put("gain", gain.toDouble())
                        .put("color", 0)
                )
            }
        }
        val obj = JSONObject()
            .put("name", dsp.presetName.ifBlank { "LocalReel EQ" })
            .put("preamp", dsp.preampDb.toDouble())
            .put("parametric", dsp.parametricMode)
            .put("bands", bandsArr)
        return JSONArray().put(obj).toString(2)
    }

    private const val MAX_IMPORT_BYTES = 25 * 1024 * 1024

    private fun readBoundedBytes(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            total += n
            require(total <= maxBytes) { "Import file exceeds ${maxBytes / (1024 * 1024)} MB safety limit" }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    }.getOrNull()

    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        prefs: AppPrefs,
        videoDao: VideoDao,
        bookmarkDao: BookmarkDao,
        ruleDao: com.localreel.app.data.db.PlaybackRuleDao? = null,
        playlistDao: com.localreel.app.data.db.PlaylistDao? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { readBoundedBytes(it, MAX_IMPORT_BYTES) }
                ?: error("Could not read selected file")
            require(bytes.isNotEmpty()) { "Selected file is empty" }

            // ZIP magic header (PK..) -> Poweramp .poweramp-backup archive
            if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
                return@runCatching importPowerampBackupZip(context, bytes, videoDao, bookmarkDao)
            }

            val text = bytes.toString(Charsets.UTF_8).trim()
            if (text.startsWith("{") && JSONObject(text).optString("app") == "LocalReel") {
                val app = context.applicationContext as? com.localreel.app.LocalReelApp
                return@runCatching if (ruleDao != null && playlistDao != null) {
                    FullBackupManager.restoreFullBackupJson(
                        text, prefs, videoDao, bookmarkDao, ruleDao, playlistDao,
                        customPrefs = app?.playerCustomPrefs,
                        trackEq = app?.trackEq,
                        networkServers = app?.networkServers
                    )
                } else {
                    "Restored LocalReel backup (${prefs.importLocalReelBackupJson(text)} custom EQ presets + settings)"
                }
            }

            if (com.localreel.app.feature.dsp.AutoEqParser.looksLikeParametricEqTxt(text)) {
                val displayName = resolveDisplayName(context, uri)
                    ?: uri.lastPathSegment?.substringAfterLast('/')
                    ?: "AutoEQ Preset"
                val preset = com.localreel.app.feature.dsp.AutoEqParser.parseParametricEqTxt(displayName, text)
                    ?: error("No valid filters found in AutoEQ .txt file")
                prefs.saveUserPreset(preset)
                prefs.updateDsp { EqPresets.applyPreset(it, preset) }
                return@runCatching "Imported AutoEQ \"${preset.name}\" (${preset.parametricBands.size} parametric bands)"
            }

            val presets = parsePowerampEqJson(text)
            require(presets.isNotEmpty()) { "No EQ presets found in JSON file" }
            presets.forEach { prefs.saveUserPreset(it) }
            prefs.updateDsp { EqPresets.applyPreset(it, presets.first()) }
            if (presets.size == 1) "Imported & applied \"${presets.first().name}\" (${presets.first().parametricBands.size.takeIf { it > 0 } ?: 10} bands)"
            else "Imported ${presets.size} Poweramp EQ presets (applied \"${presets.first().name}\")"
        }
    }

    suspend fun saveTextToDownloads(context: Context, fileName: String, content: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "LocalReel").apply { mkdirs() }
                val out = File(dir, fileName)
                out.writeText(content, Charsets.UTF_8)
                StorageAccess.syncMediaStore(context, listOf(out.absolutePath))
                out
            }
        }

    private suspend fun importPowerampBackupZip(
        context: Context,
        zipBytes: ByteArray,
        videoDao: VideoDao,
        bookmarkDao: BookmarkDao
    ): String {
        var listsDbFile: File? = null
        var hasEncryptedSettings = false
        val tempDir = File(context.cacheDir, "pa_import").apply { mkdirs() }

        try {
            ZipInputStream(zipBytes.inputStream()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    when (entry.name) {
                        "lists-export" -> {
                            val f = File(tempDir, "lists-export.db")
                            FileOutputStream(f).use { fos ->
                                val buf = ByteArray(16 * 1024)
                                var extracted = 0L
                                while (true) {
                                    val n = zis.read(buf)
                                    if (n <= 0) break
                                    extracted += n
                                    require(extracted <= MAX_IMPORT_BYTES) { "Backup database exceeds 25 MB safety limit" }
                                    fos.write(buf, 0, n)
                                }
                            }
                            listsDbFile = f
                        }
                        "settings-export" -> hasEncryptedSettings = true
                    }
                    zis.closeEntry()
                }
            }

            val dbFile = listsDbFile ?: error("No Poweramp lists-export database found in backup")
            val allLocal = videoDao.getAllSnapshot()
            val byPath = allLocal.associateBy { it.path.lowercase() }
            val byName = allLocal.associateBy { it.name.lowercase() }

            var matchedStats = 0
            var importedBookmarks = 0

            val db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            try {
                db.rawQuery(
                    "SELECT path, readable_name, rating, played_at, played_times, last_pos, export_type FROM tracks",
                    null
                ).use { cursor ->
                    val storageRoot = StorageAccess.rootStoragePath().trimEnd('/')
                    while (cursor.moveToNext()) {
                        val rawPath = cursor.getString(0).orEmpty()
                        val rating = cursor.getInt(2).coerceIn(0, 5)
                        val playedAt = cursor.getLong(3)
                        val playedTimes = cursor.getInt(4).coerceAtLeast(0)
                        val lastPos = cursor.getLong(5).coerceAtLeast(0L)
                        val exportType = cursor.getInt(6)

                        val normalized = if (rawPath.startsWith("primary/")) {
                            "$storageRoot/${rawPath.removePrefix("primary/")}"
                        } else rawPath
                        val fileName = rawPath.substringAfterLast('/')
                        val local = byPath[normalized.lowercase()] ?: byName[fileName.lowercase()] ?: continue

                        if (exportType == 4 && lastPos > 0L) {
                            val posMs = if (lastPos < 86_400L) lastPos * 1000L else lastPos
                            if (bookmarkDao.countNearby(local.path, posMs) == 0) {
                                bookmarkDao.insert(BookmarkEntity(videoPath = local.path, videoName = local.name, positionMs = posMs, note = "Poweramp Bookmark", createdAt = System.currentTimeMillis()))
                                importedBookmarks++
                            }
                        } else if (rating > 0 || playedTimes > 0 || lastPos > 0L) {
                            val nextRating = if (rating > 0) rating else local.rating
                            val nextPlays = maxOf(playedTimes, local.playCount)
                            val nextPlayedAt = maxOf(playedAt, local.lastPlayedAt)
                            val nextPos = if (lastPos > 0L) lastPos else local.lastPositionMs
                            videoDao.applyImportedStats(local.path, nextRating, nextPlays, nextPlayedAt, nextPos)
                            matchedStats++
                        }
                    }
                }
            } finally {
                db.close()
            }

            val note = if (hasEncryptedSettings) " (Note: Poweramp encrypts settings-export; export EQ as .json from Poweramp to import EQ presets)" else ""
            return "Imported Poweramp backup: $matchedStats track stats/ratings, $importedBookmarks bookmarks$note"
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
