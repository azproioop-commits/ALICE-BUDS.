package ru.alicebuds

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val version: String, val downloadUrl: String)

object UpdateChecker {
    private const val RELEASE_API = "https://api.github.com/repos/azproioop-commits/ALICE-BUDS./releases/latest"

    suspend fun check(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = URL(RELEASE_API).openConnection() as HttpURLConnection
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "ALICE-BUDS-Android")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
            val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            if (release.optBoolean("draft", false) || release.optBoolean("prerelease", false)) return@withContext null
            val tag = release.optString("tag_name")
            val version = if (tag.startsWith("alice-buds-build-")) "0.23.0" else tag.removePrefix("v")
            val assets = release.optJSONArray("assets") ?: return@withContext null
            var apkUrl: String? = null
            for (index in 0 until assets.length()) {
                val asset = assets.optJSONObject(index) ?: continue
                val name = asset.optString("name")
                if (name.endsWith(".apk", ignoreCase = true) && asset.optLong("size", 0L) > 100_000L) {
                    apkUrl = asset.optString("browser_download_url")
                    break
                }
            }
            val installedVersion = if (Build.VERSION.SDK_INT >= 33) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                ).versionName
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }
            if (compareVersions(version, installedVersion.orEmpty()) > 0 && !apkUrl.isNullOrBlank()) {
                UpdateInfo(version, apkUrl)
            } else null
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun compareVersions(left: String, right: String): Int {
        fun parts(value: String) = value.removePrefix("v").split(".", "-", "+").map { it.toIntOrNull() ?: 0 }
        val a = parts(left)
        val b = parts(right)
        for (index in 0 until maxOf(a.size, b.size)) {
            val result = a.getOrElse(index) { 0 }.compareTo(b.getOrElse(index) { 0 })
            if (result != 0) return result
        }
        return 0
    }

    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Long, Long) -> Unit): File =
        withContext(Dispatchers.IO) {
            val directory = File(context.cacheDir, "updates").apply { mkdirs() }
            val apk = File(directory, "alice-buds-${info.version}.apk")
            val temporary = File(directory, "alice-buds-${info.version}.apk.part")
            var connection: HttpURLConnection? = null
            try {
                connection = URL(info.downloadUrl).openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", "ALICE-BUDS-Android")
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IllegalStateException("Сервер вернул HTTP ${connection.responseCode}")
                }
                val total = connection.contentLengthLong
                var downloaded = 0L
                connection.inputStream.use { input ->
                    temporary.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            downloaded += count
                            onProgress(downloaded, total)
                        }
                    }
                }
                if (temporary.length() < 100_000L || (total > 0L && temporary.length() != total)) {
                    throw IllegalStateException("APK скачан не полностью")
                }
                if (apk.exists()) apk.delete()
                if (!temporary.renameTo(apk)) throw IllegalStateException("Не удалось сохранить APK")
                apk
            } catch (error: Exception) {
                temporary.delete()
                throw error
            } finally {
                connection?.disconnect()
            }
        }

    fun canInstallPackages(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun install(context: Context, apk: File) {
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
