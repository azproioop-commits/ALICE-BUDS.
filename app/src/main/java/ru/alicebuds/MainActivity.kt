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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

@Composable
private fun AssistantOrb(isActive: Boolean, onClick: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "assistant-orb")
    val pulse by transition.animateFloat(
        initialValue = 0.96f,
        targetValue = if (isActive) 1.10f else 1.025f,
        animationSpec = infiniteRepeatable(tween(if (isActive) 900 else 1900), RepeatMode.Reverse),
        label = "orb-pulse"
    )
    val glow by transition.animateFloat(
        initialValue = 0.16f,
        targetValue = if (isActive) 0.48f else 0.24f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "orb-glow"
    )
    Box(Modifier.size(208.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(196.dp).scale(pulse).background(Color(0xFF9D7BFF).copy(alpha = glow), CircleShape))
        Box(
            Modifier.size(166.dp).background(
                Brush.linearGradient(listOf(Color(0xFFB99BFF), Color(0xFF7654D8), Color(0xFF42308D))),
                CircleShape
            ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier.size(142.dp).background(
                    Brush.linearGradient(listOf(Color(0xFF5E48B2), Color(0xFF30246C))),
                    CircleShape
                ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isActive) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(54.dp)
                )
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
        if (micGranted && pendingStart) {
            startAssistant()
            assistantEnabled = true
        }
        pendingStart = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFB59AFF), background = Color(0xFF090812), surface = Color(0xFF211A35))) {
                var showCommands by remember { mutableStateOf(false) }
                var update by remember { mutableStateOf<UpdateInfo?>(null) }
                LaunchedEffect(Unit) { update = UpdateChecker.check(this@MainActivity) }
                LaunchedEffect(Unit) {
                    try {
                        LocalAiBridge.prepareBundledModel(this@MainActivity)
                    } catch (_: Exception) {
                        // Model preparation can be retried on the next launch.
                    }
                }

                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(Color(0xFF30204E), Color(0xFF171329), Color(0xFF090812)))
                    )
                ) {
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 22.dp, end = 18.dp, top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Алиса", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Surface(
                            modifier = Modifier.size(38.dp).clickable { showCommands = true },
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.10f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("!", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Column(
                        Modifier.fillMaxSize().padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        AssistantOrb(isActive = assistantEnabled) { toggleAssistant() }
                        Spacer(Modifier.height(25.dp))
                        Text(
                            if (assistantEnabled) "Я слушаю" else "Алиса",
                            color = Color.White,
                            fontSize = 25.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (assistantEnabled) "Скажи «Алиса»" else "Нажми, чтобы начать",
                            color = Color(0xFFC9BCEB),
                            fontSize = 14.sp
                        )
                        if (update != null) {
                            Spacer(Modifier.height(22.dp))
                            TextButton(
                                onClick = { update?.downloadUrl?.let { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) } }
                            ) {
                                Text("Доступно обновление · ${update?.version}", color = Color(0xFFD8C9FF), fontSize = 12.sp)
                            }
                        }
                    }

                    if (showCommands) {
                        ModalBottomSheet(
                            onDismissRequest = { showCommands = false },
                            containerColor = Color(0xFF171329),
                            contentColor = Color.White
                        ) {
                            Column(
                                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                                    .padding(start = 22.dp, end = 22.dp, bottom = 30.dp)
                            ) {
                                Text("Команды", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(16.dp))
                                CommandSection("🎵 МУЗЫКА",
                                    "«Алиса, включи Яндекс Музыку»\n«Включи плейлист» / «давай музыку»\n«Поставь на паузу» / «продолжи»\n«Следующий трек» / «предыдущий трек»\n«Громче» / «тише» / «выключи звук»\n«Лайкни песню»")
                                CommandSection("📱 ПРИЛОЖЕНИЯ",
                                    "«Открой Telegram» / «YouTube» / «Chrome»\n«Открой настройки» / «камеру»\n«Открой Nothing X» / «TikTok» / «Instagram»\n«Открой карты» / «почту» / «калькулятор»")
                                CommandSection("⏰ ВРЕМЯ И ТЕЛЕФОН",
                                    "«Который час?» / «какая дата?»\n«Поставь таймер на 10 минут»\n«Сколько зарядки?»")
                                CommandSection("📞 ЗВОНКИ И СООБЩЕНИЯ",
                                    "«Позвони [имя контакта]»\n«Напиши СМС [номер] [текст]» — откроет черновик")
                                CommandSection("🧭 ИНФОРМАЦИЯ",
                                    "«Какая погода в…?»\n«Построй маршрут до…»\n«Что такое…?» / «почему…?»\n«Расскажи интересный факт» / «расскажи шутку»")
                                Text(
                                    "Для активации скажи «Алиса». Некоторые действия требуют интернета или разрешений Android.",
                                    color = Color(0xFF9F95B8),
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                )
                                Spacer(Modifier.height(14.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    private fun toggleAssistant() {
        if (assistantEnabled) {
            stopService(Intent(this, WakeWordService::class.java))
            assistantEnabled = false
            return
        }
        pendingStart = true
        val permissions = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE
        )
        if (Build.VERSION.SDK_INT >= 31) permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            startAssistant()
            assistantEnabled = true
            pendingStart = false
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun startAssistant() {
        ContextCompat.startForegroundService(
            this,
            Intent(this, WakeWordService::class.java).setAction(WakeWordService.ACTION_START)
        )
    }
}

@Composable
private fun ColumnScope.CommandSection(title: String, commands: String) {
    Text(title, color = Color(0xFFC8B2FF), fontWeight = FontWeight.Bold, fontSize = 13.sp)
    Spacer(Modifier.height(6.dp))
    Text(commands, color = Color.White, lineHeight = 22.sp, fontSize = 14.sp)
    Spacer(Modifier.height(16.dp))
}
