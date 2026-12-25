package ru.alicebuds

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONArray
import java.util.Locale

/** Local-only memory, reminders, behavior modes and diagnostics. */
object PersonalAssistantFeatures {
    private const val PREFS = "alice_personal_features"
    private const val MEMORY_KEY = "memory_items"
    private const val MODE_KEY = "behavior_mode"
    private const val VOICE_STYLE_KEY = "voice_style"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun remember(context: Context, item: String): String {
        val value = item.trim().take(240)
        if (value.isBlank()) return "Не расслышала, что именно нужно запомнить."
        val p = prefs(context)
        val items = try { JSONArray(p.getString(MEMORY_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        for (i in 0 until items.length()) if (items.optString(i).equals(value, true)) return "Я уже сохранила это в памяти."
        items.put(value)
        while (items.length() > 50) items.remove(0)
        p.edit().putString(MEMORY_KEY, items.toString()).apply()
        return "Запомнила: $value. Это хранится только на этом телефоне."
    }

    fun memorySummary(context: Context): String {
        val items = try { JSONArray(prefs(context).getString(MEMORY_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        if (items.length() == 0) return "Пока долговременная память пустая. Скажи: запомни, и затем нужную информацию."
        val recent = (0 until items.length()).toList().takeLast(5).map { items.optString(it) }
        return "В моей памяти ${items.length()} записей. Последние: " + recent.joinToString(". ")
    }

    fun forget(context: Context, item: String): String {
        val wanted = item.trim()
        if (wanted.isBlank()) return "Скажи, какую запись забыть."
        val p = prefs(context)
        val old = try { JSONArray(p.getString(MEMORY_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val next = JSONArray()
        var removed = false
        for (i in 0 until old.length()) {
            val value = old.optString(i)
            if (!removed && value.equals(wanted, true)) removed = true else next.put(value)
        }
        p.edit().putString(MEMORY_KEY, next.toString()).apply()
        return if (removed) "Удалила эту запись из локальной памяти." else "Такой записи в памяти не нашла."
    }
    fun clearMemory(context: Context): String {
        prefs(context).edit().remove(MEMORY_KEY).apply()
        return "Локальная долговременная память очищена."
    }

    fun setMode(context: Context, requested: String): String {
        val normalized = requested.lowercase(Locale("ru")).trim()
        val mode = when {
            normalized.contains("работ") -> "work"
            normalized.contains("отдых") || normalized.contains("дом") -> "rest"
            normalized.contains("прогул") || normalized.contains("улиц") || normalized.contains("ходьб") -> "walk"
            normalized.contains("ноч") || normalized.contains("тих") -> "night"
            normalized == "обычный" || normalized == "стандартный" -> "normal"
            else -> return "Доступны режимы: работа, отдых, прогулка, ночь или обычный."
        }
        prefs(context).edit().putString(MODE_KEY, mode).apply()
        val label = when (mode) { "work" -> "работа"; "rest" -> "отдых"; "walk" -> "прогулка"; "night" -> "ночь"; else -> "обычный" }
        return "Включён режим $label. Его можно сменить голосовой командой."
    }

    fun setVoiceStyle(context: Context, command: String): String {
        val text = command.lowercase(Locale("ru"))
        val style = when {
            text.contains("быстр") || text.contains("энергич") -> "bright"
            text.contains("медлен") || text.contains("спокой") || text.contains("мяг") -> "calm"
            text.contains("обыч") || text.contains("стандарт") -> "normal"
            else -> return "Скажи: говори быстрее, спокойнее или обычным темпом."
        }
        prefs(context).edit().putString(VOICE_STYLE_KEY, style).apply()
        return when (style) { "bright" -> "Хорошо, буду говорить немного быстрее."; "calm" -> "Хорошо, буду говорить спокойнее."; else -> "Возвращаю обычную подачу голоса." }
    }

    fun speechRate(context: Context, mode: String): Float {
        val style = prefs(context).getString(VOICE_STYLE_KEY, "normal")
        if (mode == "ночь") return 0.82f
        return when (style) { "bright" -> 1.05f; "calm" -> 0.88f; else -> when (mode) { "работа" -> 1.02f; "прогулка" -> 0.98f; else -> 0.94f } }
    }
    fun currentMode(context: Context): String = when (prefs(context).getString(MODE_KEY, "normal")) {
        "work" -> "работа"; "rest" -> "отдых"; "walk" -> "прогулка"; "night" -> "ночь"; else -> "обычный"
    }

    fun scheduleReminder(context: Context, phrase: String): String {
        val match = Regex("через\\s+(\\d+)\\s*(минут(?:у|ы)?|час(?:а|ов)?)").find(phrase.lowercase(Locale("ru")))
            ?: return "Скажи, например: Алиса, напомни мне проверить уроки через 20 минут."
        val amount = match.groupValues[1].toLongOrNull() ?: return "Не получилось распознать время напоминания."
        val unit = match.groupValues[2]
        val millis = amount * if (unit.startsWith("час")) 3_600_000L else 60_000L
        if (amount !in 1..720 || millis > 24L * 60L * 60L * 1000L) return "Напоминание можно поставить максимум на 12 часов вперёд."
        var task = phrase.substringBefore(match.value).replace(Regex("^(напомни мне|напомни|поставь напоминание)\\s*"), "").trim()
        if (task.isBlank()) task = phrase.substringAfter(match.value).trim()
        if (task.isBlank()) return "Что именно нужно напомнить?"
        val id = (System.currentTimeMillis() and 0x7fffffff).toInt()
        val intent = Intent(context, ReminderReceiver::class.java).putExtra("reminder_text", task.take(180))
        val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + millis, pending)
        val unitText = if (unit.startsWith("час")) "час." else "мин."
        return "Хорошо, напомню: $task через $amount $unitText"
    }

    fun setVoiceStyle(context: Context, command: String): String {
        val p = prefs(context)
        return when {
            command.contains("медлен") || command.contains("спокой") -> {
                p.edit().putFloat("voice_rate", 0.82f).putFloat("voice_pitch", 1.02f).apply()
                "Буду говорить медленнее и спокойнее."
            }
            command.contains("быстр") || command.contains("энергич") -> {
                p.edit().putFloat("voice_rate", 1.08f).putFloat("voice_pitch", 1.12f).apply()
                "Буду говорить быстрее и энергичнее."
            }
            command.contains("ниже") -> {
                p.edit().putFloat("voice_pitch", 0.92f).apply()
                "Сделала подачу голоса ниже."
            }
            command.contains("выше") || command.contains("выразитель") -> {
                p.edit().putFloat("voice_pitch", 1.18f).apply()
                "Сделала голос более выразительным."
            }
            command.contains("обыч") || command.contains("стандарт") -> {
                p.edit().putFloat("voice_rate", 0.94f).putFloat("voice_pitch", 1.10f).apply()
                "Вернула обычную подачу голоса."
            }
            else -> "Скажи: говори медленнее, быстрее, ниже, выразительнее или обычно."
        }
    }

    fun voiceRate(context: Context): Float = prefs(context).getFloat("voice_rate", 0.94f).coerceIn(0.75f, 1.25f)
    fun voicePitch(context: Context): Float = prefs(context).getFloat("voice_pitch", 1.10f).coerceIn(0.8f, 1.3f)

    fun toggleNotificationFilter(context: Context, enabled: Boolean): String {
        prefs(context).edit().putBoolean("smart_notification_filter", enabled).apply()
        return if (enabled) "Умный фильтр уведомлений включён. В режимах работы и ночи рекламные уведомления не будут попадать в голосовую сводку."
        else "Умный фильтр уведомлений выключен."
    }

    fun shouldFilterNotification(context: Context, text: String): Boolean {
        val p = prefs(context)
        if (!p.getBoolean("smart_notification_filter", true)) return false
        val mode = p.getString(MODE_KEY, "normal")
        if (mode != "work" && mode != "night") return false
        val normalized = text.lowercase(Locale.ROOT)
        return listOf("скидка", "акция", "распродажа", "промокод", "реклама", "спецпредложение", "подборка товаров")
            .any { normalized.contains(it) }
    }

    fun diagnostics(context: Context, modelReady: Boolean, ttsReady: Boolean): String {
        val mic = context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val location = context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val bluetooth = if (Build.VERSION.SDK_INT >= 31) context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED else true
        val notifications = (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).areNotificationsEnabled()
        val lines = listOf(
            "Микрофон: " + if (mic) "разрешён" else "нет разрешения",
            "Распознавание Vosk: " + if (modelReady) "модель установлена" else "модель не найдена",
            "Русская речь: " + if (ttsReady) "движок готов" else "движок ещё запускается",
            "Геолокация: " + if (location) "разрешена" else "не разрешена",
            "Bluetooth: " + if (bluetooth) "доступ разрешён" else "нет разрешения",
            "Уведомления: " + if (notifications) "разрешены" else "выключены"
        )
        return "Самодиагностика ALICE BUDS. " + lines.joinToString(". ") +
            ". Напоминания используют системный планировщик Android и могут прийти с небольшой задержкой в энергосберегающем режиме."
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val text = intent?.getStringExtra("reminder_text")?.takeIf { it.isNotBlank() } ?: return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("alice_reminders", "Напоминания ALICE BUDS", NotificationManager.IMPORTANCE_HIGH))
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, "alice_reminders") else Notification.Builder(context)
        manager.notify((System.currentTimeMillis() and 0x7fffffff).toInt(),
            builder.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("ALICE BUDS · напоминание")
                .setContentText(text).setAutoCancel(true).build())
    }
}
