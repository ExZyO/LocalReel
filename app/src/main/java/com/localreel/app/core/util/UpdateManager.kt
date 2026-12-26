package com.localreel.app.core.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.localreel.app.core.model.GitHubReleaseInfo
import com.localreel.app.core.model.GitHubRunInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

object UpdateManager {
    @Volatile var suppressPip: Boolean = false
    private val REPO_SLUG_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")
    private val ALLOWED_APK_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )
    private const val MAX_API_BYTES = 1024 * 1024

    @Volatile
    private var pendingInstallApk: File? = null

    private fun sanitizeRepoSlug(repoSlug: String): String {
        val clean = repoSlug.trim().removePrefix("https://github.com/").removePrefix("http://github.com/").trim('/')
        require(REPO_SLUG_REGEX.matches(clean)) { "Invalid GitHub repository format (expected owner/repo)" }
        return clean
    }

    suspend fun fetchLatestRelease(repoSlug: String): Result<GitHubReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanRepo = sanitizeRepoSlug(repoSlug)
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
            val releaseApks = ArrayList<Triple<String, String, Long>>()
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name")
                    if (!name.endsWith(".apk", ignoreCase = true)) continue
                    if (name.contains("-debug", ignoreCase = true) || name.contains("_debug", ignoreCase = true)) continue
                    val url = a.optString("browser_download_url")
                    val size = a.optLong("size", 0L)
                    releaseApks += Triple(name, url, size)
                }
            }

            var picked: Triple<String, String, Long>? = null
            for (abi in Build.SUPPORTED_ABIS) {
                picked = releaseApks.firstOrNull { it.first.contains(abi, ignoreCase = true) }
                if (picked != null) break
            }
            if (picked == null) {
                picked = releaseApks.firstOrNull { it.first.contains("universal", ignoreCase = true) }
                    ?: releaseApks.firstOrNull()
            }

            GitHubReleaseInfo(
                tagName = releaseObj.optString("tag_name", ""),
                title = releaseObj.optString("name", releaseObj.optString("tag_name", "Release")),
                body = releaseObj.optString("body", ""),
                publishedAt = releaseObj.optString("published_at", "").take(16).replace("T", " "),
                apkUrl = picked?.second,
                apkName = picked?.first,
                apkSizeBytes = picked?.third ?: 0L
            )
        }
    }

    suspend fun fetchRecentBuilds(repoSlug: String): Result<List<GitHubRunInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanRepo = sanitizeRepoSlug(repoSlug)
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
            rBuild != null && lBuild == null -> -1  // clean release > -bXX build of same base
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
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }.canonicalFile
            updatesDir.listFiles()?.forEach { it.delete() }
            val safeName = File(apkName).name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "LocalReel-update.apk" }
            val targetFile = File(updatesDir, safeName).canonicalFile
            check(targetFile.parentFile == updatesDir) { "Invalid update filename" }

            var currentUrl = apkUrl.trim()
            var conn: HttpURLConnection? = null
            try {
                for (hop in 0 until 5) {
                    val parsed = URL(currentUrl)
                    check(parsed.protocol.equals("https", ignoreCase = true)) { "Update URL must use HTTPS" }
                    check(isAllowedApkHost(parsed.host)) { "Untrusted update host: ${parsed.host}" }
                    val c = (parsed.openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = false; useCaches = false
                        setRequestProperty("User-Agent", "LocalReel-Android")
                    }
                    c.connect()
                    val code = c.responseCode
                    if (code in setOf(301, 302, 303, 307, 308)) {
                        val next = c.getHeaderField("Location")
                        c.disconnect()
                        check(!next.isNullOrBlank()) { "Redirect missing Location" }
                        currentUrl = URL(parsed, next).toString()
                        continue
                    }
                    conn = c
                    break
                }
                val activeConn = checkNotNull(conn) { "Too many redirects" }
                check(activeConn.responseCode in 200..299) { "Download failed (HTTP ${activeConn.responseCode})" }

                val total = activeConn.contentLengthLong
                var read = 0L
                var lastReportedPct = -1
                activeConn.inputStream.use { input ->
                    FileOutputStream(targetFile).use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf); if (n <= 0) break
                            out.write(buf, 0, n); read += n
                            if (total > 0L) {
                                val pct = ((read * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastReportedPct) {
                                    lastReportedPct = pct
                                    withContext(Dispatchers.Main) { onProgress(pct / 100f) }
                                }
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                runCatching { targetFile.delete() }
                throw t
            } finally {
                conn?.disconnect()
            }

            verifyDownloadedApk(context, targetFile)
            withContext(Dispatchers.Main) { launchApkInstaller(context, targetFile) }
        }
    }

    private fun isAllowedApkHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h in ALLOWED_APK_HOSTS || h.endsWith(".githubusercontent.com")
    }

    @Suppress("DEPRECATION")
    private fun verifyDownloadedApk(context: Context, apkFile: File) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: run { apkFile.delete(); error("Downloaded file is not a valid Android APK") }
        if (archiveInfo.packageName != context.packageName) {
            apkFile.delete()
            error("Update package mismatch (${archiveInfo.packageName})")
        }
        val installedInfo = runCatching { pm.getPackageInfo(context.packageName, flags) }.getOrNull() ?: return
        val archiveDigests = signatureDigests(archiveInfo)
        val installedDigests = signatureDigests(installedInfo)
        if (archiveDigests.isNotEmpty() && installedDigests.isNotEmpty() && archiveDigests.intersect(installedDigests).isEmpty()) {
            apkFile.delete()
            error("Update signing certificate does not match the installed app")
        }
    }

    @Suppress("DEPRECATION")
    private fun signatureDigests(info: android.content.pm.PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners ?: info.signingInfo?.signingCertificateHistory
        } else {
            info.signatures
        }.orEmpty()
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.map { sig -> md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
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
            val name = arr.optJSONObject(i)?.optString("name").orEmpty()
            if (name.endsWith(".apk", ignoreCase = true) && !name.contains("-debug", ignoreCase = true)) return true
        }
        return false
    }

    private fun launchApkInstaller(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            pendingInstallApk = apkFile
            val permIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            suppressPip = true
            runCatching { context.startActivity(permIntent) }
            return
        }
        pendingInstallApk = null
        openSystemInstaller(context, apkFile)
    }

    private fun openSystemInstaller(context: Context, apkFile: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            suppressPip = true
            context.startActivity(intent)
        }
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
            return conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf); if (n <= 0) break
                    total += n
                    check(total <= MAX_API_BYTES) { "GitHub API response too large" }
                    out.write(buf, 0, n)
                }
                out.toString(Charsets.UTF_8.name())
            }
        } finally { conn.disconnect() }
    }
}
