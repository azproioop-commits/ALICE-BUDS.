package ru.alicebuds

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.net.Uri
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioManager
import android.media.ToneGenerator
import android.media.MediaRecorder
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.Calendar
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

class WakeWordService : Service(), TextToSpeech.OnInitListener {
    @Volatile private var running = false
    @Volatile private var ttsReady = false
    private val speechLock = Any()
    private var pendingSpeech: String? = null
    @Volatile private var waitingForCommand = false
    @Volatile private var commandDeadline = 0L
    @Volatile private var lastCommand = ""
    @Volatile private var lastCommandAt = 0L
    @Volatile private var lastHourlyAnnouncement = ""
    private var musicStartedAt = 0L
    private var lastMusicCheckAt = 0L
    private var lastRecordedTrack = ""
    @Volatile private var waitingForMusicOfferAnswer = false
    @Volatile private var musicOfferDeadline = 0L
    @Volatile private var currentUiState = "off"
    private var worker: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var tts: TextToSpeech? = null
    private var cpuWakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: android.media.AudioFocusRequest? = null
    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { }
    @Volatile private var latestUtteranceId: String? = null
    private val sampleRate = 16000

    override fun onCreate() {
        super.onCreate()
        createChannel()
        tts = TextToSpeech(applicationContext, this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (intent?.action == ACTION_QUICK_COMMAND) {
            intent.getStringExtra(EXTRA_COMMAND)?.takeIf { it.isNotBlank() }?.let { executeCommand(it) }
            return START_STICKY
        }
        if (!running) {
            // Keep the CPU awake while the screen is off so AudioRecord can continue
            // receiving microphone buffers when the phone is locked or in a pocket.
            try {
                val power = getSystemService(PowerManager::class.java)
                cpuWakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ALICE_BUDS:WakeWord").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            } catch (_: Exception) {}
            val notification = buildNotification("Загружаю русскую модель распознавания…")
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(NOTIFICATION_ID, notification)
            running = true
            worker = thread(name = "AliceBudsWakeWord") { runAssistant() }
        }
        return START_STICKY
    }

    private fun runAssistant() {
        try {
            val modelDir = File(filesDir, "vosk-model-small-ru-0.22")
            if (!File(modelDir, "am").exists()) {
                updateNotification("Устанавливаю встроенный русский языковой модуль…")
                installBundledVoskModel(modelDir)
            }
            if (!running) return
            model = Model(modelDir.absolutePath)
            recognizer = Recognizer(model, sampleRate.toFloat())
            val minBuffer = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuffer <= 0) throw IllegalStateException("Микрофон недоступен")
            val bufferSize = maxOf(minBuffer, 4096)
            val record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize * 2)
            audioRecord = record
            if (record.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("Не удалось открыть микрофон")
            record.startRecording()
            publishAssistantState("listening")
            updateNotification("Готов. Скажи «Алиса» или короткую команду.")
            val buffer = ShortArray(bufferSize)
            val utteranceAudio = ByteArrayOutputStream()
            while (running && !Thread.currentThread().isInterrupted) {
                announceHourlyTimeIfNeeded()
                monitorLongMusicSession()
                val count = record.read(buffer, 0, buffer.size)
                if (count <= 0) continue
                val bytes = ByteArray(count * 2)
                for (i in 0 until count) {
                    val value = buffer[i].toInt()
                    bytes[i * 2] = value.toByte()
                    bytes[i * 2 + 1] = (value shr 8).toByte()
                }
                val rec = recognizer ?: break
                utteranceAudio.write(bytes)
                if (rec.acceptWaveForm(bytes, bytes.size)) {
                    val phrase = JSONObject(rec.result).optString("text").lowercase(Locale("ru")).trim()
                    val phraseAudio = utteranceAudio.toByteArray()
                    utteranceAudio.reset()
                    if (phrase.isNotBlank()) {
                        publishAssistantState("hearing")
                        handleRecognized(phrase, phraseAudio)
                        thread(name = "AliceListeningState") {
                            Thread.sleep(1500)
                            if (currentUiState == "hearing" && running) publishAssistantState("listening")
                        }
                    }
                }
                if (waitingForCommand && SystemClock.elapsedRealtime() > commandDeadline) {
                    waitingForCommand = false
                    updateNotification("Готов. Скажи «Алиса».")
                }
                if (waitingForMusicOfferAnswer && SystemClock.elapsedRealtime() > musicOfferDeadline) {
                    // Silence is treated exactly like "нет"; the daily offer is already consumed.
                    waitingForMusicOfferAnswer = false
                }
            }
            record.stop()
            record.release()
        } catch (e: Exception) {
            publishAssistantState("error")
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
    private fun handleRecognized(text: String, utteranceAudio: ByteArray) {
        if (text.isBlank()) return
        if (LocalVoiceProfile.isEnrolling()) {
            // Do not enroll the assistant's own spoken prompt as the user's voice.
            if (latestUtteranceId != null) return
            when (LocalVoiceProfile.addEnrollmentSample(this, utteranceAudio)) {
                LocalVoiceProfile.EnrollmentResult.COLLECTED -> speak("Образец ${LocalVoiceProfile.enrollmentCount()} из 4 сохранён. Продолжай говорить обычными фразами.")
                LocalVoiceProfile.EnrollmentResult.COMPLETE -> speak("Голосовой профиль создан и сохранён на телефоне. Теперь я буду пытаться отличать твой голос от чужого.")
                LocalVoiceProfile.EnrollmentResult.INVALID -> speak("Фраза слишком короткая или тихая. Повтори её чуть длиннее.")
                else -> Unit
            }
            return
        }
        val now = SystemClock.elapsedRealtime()
        // Wake phrase must be a separate word, never a substring inside another word.
        val wakeMatch = Regex("(^|\\s)алиса($|\\s)").find(text)
        val wakeCommand = wakeMatch?.let { text.substring(it.range.last + 1).trim() }.orEmpty()
        val needsIdentityCheck = (wakeMatch != null && wakeCommand.isNotBlank()) || waitingForCommand || text in QUICK_COMMANDS
        if (needsIdentityCheck && LocalVoiceProfile.hasProfile(this) && !LocalVoiceProfile.isLikelyOwner(this, utteranceAudio)) {
            waitingForCommand = false
            speak("Я тебя не узнала. Привет! Я пока не знаю, кто ты.")
            return
        }
        if (wakeMatch != null) {
            val command = wakeCommand
            waitingForCommand = false
            if (command.isNotBlank()) {
                executeCommand(command)
            } else {
                waitingForCommand = true
                commandDeadline = now + 60000L
                playWakeTone()
                updateNotification("Слушаю команду…")
            }
            return
        }
        // Accept yes/no only for the assistant's own music-break question.
        if (waitingForMusicOfferAnswer && now <= musicOfferDeadline) {
            when {
                text == "да" || text.startsWith("да ") || text.startsWith("да,") -> {
                    waitingForMusicOfferAnswer = false
                    thread(name = "AliceBudsFunContent") { speak(loadShortNewsOrFact()) }
                    return
                }
                text == "нет" || text.startsWith("нет ") || text.startsWith("нет,") -> {
                    waitingForMusicOfferAnswer = false
                    speak("Хорошо, продолжаем музыку.")
                    return
                }
            }
        }
        // A follow-up phrase is accepted only during the short window opened by
        // an explicit "Алиса" wake word. All other conversation is ignored.
        if (waitingForCommand && now <= commandDeadline) {
            // Keep the conversation open and refresh its 60-second idle timeout.
            commandDeadline = now + 60000L
            executeCommand(text)
            updateNotification("Продолжаем разговор…")
            return
        }
        // Keep the existing quick media commands available without the wake phrase.
        if (text in QUICK_COMMANDS) executeCommand(text)
    }

    private fun executeCommand(raw: String) {
        val command = raw.lowercase(Locale("ru")).trim().replace(Regex("[.!?,]"), "")
        val now = SystemClock.elapsedRealtime()
        if (command == lastCommand && now - lastCommandAt < 2800L) return
        lastCommand = command
        lastCommandAt = now
        playHearTone()

        when {
            command.contains("настрой мой голос") || command.contains("запомни мой голос") || command.contains("обучи мой голос") -> {
                LocalVoiceProfile.startEnrollment()
                speak("Настраиваю распознавание твоего голоса. Произнеси четыре обычные фразы по очереди, не торопясь. Образец останется на телефоне.")
            }
            command.contains("удали мой голос") || command.contains("сбрось мой голосовой профиль") -> {
                LocalVoiceProfile.clear(this)
                speak("Голосовой профиль удалён. Чтобы настроить его снова, скажи: Алиса, настрой мой голос.")
            }
            command.contains("узнаёшь меня") || command.contains("мой голос настроен") -> {
                speak(if (LocalVoiceProfile.hasProfile(this)) "Голосовой профиль сохранён. Я буду сверять с ним голос перед выполнением команд." else "Голосовой профиль ещё не настроен. Скажи: Алиса, настрой мой голос.")
            }
        }

        when {
            command.startsWith("запомни ") || command.startsWith("запомни, ") || command.startsWith("сохрани в памяти ") -> {
                val note = command.removePrefix("запомни, ").removePrefix("запомни ").removePrefix("сохрани в памяти ").trim()
                speak(PersonalAssistantFeatures.remember(this, note))
            }
            command.contains("что ты помнишь") || command.contains("моя память") || command.contains("покажи память") -> {
                speak(PersonalAssistantFeatures.memorySummary(this))
            }
            command.startsWith("забудь ") -> {
                speak(PersonalAssistantFeatures.forget(this, command.removePrefix("забудь ").trim()))
            }
            command.contains("очисти память") || command.contains("удали всю память") -> {
                speak(PersonalAssistantFeatures.clearMemory(this))
            }
            command.startsWith("напомни") || command.startsWith("поставь напоминание") -> {
                speak(PersonalAssistantFeatures.scheduleReminder(this, command))
            }
            command.startsWith("говори ") || command.startsWith("голос ") -> {
                speak(PersonalAssistantFeatures.setVoiceStyle(this, command))
            }
            command.startsWith("режим ") || command.startsWith("включи режим ") || command.startsWith("переключи режим ") -> {
                val mode = command.removePrefix("включи режим ").removePrefix("переключи режим ").removePrefix("режим ").trim()
                speak(PersonalAssistantFeatures.setMode(this, mode))
            }
            command.contains("какой режим") || command.contains("текущий режим") -> {
                speak("Сейчас включён режим " + PersonalAssistantFeatures.currentMode(this) + ".")
            }
            command.startsWith("говори ") || command.startsWith("голос ") -> speak(PersonalAssistantFeatures.setVoiceStyle(this, command))
            command.contains("включи умный фильтр") || command.contains("включи фильтр уведомлений") -> speak(PersonalAssistantFeatures.toggleNotificationFilter(this, true))
            command.contains("выключи умный фильтр") || command.contains("выключи фильтр уведомлений") -> speak(PersonalAssistantFeatures.toggleNotificationFilter(this, false))
            command.contains("самодиагностика") || command.contains("проверь себя") || command.contains("диагностика") -> {
                val modelReady = File(filesDir, "vosk-model-small-ru-0.22/am").exists()
                val ttsReady = tts?.isLanguageAvailable(Locale("ru", "RU"))?.let { it >= TextToSpeech.LANG_AVAILABLE } ?: false
                speak(PersonalAssistantFeatures.diagnostics(this, modelReady, ttsReady))
            }
            command.contains("эквалайзер") || command.contains("настрой звук") || command.contains("звуковые эффекты") -> {
                speak("Открываю системные настройки звука. Возможность менять эквалайзер Яндекс Музыки зависит от прошивки телефона.")
                openIntent(Intent("android.settings.SOUND_SETTINGS"), "Не удалось открыть настройки звука")
            }
            command.startsWith("включи фонарик") || command.startsWith("выключи фонарик") -> {
                speak("Управление фонариком зависит от разрешений и доступности камеры. Открою быстрые настройки.")
                openIntent(Intent(android.provider.Settings.ACTION_SETTINGS), "Не удалось открыть настройки")
            }
            command.contains("открой быстрые настройки") || command.contains("панель быстрых настроек") ||
                command.contains("настройки интернета") || command.contains("мобильный интернет") || command.contains("вай фай") || command.contains("wi-fi") -> {
                speak("Открываю системную панель подключения. Android оставляет включение и выключение сетей под контролем пользователя.")
                val panelIntent = if (Build.VERSION.SDK_INT >= 29) Intent(android.provider.Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                    else Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
                openIntent(panelIntent, "Не получилось открыть настройки подключения")
            }
            command.startsWith("построй маршрут до ") || command.startsWith("как добраться до ") || command.startsWith("навигация до ") -> {
                val destination = command.substringAfter(" до ").trim()
                if (destination.isNotBlank()) {
                    speak("Открываю маршрут до $destination")
                    openIntent(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(destination))), "Не получилось открыть навигацию")
                }
            }
            command == "закончи разговор" || command == "всё спасибо" || command == "хватит разговора" -> {
                waitingForCommand = false
                speak("Хорошо. Если понадоблюсь, просто скажи «Алиса».")
            }
            command.contains("прочитай уведомления") || command == "есть уведомления" ||
                command.contains("что пришло") || command.contains("прочти сообщения") -> readNotifications()
            command.contains("включи чтение уведомлений") || command.contains("разреши читать уведомления") -> {
                speak("Открою настройки доступа к уведомлениям. Включи ALICE BUDS, если хочешь читать их по голосовой команде.")
                openIntent(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), "Не получилось открыть настройки уведомлений")
            }
            command.contains("состояние наушников") || command.contains("статус наушников") ||
                command.contains("подключены ли наушники") || command.contains("заряд наушников") -> reportHeadphoneStatus()
            command.contains("ежедневная сводка") || command.contains("сводка на сегодня") ||
                command.contains("брифинг") || command.contains("что нового сегодня") -> dailyBriefing()
            command.contains("мой контекст") || command.contains("что вокруг") ||
                command.contains("расскажи обстановку") || command.contains("что у меня сейчас") -> answerSmartContext()
            command.contains("что я чаще всего слушаю") || command.contains("мои музыкальные привычки") ||
                command.contains("какую музыку я обычно слушаю") -> speak(musicHabitSummary())
            command.contains("что сейчас играет") || command.contains("какая песня играет") -> {
                speak(YandexMusicPlayback.currentTrack(this)?.let { "Сейчас играет $it" } ?: "Сейчас не удалось определить текущий трек Яндекс Музыки.")
            }
            command.contains("что ты умеешь") || command.contains("что ты можешь") ||
                command.contains("какие у тебя функции") || command.contains("что умеешь делать") ||
                command.contains("расскажи о своих возможностях") -> {
                speak("Я управляю Яндекс Музыкой, запоминаю музыкальные привычки и могу назвать текущий трек. Переключаю шумоподавление и прозрачность, сообщаю состояние Bluetooth-наушников. По запросу читаю уведомления, рассказываю погоду и новости, составляю ежедневную сводку. Можно продолжать разговор до минуты после последней реплики. Также веду локальную память по твоей команде, ставлю напоминания, переключаю режимы, проверяю состояние приложения, меняю подачу голоса, открываю системные настройки звука и запускаю навигацию. Скажи: Алиса, прочитай уведомления; Алиса, мой контекст; или Алиса, ежедневная сводка.")
            }
            // Personal liked collection: accept natural variations, not one exact wake phrase.
            listOf(
                "музыку которая мне нравится", "музыку которая нравится",
                "музыку что мне нравится", "мою музыку", "моя музыка",
                "любимую музыку", "мои любимые песни", "мои любимые треки",
                "любимые песни", "любимые треки", "мои лайки",
                "понравившиеся песни", "понравившиеся треки",
                "плейлист мне нравится", "включи мне нравится", "мою коллекцию",
                "мои любимые", "включи лайкнутые"
            ).any { command.contains(it) } || command == "мне нравится" -> openYandexLikedTracks()

            // My Wave: recommendations and radio-style requests.
            listOf(
                "мою волну", "моя волна", "запусти волну", "включи волну",
                "радио по моему вкусу", "музыку по моему вкусу",
                "подбери мне музыку", "включи рекомендации",
                "новую музыку", "что-нибудь новое", "похожую музыку"
            ).any { command.contains(it) } -> openYandexMyWave()
            command.contains("поставь лайк") || command.contains("лайкни песню") ||
                command.contains("добавь в понравившиеся") || command.contains("добавь в любимые") ||
                command.contains("мне нравится эта песня") || command == "лайк" -> {
                when (YandexMusicLikeService.requestLike()) {
                    "liked" -> speak("Поставила лайк текущей песне")
                    "already" -> speak("Эта песня уже отмечена как понравившаяся")
                    "not_active" -> speak("Открой Яндекс Музыку и выведи плеер на экран, чтобы я могла нажать лайк")
                    else -> {
                        speak("Для лайка включи службу ALICE BUDS в специальных возможностях Android")
                        openIntent(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS), "Не получилось открыть специальные возможности")
                    }
                }
            }
            command.contains("выключи музыку") || command.contains("отключи музыку") ||
                command.contains("останови музыку") || command.contains("поставь музыку на паузу") ||
                command.contains("приостанови музыку") || command == "выключи яндекс музыку" ||
                command == "стоп музыка" -> {
                sendMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
                speak("Ставлю музыку на паузу")
            }
            command.startsWith("включи песню ") || command.startsWith("включи трек ") ||
                command.startsWith("включи композицию ") || command.startsWith("поставь песню ") ||
                command.startsWith("поставь трек ") || command.startsWith("поставь мне песню ") ||
                command.startsWith("воспроизведи песню ") || command.startsWith("найди песню ") ||
                command.startsWith("найди трек ") || command.startsWith("поищи песню ") ||
                command.startsWith("найди в яндекс музыке ") ||
                command.startsWith("включи в яндекс музыке ") ||
                command.startsWith("включи ") && (command.contains(" — ") || command.contains(" - ")) -> {
                val prefixes = listOf(
                    "найди в яндекс музыке ", "включи в яндекс музыке ",
                    "воспроизведи песню ", "поставь мне песню ",
                    "включи композицию ", "включи песню ", "включи трек ",
                    "поставь песню ", "поставь трек ", "найди песню ",
                    "найди трек ", "поищи песню ", "включи "
                )
                val query = prefixes.firstOrNull { command.startsWith(it) }
                    ?.let { command.removePrefix(it).trim() } ?: command.trim()
                if (query.isNotBlank()) playYandexTrack(query) else speak("Назови исполнителя и песню")
            }
            command.startsWith("включи ") && !listOf("включи музыку", "включи яндекс музыку", "включи мою музыку", "включи плейлист", "включи радио", "включи звук").any { command.startsWith(it) } -> {
                val query = command.removePrefix("включи ").trim()
                if (query.isNotBlank()) playYandexTrack(query) else speak("Назови исполнителя и песню")
            }
            command.contains("включи музыку") || command == "музыку" || command.contains("поставь музыку") ||
                command.contains("запусти музыку") || command.contains("вруби музыку") ||
                command.contains("включи яндекс музыку") || command.contains("включи мою музыку") ||
                command.contains("мой плейлист") || command.contains("моя музыка") ||
                command.contains("включи плейлист") || command.contains("хочу послушать музыку") ||
                command.contains("давай музыку") || command.contains("музыкальный режим") -> {
                openMyMusic()
            }
            command == "пауза" || command == "стоп" || command == "замолчи музыку" ||
                command.contains("поставь на паузу") || command.contains("приостанови") -> {
                sendMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
                speak("Музыка на паузе")
            }
            command == "продолжи" || command == "играй" || command == "возобнови" ||
                command.contains("продолжи музыку") || command.contains("снова включи музыку") ||
                command.contains("снимай с паузы") -> sendMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
            command == "дальше" || command.contains("следующий трек") || command.contains("следующую песню") ||
                command.contains("переключи песню") || command.contains("что-нибудь следующее") -> sendMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_NEXT)
            command == "назад" || command.contains("предыдущий трек") || command.contains("предыдущую песню") ||
                command.contains("верни предыдущую") -> sendMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            command == "громче" || command.contains("увеличь громкость") || command.contains("сделай погромче") ||
                command.contains("добавь звук") || command.contains("прибавь звук") -> adjustVolume(AudioManager.ADJUST_RAISE)
            command == "тише" || command.contains("уменьши громкость") || command.contains("сделай потише") ||
                command.contains("убавь звук") || command.contains("убавь громкость") -> adjustVolume(AudioManager.ADJUST_LOWER)
            command.contains("выключи звук") || command.contains("без звука") || command == "мут" ->
                getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            command.contains("включи звук") || command.contains("верни звук") || command == "анмут" ->
                getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
            command.contains("режим прозрачности") || command.contains("включи прозрачность") -> {
                try { speak(CmfBudsPro2Anc.setMode("transparency")) }
                catch (e: Exception) { speak(e.message ?: "Не получилось переключить режим наушников") }
            }
            command.contains("адаптивное шумоподавление") || command.contains("адаптивный режим") -> {
                try { speak(CmfBudsPro2Anc.setMode("adaptive")) }
                catch (e: Exception) { speak(e.message ?: "Не получилось переключить режим наушников") }
            }
            command.contains("среднее шумоподавление") || command.contains("средний уровень шумоподавления") -> {
                try { speak(CmfBudsPro2Anc.setMode("mid")) }
                catch (e: Exception) { speak(e.message ?: "Не получилось переключить режим наушников") }
            }
            command.contains("низкое шумоподавление") || command.contains("низкий уровень шумоподавления") -> {
                try { speak(CmfBudsPro2Anc.setMode("low")) }
                catch (e: Exception) { speak(e.message ?: "Не получилось переключить режим наушников") }
            }
            command.contains("выключи шумоподавление") || command.contains("отключи шумоподавление") -> {
                try { speak(CmfBudsPro2Anc.setMode("off")) }
                catch (e: Exception) { speak(e.message ?: "Не получилось переключить режим наушников") }
            }
            command.contains("включи шумоподавление") || command.contains("максимальное шумоподавление") || command.contains("сильное шумоподавление") -> {
                try { speak(CmfBudsPro2Anc.setMode("high")) }
                catch (e: Exception) { speak(e.message ?: "Не получилось переключить режим наушников") }
            }
            command.contains("поставь таймер") || command.startsWith("таймер") -> {
                val minutes = Regex("(\\d+)").find(command)?.value?.toIntOrNull() ?: 5
                try { startActivity(Intent(android.provider.AlarmClock.ACTION_SET_TIMER).putExtra(android.provider.AlarmClock.EXTRA_LENGTH, minutes * 60).putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (_: Exception) { speak("Не получилось поставить таймер") }
            }
            command.contains("будильник") -> openIntent(Intent(android.provider.AlarmClock.ACTION_SET_ALARM), "Не получилось открыть будильник")
            command.contains("настройки") -> openIntent(Intent(android.provider.Settings.ACTION_SETTINGS), "Не получилось открыть настройки")
            command.contains("блютуз") || command.contains("bluetooth") -> openIntent(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS), "Не получилось открыть Bluetooth")
            listOf("позвони ", "позвони мне ", "набери ", "наберёшь ", "наберешь ",
                "сделай звонок ", "позвони контакту ", "позвони на номер ").any { command.startsWith(it) } -> {
                val requested = command
                    .removePrefix("позвони мне ").removePrefix("позвони контакту ")
                    .removePrefix("позвони на номер ").removePrefix("сделай звонок ")
                    .removePrefix("позвони ").removePrefix("наберёшь ").removePrefix("наберешь ")
                    .removePrefix("набери ").trim()
                    .removePrefix("контакту ").trim()
                val number = requested.replace(Regex("[^+0-9]"), "")
                if (number.length >= 5) {
                    if (checkSelfPermission(android.Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                        speak("Звоню")
                        openIntent(Intent(Intent.ACTION_CALL, Uri.parse("tel:$number")), "Не получилось начать вызов")
                    } else speak("Разреши ALICE BUDS совершать звонки в настройках разрешений")
                } else if (requested.isNotBlank()) {
                    callContactByName(requested)
                } else speak("Кому позвонить? Назови имя контакта")
            }
            command.startsWith("отправь сообщение ") || command.startsWith("напиши смс ") -> {
                val payload = command.substringAfter("сообщение ").ifBlank { command.substringAfter("смс ") }
                val number = Regex("\\+?[0-9][0-9() -]{4,}").find(payload)?.value?.replace(Regex("[^+0-9]"), "")
                val body = if (number != null) payload.replace(Regex("\\+?[0-9][0-9() -]{4,}"), "").trim() else ""
                if (number != null && body.isNotBlank()) {
                    val sms = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).putExtra("sms_body", body)
                    openIntent(sms, "Не получилось открыть сообщения")
                } else speak("Скажи: напиши смс, номер телефона, затем текст сообщения")
            }
            command.startsWith("построй маршрут до ") || command.startsWith("как добраться до ") || command.startsWith("навигация до ") -> {
                val destination = command.substringAfter(" до ").trim()
                if (destination.isNotBlank()) openIntent(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(destination))), "Не получилось открыть навигацию")
            }
            command.startsWith("погода") || command.contains("какая погода") ||
                command.contains("сколько градусов") || command.contains("какая температура") ||
                command.contains("будет ли дождь") || command.contains("идёт ли дождь") ||
                command.contains("идет ли дождь") || command.contains("будет снег") ||
                command.contains("что сейчас на улице") || command.contains("что на улице") ||
                command.contains("нужен ли зонт") || command.contains("какая там погода") -> {
                val city = Regex("\\bв\\s+(.+)$").find(command)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                answerWeather(city)
            }
            command.startsWith("ответь ") || command.startsWith("что такое ") || command.startsWith("почему ") || command.startsWith("кто такой ") || command.startsWith("кто такая ") || command.startsWith("расскажи про ") || command.startsWith("объясни ") -> {
                val question = command.removePrefix("ответь ").removePrefix("расскажи про ").removePrefix("объясни ").trim()
                answerQuestion(question)
            }
            command.startsWith("найди ") || command.startsWith("поищи ") || command.startsWith("загугли ") -> {
                val query = command.substringAfter(' ').trim()
                try { startActivity(Intent(Intent.ACTION_WEB_SEARCH).putExtra("query", query).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { speak("Не получилось выполнить поиск") }
            }
            command.startsWith("открой ") || command.startsWith("запусти ") ||
                command.startsWith("перейди в ") || command.startsWith("вруби приложение ") ||
                command.startsWith("зайди в ") -> openNamedApp(command.substringAfter(' ').trim()
                    .removePrefix("приложение ").removePrefix("мне ").removePrefix("в ").trim())
            command.contains("открой камеру") || command == "камера" -> openIntent(Intent("android.media.action.IMAGE_CAPTURE"), "Не получилось открыть камеру")
            command.contains("который час") || command.contains("сколько времени") || command.contains("текущее время") || command == "время" -> speak("Сейчас ${java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date())}")
            command.contains("какая дата") || command.contains("какое сегодня число") || command.contains("сегодняшняя дата") || command == "дата" -> speak(java.text.SimpleDateFormat("d MMMM yyyy года", Locale("ru", "RU")).format(java.util.Date()))
            command.contains("сколько зарядки") || command.contains("уровень батареи") || command.contains("сколько батареи") ||
                command.contains("сколько процентов телефона") || command.contains("заряд телефона") || command == "батарея" -> {
                val battery = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = battery?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = battery?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
                val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
                speak(if (percent >= 0) "Заряд батареи $percent процентов" else "Не удалось узнать заряд батареи")
            }
            command.contains("расскажи факт") || command.contains("интересный факт") || command.contains("удиви меня") || command.contains("скажи что-нибудь интересное") -> {
                val facts = listOf("У осьминога три сердца.", "Мёд при правильном хранении может оставаться пригодным очень долго.", "Бананы с ботанической точки зрения относятся к ягодам.", "У акул скелет состоит из хряща, а не из костей.", "На Венере сутки длиннее её года.")
                speak(facts.random())
            }
            command.contains("расскажи шутку") || command.contains("пошути") || command.contains("развесели меня") -> {
                val jokes = listOf("Почему программист не любит природу? Там слишком много багов.", "Компьютер попросил чай. Ему сказали: сначала обновись.", "Почему микрофон такой спокойный? Он всегда держит волну.")
                speak(jokes.random())
            }
            command.contains("доброе утро") -> speak("Доброе утро! Пусть день будет удачным.")
            command.contains("спокойной ночи") -> speak("Спокойной ночи. Хорошего отдыха.")
            else -> interpretUnknownCommand(command)
        }
        updateNotification("Готов. Скажи «Алиса».")
    }


