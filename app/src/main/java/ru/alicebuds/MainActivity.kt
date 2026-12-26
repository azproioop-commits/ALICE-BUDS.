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

private val GlassWhite = Color.White.copy(alpha = 0.13f)
private val GlassBorder = Color.White.copy(alpha = 0.27f)
private val Violet = Color(0xFFB99BFF)

@Composable
private fun AssistantOrb(isActive: Boolean, onClick: () -> Unit) {
    Canvas(Modifier.size(270.dp).clickable(onClick = onClick)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = size.minDimension * 0.335f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFB36BFF).copy(alpha = 0.42f), Color(0xFF783BFF).copy(alpha = 0.12f), Color.Transparent),
                center = Offset(cx, cy),
                radius = radius * 1.85f
            ),
            radius = radius * 1.85f,
            center = Offset(cx, cy)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFFFE9FF), Color(0xFFC9A1FF), Color(0xFF8A48FF), Color(0xFF4820B9)),
                center = Offset(cx - radius * 0.43f, cy - radius * 0.55f),
                radius = radius * 1.78f
            ),
            radius = radius,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = Color(0xFFE9D7FF).copy(alpha = 0.82f),
            radius = radius,
            center = Offset(cx, cy),
            style = Stroke(width = 1.8.dp.toPx())
        )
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
            MaterialTheme(colorScheme = darkColorScheme(primary = Violet, background = Color(0xFF090713), surface = Color(0xFF211A35))) {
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
                        Brush.verticalGradient(listOf(Color(0xFF21154B), Color(0xFF11152E), Color(0xFF080A18)))
                    )
                ) {
                    Box(
                        Modifier.size(310.dp).align(Alignment.TopStart)
                            .background(Brush.radialGradient(listOf(Color(0xFF8A61FF).copy(alpha = 0.52f), Color.Transparent)), CircleShape)
                    )
                    Box(
                        Modifier.size(300.dp).align(Alignment.BottomEnd)
                            .background(Brush.radialGradient(listOf(Color(0xFF3D9DFF).copy(alpha = 0.34f), Color.Transparent)), CircleShape)
                    )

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
                        Modifier.fillMaxWidth().align(Alignment.Center).padding(horizontal = 22.dp).padding(bottom = 112.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("Твой умный помощник", color = Color(0xFFCFC3E8), fontSize = 14.sp)
                        Text("в наушниках ♡", color = Color(0xFFCFC3E8), fontSize = 12.sp)
                        Spacer(Modifier.height(5.dp))
                        AssistantOrb(isActive = assistantEnabled) { toggleAssistant() }
                        Spacer(Modifier.height(2.dp))
                        Surface(shape = RoundedCornerShape(24.dp), color = Color(0xFF39245F).copy(alpha = 0.94f), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))) {
                            Text(if (assistantEnabled) "Привет! Я слушаю тебя ♡" else "Привет! Чем займёмся?", Modifier.padding(horizontal = 23.dp, vertical = 12.dp), color = Color.White, fontSize = 14.sp)
                        }
                        Spacer(Modifier.height(9.dp))
                        Text(if (assistantEnabled) "Скажи «Алиса»" else "Нажми на микрофон, чтобы начать", color = Color(0xFFD4C8F1), fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        Surface(modifier = Modifier.size(62.dp).clickable { toggleAssistant() }, shape = CircleShape, color = Color(0xFF873BEB), border = BorderStroke(1.dp, Color(0xFFE0B5FF)), shadowElevation = 16.dp) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Mic, contentDescription = "Включить Алису", tint = Color.White, modifier = Modifier.size(29.dp))
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            listOf(8.dp, 15.dp, 25.dp, 15.dp, 8.dp).forEach { height ->
                                Box(
                                    Modifier.width(4.dp).height(height)
                                        .clip(CircleShape)
                                        .background(if (assistantEnabled) Color(0xFFE0B5FF) else Color(0xFF9854FF))
                                )
                            }
                        }
                        if (update != null) {
                            Spacer(Modifier.height(10.dp))
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
                                    Text(
                                        if (updateDownloading) "Скачиваю обновление… ${(updateProgress * 100).toInt()}%"
                                        else "Обновить до ${update?.version}",
                                        color = Color(0xFFD8C9FF),
                                        fontSize = 12.sp
                                    )
                                }
                                if (updateDownloading) {
                                    LinearProgressIndicator(progress = { updateProgress }, modifier = Modifier.fillMaxWidth(0.55f))
                                }
                            }
                        }

                    }

                    if (selectedTab != "Главная") {
                        Surface(
                            modifier = Modifier.fillMaxSize().padding(top = 86.dp, bottom = 92.dp, start = 16.dp, end = 16.dp),
                            shape = RoundedCornerShape(28.dp),
                            color = Color(0xFF100B25).copy(alpha = 0.96f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                        ) {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (featurePage != null) {
                            AliceFeaturePage(title = featurePage!!, context = this@MainActivity, onBack = { featurePage = null }, onCommand = { runQuickCommand(it) })
                        } else {
                        Text(selectedTab, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                                when (selectedTab) {
                                    "Музыка" -> {
                                        Text("Музыка", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                                        Text("Управление воспроизведением", color = Color(0xFFCFC3E8), fontSize = 13.sp)
                                        val musicActions = listOf(
                                            "Яндекс Музыка" to "включи яндекс музыку",
                                            "Пауза" to "пауза",
                                            "Следующий трек" to "дальше",
                                            "Предыдущий трек" to "назад",
                                            "Громче" to "громче",
                                            "Тише" to "тише"
                                        )
                                        musicActions.chunked(2).forEach { pair ->
                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                pair.forEach { (label, command) ->
                                                    Surface(modifier = Modifier.weight(1f).height(72.dp).clickable { runQuickCommand(command) }, shape = RoundedCornerShape(20.dp), color = Color(0xFF30204F), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.13f))) {
                                                        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color(0xFFD8B6FF), modifier = Modifier.size(21.dp))
                                                            Spacer(Modifier.height(5.dp))
                                                            Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                                        }
                                                    }
                                                }
                                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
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
                                        Text("Настройки помощника и функции ALICE BUDS", color = Color(0xFFCFC3E8), fontSize = 14.sp)
                                        listOf("Профиль голоса", "Память", "Напоминания", "Режимы поведения", "Диагностика", "Настройки").forEach { page ->
                                            Surface(modifier = Modifier.fillMaxWidth().clickable { featurePage = page }, shape = RoundedCornerShape(18.dp), color = Color(0xFF39245F), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))) {
                                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Text(page, modifier = Modifier.weight(1f), color = Color.White, fontSize = 15.sp); Text("›", color = Color(0xFFD8B6FF), fontSize = 24.sp) }
                                            }
                                        }
                                        listOf("Назначить помощником Android" to { requestAssistantRole() }).forEach { (label, action) ->
                                            Surface(
                                                modifier = Modifier.fillMaxWidth().clickable { action() },
                                                shape = RoundedCornerShape(18.dp),
                                                color = Color(0xFF39245F),
                                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
                                            ) {
                                                Text(label, modifier = Modifier.padding(16.dp), color = Color.White, fontSize = 15.sp)
                                            }
                                        }
                                        if (!localAiReady) {
                                            Surface(shape = RoundedCornerShape(20.dp), color = Color(0xFF21183B), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.13f))) {
                                                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                                    Text("ЛОКАЛЬНЫЙ ИИ", color = Color.White, fontWeight = FontWeight.Bold)
                                                    if (modelDownloadActive) {
                                                        val progress = if (modelTotal > 0L) (modelDownloaded.toFloat() / modelTotal.toFloat()).coerceIn(0f, 1f) else 0f
                                                        Text("Скачано ${modelDownloaded / 1_000_000L} из ${if (modelTotal > 0L) modelTotal / 1_000_000L else 0} МБ", color = Color(0xFFD7C9F0))
                                                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = Violet)
                                                    } else {
                                                        Text("Модель скачивается один раз и остаётся на телефоне.", color = Color(0xFFCFC3E8), fontSize = 13.sp)
                                                        Button(onClick = {
                                                            ContextCompat.startForegroundService(this@MainActivity, Intent(this@MainActivity, ModelDownloadService::class.java).setAction(ModelDownloadService.ACTION_START))
                                                        }, modifier = Modifier.fillMaxWidth()) { Text(if (modelDownloaded > 0L) "Продолжить загрузку" else "Скачать локальный ИИ") }
                                                    }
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
                        containerColor = Color(0xFF0D091C).copy(alpha = 0.96f),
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
                                    selectedIconColor = Color(0xFFD9B8FF),
                                    selectedTextColor = Color(0xFFD9B8FF),
                                    indicatorColor = Color(0xFF43256E),
                                    unselectedIconColor = Color(0xFF9B8BB7),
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

    private fun runQuickCommand(command: String) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Сначала разреши доступ к микрофону и запусти Алису", Toast.LENGTH_LONG).show()
            toggleAssistant()
            return
        }
        startAssistant()
        ContextCompat.startForegroundService(
            this,
            Intent(this, WakeWordService::class.java)
                .setAction(WakeWordService.ACTION_QUICK_COMMAND)
                .putExtra(WakeWordService.EXTRA_COMMAND, command)
        )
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
