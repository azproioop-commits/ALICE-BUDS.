package ru.alicebuds

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Locale
import org.json.JSONArray

object AssistantFeatures {
    private const val PREFS = "alice_buds_preferences"
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun remember(c: Context, text: String): String {
        val p = prefs(c)
        val items = try { JSONArray(p.getString("long_memory", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val clean = text.trim().take(240)
        if (clean.isBlank()) return "Нечего запоминать."
        for (i in 0 until items.length()) if (items.optString(i).equals(clean, true)) return "Я уже сохранила это в памяти."
        items.put(clean)
        if (items.length() > 50) {
            val trimmed = JSONArray()
            for (i in 1 until items.length()) trimmed.put(items.getString(i))
            p.edit().putString("long_memory", trimmed.toString()).apply()
        } else p.edit().putString("long_memory", items.toString()).apply()
        return "Запомнила. Храню до 50 заметок локально на телефоне."
    }

    fun memorySummary(c: Context): String {
        val items = try { JSONArray(prefs(c).getString("long_memory", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        if (items.length() == 0) return "Долговременная память пока пустая. Скажи: запомни, что..."
        return "В памяти ${items.length()} заметок. Последние: " +
            (0 until items.length()).map { items.optString(it) }.takeLast(3).joinToString(". ")
    }

    fun forget(c: Context, query: String): String {
        if (query.equals("всё", true) || query.equals("все", true) || query.equals("всю память", true)) {
            prefs(c).edit().remove("long_memory").apply()
            return "Локальная память очищена."
        }
        val old = try { JSONArray(prefs(c).getString("long_memory", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val next = JSONArray()
        var removed = false
        for (i in 0 until old.length()) {
            val item = old.optString(i)
            if (!removed && item.contains(query, true)) removed = true else next.put(item)
        }
        prefs(c).edit().putString("long_memory", next.toString()).apply()
        return if (removed) "Удалилa заметку из памяти." else "Не нашла такую заметку."
    }

    fun scheduleReminder(c: Context, message: String, delayMs: Long): String {
        if (delayMs <= 0L || delayMs > 30L * 24L * 60L * 60L * 1000L) return "Напоминание должно быть в пределах 30 дней."
        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        val intent = Intent(c, ReminderReceiver::class.java).putExtra("message", message.take(180))
        val pending = PendingIntent.getBroadcast(c, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarm = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val at = System.currentTimeMillis() + delayMs
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        else alarm.set(AlarmManager.RTC_WAKEUP, at, pending)
        return "Хорошо, напомню: $message"
    }

    fun setMode(c: Context, raw: String): String {
        val mode = when {
            raw.contains("работ") || raw.contains("фокус") -> "focus"
            raw.contains("отдых") || raw.contains("дом") -> "rest"
            raw.contains("прогул") || raw.contains("улиц") -> "walk"
            raw.contains("ноч") || raw.contains("сон") -> "night"
            raw.contains("обыч") || raw.contains("стандарт") -> "normal"
            else -> return "Доступны режимы: работа, отдых, прогулка, ночь и обычный."
        }
        prefs(c).edit().putString("assistant_mode", mode).apply()
        val label = when(mode) { "focus" -> "работа"; "rest" -> "отдых"; "walk" -> "прогулка"; "night" -> "ночь"; else -> "обычный" }
        return "Включён режим $label. Фильтр уведомлений и подача голоса будут учитывать его."
    }

    fun currentMode(c: Context): String {
        val mode = prefs(c).getString("assistant_mode", "normal") ?: "normal"
        val label = when(mode) { "focus" -> "работа"; "rest" -> "отдых"; "walk" -> "прогулка"; "night" -> "ночь"; else -> "обычный" }
        return "Сейчас включён режим $label."
    }

    fun setVoiceStyle(c: Context, command: String): String {
        val p = prefs(c)
        when {
            command.contains("медлен") || command.contains("спокой") -> { p.edit().putFloat("voice_rate", 0.82f).putFloat("voice_pitch", 1.02f).apply(); return "Буду говорить медленнее и спокойнее." }
            command.contains("быстр") || command.contains("энергич") -> { p.edit().putFloat("voice_rate", 1.08f).putFloat("voice_pitch", 1.12f).apply(); return "Буду говорить быстрее и энергичнее." }
            command.contains("ниже") || command.contains("низким") -> { p.edit().putFloat("voice_pitch", 0.92f).apply(); return "Сделала подачу голоса ниже." }
            command.contains("выше") || command.contains("выразитель") -> { p.edit().putFloat("voice_pitch", 1.18f).apply(); return "Сделала голос более выразительным." }
            command.contains("обыч") || command.contains("стандарт") -> { p.edit().putFloat("voice_rate", 0.94f).putFloat("voice_pitch", 1.10f).apply(); return "Вернула обычную подачу голоса." }
            else -> return "Скажи: говори медленнее, быстрее, ниже, выразительнее или обычно."
        }
    }

    fun voiceRate(c: Context): Float = prefs(c).getFloat("voice_rate", 0.94f).coerceIn(0.75f, 1.25f)
    fun voicePitch(c: Context): Float = prefs(c).getFloat("voice_pitch", 1.10f).coerceIn(0.8f, 1.3f)

    fun toggleSmartFilter(c: Context, enabled: Boolean): String {
        prefs(c).edit().putBoolean("smart_notification_filter", enabled).apply()
        return if (enabled) "Умный фильтр уведомлений включён. В режимах работы и ночи рекламные сообщения будут скрываться из голосовой сводки."
        else "Умный фильтр уведомлений выключен."
    }

    fun shouldFilterNotification(c: Context, text: String): Boolean {
        if (!prefs(c).getBoolean("smart_notification_filter", true)) return false
        val mode = prefs(c).getString("assistant_mode", "normal")
        if (mode != "focus" && mode != "night") return false
        val value = text.lowercase(Locale.ROOT)
        return listOf("скидка", "акция", "распродажа", "промокод", "реклама", "спецпредложение", "подборка товаров").any { value.contains(it) }
    }

    fun diagnostics(c: Context): String {
        val checks = mutableListOf<String>()
        val mic = c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        checks += if (mic) "микрофон разрешён" else "нет разрешения микрофона"
        val model = java.io.File(c.filesDir, "vosk-model-small-ru-0.22/am").exists()
        checks += if (model) "модель распознавания установлена" else "модель распознавания ещё не загружена"
        checks += if (YandexMusicNotificationListener.hasAccess(c)) "доступ к уведомлениям включён" else "доступ к уведомлениям выключен"
        val bt = try { android.bluetooth.BluetoothAdapter.getDefaultAdapter()?.isEnabled == true } catch (_: Exception) { false }
        checks += if (bt) "Bluetooth включён" else "Bluetooth выключен или недоступен"
        checks += "синтез речи Android доступен для проверки при запуске"
        return "Самодиагностика. " + checks.joinToString(". ") + "."
    }
}
