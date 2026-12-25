package ru.alicebuds

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.ArrayDeque
import java.util.Locale

class YandexMusicNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val item = sbn ?: return
        val notification = item.notification ?: return
        if ((notification.flags and android.app.Notification.FLAG_ONGOING_EVENT) != 0) return

        val extras = notification.extras
        val title = extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val body = sequenceOf(
            extras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)?.toString(),
            extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString(),
            extras.getCharSequenceArray(android.app.Notification.EXTRA_TEXT_LINES)?.joinToString(". ")
        ).filterNotNull().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
        if (title.isBlank() && body.isBlank()) return

        val appName = try {
            val info = packageManager.getApplicationInfo(item.packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) { item.packageName.substringAfterLast('.') }

        synchronized(lock) {
            val value = listOf(appName, title, body).filter { it.isNotBlank() }.joinToString(": ")
            if (!PersonalAssistantFeatures.shouldFilterNotification(this@YandexMusicNotificationListener, value) && recent.none { it == value }) recent.addLast(value)
            while (recent.size > 12) recent.removeFirst()

            val combined = (title + " " + body + " " + appName).lowercase(Locale.ROOT)
            if ((combined.contains("cmf") || combined.contains("nothing") || combined.contains("buds") || combined.contains("наушник")) &&
                Regex("\\b(\\d{1,3})\\s*%").containsMatchIn(combined)) {
                headphoneBatteryHint = Regex("\\b(\\d{1,3})\\s*%").find(combined)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?.takeIf { it in 0..100 }?.let { "$it процентов (по уведомлению)" }
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {}

    companion object {
        private val lock = Any()
        private val recent = ArrayDeque<String>()
        @Volatile private var headphoneBatteryHint: String? = null

        fun hasAccess(context: Context): Boolean {
            val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
            val component = ComponentName(context, YandexMusicNotificationListener::class.java).flattenToString()
            return enabled.split(':').any { it.equals(component, ignoreCase = true) }
        }

        fun consumeLatest(context: Context, limit: Int = 4): List<String> {
            synchronized(lock) {
                val result = recent.toList().takeLast(limit)
                recent.clear()
                return result
            }
        }

        fun batteryHint(): String? = headphoneBatteryHint
    }
}
