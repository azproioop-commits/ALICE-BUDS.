package ru.alicebuds

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay


@Composable
private fun MicPulse(isActive: Boolean) {
    val transition = rememberInfiniteTransition(label = "mic-pulse")
    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = if (isActive) 1.12f else 1.0f,
        animationSpec = infiniteRepeatable(tween(if (isActive) 950 else 1800), RepeatMode.Reverse),
        label = "mic-scale"
    )
    val glow by transition.animateFloat(
        initialValue = 0.12f,
        targetValue = if (isActive) 0.58f else 0.22f,
        animationSpec = infiniteRepeatable(tween(950), RepeatMode.Reverse),
        label = "mic-glow"
    )
    Box(Modifier.size(184.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(174.dp).scale(pulse).background(Color(0xFF9A5BFF).copy(alpha = glow), CircleShape))
        Box(Modifier.size(148.dp).background(Color(0xFF211431), CircleShape), contentAlignment = Alignment.Center) {
            Box(Modifier.size(122.dp).background(Color(0xFF58348A), CircleShape), contentAlignment = Alignment.Center) {
                Icon(if (isActive) Icons.Rounded.Mic else Icons.Rounded.MicOff, contentDescription = null, tint = Color.White, modifier = Modifier.size(58.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : ComponentActivity() {
    private var assistantEnabled by mutableStateOf(false)
    private var pendingStart = false
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val micGranted = result[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micGranted && pendingStart) { startAssistant(); assistantEnabled = true }
        pendingStart = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFA77BFF), background = Color(0xFF090711), surface = Color(0xFF1B1526))) {
                var showCommands by remember { mutableStateOf(false) }
                var update by remember { mutableStateOf<UpdateInfo?>(null) }
                LaunchedEffect(Unit) { update = UpdateChecker.check(this@MainActivity) }
                var aiModelInstalled by remember { mutableStateOf(LocalAiBridge.isModelReady(this@MainActivity)) }
                var aiStatus by remember { mutableStateOf("Встроенный ИИ готовится к первому запуску…") }
                LaunchedEffect(Unit) {
                    try {
                        LocalAiBridge.prepareBundledModel(this@MainActivity)
                        aiModelInstalled = true
                        aiStatus = "Локальный ИИ встроен · работает без скачивания"
                    } catch (e: Exception) {
                        aiModelInstalled = false
                        aiStatus = "Ошибка подготовки ИИ: ${e.message ?: "модель не найдена в APK"}"
                    }
                }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF24143A), Color(0xFF090711), Color(0xFF07060C))))) {
                    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Column(Modifier.fillMaxWidth()) {
                            Text("ALICE BUDS", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                            Text("VOICE ASSISTANT", color = Color(0xFFB8A9CE), fontSize = 10.sp, letterSpacing = 2.sp)
                        }
                        if (update != null) {
                            Spacer(Modifier.height(16.dp))
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(22.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF211832))
                            ) {
                                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(42.dp).background(Color(0xFF8F5BE8).copy(alpha = 0.2f), CircleShape), contentAlignment = Alignment.Center) {
                                            Text("↑", color = Color(0xFFD8BFFF), fontSize = 25.sp, fontWeight = FontWeight.Bold)
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text("Доступно обновление", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                            Text("Версия ${update?.version}", color = Color(0xFFB8A9CE), fontSize = 12.sp)
                                        }
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    Button(onClick = {
                                        update?.downloadUrl?.let { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
                                    }, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(15.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF9A69F2))) {
                                        Text("Скачать обновление", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(36.dp))
                        MicPulse(isActive = assistantEnabled)
                        Spacer(Modifier.height(26.dp))
                        Text(if (assistantEnabled) "Я слушаю тебя" else "Голосовой помощник", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        if (assistantEnabled) {
                            Spacer(Modifier.height(6.dp))
                            Text("МИКРОФОН АКТИВЕН · СКАЖИ «АЛИСА»", color = Color(0xFFC9A8FF), fontSize = 10.sp, letterSpacing = 1.2.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(if (assistantEnabled) "Скажи «Алиса» и команду. Короткие команды музыки работают и без слова активации." else "Включи помощника. Он будет ждать слово «Алиса» в фоне.", color = Color(0xFFB8A9CE), fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 21.sp)
                        Spacer(Modifier.height(28.dp))
                        Button(onClick = {
                            if (assistantEnabled) {
                                stopService(Intent(this@MainActivity, WakeWordService::class.java))
                                assistantEnabled = false
                            } else {
                                pendingStart = true
                                val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)
                                if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
                                val missing = permissions.filter { ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED }
                                if (missing.isEmpty()) { startAssistant(); assistantEnabled = true; pendingStart = false }
                                else permissionLauncher.launch(missing.toTypedArray())
                            }
                        }, modifier = Modifier.fillMaxWidth().height(60.dp), shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = if (assistantEnabled) Color(0xFF4A315F) else Color(0xFF8F5BE8))) {
                            Icon(if (assistantEnabled) Icons.Rounded.MicOff else Icons.Rounded.Mic, contentDescription = null)
                            Spacer(Modifier.width(10.dp))
                            Text(if (assistantEnabled) "Выключить" else "Включить помощника", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(18.dp))
                        OutlinedButton(onClick = { showCommands = true }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
                            Text("☰  Все голосовые команды", fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (aiModelInstalled) "Локальный ИИ встроен · работает без интернета"
                            else aiStatus,
                            color = Color(0xFFB8A9CE),
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(16.dp))
                        Text("ALICE BUDS · " + BuildConfig.VERSION_NAME, color = Color(0xFF716980), fontSize = 10.sp, letterSpacing = 1.8.sp)
                    }
                    if (showCommands) {
                        ModalBottomSheet(onDismissRequest = { showCommands = false }, containerColor = Color(0xFF17111F), contentColor = Color.White) {
                            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 30.dp)) {
                                Text("Команды ALICE BUDS", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Text("Скажи «Алиса», затем команду. Короткие команды управления музыкой можно говорить без активации.", color = Color(0xFFB8A9CE), fontSize = 13.sp)
                                Spacer(Modifier.height(18.dp))
                                Text("🎵 МУЗЫКА", color = Color(0xFFC9A8FF), fontWeight = FontWeight.Bold)
                                Text("• «Алиса, поставь лайк этой песне» / «лайкни песню» — отметит текущий трек; нужно один раз включить службу ALICE BUDS в специальных возможностях\n• «Алиса, включи Яндекс Музыку»\n• «Алиса, включи мою музыку»\n• «Алиса, включи плейлист» / «давай музыку» / «хочу послушать музыку»\n• «поставь на паузу» / «останови музыку» / «возобнови»\n• «следующий трек» / «переключи песню» / «верни предыдущую»\n• «сделай погромче» / «прибавь звук» / «убавь громкость»\n• «выключи звук» / «верни звук»", color = Color.White, lineHeight = 22.sp)
                                Spacer(Modifier.height(14.dp))
                                Text("📱 ПРИЛОЖЕНИЯ", color = Color(0xFFC9A8FF), fontWeight = FontWeight.Bold)
                                Text("• «Алиса, открой Telegram»\n• «Алиса, открой YouTube»\n• «Алиса, открой Chrome»\n• «Алиса, открой настройки»\n• «Алиса, открой камеру»\n• «Алиса, открой Nothing X»\n• «Алиса, зайди в TikTok» / «открой Instagram» / «запусти Spotify»\n• «Алиса, открой карты» / «почту» / «калькулятор» / «галерею» / «файлы» / «контакты»", color = Color.White, lineHeight = 22.sp)
                                Spacer(Modifier.height(14.dp))
                                Text("⏰ ВРЕМЯ И ТАЙМЕРЫ", color = Color(0xFFC9A8FF), fontWeight = FontWeight.Bold)
                                Text("• «Алиса, который час?»\n• «Алиса, поставь таймер на 10 минут»\n• «Алиса, сколько зарядки?» / «сколько процентов телефона?» / «текущая дата»", color = Color.White, lineHeight = 22.sp)
                                Spacer(Modifier.height(14.dp))
                                Text("📞 ЗВОНКИ И СООБЩЕНИЯ", color = Color(0xFFC9A8FF), fontWeight = FontWeight.Bold)
                                Text("• «Алиса, позвони маме» / «позвони [имя контакта]» — вызовет сохранённый контакт без подтверждения\\n• «Алиса, напиши смс +7… текст сообщения» — откроет черновик SMS; отправку нужно подтвердить самому", color = Color.White, lineHeight = 22.sp)
                                Spacer(Modifier.height(14.dp))
                                Text("🧭 НАВИГАЦИЯ И ИНТЕРНЕТ", color = Color(0xFFC9A8FF), fontWeight = FontWeight.Bold)
                                Text("• «Алиса, построй маршрут до…»\\n• «Алиса, погода в…» — ответит голосом\\n• «Алиса, что такое…» / «почему…» / «расскажи про…» — найдёт краткий ответ и прочитает его", color = Color.White, lineHeight = 22.sp)
                                Spacer(Modifier.height(14.dp))
                                Text("💬 ОТВЕТЫ И ИНФОРМАЦИЯ", color = Color(0xFFC9A8FF), fontWeight = FontWeight.Bold)
                                Text("• «Алиса, расскажи интересный факт»\n• «Алиса, расскажи шутку»\n• «Алиса, привет»\n• «Алиса, какая сегодня дата?»", color = Color.White, lineHeight = 22.sp)
                                Spacer(Modifier.height(14.dp))
                                Text("🎧 НАУШНИКИ", color = Color(0xFFC9A8FF), fontWeight = FontWeight.Bold)
                                Text("• «Алиса, открой Nothing X»\n• «Алиса, включи шумоподавление» — пока откроет Nothing X; прямое переключение зависит от поддержки приложения.", color = Color.White, lineHeight = 22.sp)
                                Spacer(Modifier.height(18.dp))
                                Text("Можно говорить разными фразами, не только дословно как в примерах. Вопросы и свободный разговор обрабатывает локальная ИИ-модель. Для действий вроде запуска приложений, звонков и управления музыкой пока поддерживаются распознаваемые типы команд; неизвестное действие не будет выполнено наугад.", color = Color(0xFF91869F), fontSize = 12.sp)
                                Spacer(Modifier.height(12.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    private fun startAssistant() {
        ContextCompat.startForegroundService(this, Intent(this, WakeWordService::class.java).setAction(WakeWordService.ACTION_START))
    }
}
