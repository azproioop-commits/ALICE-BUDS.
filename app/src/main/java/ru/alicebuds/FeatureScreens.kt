package ru.alicebuds

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray

private val PagePanel = Color(0xFF21163D)
private val PageAccent = Color(0xFFB875FF)

@Composable
fun AliceFeaturePage(
    title: String,
    context: Context,
    onBack: () -> Unit,
    onCommand: (String) -> Unit
) {
    var refresh by remember { mutableIntStateOf(0) }
    var reminderText by remember { mutableStateOf("") }
    var reminderMinutes by remember { mutableStateOf("20") }
    var showNotificationAccessHelp by remember { mutableStateOf(false) }
    val prefs = context.getSharedPreferences("alice_personal_features", Context.MODE_PRIVATE)
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = Color.White, fontSize = 32.sp, modifier = Modifier.clickable { onBack() }.padding(end = 14.dp))
            Text(title, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        }
        when (title) {
            "Память" -> {
                val entries = remember(refresh) {
                    val json = try { JSONArray(prefs.getString("memory_items", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
                    (0 until json.length()).map { json.optString(it) }
                }
                PageCard("✨ Алиса помнит важные моменты и события")
                if (entries.isEmpty()) PageCard("Пока здесь пусто. Скажи Алисе: «Запомни, что ...»")
                entries.forEach { entry ->
                    PageCard("💜  $entry")
                }
                PageAction("Обновить список") { refresh++ }
                PageAction("Очистить память") { PersonalAssistantFeatures.clearMemory(context); refresh++ }
            }
            "Напоминания" -> {
                PageCard("🔔 Напоминания приходят в виде уведомлений Android")
                OutlinedTextField(value = reminderText, onValueChange = { reminderText = it }, label = { Text("Что напомнить?") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = reminderMinutes, onValueChange = { reminderMinutes = it.filter(Char::isDigit).take(4) }, label = { Text("Через сколько минут") }, modifier = Modifier.fillMaxWidth())
                PageAction("Создать напоминание") {
                    val mins = reminderMinutes.toLongOrNull() ?: 0L
                    if (reminderText.isNotBlank() && mins in 1..720) {
                        PersonalAssistantFeatures.scheduleReminder(context, "напомни мне ${reminderText} через ${mins} минут")
                        reminderText = ""
                        refresh++
                    }
                }
                PageCard("Напоминания могут приходить с задержкой из-за энергосбережения Android.")
            }
            "Профиль голоса" -> {
                val enrolled = LocalVoiceProfile.hasProfile(context)
                PageCard(if (enrolled) "🎙 Голосовой профиль сохранён на этом телефоне" else "🎙 Голосовой профиль ещё не настроен")
                PageCard("Сравнение голоса экспериментальное и не является надёжной биометрической защитой.")
                PageAction("Настроить мой голос") { onCommand("Алиса, настрой мой голос") }
                PageAction("Удалить профиль") { LocalVoiceProfile.clear(context); refresh++ }
            }
            "Режимы поведения" -> {
                val current = PersonalAssistantFeatures.currentMode(context)
                PageCard("Сейчас включён режим: $current")
                listOf("Обычный" to "обычный", "Работа" to "работа", "Отдых" to "отдых", "Прогулка" to "прогулка", "Ночь" to "ночь").forEach { (label, cmd) ->
                    PageAction((if (current == cmd) "✓  " else "") + label) { PersonalAssistantFeatures.setMode(context, cmd); refresh++ }
                }
            }
            "Диагностика" -> {
                val mic = context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
                val bluetooth = if (android.os.Build.VERSION.SDK_INT >= 31) context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED else true
                PageCard("🟢 Микрофон: ${if (mic) "разрешён" else "нет разрешения"}")
                PageCard("🟢 Bluetooth: ${if (bluetooth) "доступен" else "нет разрешения"}")
                PageCard("🟣 Локальный ИИ: ${if (LocalAiBridge.isModelReady(context)) "готов" else "не загружен"}")
                PageCard("Проверка Vosk и системного голоса выполняется службой Алисы.")
                PageAction("Проверить ещё раз") { refresh++ }
            }
            "Настройки" -> {
                var filter by remember(refresh) { mutableStateOf(prefs.getBoolean("smart_notification_filter", true)) }
                PageCard("Голос и речь")
                PageAction("Говори спокойнее") { onCommand("говори спокойнее") }
                PageAction("Говори быстрее") { onCommand("говори быстрее") }
                PageCard(
                    if (YandexMusicNotificationListener.hasAccess(context)) {
                        "✓ Чтение уведомлений разрешено"
                    } else {
                        "Чтение уведомлений пока не разрешено"
                    }
                )
                PageAction("Настроить доступ к уведомлениям") {
                    showNotificationAccessHelp = true
                }
                PageAction("Открыть системный список доступа") {
                    try {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {
                        showNotificationAccessHelp = true
                    }
                }
                if (showNotificationAccessHelp) {
                    AlertDialog(
                        onDismissRequest = { showNotificationAccessHelp = false },
                        title = { Text("Разрешение HyperOS") },
                        text = {
                            Text(
                                "HyperOS может блокировать специальные разрешения для приложений, установленных не из магазина. " +
                                "Открой сведения о ALICE BUDS, нажми ⋮, выбери «Разрешить ограниченные настройки». " +
                                "Затем вернись сюда и открой системный список доступа к уведомлениям, найди ALICE BUDS и включи разрешение."
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                showNotificationAccessHelp = false
                                try {
                                    val details = Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        android.net.Uri.parse("package:" + context.packageName)
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    context.startActivity(details)
                                } catch (_: Exception) {
                                    context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                            }) { Text("Открыть сведения о приложении") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showNotificationAccessHelp = false }) { Text("Закрыть") }
                        }
                    )
                }
                PageCard("Функции")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Умный фильтр уведомлений", color = Color.White, modifier = Modifier.weight(1f))
                    Switch(checked = filter, onCheckedChange = { filter = it; PersonalAssistantFeatures.toggleNotificationFilter(context, it) })
                }
                PageCard("ALICE BUDS · настройки хранятся на устройстве")
            }
            else -> PageCard("Раздел готовится.")
        }
    }
}

@Composable
private fun PageCard(text: String) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = PagePanel, border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))) {
        Text(text, Modifier.padding(16.dp), color = Color.White, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

@Composable
private fun PageAction(text: String, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(18.dp), color = Color(0xFF39245F), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))) {
        Text(text, Modifier.padding(16.dp), color = Color.White, fontSize = 15.sp)
    }
}
