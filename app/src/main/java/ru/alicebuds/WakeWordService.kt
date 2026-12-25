package ru.alicebuds

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

class WakeWordService : Service(), TextToSpeech.OnInitListener {
    @Volatile private var running = false
    @Volatile private var waitingForCommand = false
    @Volatile private var commandDeadline = 0L
    private var worker: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var tts: TextToSpeech? = null
    private val sampleRate = 16000

    override fun onCreate() {
        super.onCreate()
        createChannel()
        tts = TextToSpeech(applicationContext, this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!running) {
            val notification = buildNotification("Загружаю русскую модель распознавания…")
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            running = true
            worker = thread(name = "AliceBudsWakeWord") { runAssistant() }
        }
        return START_STICKY
    }

    private fun runAssistant() {
        try {
            val modelDir = File(filesDir, "vosk-model-small-ru-0.22")
            if (!File(modelDir, "am").exists()) {
                updateNotification("Первый запуск: загружаю модель (около 45 МБ)…")
                downloadAndUnzip(MODEL_URL, modelDir)
            }
            if (!running) return
            model = Model(modelDir.absolutePath)
            recognizer = Recognizer(model, sampleRate.toFloat())
            val minBuffer = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuffer <= 0) throw IllegalStateException("Микрофон недоступен")
            val bufferSize = maxOf(minBuffer, 4096)
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize * 2
            )
            audioRecord = record
            if (record.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("Не удалось открыть микрофон")
            record.startRecording()
            updateNotification("Слушаю слово «Алиса» · распознавание офлайн")
            val buffer = ShortArray(bufferSize)
            while (running && !Thread.currentThread().isInterrupted) {
                val count = record.read(buffer, 0, buffer.size)
                if (count <= 0) continue
                val bytes = ByteArray(count * 2)
                for (i in 0 until count) {
                    val value = buffer[i].toInt()
                    bytes[i * 2] = value.toByte()
                    bytes[i * 2 + 1] = (value shr 8).toByte()
                }
                val rec = recognizer ?: break
                if (rec.acceptWaveForm(bytes, bytes.size)) {
                    val phrase = JSONObject(rec.result).optString("text").lowercase(Locale("ru"))
                    handleRecognized(phrase)
                }
                if (waitingForCommand && SystemClock.elapsedRealtime() > commandDeadline) {
                    waitingForCommand = false
                    updateNotification("Слушаю слово «Алиса» · офлайн")
                }
            }
            record.stop()
            record.release()
        } catch (e: Exception) {
            updateNotification("Ошибка: ${e.message ?: "не удалось запустить микрофон"}")
            running = false
            stopSelf()
        } finally {
            try { audioRecord?.release() } catch (_: Exception) {}
            audioRecord = null
            try { recognizer?.close() } catch (_: Exception) {}
            recognizer = null
            try { model?.close() } catch (_: Exception) {}
            model = null
        }
    }

    @Synchronized
    private fun handleRecognized(text: String) {
        if (text.isBlank()) return
        val wakeAt = text.indexOf("алиса")
        if (wakeAt >= 0) {
            val command = text.substring(wakeAt + "алиса".length).trim()
            if (command.isNotBlank()) {
                waitingForCommand = false
                executeCommand(command)
            } else {
                waitingForCommand = true
                commandDeadline = SystemClock.elapsedRealtime() + 9000L
                speak("Слушаю")
                updateNotification("Жду команду…")
            }
            return
        }
        if (waitingForCommand) {
            waitingForCommand = false
            executeCommand(text)
        }
    }

    private fun executeCommand(raw: String) {
        val command = raw.lowercase(Locale("ru")).trim()
        val answer: String
        val intent: Intent? = when {
            command.contains("включи музыку") || command == "музыку" || command.contains("запусти музыку") -> {
                answer = "Включаю музыку"
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://music.yandex.ru/"))
            }
            command.contains("пауза") || command.contains("останови музыку") -> {
                answer = "Пауза"
                mediaIntent(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
            }
            command.contains("следующий трек") || command.contains("следующую песню") -> {
                answer = "Следующий трек"
                mediaIntent(android.view.KeyEvent.KEYCODE_MEDIA_NEXT)
            }
            command.contains("предыдущий трек") || command.contains("предыдущую песню") -> {
                answer = "Предыдущий трек"
                mediaIntent(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            }
            command.contains("поставь таймер") || command.contains("таймер") -> {
                val minutes = Regex("(\\d+)").find(command)?.value?.toIntOrNull() ?: 5
                answer = "Ставлю таймер на $minutes минут"
                Intent(android.provider.AlarmClock.ACTION_SET_TIMER).putExtra(android.provider.AlarmClock.EXTRA_LENGTH, minutes * 60).putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false)
            }
            command.contains("будильник") -> {
                answer = "Открываю будильник"
                Intent(android.provider.AlarmClock.ACTION_SET_ALARM)
            }
            command.contains("настройки") -> {
                answer = "Открываю настройки"
                Intent(android.provider.Settings.ACTION_SETTINGS)
            }
            command.contains("блютуз") || command.contains("bluetooth") -> {
                answer = "Открываю Bluetooth"
                Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
            }
            command.startsWith("найди ") || command.startsWith("поищи ") || command.startsWith("загугли ") -> {
                val query = command.substringAfter(' ').trim()
                answer = "Ищу $query"
                Intent(Intent.ACTION_WEB_SEARCH).putExtra("query", query)
            }
            command.contains("открой youtube") || command.contains("открой ютуб") -> {
                answer = "Открываю YouTube"
                launchApp("com.google.android.youtube") ?: Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://m.youtube.com"))
            }
            command.contains("открой telegram") || command.contains("открой телеграм") -> {
                answer = "Открываю Telegram"
                launchApp("org.telegram.messenger") ?: Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://telegram.org"))
            }
            command.contains("открой яндекс") -> {
                answer = "Открываю Яндекс"
                launchApp("com.yandex.searchapp") ?: Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://ya.ru"))
            }
            command.contains("открой камеру") -> {
                answer = "Открываю камеру"
                Intent("android.media.action.IMAGE_CAPTURE")
            }
            command.contains("который час") || command.contains("сколько времени") -> {
                answer = "Сейчас ${java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date())}"
                null
            }
            else -> {
                answer = "Пока не умею выполнять эту команду. Скажи: включи музыку, поставь таймер, открой настройки или найди что-нибудь."
                null
            }
        }
        speak(answer)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(intent) } catch (_: Exception) { speak("Не получилось открыть это приложение") }
        }
        updateNotification("Слушаю слово «Алиса» · офлайн")
    }

    private fun launchApp(packageName: String): Intent? = packageManager.getLaunchIntentForPackage(packageName)

    private fun mediaIntent(keyCode: Int): Intent {
        val down = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, keyCode)
        val up = android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, keyCode)
        return Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(packageName).putExtra(Intent.EXTRA_KEY_EVENT, down).also {
            sendBroadcast(it)
            sendBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(packageName).putExtra(Intent.EXTRA_KEY_EVENT, up))
        }
    }

    private fun speak(text: String) {
        try { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "alice-${SystemClock.elapsedRealtime()}") } catch (_: Exception) {}
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts?.language = Locale("ru", "RU")
    }

    private fun downloadAndUnzip(url: String, destination: File) {
        val zipFile = File(cacheDir, "vosk-ru.zip")
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 20000
        connection.readTimeout = 60000
        connection.connect()
        if (connection.responseCode !in 200..299) throw IllegalStateException("Ошибка загрузки модели: HTTP ${connection.responseCode}")
        BufferedInputStream(connection.inputStream).use { input ->
            FileOutputStream(zipFile).use { output -> input.copyTo(output) }
        }
        connection.disconnect()
        val temp = File(filesDir, "vosk-unpack").apply { deleteRecursively(); mkdirs() }
        ZipInputStream(BufferedInputStream(zipFile.inputStream())).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val out = File(temp, entry.name).canonicalFile
                if (!out.path.startsWith(temp.canonicalPath + File.separator)) throw SecurityException("Invalid model archive")
                if (entry.isDirectory) out.mkdirs() else {
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { zip.copyTo(it) }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        val nested = temp.listFiles()?.firstOrNull { it.isDirectory } ?: temp
        if (!nested.renameTo(destination)) {
            destination.deleteRecursively()
            nested.copyRecursively(destination, overwrite = true)
        }
        temp.deleteRecursively()
        zipFile.delete()
        if (!File(destination, "am").exists()) throw IllegalStateException("В архиве не найдена модель распознавания")
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "ALICE BUDS — голосовой помощник", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification {
        val stopIntent = PendingIntent.getService(this, 2, Intent(this, WakeWordService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val openIntent = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("ALICE BUDS активен")
            .setContentText(message)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Выключить", stopIntent).build())
            .build()
    }

    private fun updateNotification(message: String) {
        try { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message)) } catch (_: Exception) {}
    }

    override fun onDestroy() {
        running = false
        try { audioRecord?.stop() } catch (_: Exception) {}
        worker?.interrupt()
        try { recognizer?.close() } catch (_: Exception) {}
        try { model?.close() } catch (_: Exception) {}
        tts?.shutdown()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "ru.alicebuds.START"
        const val ACTION_STOP = "ru.alicebuds.STOP"
        private const val CHANNEL_ID = "alice_buds_voice"
        private const val NOTIFICATION_ID = 412
        private const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip"
    }
}
