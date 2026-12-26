package ru.alicebuds

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.app.role.RoleManager
import android.provider.Settings
import android.widget.Toast
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private val GlassWhite = Color(0xFF172229)
private val GlassBorder = Color(0xFF263840)
private val Violet = Color(0xFF55D6C2)

@Composable
private fun SettingsItem(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(17.dp),
        color = Color(0xFF152229),
        border = BorderStroke(1.dp, Color(0xFF263840))
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFF1D3937), modifier = Modifier.size(40.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = Color(0xFF75DCCB), modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(subtitle, color = Color(0xFF91A2A8), fontSize = 11.sp)
            }
            Text("›", color = Color(0xFF82949A), fontSize = 22.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : ComponentActivity() {
    private var assistantEnabled by mutableStateOf(false)
    private var localAiReady by mutableStateOf(false)
    private var updateDownloading by mutableStateOf(false)
    private var updateProgress by mutableStateOf(0f)

    override fun onResume() {
        super.onResume()
        localAiReady = LocalAiBridge.isModelReady(this)
    }
    private val assistantRoleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val roleManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) getSystemService(RoleManager::class.java) else null
        val selected = roleManager?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true
        Toast.makeText(
            this,
            if (selected) "ALICE BUDS назначена помощником Android" else "Помощник Android не изменён",
            Toast.LENGTH_LONG
        ).show()
    }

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
        handleAssistantLaunch(intent)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Violet, background = Color(0xFF0B1115), surface = Color(0xFF151F25))) {
                var selectedTab by remember { mutableStateOf("Главная") }
                var featurePage by remember { mutableStateOf<String?>(null) }
                var modelDownloadActive by remember { mutableStateOf(false) }
                var modelDownloaded by remember { mutableLongStateOf(0L) }
                var modelTotal by remember { mutableLongStateOf(0L) }
                var update by remember { mutableStateOf<UpdateInfo?>(null) }
                LaunchedEffect(Unit) { update = UpdateChecker.check(this@MainActivity) }
                LaunchedEffect(Unit) {
                    while (true) {
                        localAiReady = LocalAiBridge.isModelReady(this@MainActivity)
                        val progress = getSharedPreferences(ModelDownloadService.PROGRESS_PREFS, MODE_PRIVATE)
                        modelDownloadActive = progress.getBoolean("active", false)
                        modelDownloaded = progress.getLong("downloaded", java.io.File(filesDir, "qwen2.5-1.5b-instruct-q4_k_m.gguf.part").length())
                        modelTotal = progress.getLong("total", 0L)
                        delay(1000)
                    }
                }

                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(Color(0xFF0D171B), Color(0xFF0B1115)))
                    )
                ) {

                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 24.dp, end = 20.dp, top = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("ALICE BUDS", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                            Text("Твой умный помощник", color = Color(0xFFCFC3E8), fontSize = 12.sp)
                            Text("в наушниках ♡", color = Color(0xFFCFC3E8), fontSize = 11.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        Surface(modifier = Modifier.size(46.dp).clickable { selectedTab = "Ещё"; featurePage = "Настройки" }, shape = CircleShape, color = GlassWhite, border = BorderStroke(1.dp, GlassBorder)) {
    Box(contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Settings, contentDescription = "Настройки", tint = Color.White, modifier = Modifier.size(22.dp))
    }
}
                    }

                    Column(
                        Modifier.fillMaxWidth().align(Alignment.Center).padding(horizontal = 22.dp).padding(bottom = 104.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = RoundedCornerShape(30.dp),
                            color = Color(0xFF142329),
                            border = BorderStroke(1.dp, Color(0xFF29434A)),
                            shadowElevation = 12.dp
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Surface(shape = RoundedCornerShape(50.dp), color = Color(0xFF1D3937)) {
                                    Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Box(Modifier.size(7.dp).clip(CircleShape).background(if (assistantEnabled) Color(0xFF55D6C2) else Color(0xFF84949A)))
                                        Text(if (assistantEnabled) "ПОМОЩНИК АКТИВЕН" else "ГОТОВА К РАБОТЕ", color = Color(0xFF9DE9DC), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                                    }
                                }
                                Text("ALICE", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                                Text("Твой голосовой помощник", color = Color(0xFFB7C7CC), fontSize = 14.sp)
                                Spacer(Modifier.height(4.dp))
                                Surface(
                                    modifier = Modifier.size(112.dp).clickable { toggleAssistant() },
                                    shape = CircleShape,
                                    color = Color(0xFF55D6C2),
                                    border = BorderStroke(7.dp, Color(0xFF28534F)),
                                    shadowElevation = 8.dp
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(if (assistantEnabled) Icons.Rounded.MicOff else Icons.Rounded.Mic, contentDescription = "Включить или выключить Алису", tint = Color(0xFF08211F), modifier = Modifier.size(42.dp))
                                    }
                                }
                                Text(if (assistantEnabled) "Скажи «Алиса» — я слушаю" else "Нажми, чтобы начать разговор", color = Color(0xFFD4E0E2), fontSize = 13.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    listOf(9.dp, 16.dp, 24.dp, 16.dp, 9.dp).forEach { bar ->
                                        Box(Modifier.width(4.dp).height(bar).clip(CircleShape).background(if (assistantEnabled) Color(0xFF55D6C2) else Color(0xFF9B83C9)))
                                    }
                                }
                            }
                        }
                        if (update != null) {
                            Spacer(Modifier.height(12.dp))
                            Surface(shape = RoundedCornerShape(16.dp), color = Color(0xFF172229), border = BorderStroke(1.dp, GlassBorder)) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    TextButton(
                                        enabled = !updateDownloading,
                                        onClick = {
                                            val available = update ?: return@TextButton
                                            if (!UpdateChecker.canInstallPackages(this@MainActivity)) {
                                                UpdateChecker.openInstallPermissionSettings(this@MainActivity)
                                                Toast.makeText(this@MainActivity, "Разреши установку неизвестных приложений для ALICE BUDS, затем нажми «Обновить» ещё раз", Toast.LENGTH_LONG).show()
                                            } else {
                                                updateDownloading = true
                                                updateProgress = 0f
                                                CoroutineScope(Dispatchers.Main).launch {
                                                    try {
                                                        val apk = UpdateChecker.download(this@MainActivity, available) { downloaded, total ->
                                                            if (total > 0L) updateProgress = downloaded.toFloat() / total.toFloat()
                                                        }
                                                        UpdateChecker.install(this@MainActivity, apk)
                                                    } catch (error: Exception) {
                                                        Toast.makeText(this@MainActivity, "Ошибка обновления: ${error.message ?: "не удалось скачать APK"}", Toast.LENGTH_LONG).show()
                                                    } finally {
                                                        updateDownloading = false
                                                    }
                                                }
                                            }
                                        }
                                    ) {
                                        Text(if (updateDownloading) "Скачиваю обновление… ${(updateProgress * 100).toInt()}%" else "Доступно обновление ${update?.version}", color = Color(0xFF9DE9DC), fontSize = 12.sp)
                                    }
                                    if (updateDownloading) LinearProgressIndicator(progress = updateProgress, modifier = Modifier.fillMaxWidth(0.7f))
                                }
                            }
                        }
                    }

                    if (selectedTab != "Главная") {
                        Surface(
                            modifier = Modifier.fillMaxSize().padding(bottom = 80.dp),
                            shape = RoundedCornerShape(0.dp),
                            color = Color(0xFF10191E),
                            border = BorderStroke(0.dp, Color.Transparent)
                        ) {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 22.dp, vertical = 22.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (featurePage != null) {
                            AliceFeaturePage(title = featurePage!!, context = this@MainActivity, onBack = { featurePage = null })
                        } else {
                        Text(selectedTab, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                                when (selectedTab) {
                                    "Игры" -> {
                                        var cells by remember { mutableStateOf(List(9) { "" }) }
                                        var xTurn by remember { mutableStateOf(true) }
                                        val lines = listOf(listOf(0,1,2), listOf(3,4,5), listOf(6,7,8), listOf(0,3,6), listOf(1,4,7), listOf(2,5,8), listOf(0,4,8), listOf(2,4,6))
                                        val winner = lines.firstNotNullOfOrNull { line -> cells[line[0]].takeIf { it.isNotEmpty() && it == cells[line[1]] && it == cells[line[2]] } }
                                        Text("Мини-игры", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                                        Text(winner?.let { "Победил $it" } ?: if (cells.all { it.isNotEmpty() }) "Ничья" else "Ход: ${if (xTurn) "X" else "O"}", color = Color(0xFFCFC3E8), fontSize = 14.sp)
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            (0..2).forEach { row ->
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    (0..2).forEach { col ->
                                                        val index = row * 3 + col
                                                        Surface(modifier = Modifier.weight(1f).aspectRatio(1f).clickable(enabled = cells[index].isEmpty() && winner == null && cells.any { it.isEmpty() }) { cells = cells.toMutableList().also { it[index] = if (xTurn) "X" else "O" }; xTurn = !xTurn }, shape = RoundedCornerShape(16.dp), color = Color(0xFF30204F), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))) {
                                                            Box(contentAlignment = Alignment.Center) { Text(cells[index], color = Color(0xFFE0B5FF), fontSize = 32.sp, fontWeight = FontWeight.Bold) }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        TextButton(onClick = { cells = List(9) { "" }; xTurn = true }) { Text("Новая игра", color = Color(0xFFD8B6FF)) }
                                    }
                                    "Ещё" -> {
                                        Text("Настройки", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                                        Text("Управляй тем, как работает ALICE", color = Color(0xFF9EADB3), fontSize = 13.sp)
                                        if (!localAiReady) {
                                            Surface(shape = RoundedCornerShape(22.dp), color = Color(0xFF17272D), border = BorderStroke(1.dp, Color(0xFF31504F))) {
                                                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Icon(Icons.Rounded.Headphones, contentDescription = null, tint = Color(0xFF55D6C2), modifier = Modifier.size(22.dp))
                                                        Spacer(Modifier.width(9.dp))
                                                        Column(Modifier.weight(1f)) {
                                                            Text("Локальный интеллект", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                                            Text(if (modelDownloadActive) "Загрузка модели" else "Модель ещё не установлена", color = Color(0xFF9EADB3), fontSize = 12.sp)
                                                        }
                                                        Text(if (modelDownloadActive) "…" else "НЕ ГОТОВ", color = Color(0xFFE5C48B), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                    if (modelDownloadActive) {
                                                        val progress = if (modelTotal > 0L) (modelDownloaded.toFloat() / modelTotal.toFloat()).coerceIn(0f, 1f) else 0f
                                                        Text("${modelDownloaded / 1_000_000L} / ${if (modelTotal > 0L) modelTotal / 1_000_000L else 0} МБ", color = Color(0xFFB9C8CC), fontSize = 12.sp)
                                                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = Violet)
                                                    } else {
                                                        Text("Скачивается один раз и остаётся на телефоне.", color = Color(0xFFB9C8CC), fontSize = 12.sp)
                                                        Button(onClick = {
                                                            ContextCompat.startForegroundService(this@MainActivity, Intent(this@MainActivity, ModelDownloadService::class.java).setAction(ModelDownloadService.ACTION_START))
                                                        }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF55D6C2), contentColor = Color(0xFF09211F))) {
                                                            Text(if (modelDownloaded > 0L) "Продолжить загрузку" else "Скачать модель")
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        Text("ПЕРСОНАЛИЗАЦИЯ", color = Color(0xFF71848B), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            SettingsItem("Профиль голоса", "Настройка голосового профиля", Icons.Rounded.Headphones) { featurePage = "Профиль голоса" }
                                            SettingsItem("Память", "Сохранённые факты и события", Icons.Rounded.AccessTime) { featurePage = "Память" }
                                            SettingsItem("Напоминания", "Твои задачи и уведомления", Icons.Rounded.AccessTime) { featurePage = "Напоминания" }
                                            SettingsItem("Режимы поведения", "Работа, отдых, ночь и другие", Icons.Rounded.GridView) { featurePage = "Режимы поведения" }
                                        }
                                        Text("СИСТЕМА", color = Color(0xFF71848B), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            SettingsItem("Диагностика", "Проверка разрешений и служб", Icons.Rounded.Settings) { featurePage = "Диагностика" }
                                            SettingsItem("Настройки", "Уведомления и доступы Android", Icons.Rounded.Settings) { featurePage = "Настройки" }
                                        }
                                        Surface(Modifier.fillMaxWidth().clickable { requestAssistantRole() }, shape = RoundedCornerShape(17.dp), color = Color(0xFF17272D), border = BorderStroke(1.dp, Color(0xFF29434A))) {
                                            Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Rounded.Mic, contentDescription = null, tint = Color(0xFF55D6C2), modifier = Modifier.size(21.dp))
                                                Spacer(Modifier.width(12.dp))
                                                Text("Назначить помощником Android", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                                Text("›", color = Color(0xFF9EADB3), fontSize = 22.sp)
                                            }
                                        }
                                    }
                                    }
                                }
                        }
                            }
                        }
                    }

                    NavigationBar(
                        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
                        containerColor = Color(0xFF0D171B),
                        contentColor = Color.White
                    ) {
                        listOf(
                            Triple("Главная", Icons.Rounded.Home, "Главная"),
                            Triple("Ещё", Icons.Rounded.GridView, "Ещё")
                        ).forEach { (label, icon, key) ->
                            NavigationBarItem(
                                selected = selectedTab == key,
                                onClick = { selectedTab = key },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label, fontSize = 11.sp) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Color(0xFF55D6C2),
                                    selectedTextColor = Color(0xFFD9B8FF),
                                    indicatorColor = Color(0xFF1E3938),
                                    unselectedIconColor = Color(0xFF82949A),
                                    unselectedTextColor = Color(0xFF9B8BB7)
                                )
                            )
                        }
                    }


                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAssistantLaunch(intent)
    }

    private fun handleAssistantLaunch(source: Intent?) {
        if (source?.getBooleanExtra(EXTRA_ASSISTANT_LAUNCH, false) != true) return
        source.removeExtra(EXTRA_ASSISTANT_LAUNCH)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startAssistant()
            assistantEnabled = true
        } else {
            pendingStart = true
            val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
            permissionLauncher.launch(permissions.toTypedArray())
        }
    }

    private fun requestAssistantRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val roleManager = getSystemService(RoleManager::class.java)
                if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                    if (roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                        Toast.makeText(this, "ALICE BUDS уже выбрана помощником Android", Toast.LENGTH_LONG).show()
                    } else {
                        assistantRoleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT))
                    }
                    return
                }
            } catch (_: Exception) {
                // Some OEM builds do not expose the assistant role picker correctly.
            }
        }
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            Toast.makeText(this, "В настройках выбери «Цифровой помощник» и ALICE BUDS", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: Exception) {}
            Toast.makeText(this, "Открой настройки приложений по умолчанию и выбери ALICE BUDS помощником", Toast.LENGTH_LONG).show()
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
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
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

    companion object {
        const val EXTRA_ASSISTANT_LAUNCH = "ru.alicebuds.EXTRA_ASSISTANT_LAUNCH"
    }
}
