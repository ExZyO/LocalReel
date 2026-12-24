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
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object UpdateManager {

    suspend fun fetchLatestRelease(repoSlug: String): Result<GitHubReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanRepo = repoSlug.trim().removePrefix("https://github.com/").trim('/')
            val body = httpGet("https://api.github.com/repos/$cleanRepo/releases/latest")
            val json = JSONObject(body)
            val assets = json.optJSONArray("assets")
            val preferredAbis = Build.SUPPORTED_ABIS.toList()

            var bestUrl: String? = null
            var bestName: String? = null
            var bestSize = 0L
            var universalUrl: String? = null
            var universalName: String? = null
            var universalSize = 0L

            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.optString("name")
                    if (!name.endsWith(".apk", ignoreCase = true)) continue
                    val url = a.optString("browser_download_url")
                    val size = a.optLong("size", 0L)
                    if (name.contains("universal", ignoreCase = true)) {
                        universalUrl = url; universalName = name; universalSize = size
                    }
                    if (bestUrl == null && preferredAbis.any { abi -> name.contains(abi, ignoreCase = true) }) {
                        bestUrl = url; bestName = name; bestSize = size
                    }
                }
            }

            GitHubReleaseInfo(
                tagName = json.optString("tag_name", ""),
                title = json.optString("name", json.optString("tag_name", "Release")),
                body = json.optString("body", ""),
                publishedAt = json.optString("published_at", "").take(16).replace("T", " "),
                apkUrl = bestUrl ?: universalUrl,
                apkName = bestName ?: universalName,
                apkSizeBytes = if (bestUrl != null) bestSize else universalSize
            )
        }
    }

    suspend fun fetchRecentBuilds(repoSlug: String): Result<List<GitHubRunInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanRepo = repoSlug.trim().removePrefix("https://github.com/").trim('/')
            val body = httpGet("https://api.github.com/repos/$cleanRepo/actions/runs?per_page=4")
            val runs = JSONObject(body).optJSONArray("workflow_runs") ?: return@runCatching emptyList()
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

    fun isNewerTag(remoteTag: String, installedVersion: String): Boolean {
        val remote = remoteTag.removePrefix("v").trim()
        val local = installedVersion.removePrefix("v").trim()
        if (remote.isEmpty() || remote == local) return false
        val rParts = remote.split(".", "-b").mapNotNull { it.toIntOrNull() }
        val lParts = local.split(".", "-b").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val rv = rParts.getOrElse(i) { 0 }
            val lv = lParts.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return remote != local
    }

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
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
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
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        read += n
                        onProgress((read.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
            conn.disconnect()
            launchApkInstaller(context, targetFile)
        }
    }

    private fun launchApkInstaller(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "LocalReel-Android")
        }
        try {
            val code = conn.responseCode
            check(code in 200..299) { "GitHub API returned HTTP $code" }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
