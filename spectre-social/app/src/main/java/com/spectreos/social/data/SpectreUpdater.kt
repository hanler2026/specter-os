package com.spectreos.social.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.provider.Settings
import androidx.core.content.FileProvider
import com.spectreos.social.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val latestVersion: String,
    val currentVersion: String,
    val releaseNotes: String,
    val apkDownloadUrl: String?,
    val releasePageUrl: String,
    val hasUpdate: Boolean
)

class SpectreUpdater(private val context: Context) {
    private val latestReleaseApi = "https://api.github.com/repos/hanler2026/specter-os/releases/latest"

    suspend fun checkForUpdates(): Result<AppUpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(latestReleaseApi).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12000
                readTimeout = 15000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "SpectreSocial/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code == 404) {
                return@runCatching AppUpdateInfo(
                    latestVersion = BuildConfig.VERSION_NAME,
                    currentVersion = BuildConfig.VERSION_NAME,
                    releaseNotes = "You are on the latest available Spectre Social release.",
                    apkDownloadUrl = null,
                    releasePageUrl = "https://github.com/hanler2026/specter-os/releases",
                    hasUpdate = false
                )
            }
            if (code !in 200..299) {
                throw IllegalStateException("Could not reach Spectre update server ($code).")
            }
            val json = JSONObject(body)
            val tag = json.optString("tag_name").removePrefix("v").removePrefix("spectre-social-v").trim()
            val notes = json.optString("body").ifBlank { "Performance improvements and new features." }
            val htmlUrl = json.optString("html_url", "https://github.com/hanler2026/specter-os/releases")
            val assets = json.optJSONArray("assets")
            var apkUrl: String? = null
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.optString("name").lowercase()
                    if (name.endsWith(".apk")) {
                        apkUrl = a.optString("browser_download_url")
                        if (name.contains("social")) break
                    }
                }
            }
            val latest = tag.ifBlank { BuildConfig.VERSION_NAME }
            val isNewer = compareVersions(latest, BuildConfig.VERSION_NAME) > 0
            AppUpdateInfo(
                latestVersion = latest,
                currentVersion = BuildConfig.VERSION_NAME,
                releaseNotes = notes,
                apkDownloadUrl = apkUrl,
                releasePageUrl = htmlUrl,
                hasUpdate = isNewer && !apkUrl.isNullOrBlank()
            )
        }
    }

    fun cleanupInstalledUpdates() {
        runCatching {
            val dir = File(context.cacheDir, "updates")
            if (dir.exists()) {
                dir.listFiles()?.forEach { it.delete() }
            }
        }
    }

    fun availableSpaceBytes(): Long = runCatching {
        val stat = StatFs(context.cacheDir.absolutePath)
        stat.availableBytes
    }.getOrDefault(Long.MAX_VALUE)

    suspend fun downloadUpdateApk(apkUrl: String, onProgress: (Int) -> Unit): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (availableSpaceBytes() < 80L * 1024L * 1024L) {
                throw IllegalStateException("Your phone storage is full. Free up space to download and install this update.")
            }
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val target = File(dir, "spectre-social-update.apk")
            if (target.exists()) target.delete()

            val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 15000
                readTimeout = 30000
                setRequestProperty("User-Agent", "SpectreSocial/${BuildConfig.VERSION_NAME}")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) throw IllegalStateException("Update download failed ($code).")
                val total = conn.contentLengthLong
                var downloaded = 0L
                conn.inputStream.use { input ->
                    target.outputStream().use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (total > 0) {
                                onProgress(((downloaded * 100) / total).toInt().coerceIn(0, 100))
                            }
                        }
                    }
                }
                onProgress(100)
                target
            } finally {
                conn.disconnect()
            }
        }
    }

    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else true
    }

    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun installApk(apkFile: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val max = maxOf(pa.size, pb.size)
        for (i in 0 until max) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
