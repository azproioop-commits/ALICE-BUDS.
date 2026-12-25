package ru.alicebuds

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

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
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF24143A), Color(0xFF090711), Color(0xFF07060C))))) {
                    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Column(Modifier.fillMaxWidth()) {
                            Text("ALICE BUDS", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                            Text("VOICE ASSISTANT", color = Color(0xFFB8A9CE), fontSize = 10.sp, letterSpacing = 2.sp)
                        }
                        Spacer(Modifier.height(36.dp))
                        Box(Modifier.size(170.dp).background(Color(0xFF211431), CircleShape), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(132.dp).background(Color(0xFF58348A), CircleShape), contentAlignment = Alignment.Center) {
                                Icon(if (assistantEnabled) Icons.Rounded.Mic else Icons.Rounded.MicOff, contentDescription = null, tint = Color.White, modifier = Modifier.size(60.dp))
                            }
                        }
                        Spacer(Modifier.height(26.dp))
                        Text(if (assistantEnabled) "Я слушаю" else "Голосовой помощник", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Text(if (assistantEnabled) "Скажи «Алиса» и команду. Короткие команды музыки работают и без слова активации." else "Включи помощника. Он будет ждать слово «Алиса» в фоне.", color = Color(0xFFB8A9CE), fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 21.sp)
                        Spacer(Modifier.height(28.dp))
                        Button(onClick = {
                            if (assistantEnabled) {
                                stopService(Intent(this@MainActivity, WakeWordService::class.java))
                                assistantEnabled = false
                            } else {
                                pendingStart = true
                                val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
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
                        Surface(color = Color(0xFF211A2D), shape = RoundedCornerShape(16.dp)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                Text("Примеры команд", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Spacer(Modifier.height(8.dp))
                                Text("«Алиса, включи Скалли Милано — Бубубу»\n«Алиса, найди песню…» · «Алиса, открой Telegram»\nБез «Алиса»: пауза, продолжи, дальше, назад, громче, тише", color = Color(0xFFB8A9CE), fontSize = 12.sp, lineHeight = 19.sp)
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("Каждый час помощник голосом сообщает время, пока он включён. Поиск песен открывает результаты в Яндекс Музыке. Первый запуск скачает модель (~45 МБ). Для работы нужны микрофон и постоянное уведомление. Голос зависит от установленного русского TTS-движка Android.", color = Color(0xFF82778F), fontSize = 11.sp, textAlign = TextAlign.Center, lineHeight = 16.sp)
                        Spacer(Modifier.height(16.dp))
                        Text("ALICE BUDS · 0.5.0", color = Color(0xFF716980), fontSize = 10.sp, letterSpacing = 1.8.sp)
                    }
                }
            }
        }
    }

    private fun startAssistant() {
        ContextCompat.startForegroundService(this, Intent(this, WakeWordService::class.java).setAction(WakeWordService.ACTION_START))
    }
}
