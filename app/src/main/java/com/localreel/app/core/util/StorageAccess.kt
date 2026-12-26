package com.localreel.app.core.util

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

object StorageAccess {

    fun hasAllFilesAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun buildManageAllFilesIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun openManageAllFilesSettings(context: Context) {
        val primary = buildManageAllFilesIntent(context)
        if (runCatching { context.startActivity(primary) }.isSuccess) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(fallback) }.isSuccess) return
        }
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun isVaultPath(path: String): Boolean {
        val norm = path.replace('\\', '/')
        return norm.endsWith(VaultCrypto.VAULT_EXT, ignoreCase = true) ||
            norm.contains("/.localreel_vault/", ignoreCase = true) ||
            norm.endsWith("/.localreel_vault", ignoreCase = true)
    }

    fun rootStoragePath(): String = Environment.getExternalStorageDirectory().absolutePath

    fun syncMediaStore(context: Context, paths: List<String>) {
        if (paths.isEmpty()) return
        MediaScannerConnection.scanFile(context.applicationContext, paths.toTypedArray(), null, null)
    }

    fun shareFile(context: Context, path: String, mimeOverride: String? = null) {
        if (isVaultPath(path)) return
        val file = File(path)
        if (!file.exists()) return
        runCatching {
            val canonical = file.canonicalPath
            val privateData = context.applicationInfo.dataDir
            if (privateData != null && canonical.startsWith(File(privateData).canonicalPath)) return
            if (isVaultPath(canonical)) return
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val mime = mimeOverride ?: when {
                path.endsWith(".png", true) -> "image/png"
                path.endsWith(".gif", true) -> "image/gif"
                Formatters.isAudioOnly(path) -> "audio/*"
                else -> "video/*"
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun moveFileSafely(src: File, dst: File): Boolean {
        dst.parentFile?.mkdirs()
        if (src.renameTo(dst)) return true
        return runCatching {
            src.copyTo(dst, overwrite = true)
            if (dst.exists() && dst.length() == src.length()) {
                if (!src.delete()) {
                    runCatching { dst.delete() }
                    return false
                }
                true
            } else {
                runCatching { dst.delete() }
                false
            }
        }.onFailure { runCatching { dst.delete() } }.getOrDefault(false)
    }

    fun getInstalledVersion(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
    }.getOrDefault("unknown")

    fun findActivity(context: Context): Activity? {
        var ctx: Context? = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }
}
