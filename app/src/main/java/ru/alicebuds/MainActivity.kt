package ru.alicebuds

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.app.role.RoleManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AliceBudsScreen(::launchAssistant, ::openAssistantSettings) }
    }
    private fun launchAssistant() {
        try {
            startActivity(Intent(Intent.ACTION_ASSIST).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Голосовой помощник не настроен. Выбери Алису в настройках.", Toast.LENGTH_LONG).show()
            openAssistantSettings()
        } catch (_: SecurityException) {
            Toast.makeText(this, "Не удалось запустить помощника. Проверь настройки Android.", Toast.LENGTH_LONG).show()
        }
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
}

@Composable
private fun AliceBudsScreen(onLaunch: () -> Unit, onSettings: () -> Unit) {
    val purple = Color(0xFF9B7BFF)
    MaterialTheme(colorScheme = darkColorScheme(primary = purple, background = Color(0xFF090912), surface = Color(0xFF171624))) {
        Column(
            modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF211637), Color(0xFF090912), Color(0xFF08080D)))).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(34.dp))
            Text("ALICE BUDS", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
            Text("ТВОЙ ГОЛОСОВОЙ ПОМОЩНИК", color = Color(0xFFAAA5BA), fontSize = 10.sp, letterSpacing = 2.sp)
            Spacer(Modifier.height(54.dp))
            Box(Modifier.size(190.dp).background(Brush.radialGradient(listOf(Color(0xFF7652C9), Color(0xFF34214F), Color(0xFF171322))), CircleShape), contentAlignment = Alignment.Center) {
                Text("А", color = Color.White, fontSize = 92.sp, fontWeight = FontWeight.Light)
            }
            Spacer(Modifier.height(34.dp))
            Text("Алиса готова", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
            Text("Запусти официального помощника Яндекса", color = Color(0xFFAAA5BA), fontSize = 13.sp)
            Spacer(Modifier.height(28.dp))
            Button(onClick = onLaunch, modifier = Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(containerColor = purple)) {
                Text("Вызвать Алису", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onSettings, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                Text("Выбрать Алису помощником")
            }
            Spacer(Modifier.weight(1f))
            Surface(color = Color(0x55211F30), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Как пользоваться с CMF Buds Pro 2", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text("Назначь Voice Assistant на жест в Nothing X. Затем используй назначенный жест наушника, чтобы вызвать выбранного помощника.", color = Color(0xFFBDB8CB), fontSize = 12.sp, lineHeight = 18.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("v0.1.0 • ALPHA", color = Color(0xFF716B80), fontSize = 10.sp, letterSpacing = 2.sp)
        }
    }
}
