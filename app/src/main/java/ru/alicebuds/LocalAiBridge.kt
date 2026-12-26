package ru.alicebuds

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object LocalAiBridge {
    private const val MODEL_URL = "https://huggingface.co/unsloth/Qwen3-4B-Instruct-2507-GGUF/resolve/main/Qwen3-4B-Instruct-2507-Q4_K_M.gguf"
    private const val MODEL_NAME = "Qwen3-4B-Instruct-2507-Q4_K_M.gguf"
    private const val MIN_MODEL_SIZE = 2_400_000_000L
    private val nativeLoaded: Boolean = try { System.loadLibrary("alice_llama"); true } catch (_: UnsatisfiedLinkError) { false } catch (_: SecurityException) { false }
    external fun generateNative(modelPath: String, prompt: String): String
    private val conversation = mutableListOf<Pair<String, String>>()
    fun modelFile(context: Context): File = File(context.filesDir, MODEL_NAME)
    fun isModelReady(context: Context): Boolean = nativeLoaded && modelFile(context).let { it.exists() && it.length() > MIN_MODEL_SIZE }

    suspend fun downloadModel(context: Context, onProgress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val target = modelFile(context)
        if (isModelReady(context)) { onProgress(modelFile(context).length(), modelFile(context).length()); return@withContext }
        val temp = File(context.filesDir, "$MODEL_NAME.part")
        val existing = temp.length()
        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30000
            readTimeout = 90000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "ALICE-BUDS-Android")
            if (existing > 0L) setRequestProperty("Range", "bytes=$existing-")
        }
        try {
            connection.connect()
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                error("Сервер модели ответил: $code. Сохранённая часть не удалена.")
            }
            val append = code == HttpURLConnection.HTTP_PARTIAL && existing > 0L
            val offset = if (append) existing else 0L
            val totalFromRange = Regex("/(\\d+)$").find(connection.getHeaderField("Content-Range").orEmpty())?.groupValues?.getOrNull(1)?.toLongOrNull()
            val responseLength = connection.contentLengthLong
            val total = totalFromRange ?: if (responseLength > 0L) offset + responseLength else -1L
            RandomAccessFile(temp, "rw").use { output ->
                if (!append) output.setLength(0L)
                output.seek(offset)
                connection.inputStream.use { input ->
                    val buffer = ByteArray(256 * 1024)
                    var downloaded = offset
                    onProgress(downloaded, total)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        onProgress(downloaded, total)
                    }
                }
                output.fd.sync()
            }
            if (temp.length() < MIN_MODEL_SIZE) {
                error("Скачано ${temp.length() / 1_000_000} МБ. Часть сохранена — следующая попытка продолжит загрузку.")
            }
            if (target.exists() && !target.delete()) error("Не удалось заменить старый файл модели")
            if (!temp.renameTo(target)) error("Не удалось сохранить модель")
            File(context.filesDir, "qwen2.5-1.5b-instruct-q4_k_m.gguf").delete()
            File(context.filesDir, "qwen2.5-0.5b-instruct-q4_k_m.gguf").delete()
            onProgress(temp.length(), temp.length())
        } finally {
            // Временный файл намеренно сохраняется при любой ошибке для докачки.
            connection.disconnect()
        }
    }

    data class CommandIntent(val intent: String, val value: String = "")

    @Synchronized
    fun answer(context: Context, question: String): String {
        val file = modelFile(context)
        check(nativeLoaded) { "Локальный ИИ недоступен на этой сборке." }
        check(isModelReady(context)) { "Сначала скачай локальную модель ИИ в приложении." }
        val system = """<|im_start|>system
Ты — голосовой помощник ALICE BUDS. Всегда отвечай на русском естественно и понятно. Учитывай историю диалога. Если вопрос требует текущих данных (погода, новости, цены, время), не выдумывай их: скажи, что нужно выполнить соответствующий запрос. Не утверждай, что выполнил действие на телефоне, если этого не было. Обычно отвечай кратко, голосовыми фразами.
<|im_end|>
"""
        val history = conversation.takeLast(6).joinToString("") { (user, assistant) ->
            """<|im_start|>user
$user<|im_end|>
<|im_start|>assistant
$assistant<|im_end|>
"""
        }
        val prompt = system + history + """<|im_start|>user
${question.take(900)}<|im_end|>
<|im_start|>assistant
"""
        val answer = generateNative(file.absolutePath, prompt)
            .replace(Regex("""<\\|im_end\\|>|<\\|im_start\\|>"""), "")
            .trim()
        if (answer.isNotBlank()) {
            conversation.add(question.take(900) to answer.take(1800))
            while (conversation.size > 6) conversation.removeAt(0)
        }
        return answer
    }

    /**
     * Converts varied natural Russian phrasing into a small, allow-listed action.
     * The model can suggest an intent, but only this app's explicit handlers execute it.
     */
    @Synchronized
    fun interpretCommand(context: Context, command: String): CommandIntent {
        val file = modelFile(context)
        check(nativeLoaded && isModelReady(context)) { "Локальная модель не установлена." }
        val prompt = """<|im_start|>system
Ты — классификатор голосовых команд Android-помощника. Понимай русский язык свободно: синонимы, разговорные фразы, ошибки распознавания, падежи, склонения, опечатки и неполные формулировки.
Верни только один JSON-объект без Markdown и без пояснений: {"intent":"...","value":"..."}.
Разрешённые intent:
- weather: пользователь явно спрашивает погоду/температуру/дождь/снег/ветер. value — город, если назван, иначе пустая строка.
- play_music: пользователь явно просит включить/найти/поставить песню, трек, исполнителя или музыку. value — название и/или исполнитель.
- call_contact: пользователь явно просит позвонить/набрать контакт. value — имя или родственная форма имени.
- open_app: пользователь явно просит открыть приложение. value — название приложения.
- set_timer: пользователь явно просит поставить таймер. value — число минут, если оно названо.
- time: спрашивает текущее время.
- battery: спрашивает заряд батареи.
- web_search: явно просит найти информацию в интернете. value — поисковый запрос.
- question: обычный вопрос или просьба что-то объяснить, не требующая действия на телефоне. value — исходный вопрос.
- unknown: если намерение неясно.
Не придумывай город, имя, песню или число. Не выбирай действие, если пользователь только упоминает его без просьбы выполнить. Для звонков intent call_contact допустим только при явной просьбе позвонить/набрать.
<|im_end|>
<|im_start|>user
${command.take(500)}
<|im_end|>
<|im_start|>assistant
"""
        val raw = generateNative(file.absolutePath, prompt).trim()
        val jsonText = Regex("\\{[\\s\\S]*?\\}").find(raw)?.value
            ?: return CommandIntent("unknown")
        return try {
            val json = org.json.JSONObject(jsonText)
            val allowed = setOf("weather", "play_music", "call_contact", "open_app", "set_timer", "time", "battery", "web_search", "question", "unknown")
            val intent = json.optString("intent", "unknown").lowercase(Locale("ru"))
            CommandIntent(if (intent in allowed) intent else "unknown", json.optString("value", "").trim().take(240))
        } catch (_: Exception) {
            CommandIntent("unknown")
        }
    }

    @Synchronized fun clearConversation() { conversation.clear() }
}
