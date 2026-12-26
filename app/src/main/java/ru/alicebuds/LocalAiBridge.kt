package ru.alicebuds

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object LocalAiBridge {
    private const val MODEL_URL = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf"
    private const val MODEL_NAME = "qwen2.5-1.5b-instruct-q4_k_m.gguf"
    private const val MIN_MODEL_SIZE = 1_000_000_000L
    private val nativeLoaded: Boolean = try { System.loadLibrary("alice_llama"); true } catch (_: UnsatisfiedLinkError) { false } catch (_: SecurityException) { false }
    external fun generateNative(modelPath: String, prompt: String): String
    private val conversation = mutableListOf<Pair<String, String>>()

    fun modelFile(context: Context): File = File(context.filesDir, MODEL_NAME)
    fun isModelReady(context: Context): Boolean =
        nativeLoaded && modelFile(context).let { it.exists() && it.length() > MIN_MODEL_SIZE }

    suspend fun downloadModel(context: Context, onProgress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val target = modelFile(context)
        if (isModelReady(context)) {
            onProgress(target.length(), target.length())
            return@withContext
        }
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
            File(context.filesDir, "qwen2.5-0.5b-instruct-q4_k_m.gguf").delete()
            onProgress(target.length(), target.length())
        } finally {
            connection.disconnect()
        }
    }

    @Synchronized
    fun answer(context: Context, question: String): String {
        val file = modelFile(context)
        check(nativeLoaded) { "Локальный ИИ недоступен на этой сборке." }
        check(isModelReady(context)) { "Сначала скачай локальную модель ИИ в приложении." }
        val cleanQuestion = question.trim().take(700)
        check(cleanQuestion.isNotBlank()) { "Я не расслышала вопрос. Повтори, пожалуйста." }

        // Keep a short recent history so the prompt always fits the phone's 2048-token context.
        val history = conversation.takeLast(3).joinToString("") { (user, assistant) ->
            "<|im_start|>user\n${user.take(500)}<|im_end|>\n" +
                "<|im_start|>assistant\n${assistant.take(700)}<|im_end|>\n"
        }
        val prompt = history + "<|im_start|>user\n$cleanQuestion<|im_end|>\n"
        val answer = generateNative(file.absolutePath, prompt)
            .replace(Regex("<\\|im_end\\|>|<\\|im_start\\|>"), "")
            .trim()
        if (answer.isNotBlank()) {
            conversation.add(cleanQuestion to answer.take(1000))
            while (conversation.size > 3) conversation.removeAt(0)
        }
        return answer
    }

    @Synchronized
    fun clearConversation() {
        conversation.clear()
    }
}