    private fun interpretUnknownCommand(command: String) {
        thread(name = "AliceBudsIntentRouter") {
            val parsed = try {
                if (LocalAiBridge.isModelReady(this@WakeWordService)) {
                    LocalAiBridge.interpretCommand(this@WakeWordService, command)
                } else {
                    LocalAiBridge.CommandIntent("unknown")
                }
            } catch (_: Exception) {
                LocalAiBridge.CommandIntent("unknown")
            }
            when (parsed.intent) {
                "weather" -> answerWeather(parsed.value)
                "play_music" -> if (parsed.value.isNotBlank()) playYandexTrack(parsed.value)
                    else speak("Какую песню или исполнителя включить?")
                "call_contact" -> if (parsed.value.isNotBlank()) callContactByName(parsed.value)
                    else speak("Кому позвонить? Назови имя контакта.")
                "open_app" -> if (parsed.value.isNotBlank()) openNamedApp(parsed.value)
                    else speak("Какое приложение открыть?")
                "set_timer" -> {
                    val minutes = Regex("\\d+").find(parsed.value)?.value?.toIntOrNull()
                    if (minutes != null && minutes in 1..1440) {
                        try {
                            startActivity(Intent(android.provider.AlarmClock.ACTION_SET_TIMER)
                                .putExtra(android.provider.AlarmClock.EXTRA_LENGTH, minutes * 60)
                                .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            speak("Ставлю таймер на $minutes минут")
                        } catch (_: Exception) { speak("Не получилось поставить таймер") }
                    } else speak("На сколько минут поставить таймер?")
                }
                "time" -> speak("Сейчас ${java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date())}")
                "battery" -> {
                    val battery = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    val level = battery?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
                    val scale = battery?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
                    val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
                    speak(if (percent >= 0) "Заряд батареи $percent процентов" else "Не удалось узнать заряд батареи")
                }
                "web_search" -> if (parsed.value.isNotBlank()) {
                    try {
                        startActivity(Intent(Intent.ACTION_WEB_SEARCH).putExtra("query", parsed.value)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) { speak("Не получилось выполнить поиск") }
                } else speak("Что именно найти в интернете?")
                "question" -> answerQuestion(parsed.value.ifBlank { command })
                else -> {
                    if (LocalAiBridge.isModelReady(this@WakeWordService)) {
                        answerQuestion(command)
                    } else {
                        speak("Я пока не поняла команду. Установи локальную модель ИИ в разделе «Ещё», и я смогу понимать свободные формулировки.")
                    }
                }
            }
        }
    }

    private fun answerQuestion(question: String) {
        thread(name = "AliceBudsAnswer") {
            try {
                if (!LocalAiBridge.isModelReady(this)) {
                    speak("Для умных ответов мне нужна локальная модель ИИ. Сейчас она не установлена. Открой раздел ИИ в приложении и загрузи модель. Обычные команды управления телефоном и музыкой продолжают работать.")
                    updateNotification("ИИ не установлен — команды управления доступны")
                    return@thread
                }
                updateNotification("Думаю локально…")
                val localAnswer = LocalAiBridge.answer(this, question)
                if (localAnswer.isBlank()) {
                    speak("Не получилось сформировать ответ. Попробуй спросить иначе.")
                } else {
                    speak(localAnswer)
                    waitingForCommand = true
                    commandDeadline = SystemClock.elapsedRealtime() + 60000L
                    updateNotification("Режим разговора активен ещё 60 секунд после последней реплики.")
                }
            } catch (_: Exception) {
                speak("Не получилось получить ответ от локального ИИ. Проверь, что модель полностью загружена.")
            } finally {
                updateNotification(if (waitingForCommand) "Продолжай разговор…" else "Готов. Скажи «Алиса».")
            }
        }
    }

    private fun answerWeather(city: String) {
        thread(name = "AliceBudsWeather") {
            try {
                updateNotification("Уточняю погоду…")
                val locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
                val locationName: String
                val lat: Double
                val lon: Double
                if (city.isBlank()) {
                    val hasFine = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    val hasCoarse = checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (!hasFine && !hasCoarse) {
                        speak("Чтобы узнать погоду здесь, разреши доступ к местоположению в настройках приложения.")
                        return@thread
                    }
                    val last = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                        .asSequence().filter { try { locationManager.isProviderEnabled(it) } catch (_: Exception) { false } }
                        .mapNotNull { provider -> try { locationManager.getLastKnownLocation(provider) } catch (_: SecurityException) { null } }
                        .maxByOrNull { it.time }
                    if (last == null) {
                        speak("Не удалось определить местоположение. Включи геолокацию и попробуй ещё раз.")
                        return@thread
                    }
                    lat = last.latitude
                    lon = last.longitude
                    locationName = "твоём текущем месте"
                } else {
                    val place = city
                    val encoded = java.net.URLEncoder.encode(place, "UTF-8")
                    val geo = readJson(URL("https://geocoding-api.open-meteo.com/v1/search?name=" + encoded + "&count=1&language=ru&format=json"))
                    val found = geo.optJSONArray("results")?.optJSONObject(0)
                    if (found == null) {
                        speak("Не нашла такой город. Попробуй назвать его ещё раз.")
                        return@thread
                    }
                    lat = found.getDouble("latitude")
                    lon = found.getDouble("longitude")
                    locationName = found.optString("name", place)
                }
                val data = readJson(URL("https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon + "&current=temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,weather_code&timezone=auto"))
                val current = data.getJSONObject("current")
                val temp = current.optDouble("temperature_2m").toInt()
                val feels = current.optDouble("apparent_temperature").toInt()
                val humidity = current.optInt("relative_humidity_2m")
                val wind = current.optDouble("wind_speed_10m").toInt()
                val code = current.optInt("weather_code")
                val sky = when (code) {
                    0 -> "ясно"; 1, 2 -> "малооблачно"; 3 -> "пасмурно"
                    45, 48 -> "туман"; in 51..57 -> "морось"
                    in 61..67, in 80..82 -> "дождь"; in 71..77, in 85..86 -> "снег"
                    in 95..99 -> "гроза"; else -> "переменная погода"
                }
                speak("Погода в " + locationName + ": " + sky + ", " + temp + " градусов, ощущается как " + feels + ", влажность " + humidity + " процентов, ветер " + wind + " километров в час.")
            } catch (_: Exception) {
                speak("Не получилось получить погоду. Проверь подключение к интернету.")
            } finally { updateNotification("Готов. Скажи «Алиса».") }
        }
    }

    private fun readJson(url: URL): JSONObject {
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 7000
        connection.readTimeout = 9000
        connection.setRequestProperty("User-Agent", "AliceBuds/0.9 Android")
        return try {
            if (connection.responseCode !in 200..299) throw IllegalStateException("HTTP error")
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally { connection.disconnect() }
    }

    private fun playYandexTrack(query: String) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) {
            speak("Назови название песни или исполнителя")
            return
        }
        speak("Ищу в Яндекс Музыке: $cleanQuery")
        thread(name = "AliceYandexMusicSearch") {
            if (!YandexMusicNotificationListener.hasAccess(this@WakeWordService)) {
                speak("Чтобы управлять Яндекс Музыкой без переключения экрана, разреши доступ к уведомлениям для ALICE BUDS. Открываю настройки.")
                openIntent(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), "Не получилось открыть настройки доступа к уведомлениям")
                return@thread
            }
            // Keep the current app (for example a game) in foreground whenever
            // Yandex exposes an active media session that accepts voice search.
            if (YandexMusicPlayback.hasActiveSession(this@WakeWordService)) {
                val before = YandexMusicPlayback.currentTrack(this@WakeWordService)
                val accepted = YandexMusicPlayback.playFromSearch(this@WakeWordService, cleanQuery)
                if (accepted) {
                    var updatedTrack: String? = null
                    val queryWords = cleanQuery.lowercase(Locale("ru"))
                        .replace('ё', 'е')
                        .split(Regex("[^A-Za-zА-Яа-яЁё0-9]+"))
                        .filter { it.length > 1 }
                    for (attempt in 0 until 10) {
                        Thread.sleep(500L)
                        val current = YandexMusicPlayback.currentTrack(this@WakeWordService)
                        val normalizedCurrent = current.orEmpty().lowercase(Locale("ru")).replace('ё', 'е')
                        val matchesRequestedTrack = queryWords.isNotEmpty() &&
                            queryWords.all { normalizedCurrent.contains(it) }
                        if (!current.isNullOrBlank() && (current != before || matchesRequestedTrack)) {
                            updatedTrack = current
                            break
                        }
                    }
                    if (!updatedTrack.isNullOrBlank()) {
                        speak("Включаю $updatedTrack")
                    } else {
                        speak("Яндекс Музыка не подтвердила поиск в фоне. Не переключаю тебя из текущего приложения. Открой Яндекс Музыку один раз и повтори команду.")
                    }
                } else {
                    speak("Не удалось передать поиск в Яндекс Музыку в фоне")
                }
                return@thread
            }

            // No accessible Yandex session: resolve a track and launch Yandex.
            var connection: HttpURLConnection? = null
            try {
                val encoded = java.net.URLEncoder.encode(cleanQuery, "UTF-8")
                val url = URL("https://api.music.yandex.net/search?text=$encoded&type=track&page=0")
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12000
                    readTimeout = 15000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "YandexMusicAndroid/24023621")
                }
                if (connection.responseCode !in 200..299) throw IllegalStateException("search http " + connection.responseCode)
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val root = JSONObject(body)
                val result = root.optJSONObject("result") ?: root
                val results = result.optJSONObject("tracks")?.optJSONArray("results")
                if (results == null || results.length() == 0) {
                    speak("Не нашла такую песню в Яндекс Музыке")
                    return@thread
                }

                fun normalize(value: String): String =
                    value.lowercase(Locale("ru"))
                        .replace('ё', 'е')
                        .replace(Regex("[^A-Za-zА-Яа-яЁё0-9 ]"), " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()

                val wanted = normalize(cleanQuery)
                val wantedTokens = wanted.split(" ").filter { it.length > 1 }.toSet()
                var selected: JSONObject? = null
                var bestScore = 0.0
                var secondScore = 0.0
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val title = item.optString("title", "")
                    val artists = item.optJSONArray("artists")
                    val artistName = if (artists != null && artists.length() > 0)
                        artists.optJSONObject(0)?.optString("name", "") ?: "" else ""
                    val candidate = normalize("$artistName $title")
                    val candidateTokens = candidate.split(" ").filter { it.length > 1 }.toSet()
                    val overlap = if (wantedTokens.isEmpty()) 0.0 else
                        wantedTokens.intersect(candidateTokens).size.toDouble() / wantedTokens.size
                    val score = when {
                        candidate == wanted -> 1.0
                        candidate.contains(wanted) || wanted.contains(candidate) -> 0.96
                        else -> overlap
                    }
                    if (score > bestScore) {
                        secondScore = bestScore
                        bestScore = score
                        selected = item
                    } else if (score > secondScore) {
                        secondScore = score
                    }
                }
                if (selected == null || bestScore < 0.55 || (bestScore < 0.85 && bestScore - secondScore < 0.12)) {
                    speak("Нашла несколько похожих вариантов. Назови песню вместе с исполнителем точнее")
                    return@thread
                }

                val track = selected
                val trackId = track.optString("id", "")
                val albums = track.optJSONArray("albums")
                val albumId = if (albums != null && albums.length() > 0)
                    albums.optJSONObject(0)?.optString("id", "") ?: "" else ""
                if (trackId.isBlank() || albumId.isBlank()) {
                    speak("Нашла песню, но не смогла открыть её в приложении")
                    return@thread
                }
                val title = track.optString("title", "эту песню")
                val artists = track.optJSONArray("artists")
                val artist = if (artists != null && artists.length() > 0)
                    artists.optJSONObject(0)?.optString("name", "") ?: "" else ""
                val deepLink = Uri.parse("yandexmusic://album/$albumId/track/$trackId?play=true")
                val intent = Intent(Intent.ACTION_VIEW, deepLink)
                    .setPackage("ru.yandex.music")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    startActivity(intent)
                    speak("Включаю $title, $artist")
                } catch (_: Exception) {
                    speak("Не получилось открыть выбранную песню в Яндекс Музыке")
                }
            } catch (_: Exception) {
                speak("Не удалось найти песню. Проверь подключение к интернету и попробуй ещё раз")
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun openMyMusic() {
        // Generic "включи музыку" now starts the personal Wave instead of a
        // hard-coded playlist belonging to a single account.
        openYandexMyWave()
    }

    private fun openYandexMyWave() {
        when (YandexMusicLikeService.openMyWave(this)) {
            "started" -> {
                speak("Запускаю твою Мою волну")
                thread(name = "AliceYandexWavePlay") {
                    Thread.sleep(2300)
                    sendMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
                }
            }
            "fallback" -> {
                speak("Открыла Яндекс Музыку. Переключаю на Мою волну")
                thread(name = "AliceYandexWaveFallback") {
                    Thread.sleep(2100)
                    sendMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
                }
            }
            else -> speak("Не нашла установленное приложение Яндекс Музыка")
        }
    }

    private fun openYandexLikedTracks() {
        when (YandexMusicLikeService.openLikedTracks(this)) {
            "started" -> {
                speak("Открываю твою коллекцию Мне нравится")
                thread(name = "AliceYandexLikedPlay") {
                    // Accessibility navigation opens Collection, then the liked
                    // playlist. Start playback after those screen transitions.
                    Thread.sleep(2500)
                    sendMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
                }
            }
            "disabled" -> {
                speak("Чтобы открыть Мне нравится, включи службу ALICE BUDS в специальных возможностях Android")
                openIntent(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS), "Не получилось открыть специальные возможности")
            }
            else -> speak("Не нашла установленное приложение Яндекс Музыка")
        }
    }

    private fun monitorLongMusicSession() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastMusicCheckAt < 5000L) return
        lastMusicCheckAt = now

