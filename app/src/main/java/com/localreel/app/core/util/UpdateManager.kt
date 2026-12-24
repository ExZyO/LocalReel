package com.localreel.app.core.util

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.localreel.app.core.model.GitHubReleaseInfo
import com.localreel.app.core.model.GitHubRunInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object UpdateManager {
    @Volatile var suppressPip: Boolean = false


    @Volatile
    private var pendingInstallApk: File? = null

    suspend fun fetchLatestRelease(repoSlug: String): Result<GitHubReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanRepo = repoSlug.trim().removePrefix("https://github.com/").trim('/')
            val releaseObj = runCatching {
                JSONObject(httpGet("https://api.github.com/repos/$cleanRepo/releases/latest"))
            }.getOrNull()?.takeIf { hasApkAsset(it) } ?: run {
                val arr = JSONArray(httpGet("https://api.github.com/repos/$cleanRepo/releases?per_page=5"))
                var picked: JSONObject? = null
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    if (item.optBoolean("draft", false)) continue
                    if (hasApkAsset(item)) { picked = item; break }
                }
                picked ?: error("No published APK release found")
            }

            val assets = releaseObj.optJSONArray("assets")
            val preferredAbis = Build.SUPPORTED_ABIS.toList()
            var bestUrl: String? = null; var bestName: String? = null; var bestSize = 0L
            var uniUrl: String? = null; var uniName: String? = null; var uniSize = 0L

            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.optString("name")
                    if (!name.endsWith(".apk", ignoreCase = true)) continue
                    val url = a.optString("browser_download_url")
                    val size = a.optLong("size", 0L)
                    if (name.contains("universal", ignoreCase = true)) { uniUrl = url; uniName = name; uniSize = size }
                    if (bestUrl == null && preferredAbis.any { abi -> name.contains(abi, ignoreCase = true) }) {
                        bestUrl = url; bestName = name; bestSize = size
                    }
                }
            }

            GitHubReleaseInfo(
                tagName = releaseObj.optString("tag_name", ""),
                title = releaseObj.optString("name", releaseObj.optString("tag_name", "Release")),
                body = releaseObj.optString("body", ""),
                publishedAt = releaseObj.optString("published_at", "").take(16).replace("T", " "),
                apkUrl = bestUrl ?: uniUrl,
                apkName = bestName ?: uniName,
                apkSizeBytes = if (bestUrl != null) bestSize else uniSize
            )
        }
    }

    suspend fun fetchRecentBuilds(repoSlug: String): Result<List<GitHubRunInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanRepo = repoSlug.trim().removePrefix("https://github.com/").trim('/')
            val runs = JSONObject(httpGet("https://api.github.com/repos/$cleanRepo/actions/runs?per_page=4"))
                .optJSONArray("workflow_runs") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until runs.length()) {
                    val r = runs.getJSONObject(i)
                    add(
                        GitHubRunInfo(
                            id = r.optLong("id"),
                            title = r.optString("display_title", r.optString("name", "Build")),
                            status = r.optString("status", "unknown"),
                            conclusion = r.optString("conclusion").takeIf { it.isNotBlank() && it != "null" },
                            updatedAt = r.optString("updated_at", "").take(16).replace("T", " "),
                            htmlUrl = r.optString("html_url", "")
                        )
                    )
                }
            }
        }
    }

    /**
     * Returns >0 if remoteTag is newer, 0 if same version, <0 if installedVersion is newer.
     * Case-insensitive prefix handling (handles v3.7.0, V3.7.0, LocalReel-v3.7.0-b28, etc.).
     */
    fun compareVersions(remoteTag: String, installedVersion: String): Int {
        val rNorm = remoteTag.trim().replaceFirst(Regex("^[^0-9]*"), "")
        val lNorm = installedVersion.trim().replaceFirst(Regex("^[^0-9]*"), "")
        if (rNorm.isEmpty() || lNorm.isEmpty()) return 0
        if (rNorm.equals(lNorm, ignoreCase = true)) return 0

        val baseRegex = Regex("^(\\d+(?:\\.\\d+)*)")
        val buildRegex = Regex("(?i)(?:-b|b)(\\d+)")

        val rBase = baseRegex.find(rNorm)?.groupValues?.get(1)?.split(".")?.mapNotNull { it.toIntOrNull() }.orEmpty()
        val lBase = baseRegex.find(lNorm)?.groupValues?.get(1)?.split(".")?.mapNotNull { it.toIntOrNull() }.orEmpty()
        for (i in 0 until maxOf(rBase.size, lBase.size)) {
            val rv = rBase.getOrElse(i) { 0 }; val lv = lBase.getOrElse(i) { 0 }
            if (rv != lv) return rv.compareTo(lv)
        }

        val rBuild = buildRegex.find(rNorm)?.groupValues?.get(1)?.toIntOrNull()
        val lBuild = buildRegex.find(lNorm)?.groupValues?.get(1)?.toIntOrNull()
        return when {
            rBuild != null && lBuild != null -> rBuild.compareTo(lBuild)
            rBuild == null && lBuild != null -> 1   // clean tag > -bXX build of same base
            rBuild != null && lBuild == null -> 1   // CI build > local unnumbered build
            else -> 0
        }
    }

    fun isNewerTag(remoteTag: String, installedVersion: String): Boolean = compareVersions(remoteTag, installedVersion) > 0
    fun isSameVersion(remoteTag: String, installedVersion: String): Boolean = compareVersions(remoteTag, installedVersion) == 0

    suspend fun downloadAndInstallApk(
        context: Context,
        apkUrl: String,
        apkName: String,
        onProgress: (Float) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { it.delete() }
            val targetFile = File(updatesDir, apkName.ifBlank { "LocalReel-update.apk" })

            val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = true; useCaches = false
                setRequestProperty("User-Agent", "LocalReel-Android")
            }
            conn.connect()
            check(conn.responseCode in 200..299) { "Download failed (HTTP ${conn.responseCode})" }

            val total = conn.contentLengthLong.coerceAtLeast(1L)
            var read = 0L
            conn.inputStream.use { input ->
                FileOutputStream(targetFile).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n <= 0) break
                        out.write(buf, 0, n); read += n
                        onProgress((read.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
            conn.disconnect()
            withContext(Dispatchers.Main) { launchApkInstaller(context, targetFile) }
        }
    }

    fun resumePendingInstallIfReady(context: Context) {
        val apk = pendingInstallApk ?: return
        if (!apk.exists()) { pendingInstallApk = null; return }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()) {
            pendingInstallApk = null
            openSystemInstaller(context, apk)
        }
    }

    private fun hasApkAsset(obj: JSONObject): Boolean {
        val arr = obj.optJSONArray("assets") ?: return false
        for (i in 0 until arr.length()) {
            if (arr.optJSONObject(i)?.optString("name")?.endsWith(".apk", ignoreCase = true) == true) return true
        }
        return false
    }

    private fun launchApkInstaller(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            pendingInstallApk = apkFile
            val permIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            suppressPip = true
            context.startActivity(permIntent)
            return
        }
        pendingInstallApk = null
        openSystemInstaller(context, apkFile)
    }

    private fun openSystemInstaller(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        suppressPip = true
        context.startActivity(intent)
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 12_000; useCaches = false
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("User-Agent", "LocalReel-Android")
        }
        try {
            check(conn.responseCode in 200..299) { "GitHub API returned HTTP ${conn.responseCode}" }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally { conn.disconnect() }
    }
}
