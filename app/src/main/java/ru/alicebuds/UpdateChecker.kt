package ru.alicebuds
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val version: String, val downloadUrl: String)
object UpdateChecker {
    suspend fun check(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        var c: HttpURLConnection? = null
        try {
            c = URL("https://api.github.com/repos/azproioop-commits/ALICE-BUDS./releases/latest").openConnection() as HttpURLConnection
            c.connectTimeout = 7000
            c.readTimeout = 7000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "ALICE-BUDS-Android")
            if (c.responseCode != 200) return@withContext null
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val tag = j.optString("tag_name").removePrefix("v")
            val assets = j.optJSONArray("assets") ?: return@withContext null
            var apk: String? = null
            for (i in 0 until assets.length()) {
                val item = assets.optJSONObject(i) ?: continue
                if (item.optString("name").endsWith(".apk", true)) { apk = item.optString("browser_download_url"); break }
            }
            val installed = if (Build.VERSION.SDK_INT >= 33) context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0)).versionName else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }
            fun nums(s: String?) = s.orEmpty().removePrefix("v").split(".").mapNotNull { it.toIntOrNull() }
            val a = nums(tag); val b = nums(installed)
            var cmp = 0
            for (i in 0 until maxOf(a.size, b.size)) { val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }; if (x != y) { cmp = x.compareTo(y); break } }
            if (cmp > 0 && !apk.isNullOrBlank()) UpdateInfo(tag, apk) else null
        } catch (_: Exception) { null } finally { c?.disconnect() }
    }
}