        // Only count an active Yandex Music media session, not other audio apps.
        val yandexPlaying = YandexMusicPlayback.isPlaying(this)
        if (!yandexPlaying) {
            musicStartedAt = 0L
            return
        }
        if (musicStartedAt == 0L) musicStartedAt = now
        recordMusicHabit()

        val today = java.text.SimpleDateFormat("yyyyMMdd", Locale.US).format(java.util.Date())
        val prefs = getSharedPreferences("alice_buds_preferences", MODE_PRIVATE)
        if (prefs.getString("music_offer_day", "") == today) return

        val listenedFor = now - musicStartedAt
        if (listenedFor >= 60L * 60L * 1000L && !waitingForMusicOfferAnswer) {
            // Save before asking: if the user says nothing, it still counts as today's offer.
            prefs.edit().putString("music_offer_day", today).apply()
            waitingForMusicOfferAnswer = true
            musicOfferDeadline = now + 15000L
            speak("Ты уже больше часа слушаешь Яндекс Музыку. Хочешь интересный факт или короткую новость?")
        }
    }

    private fun recordMusicHabit() {
        val track = YandexMusicPlayback.currentTrack(this) ?: return
        if (track == lastRecordedTrack) return
        lastRecordedTrack = track
        val artist = YandexMusicPlayback.currentArtist(this) ?: return
        val prefs = getSharedPreferences("alice_buds_preferences", MODE_PRIVATE)
        val counts = try { JSONObject(prefs.getString("music_artist_counts", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        counts.put(artist, counts.optInt(artist, 0) + 1)
        prefs.edit().putString("music_artist_counts", counts.toString()).putString("music_last_track", track).apply()
    }

    private fun musicHabitSummary(): String {
        val prefs = getSharedPreferences("alice_buds_preferences", MODE_PRIVATE)
        val counts = try { JSONObject(prefs.getString("music_artist_counts", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        var bestArtist = ""
        var bestCount = 0
        val keys = counts.keys()
        while (keys.hasNext()) {
            val artist = keys.next()
            val count = counts.optInt(artist, 0)
            if (count > bestCount) { bestArtist = artist; bestCount = count }
        }
        return if (bestArtist.isNotBlank()) {
            "По истории прослушивания чаще всего встречался исполнитель $bestArtist. Я запоминаю только названия треков и исполнителей локально на телефоне."
        } else {
            "Пока мало истории прослушивания. Послушай немного Яндекс Музыку, и я смогу заметить, какие исполнители повторяются чаще."
        }
    }

    private fun readNotifications() {
        if (!YandexMusicNotificationListener.hasAccess(this)) {
            speak("Чтобы читать уведомления, сначала разреши доступ ALICE BUDS в настройках.")
            openIntent(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), "Не получилось открыть настройки уведомлений")
            return
        }
        val items = YandexMusicNotificationListener.consumeLatest(this, 4)
        if (items.isEmpty()) {
            speak("Новых уведомлений для чтения пока нет.")
            return
        }
        speak("Последние уведомления. " + items.joinToString(". ") { it.take(180) })
    }

    private fun reportHeadphoneStatus() {
        val adapter = try { android.bluetooth.BluetoothAdapter.getDefaultAdapter() } catch (_: Exception) { null }
        val connected = try {
            adapter != null && (
                adapter.getProfileConnectionState(android.bluetooth.BluetoothProfile.A2DP) == android.bluetooth.BluetoothProfile.STATE_CONNECTED ||
                adapter.getProfileConnectionState(android.bluetooth.BluetoothProfile.HEADSET) == android.bluetooth.BluetoothProfile.STATE_CONNECTED
            )
        } catch (_: Exception) { false }
        val battery = YandexMusicNotificationListener.batteryHint()
        val message = when {
            connected && battery != null -> "Bluetooth-аудио подключено. Последний известный заряд наушников: $battery. Шумоподавление можно переключать голосом."
            connected -> "Bluetooth-аудио подключено. Android не передал точный заряд наушников. Шумоподавление и прозрачность можно переключать голосом."
            else -> "Сейчас не вижу активного Bluetooth-аудиоподключения. Проверь, подключены ли наушники."
        }
        speak(message)
    }

    private fun answerSmartContext() {
        thread(name = "AliceBudsContext") {
            val time = java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date())
            val date = java.text.SimpleDateFormat("d MMMM", Locale("ru", "RU")).format(java.util.Date())
            val track = YandexMusicPlayback.currentTrack(this)
            val weather = fetchCurrentWeatherSummary()
            val music = track?.let { "Сейчас играет $it." } ?: "Сейчас музыка не определяется."
            speak("Сейчас $time, $date. $weather $music")
        }
    }

    private fun dailyBriefing() {
        thread(name = "AliceBudsDailyBriefing") {
            updateNotification("Готовлю короткую сводку…")
            val time = java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date())
            val date = java.text.SimpleDateFormat("EEEE, d MMMM", Locale("ru", "RU")).format(java.util.Date())
            val weather = fetchCurrentWeatherSummary()
            val news = loadShortNewsOrFact()
            speak("Твоя сводка. Сегодня $date, сейчас $time. $weather $news")
            updateNotification("Готов. Скажи «Алиса».")
        }
    }

    private fun fetchCurrentWeatherSummary(): String {
        return try {
            val hasFine = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val hasCoarse = checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (!hasFine && !hasCoarse) return "Погоду по местоположению можно добавить, если разрешишь геолокацию."
            val manager = getSystemService(LOCATION_SERVICE) as LocationManager
            val location = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                .asSequence().filter { try { manager.isProviderEnabled(it) } catch (_: Exception) { false } }
                .mapNotNull { provider -> try { manager.getLastKnownLocation(provider) } catch (_: SecurityException) { null } }
                .maxByOrNull { it.time } ?: return "Не удалось определить текущее местоположение для погоды."
            val data = readJson(URL("https://api.open-meteo.com/v1/forecast?latitude=${location.latitude}&longitude=${location.longitude}&current=temperature_2m,apparent_temperature,weather_code&timezone=auto"))
            val current = data.getJSONObject("current")
            val temp = current.optDouble("temperature_2m").toInt()
            val feels = current.optDouble("apparent_temperature").toInt()
            val sky = when (current.optInt("weather_code")) {
                0 -> "ясно"; 1, 2 -> "малооблачно"; 3 -> "пасмурно"
                45, 48 -> "туман"; in 51..67, in 80..82 -> "дождь"
                in 71..77, in 85..86 -> "снег"; in 95..99 -> "гроза"
                else -> "переменная погода"
            }
            "По текущему местоположению: $sky, $temp градусов, ощущается как $feels."
        } catch (_: Exception) {
            "Не получилось получить погоду. Проверь подключение к интернету."
        }
    }

    private fun loadShortNewsOrFact(): String {
        try {
            val url = URL("https://news.google.com/rss/headlines/section/topic/TECHNOLOGY?hl=ru&gl=RU&ceid=RU:ru")
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.setRequestProperty("User-Agent", "ALICE-BUDS/0.15")
            val xml = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            connection.disconnect()
            val title = Regex("<item[\\s\\S]*?<title>(.*?)</title>", RegexOption.IGNORE_CASE)
                .find(xml)?.groupValues?.getOrNull(1)
                ?.replace("<![CDATA[", "")?.replace("]]>", "")
                ?.replace("&amp;", "&").orEmpty()
                .replace("&quot;", "\"").replace("&apos;", "'")
                .replace("&lt;", "меньше ").replace("&gt;", " больше ")
                .replace(Regex("<[^>]+>"), "").trim()
            if (title.isNotBlank()) return "Короткая новость из мира технологий. $title"
        } catch (_: Exception) {}

        val facts = listOf(
            "Интересный факт: у осьминога три сердца, а кровь имеет голубоватый оттенок.",
            "Интересный факт: сутки на Венере длиннее её года.",
            "Интересный факт: у бананов с ботанической точки зрения ягоды, а клубника — нет.",
            "Интересный факт: мёд при правильном хранении может сохраняться очень долго.",
            "Интересный факт: у акул скелет состоит не из костей, а из хряща."
        )
        val index = (SystemClock.elapsedRealtime() % facts.size).toInt()
        return facts[index]
    }

    private fun announceHourlyTimeIfNeeded() {
        val calendar = Calendar.getInstance()
        if (calendar.get(Calendar.MINUTE) != 0) return
        val hourKey = "${calendar.get(Calendar.YEAR)}-${calendar.get(Calendar.DAY_OF_YEAR)}-${calendar.get(Calendar.HOUR_OF_DAY)}"
        if (hourKey == lastHourlyAnnouncement) return
        lastHourlyAnnouncement = hourKey
        val time = java.text.SimpleDateFormat("H:mm", Locale.getDefault()).format(calendar.time)
        speak("Сейчас $time")
    }

    private fun openNamedApp(name: String) {
        val requested = name.lowercase(Locale("ru")).trim()
            .removePrefix("приложение ").removePrefix("мне ").removePrefix("в ").trim()
        val known = listOf(
            listOf("телеграм", "telegram", "телегу") to listOf("org.telegram.messenger"),
            listOf("ютуб", "youtube") to listOf("com.google.android.youtube"),
            listOf("яндекс музыка", "музыку") to listOf("ru.yandex.music"),
            listOf("яндекс браузер") to listOf("ru.yandex.browser"),
            listOf("яндекс") to listOf("com.yandex.searchapp"),
            listOf("браузер", "хром", "chrome") to listOf("com.android.chrome"),
            listOf("камера", "фотоаппарат") to listOf("com.android.camera", "com.google.android.GoogleCamera"),
            listOf("настройки") to listOf("com.android.settings"),
            listOf("nothing x", "наушники") to listOf("com.nothing.smartcenter"),
            listOf("whatsapp", "ватсап", "вотсап") to listOf("com.whatsapp"),
            listOf("discord", "дискорд") to listOf("com.discord"),
            listOf("тикток", "tiktok") to listOf("com.zhiliaoapp.musically"),
            listOf("инстаграм", "instagram") to listOf("com.instagram.android"),
            listOf("спотифай", "spotify") to listOf("com.spotify.music"),
            listOf("карты", "google maps", "гугл карты", "карты гугл") to listOf("com.google.android.apps.maps"),
            listOf("почту", "gmail", "почта") to listOf("com.google.android.gm"),
            listOf("калькулятор", "посчитать") to listOf("com.google.android.calculator", "com.miui.calculator"),
            listOf("часы", "будильник") to listOf("com.google.android.deskclock", "com.android.deskclock"),
            listOf("галерею", "фото", "галерея") to listOf("com.google.android.apps.photos", "com.miui.gallery"),
            listOf("файлы", "проводник", "файловый менеджер") to listOf("com.google.android.documentsui", "com.mi.android.globalFileexplorer"),
            listOf("контакты", "адресную книгу") to listOf("com.google.android.contacts", "com.android.contacts"),
            listOf("телефон", "звонилку") to listOf("com.google.android.dialer", "com.android.dialer"),
            listOf("сообщения", "смс") to listOf("com.google.android.apps.messaging", "com.android.mms")
        )
        val entry = known.firstOrNull { (aliases, _) -> aliases.any { requested.contains(it) } }
        if (entry != null && launchFirst(*entry.second.toTypedArray())) return

        // Fall back to the installed launchable apps list, matching the actual app label.
        try {
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            @Suppress("DEPRECATION")
            val candidates = packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            val match = candidates.firstOrNull { info ->
                val label = info.loadLabel(packageManager).toString().lowercase(Locale("ru"))
                label.contains(requested) || requested.contains(label)
            }
            if (match != null) {
                val launch = packageManager.getLaunchIntentForPackage(match.activityInfo.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launch)
                    return
                }
            }
        } catch (_: Exception) {}
        speak("Не нашла приложение с названием $requested")
    }

    private fun callContactByName(requestedName: String) {
        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            speak("Мне нужен доступ к контактам. Разреши его для ALICE BUDS в настройках приложений")
            return
        }
        try {
            fun normalize(value: String): String = value.lowercase(Locale("ru"))
                .replace("ё", "е")
                .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
                .trim()
                .replace(Regex("\\s+"), " ")

            val rawWanted = normalize(requestedName)
            val wanted = when (rawWanted) {
                "маме", "мам", "мамочке" -> "мама"
                "папе", "пап", "папочке" -> "папа"
                "бабушке" -> "бабушка"
                "дедушке" -> "дедушка"
                "брату" -> "брат"
                "сестре" -> "сестра"
                else -> rawWanted
            }
            if (wanted.isBlank()) {
                speak("Не расслышала имя. Скажи, кому позвонить")
                return
            }

            val matches = linkedMapOf<String, Pair<String, Int>>()
            val cursor = contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null, null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE ASC"
            )
            cursor?.use {
                while (it.moveToNext()) {
                    val display = it.getString(0) ?: continue
                    val rawNumber = it.getString(1) ?: continue
                    val normalized = normalize(display)
                    val nameTokens = normalized.split(" ").filter { token -> token.isNotBlank() }
                    val queryTokens = wanted.split(" ").filter { token -> token.isNotBlank() }
                    val score = when {
                        normalized == wanted -> 100
                        normalized.startsWith("$wanted ") -> 90
                        nameTokens.size >= queryTokens.size && queryTokens.all { q -> nameTokens.any { it == q } } -> 80
                        normalized.contains(" $wanted ") || normalized.endsWith(" $wanted") -> 70
                        else -> 0
                    }
                    if (score > 0) {
                        val dialable = rawNumber.replace(Regex("[^+0-9]"), "")
                        if (dialable.isNotBlank()) {
                            val previous = matches[dialable]
                            if (previous == null || score > previous.second) {
                                matches[dialable] = display to score
                            }
                        }
                    }
                }
            }

            if (matches.isEmpty()) {
                speak("Не нашла контакт $requestedName. Попробуй назвать имя и фамилию или скажи номер")
                return
            }
            val bestScore = matches.values.maxOf { it.second }
            val best = matches.filterValues { it.second == bestScore }
            if (best.size > 1) {
                val names = best.values.map { it.first }.distinct().take(3)
                speak("Нашла несколько подходящих контактов: ${names.joinToString(", ")}. Назови имя и фамилию")
                return
            }

            val (number, person) = best.entries.first()
            if (checkSelfPermission(android.Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
                speak("Для звонка разреши ALICE BUDS совершать звонки в настройках разрешений")
                return
            }
            speak("Звоню: $person")
            openIntent(Intent(Intent.ACTION_CALL, Uri.parse("tel:$number")), "Не получилось начать вызов")
        } catch (_: SecurityException) {
            speak("Нет доступа к контактам. Проверь разрешение ALICE BUDS")
        } catch (_: Exception) {
            speak("Не получилось найти контакт. Попробуй назвать его полное имя")
        }
    }

    private fun launchFirst(vararg packages: String): Boolean {
        for (pkg in packages) {
            val launch = packageManager.getLaunchIntentForPackage(pkg) ?: continue
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(launch); return true } catch (_: Exception) {}
        }
        return false
    }

    private fun openIntent(intent: Intent, error: String) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { startActivity(intent) } catch (_: Exception) { speak(error) }
    }

    private fun adjustVolume(direction: Int) {
        getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
    }

    private fun sendMediaKey(keyCode: Int) {
        val handledByYandex = when (keyCode) {
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY -> YandexMusicPlayback.play(this)
            android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> YandexMusicPlayback.pause(this)
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (YandexMusicPlayback.isPlaying(this)) YandexMusicPlayback.pause(this)
                else YandexMusicPlayback.play(this)
            }
            android.view.KeyEvent.KEYCODE_MEDIA_NEXT -> YandexMusicPlayback.next(this)
            android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> YandexMusicPlayback.previous(this)
            else -> false
        }
        if (!handledByYandex) {
            val audio = getSystemService(AudioManager::class.java)
            audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, keyCode))
            audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, keyCode))
        }
    }

    // Short confirmation that a recognized command reached the assistant.
    private fun playHearTone() {
        try {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 22)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 65)
            thread(name = "AliceHearTone") { Thread.sleep(180); tone.release() }
        } catch (_: Exception) {}
    }

    private fun playWakeTone() {
        try {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 28)
            tone.startTone(ToneGenerator.TONE_PROP_ACK, 105)
            thread { Thread.sleep(220); tone.release() }
        } catch (_: Exception) {}
    }

    private fun speak(text: String) {
        publishAssistantState("speaking")
        val engine = tts
        if (engine == null || !ttsReady) {
            synchronized(speechLock) { pendingSpeech = text }
            updateNotification("Распознано. Подготавливаю голосовой ответ…")
            return
        }
        val utteranceId = "alice-${SystemClock.elapsedRealtime()}"
        try {
            // Ask Android to duck music from other apps while the assistant speaks.
            val audio = getSystemService(AudioManager::class.java)
            val request = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener(audioFocusListener)
                .setWillPauseWhenDucked(false)
                .build()
            audioFocusRequest = request
            audio.requestAudioFocus(request)
            latestUtteranceId = utteranceId
            val mode = PersonalAssistantFeatures.currentMode(this)
            val rate = PersonalAssistantFeatures.speechRate(this, mode)
            engine.setSpeechRate(rate)
            engine.setPitch(PersonalAssistantFeatures.speechPitch(this, mode))
            val speechParams = android.os.Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, if (mode == "ночь") 0.65f else 1.0f)
            }
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, speechParams, utteranceId)
        } catch (_: Exception) {
            try { engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId) } catch (_: Exception) {}
        }
    }

    private fun releaseSpeechAudioFocus(utteranceId: String?) {
        if (utteranceId == null || utteranceId != latestUtteranceId) return
        latestUtteranceId = null
        try {
            val request = audioFocusRequest
            if (request != null) getSystemService(AudioManager::class.java).abandonAudioFocusRequest(request)
        } catch (_: Exception) {}
        audioFocusRequest = null
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts
            val languageStatus = engine?.setLanguage(Locale("ru", "RU")) ?: TextToSpeech.LANG_MISSING_DATA
            if (engine == null || languageStatus == TextToSpeech.LANG_MISSING_DATA || languageStatus == TextToSpeech.LANG_NOT_SUPPORTED) {
                ttsReady = false
                updateNotification("Голосовой движок не поддерживает русский язык")
                return
            }
            ttsReady = true
            // Prefer a high-quality Russian voice. Gender labels are unreliable:
            // choosing a voice only because its metadata says "female" can select a
            // low-quality or robotic voice. Prefer a high-quality locally installed
            // voice first, then fall back to the best Russian voice the engine exposes.
            val russianVoices = engine?.voices?.filter { it.locale.language == "ru" }.orEmpty()
            val localRussianVoices = russianVoices.filter { voice ->
                voice.features.none { it.equals(TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS, true) ||
                    it.equals("networkTts", true) }
            }
            val bestVoice = (localRussianVoices.ifEmpty { russianVoices })
                .maxByOrNull { it.quality }
            if (bestVoice != null) engine?.voice = bestVoice
            val mode = PersonalAssistantFeatures.currentMode(this)
            engine?.setSpeechRate(PersonalAssistantFeatures.speechRate(this, mode))
            engine?.setPitch(PersonalAssistantFeatures.speechPitch(this, mode))
            tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { publishAssistantState("speaking") }
                override fun onDone(utteranceId: String?) {
                    releaseSpeechAudioFocus(utteranceId)
                    if (running) publishAssistantState("listening")
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    releaseSpeechAudioFocus(utteranceId)
                    if (running) publishAssistantState("listening")
                }
                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    releaseSpeechAudioFocus(utteranceId)
                    if (running) publishAssistantState("listening")
                }
            })
            val queued = synchronized(speechLock) { pendingSpeech.also { pendingSpeech = null } }
            updateNotification("Голосовой ответ готов")
            if (!queued.isNullOrBlank()) speak(queued)
        } else {
            ttsReady = false
            updateNotification("Не удалось запустить голосовой движок Android")
        }
    }

    private fun installBundledVoskModel(destination: File) {
        val temp = File(filesDir, "vosk-unpack").apply { deleteRecursively(); mkdirs() }
        assets.open("vosk-model-small-ru-0.22.zip").use { asset ->
            ZipInputStream(BufferedInputStream(asset)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val out = File(temp, entry.name).canonicalFile
                    if (!out.path.startsWith(temp.canonicalPath + File.separator)) throw SecurityException("Invalid bundled Vosk archive")
                    if (entry.isDirectory) out.mkdirs() else { out.parentFile?.mkdirs(); FileOutputStream(out).use { zip.copyTo(it) } }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        val nested = temp.listFiles()?.firstOrNull { it.isDirectory } ?: temp
        if (destination.exists()) destination.deleteRecursively()
        if (!nested.renameTo(destination)) nested.copyRecursively(destination, overwrite = true)
        temp.deleteRecursively()
        if (!File(destination, "am").exists()) { destination.deleteRecursively(); throw IllegalStateException("Встроенный русский языковой модуль повреждён") }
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
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("ALICE BUDS активен")
            .setContentText(message).setContentIntent(openIntent).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Выключить", stopIntent).build()).build()
    }

    private fun updateNotification(message: String) {
        try { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message)) } catch (_: Exception) {}
    }

    private fun publishAssistantState(state: String) {
        currentUiState = state
        getSharedPreferences(STATE_PREFS, MODE_PRIVATE).edit().putString(STATE_KEY, state).apply()
    }

    override fun onDestroy() {
        publishAssistantState("off")
        running = false
        try { audioRecord?.stop() } catch (_: Exception) {}
        worker?.interrupt()
        try { recognizer?.close() } catch (_: Exception) {}
        try { model?.close() } catch (_: Exception) {}
        tts?.shutdown()
        try { if (cpuWakeLock?.isHeld == true) cpuWakeLock?.release() } catch (_: Exception) {}
        cpuWakeLock = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "ru.alicebuds.START"
        const val ACTION_STOP = "ru.alicebuds.STOP"
        const val ACTION_QUICK_COMMAND = "ru.alicebuds.QUICK_COMMAND"
        const val EXTRA_COMMAND = "ru.alicebuds.EXTRA_COMMAND"
        const val STATE_PREFS = "alice_assistant_ui"
        const val STATE_KEY = "assistant_state"
        private const val CHANNEL_ID = "alice_buds_voice"
        private const val NOTIFICATION_ID = 412
        private val QUICK_COMMANDS = setOf("стоп", "пауза", "продолжи", "дальше", "назад", "громче", "тише")
    }
}
