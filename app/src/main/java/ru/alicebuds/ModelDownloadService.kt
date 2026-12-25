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
    private val notificationManager by lazy { getSystemService(NotificationManager::class.java) }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Загрузка локального ИИ", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Показывает ход загрузки модели ALICE BUDS"
                }
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (LocalAiBridge.isModelReady(this)) {
            showNotification("Локальный ИИ уже установлен", 100, false)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        startAsForeground()
        if (downloadJob?.isActive != true) {
            downloadJob = serviceScope.launch {
                try {
                    showNotification("Подготовка загрузки модели…", 0, true)
                    LocalAiBridge.downloadModel(this@ModelDownloadService) { percent ->
                        showNotification("Скачивание локального ИИ · $percent%", percent, true)
                    }
                    showNotification("Локальный ИИ загружен · можно пользоваться", 100, false)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    showNotification("Ошибка загрузки: ${e.message ?: "проверь интернет"}", 0, false)
                } finally {
                    stopForeground(STOP_FOREGROUND_DETACH)
                    stopSelf(startId)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        val notification = buildNotification("Подготовка загрузки модели…", 0, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun showNotification(message: String, progress: Int, ongoing: Boolean) {
        notificationManager.notify(NOTIFICATION_ID, buildNotification(message, progress, ongoing))
    }

    private fun buildNotification(message: String, progress: Int, ongoing: Boolean): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("ALICE BUDS")
            .setContentText(message)
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (ongoing) builder.setProgress(100, progress.coerceIn(0, 100), progress == 0)
        else builder.setProgress(0, 0, false).setAutoCancel(true)
        return builder.build()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "alice_buds_model_download"
        private const val NOTIFICATION_ID = 4202
        const val ACTION_START = "ru.alicebuds.action.DOWNLOAD_MODEL"
    }
}
