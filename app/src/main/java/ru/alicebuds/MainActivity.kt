package ru.alicebuds

import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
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

private val Night = Color(0xFF090711)
private val Violet = Color(0xFF9B72FF)
private val Muted = Color(0xFFAAA3BB)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AliceBudsApp(
                onAlice = { launchAlice() },
                onAssistantSettings = { openAssistantSettings() },
                onBluetooth = { openBluetoothSettings() },
                onAppSettings = { openYandexAppSettings() }
            )
        }
    }

    private fun launchAlice() {
        val packages = listOf("com.yandex.searchapp", "ru.yandex.searchplugin")
        for (pkg in packages) {
            try {
                val voice = Intent("android.intent.action.VOICE_COMMAND").setPackage(pkg)
                if (voice.resolveActivity(packageManager) != null) {
                    startActivity(voice)
                    return
                }
            } catch (_: Exception) { }
        }
        for (pkg in packages) {
            try {
                val launch = packageManager.getLaunchIntentForPackage(pkg)
                if (launch != null) {
                    startActivity(launch)
                    Toast.makeText(this, "Яндекс открыт. Если Алиса не запустилась, нажми микрофон в приложении.", Toast.LENGTH_LONG).show()
                    return
                }
            } catch (_: Exception) { }
        }
        try {
            startActivity(Intent(Intent.ACTION_ASSIST))
            return
        } catch (_: Exception) { }
        Toast.makeText(this, "Приложение Яндекс не найдено. Установи «Яндекс — с Алисой AI».", Toast.LENGTH_LONG).show()
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.yandex.searchapp")))
        } catch (_: Exception) { }
    }

    private fun openAssistantSettings() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val manager = getSystemService(RoleManager::class.java)
                if (manager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                    startActivity(manager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT))
                    return
                }
            }
            startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
        } catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun openBluetoothSettings() {
        try { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun openYandexAppSettings() {
        val pkg = listOf("com.yandex.searchapp", "ru.yandex.searchplugin")
            .firstOrNull { packageManager.getLaunchIntentForPackage(it) != null }
        if (pkg != null) {
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) }
            catch (_: Exception) { }
        } else openAssistantSettings()
    }
}

@Composable
private fun AliceBudsApp(
    onAlice: () -> Unit,
    onAssistantSettings: () -> Unit,
    onBluetooth: () -> Unit,
    onAppSettings: () -> Unit
) {
    var showInfo by remember { mutableStateOf(false) }
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.96f, targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "orbPulse"
    )
    MaterialTheme(colorScheme = darkColorScheme(primary = Violet, background = Night, surface = Color(0xFF171321))) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF211332), Night, Color(0xFF07060C))))) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(24.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("ALICE BUDS", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.4.sp)
                        Text("VOICE COMPANION", color = Muted, fontSize = 9.sp, letterSpacing = 2.8.sp)
                    }
                    IconButton(onClick = onAppSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Настройки", tint = Muted)
                    }
                }
                Spacer(Modifier.height(32.dp))
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(220.dp)) {
                    Box(Modifier.size(208.dp).scale(pulse).border(1.dp, Violet.copy(alpha = 0.35f), CircleShape))
                    Box(
                        Modifier.size(176.dp)
                            .background(Brush.radialGradient(listOf(Color(0xFF8654DB), Color(0xFF35204F), Color(0xFF171020))), CircleShape)
                            .border(1.dp, Color(0xFFB99BFF).copy(alpha = .35f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = null, tint = Color.White, modifier = Modifier.size(70.dp))
                    }
                    Box(
                        Modifier.align(Alignment.BottomCenter).size(46.dp)
                            .background(Color(0xFF21152F), CircleShape)
                            .border(1.dp, Violet.copy(alpha = .65f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Headphones, contentDescription = null, tint = Color(0xFFD8C5FF), modifier = Modifier.size(23.dp))
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text("Алиса рядом", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(7.dp))
                Text("Быстрый запуск Яндекс Алисы через твои наушники", color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 21.sp)
                Spacer(Modifier.height(26.dp))
                Button(
                    onClick = onAlice,
                    modifier = Modifier.fillMaxWidth().height(62.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Violet)
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(10.dp))
                    Text("Вызвать Алису", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onAssistantSettings,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = .18f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                ) { Text("Выбрать помощника Android", fontSize = 14.sp) }
                Spacer(Modifier.height(22.dp))
                Row(
                    Modifier.fillMaxWidth().background(Color.White.copy(alpha = .055f), RoundedCornerShape(18.dp)).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Bluetooth, contentDescription = null, tint = Color(0xFFBFA6FF), modifier = Modifier.size(27.dp))
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Text("CMF Buds Pro 2", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("Настрой жест голосового помощника", color = Muted, fontSize = 11.sp)
                    }
                    TextButton(onClick = onBluetooth) { Text("Открыть", color = Color(0xFFC8B0FF)) }
                }
                Spacer(Modifier.height(14.dp))
                Surface(color = Color(0xFF211A2D), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("Как это работает", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Spacer(Modifier.height(6.dp))
                        Text("Кнопка пробует вызвать голосовую команду Яндекса, затем открывает приложение Яндекс. Если оно не установлено, будет предложена установка.", color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
                        TextButton(onClick = { showInfo = !showInfo }, contentPadding = PaddingValues(0.dp)) {
                            Text(if (showInfo) "Скрыть ограничение" else "Важное ограничение", color = Color(0xFFC8B0FF), fontSize = 12.sp)
                        }
                        if (showInfo) {
                            Text("ALICE BUDS не заменяет фирменное пробуждение Яндекса. Постоянное распознавание слова «Алиса» при выключенном экране зависит от поддержки Яндекса и Android и этим приложением не гарантируется.", color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
                        }
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text("ALICE BUDS  •  0.2.0", color = Color(0xFF716980), fontSize = 10.sp, letterSpacing = 1.8.sp)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}