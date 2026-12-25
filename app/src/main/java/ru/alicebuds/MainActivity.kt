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
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

private val GlassWhite = Color.White.copy(alpha = 0.13f)
private val GlassBorder = Color.White.copy(alpha = 0.27f)
private val Violet = Color(0xFFB99BFF)

@Composable
private fun AssistantOrb(isActive: Boolean, onClick: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "alice-orb")
    val pulse by transition.animateFloat(
        initialValue = 0.97f, targetValue = if (isActive) 1.035f else 1.012f,
        animationSpec = infiniteRepeatable(tween(if (isActive) 900 else 2400), RepeatMode.Reverse),
        label = "orb-pulse"
    )
    val orbitRotation by transition.animateFloat(
        initialValue = -16f, targetValue = 16f,
        animationSpec = infiniteRepeatable(tween(8500), RepeatMode.Reverse),
        label = "orbit-rotation"
    )
    val glow by transition.animateFloat(
        initialValue = 0.48f, targetValue = if (isActive) 0.82f else 0.64f,
        animationSpec = infiniteRepeatable(tween(1700), RepeatMode.Reverse),
        label = "orb-glow"
    )

    Canvas(
        Modifier.size(270.dp).scale(pulse).clickable(onClick = onClick)
    ) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val sphereRadius = size.minDimension * 0.335f

        // Soft purple aura behind the glass sphere.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFB36BFF).copy(alpha = glow), Color(0xFF783BFF).copy(alpha = 0.20f), Color.Transparent),
                center = Offset(cx, cy),
                radius = sphereRadius * 1.85f
            ),
            radius = sphereRadius * 1.85f,
            center = Offset(cx, cy)
        )

        // Two fine luminous orbital rings, like the reference image.
        rotate(orbitRotation, pivot = Offset(cx, cy)) {
            drawOval(
                color = Color(0xFF9C7BFF).copy(alpha = 0.48f),
                topLeft = Offset(cx - sphereRadius * 1.72f, cy - sphereRadius * 0.60f),
                size = Size(sphereRadius * 3.44f, sphereRadius * 1.20f),
                style = Stroke(width = 1.7.dp.toPx())
            )
        }
        rotate(-orbitRotation * 0.72f - 18f, pivot = Offset(cx, cy)) {
            drawOval(
                color = Color(0xFF8067FF).copy(alpha = 0.28f),
                topLeft = Offset(cx - sphereRadius * 1.58f, cy - sphereRadius * 0.48f),
                size = Size(sphereRadius * 3.16f, sphereRadius * 0.96f),
                style = Stroke(width = 1.2.dp.toPx())
            )
        }

        // Translucent glass body with a bright lavender upper-left edge
        // and a pink-violet reflection along the lower rim.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFFFE9FF), Color(0xFFC9A1FF), Color(0xFF8A48FF), Color(0xFF4820B9)),
                center = Offset(cx - sphereRadius * 0.43f, cy - sphereRadius * 0.55f),
                radius = sphereRadius * 1.78f
            ),
            radius = sphereRadius,
            center = Offset(cx, cy)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.48f), Color(0xFFD8B8FF).copy(alpha = 0.13f), Color.Transparent),
                center = Offset(cx - sphereRadius * 0.42f, cy - sphereRadius * 0.58f),
                radius = sphereRadius * 0.92f
            ),
            radius = sphereRadius * 0.98f,
            center = Offset(cx, cy)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.Transparent, Color(0xFFFF8DEB).copy(alpha = 0.42f), Color(0xFFB45CFF).copy(alpha = 0.72f)),
                center = Offset(cx, cy - sphereRadius * 0.05f),
                radius = sphereRadius * 1.04f
            ),
            radius = sphereRadius * 0.985f,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = Color(0xFFE9D7FF).copy(alpha = 0.82f),
            radius = sphereRadius,
            center = Offset(cx, cy),
            style = Stroke(width = 1.8.dp.toPx())
        )

    }
}

