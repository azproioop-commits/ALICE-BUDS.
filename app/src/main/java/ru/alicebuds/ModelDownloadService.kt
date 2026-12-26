package ru.alicebuds

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ModelDownloadService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null
    private var cpuWakeLock: PowerManager.WakeLock? = null
    private val notificationManager by lazy { getSystemService(NotificationManager::class.java) }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Загрузка локального ИИ", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Показывает ход загрузки модели ALICE BUDS"
            })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        if (LocalAiBridge.isModelReady(this)) {
            showNotification("Локальный ИИ уже установлен", 100, false)
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        getSharedPreferences(PROGRESS_PREFS, MODE_PRIVATE).edit().putBoolean("active", true).apply()
        acquireCpuWakeLock()
        if (downloadJob?.isActive != true) {
            downloadJob = serviceScope.launch {
                try {
                    val savedMb = java.io.File(filesDir, "Qwen3-4B-Instruct-2507-Q4_K_M.gguf.part.part").length() / 1_000_000L
                    showNotification(if (savedMb > 0) "Продолжаю загрузку · сохранено $savedMb МБ" else "Подготовка загрузки модели…", 0, true)
                    LocalAiBridge.downloadModel(this@ModelDownloadService) { downloaded, total ->
                        getSharedPreferences(PROGRESS_PREFS, MODE_PRIVATE).edit()
                            .putLong("downloaded", downloaded).putLong("total", total).apply()
                        val percent = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                        val downloadedMb = downloaded / 1_000_000L
                        val totalText = if (total > 0L) "${total / 1_000_000L} МБ" else "размер неизвестен"
                        showNotification("Скачано $downloadedMb из $totalText · $percent%", percent, true)
                    }
                    getSharedPreferences(PROGRESS_PREFS, MODE_PRIVATE).edit().putBoolean("active", false).putLong("downloaded", LocalAiBridge.modelFile(this@ModelDownloadService).length()).putLong("total", LocalAiBridge.modelFile(this@ModelDownloadService).length()).apply()
                    showNotification("Локальный ИИ загружен · можно пользоваться", 100, false)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    getSharedPreferences(PROGRESS_PREFS, MODE_PRIVATE).edit().putBoolean("active", false).apply()
                    showNotification("Загрузка прервалась. Скачанная часть сохранена — можно продолжить.", 0, false)
                } finally {
                    getSharedPreferences(PROGRESS_PREFS, MODE_PRIVATE).edit().putBoolean("active", false).apply()
                    releaseCpuWakeLock()
                    stopForeground(STOP_FOREGROUND_DETACH)
                    stopSelf(startId)
                }
            }
        }
        return START_STICKY
    }

    private fun acquireCpuWakeLock() {
        if (cpuWakeLock?.isHeld == true) return
        cpuWakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ALICEBUDS:ModelDownload").apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L)
            }
    }
    private fun releaseCpuWakeLock() {
        cpuWakeLock?.let { if (it.isHeld) it.release() }
        cpuWakeLock = null
    }
    private fun startAsForeground() {
        val notification = buildNotification("Подготовка загрузки модели…", 0, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(NOTIFICATION_ID, notification)
    }
    private fun showNotification(message: String, progress: Int, ongoing: Boolean) {
        notificationManager.notify(NOTIFICATION_ID, buildNotification(message, progress, ongoing))
    }
    private fun buildNotification(message: String, progress: Int, ongoing: Boolean): Notification {
        val openApp = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("ALICE BUDS").setContentText(message).setContentIntent(openApp)
            .setOnlyAlertOnce(true).setOngoing(ongoing).setPriority(NotificationCompat.PRIORITY_LOW)
        if (ongoing) builder.setProgress(100, progress.coerceIn(0, 100), progress == 0) else builder.setProgress(0, 0, false).setAutoCancel(true)
        return builder.build()
    }
    override fun onDestroy() {
        releaseCpuWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
    companion object {
        const val PROGRESS_PREFS = "alice_model_download_progress"
        private const val CHANNEL_ID = "alice_buds_model_download"
        private const val NOTIFICATION_ID = 4202
        const val ACTION_START = "ru.alicebuds.action.DOWNLOAD_MODEL"
    }
}