@Composable
private fun RowScope.GlassCommand(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.weight(1f).height(76.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(28.dp),
        color = Color.White.copy(alpha = 0.105f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
        shadowElevation = 8.dp
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(27.dp))
            Text(label, color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : ComponentActivity() {
    private var assistantEnabled by mutableStateOf(false)
    private var localAiReady by mutableStateOf(false)

    override fun onResume() {
        super.onResume()
        localAiReady = LocalAiBridge.isModelReady(this)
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
                var showCommands by remember { mutableStateOf(false) }
                var selectedTab by remember { mutableStateOf("Главная") }
                var featurePage by remember { mutableStateOf<String?>(null) }
                var modelDownloadActive by remember { mutableStateOf(false) }
                var modelDownloaded by remember { mutableLongStateOf(0L) }
                var modelTotal by remember { mutableLongStateOf(0L) }
                var update by remember { mutableStateOf<UpdateInfo?>(null) }
                val ambient = rememberInfiniteTransition(label = "liquid-background")
                val drift by ambient.animateFloat(
                    initialValue = -1f, targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(9000), RepeatMode.Reverse),
                    label = "background-drift"
                )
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
                            .graphicsLayer { translationX = drift * 42.dp.toPx(); translationY = 65.dp.toPx() }
                            .background(Brush.radialGradient(listOf(Color(0xFF8A61FF).copy(alpha = 0.52f), Color.Transparent)), CircleShape)
                    )
                    Box(
                        Modifier.size(300.dp).align(Alignment.BottomEnd)
                            .graphicsLayer { translationX = -drift * 38.dp.toPx(); translationY = -45.dp.toPx() }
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
                        Text("0.21", color = Color(0xFFBCA8E8), fontSize = 12.sp, modifier = Modifier.padding(end = 4.dp))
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
                            listOf(8.dp, 15.dp, 25.dp, 15.dp, 8.dp).forEachIndexed { index, height ->
                                val bar by ambient.animateFloat(
                                    initialValue = 0.65f, targetValue = 1.25f,
                                    animationSpec = infiniteRepeatable(tween(450 + index * 100), RepeatMode.Reverse),
                                    label = "sound-wave-$index"
                                )
                                Box(
                                    Modifier.width(4.dp).height(height * bar)
                                        .clip(CircleShape)
                                        .background(if (assistantEnabled) Color(0xFFE0B5FF) else Color(0xFF9854FF))
                                )
                            }
                        }
                        if (update != null) {
                            Spacer(Modifier.height(10.dp))
                            TextButton(
                                onClick = { update?.downloadUrl?.let { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) } }
                            ) {
                                Text("Доступно обновление · ${update?.version}", color = Color(0xFFD8C9FF), fontSize = 12.sp)
                            }
                        }
                        if (!localAiReady && selectedTab == "Ещё") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(22.dp),
                                color = Color.White.copy(alpha = 0.10f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f))
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("ЛОКАЛЬНЫЙ ИИ", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    if (modelDownloadActive) {
                                        val progress = if (modelTotal > 0L) (modelDownloaded.toFloat() / modelTotal.toFloat()).coerceIn(0f, 1f) else 0f
                                        Text(
                                            if (modelTotal > 0L) "Скачано ${modelDownloaded / 1_000_000L} из ${modelTotal / 1_000_000L} МБ"
                                            else "Скачано ${modelDownloaded / 1_000_000L} МБ",
                                            color = Color(0xFFE0D5FF), fontSize = 13.sp
                                        )
                                        LinearProgressIndicator(
                                            progress = { progress },
                                            modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                                            color = Color(0xFFB99BFF),
                                            trackColor = Color.White.copy(alpha = 0.15f)
                                        )
                                        Text("Загрузка продолжится при выключенном экране. Можно свернуть приложение.", color = Color(0xFFBDB2D5), fontSize = 11.sp)
                                    } else {
                                        if (modelDownloaded > 0L) {
                                            Text("Уже скачано ${modelDownloaded / 1_000_000L} МБ${if (modelTotal > 0L) " из ${modelTotal / 1_000_000L} МБ" else ""}. Продолжим с этого места.", color = Color(0xFFE0D5FF), fontSize = 12.sp)
                                        } else {
                                            Text("Один раз скачай модель примерно 1 ГБ. Она останется на телефоне.", color = Color(0xFFBDB2D5), fontSize = 12.sp)
                                        }
                                        Button(
                                            onClick = {
                                                try {
                                                    ContextCompat.startForegroundService(
                                                        this@MainActivity,
                                                        Intent(this@MainActivity, ModelDownloadService::class.java)
                                                            .setAction(ModelDownloadService.ACTION_START)
                                                    )
                                                } catch (_: Exception) {
                                                    Toast.makeText(this@MainActivity, "Не удалось начать загрузку. Проверь интернет и разрешения.", Toast.LENGTH_LONG).show()
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7040C8))
                                        ) {
                                            Text(if (modelDownloaded > 0L) "Продолжить загрузку" else "Скачать ИИ один раз")
                                        }
                                    }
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
                                        listOf("Команды и функции" to { showCommands = true }, "Назначить помощником Android" to { requestAssistantRole() }).forEach { (label, action) ->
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
                            Triple("Игры", Icons.Rounded.SportsEsports, "Игры"),
                            Triple("Музыка", Icons.Rounded.MusicNote, "Музыка"),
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

                    if (showCommands) {
                        ModalBottomSheet(
                            onDismissRequest = { showCommands = false },
                            containerColor = Color(0xFF171329).copy(alpha = 0.97f),
                            contentColor = Color.White,
                            dragHandle = {
                                Box(Modifier.padding(top = 12.dp).width(44.dp).height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.45f)))
                            }
                        ) {
                            Column(
                                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                                    .padding(start = 22.dp, end = 22.dp, bottom = 30.dp)
                            ) {
                                Text("Команды Алисы", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(18.dp))
                                CommandSection("🎵 МУЗЫКА",
                                    "«Алиса, включи Яндекс Музыку»\n«Включи плейлист» / «давай музыку»\n«Поставь на паузу» / «продолжи»\n«Следующий трек» / «предыдущий трек»\n«Громче» / «тише» / «выключи звук»\n«Лайкни песню»")
                                CommandSection("📱 ПРИЛОЖЕНИЯ",
                                    "«Открой Telegram» / «YouTube» / «Chrome»\n«Открой настройки» / «камеру»\n«Открой Nothing X» / «TikTok» / «Instagram»\n«Открой карты» / «почту» / «калькулятор»")
                                CommandSection("⏰ ВРЕМЯ И ТЕЛЕФОН",
                                    "«Который час?» / «какая дата?»\n«Поставь таймер на 10 минут»\n«Сколько зарядки?»")
                                CommandSection("📞 ЗВОНКИ И СООБЩЕНИЯ",
                                    "«Позвони [имя контакта]»\n«Напиши СМС [номер] [текст]» — откроет черновик")
                                CommandSection("🧭 УМНЫЙ КОНТЕКСТ И СВОДКА",
                                    "«Алиса, мой контекст» — время, погода и музыка\n«Алиса, ежедневная сводка» — погода и короткая новость\n«Какая погода?» — по текущему местоположению\n«Расскажи интересный факт» / «расскажи шутку»")
                                CommandSection("🎧 УМНЫЕ МУЗЫКАЛЬНЫЕ ПРИВЫЧКИ",
                                    "«Алиса, что я чаще всего слушаю?»\n«Алиса, что сейчас играет?»\nАлиса запоминает названия исполнителей локально, чтобы показать музыкальные привычки.")
                                CommandSection("🔔 УВЕДОМЛЕНИЯ",
                                    "«Алиса, прочитай уведомления»\n«Алиса, включи чтение уведомлений» — откроет системные настройки доступа. Уведомления читаются только по запросу.")
                                CommandSection("🎧 СОСТОЯНИЕ НАУШНИКОВ",
                                    "«Алиса, состояние наушников»\n«Алиса, включи шумоподавление» / «режим прозрачности»\nЗаряд наушников показывается, только если Android передал его в уведомлении.")
                                CommandSection("💬 РЕЖИМ РАЗГОВОРА",
                                    "После ответа можно продолжать диалог до 60 секунд после последней реплики.\n«Алиса, закончи разговор» — завершить раньше.")
                                CommandSection("🎙 УЗНАВАНИЕ ГОЛОСА",
                                    "«Алиса, настрой мой голос» — затем произнеси четыре обычные фразы по очереди.\n«Алиса, узнаёшь меня?» — проверить наличие профиля.\n«Алиса, удали мой голос» — удалить профиль. Сравнение выполняется на телефоне; это экспериментальная функция, не защита важных действий.")
                                CommandSection("🧠 ДОЛГОВРЕМЕННАЯ ПАМЯТЬ",
                                    "«Алиса, запомни, что мой любимый цвет — синий»\n«Алиса, что ты помнишь?»\n«Алиса, забудь [запись]» / «очисти память». Данные хранятся локально на телефоне.")
                                CommandSection("⏰ УМНЫЕ НАПОМИНАНИЯ",
                                    "«Алиса, напомни мне проверить уроки через 20 минут»\nПоддерживаются интервалы в минутах и часах. Уведомление придёт от ALICE BUDS.")
                                CommandSection("🎛 РЕЖИМЫ ПОВЕДЕНИЯ",
                                    "«Алиса, включи режим работа» / «отдых» / «прогулка» / «ночь» / «обычный»\n«Алиса, какой режим включён?»")
                                CommandSection("🩺 САМОДИАГНОСТИКА",
                                    "«Алиса, самодиагностика» — проверка разрешений микрофона, Bluetooth, геолокации, уведомлений, модели распознавания и готовности речи.")
                                CommandSection("🧭 ИНФОРМАЦИЯ",
                                    "«Какая погода в…?»\n«Построй маршрут до…»\n«Что такое…?» / «почему…?»\n«Расскажи интересный факт» / «расскажи шутку»")
                                CommandSection("🧠 ПАМЯТЬ И НАПОМИНАНИЯ",
                                    "«Алиса, запомни, что мой любимый цвет синий»\n«Алиса, что ты помнишь?» / «забудь ...»\n«Алиса, напомни через 20 минут ...»")
                                CommandSection("🎛️ РЕЖИМЫ И ГОЛОС",
                                    "«Алиса, режим работа / отдых / прогулка / ночь / обычный»\n«Алиса, говори медленнее / быстрее / ниже / обычно»\n«Алиса, включи умный фильтр уведомлений»")
                                CommandSection("🛠️ УПРАВЛЕНИЕ И ДИАГНОСТИКА",
                                    "«Алиса, самодиагностика»\n«Алиса, открой настройки звука / эквалайзер»\n«Алиса, построй маршрут до ...»\nЭквалайзер открывает системные настройки; доступ к звуку других приложений зависит от Android и плеера.")
                                Button(
                                    onClick = { requestAssistantRole() },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7040C8))
                                ) {
                                    Text("Сделать ALICE BUDS помощником Android")
                                }
                                Text(
                                    "После назначения вызов системного помощника сможет открывать Алису. Привязка боковой кнопки зависит от настроек HyperOS.",
                                    color = Color(0xFFB5A9CE), fontSize = 12.sp, lineHeight = 18.sp
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    "Для активации скажи «Алиса». Некоторые действия требуют интернета или разрешений Android.",
                                    color = Color(0xFFB5A9CE), fontSize = 12.sp, lineHeight = 18.sp
                                )
                                Spacer(Modifier.height(14.dp))
                            }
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
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                if (roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                    Toast.makeText(this, "ALICE BUDS уже выбрана помощником Android", Toast.LENGTH_LONG).show()
                } else {
                    startActivityForResult(roleManager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT), 704)
                }
                return
            }
        }
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        } catch (_: Exception) {
            Toast.makeText(this, "Открой настройки приложений по умолчанию и выбери цифрового помощника", Toast.LENGTH_LONG).show()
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

@Composable
private fun ColumnScope.CommandSection(title: String, commands: String) {
    Text(title, color = Color(0xFFD0B9FF), fontWeight = FontWeight.Bold, fontSize = 13.sp)
    Spacer(Modifier.height(6.dp))
    Text(commands, color = Color.White, lineHeight = 22.sp, fontSize = 14.sp)
    Spacer(Modifier.height(16.dp))
}
