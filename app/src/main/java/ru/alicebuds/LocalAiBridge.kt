package ru.alicebuds

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object LocalAiBridge {
    private const val MODEL_URL =
        "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"
    private const val MODEL_NAME = "qwen2.5-0.5b-instruct-q4_k_m.gguf"

    init { System.loadLibrary("alice_llama") }

    external fun generateNative(modelPath: String, prompt: String): String

    private val conversation = mutableListOf<Pair<String, String>>()

    fun modelFile(context: Context): File = File(context.filesDir, MODEL_NAME)

    fun isModelReady(context: Context): Boolean = modelFile(context).let { it.exists() && it.length() > 350_000_000L }

    suspend fun downloadModel(context: Context, onProgress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val target = modelFile(context)
        if (isModelReady(context)) { onProgress(100); return@withContext }
        val temp = File(context.filesDir, "$MODEL_NAME.part")
        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "ALICE-BUDS-Android")
        }
        try {
            connection.connect()
            if (connection.responseCode !in 200..299) error("Сервер модели ответил: ${connection.responseCode}")
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(1024 * 256)
                    var downloaded = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        if (total > 0) onProgress(((downloaded * 100) / total).toInt().coerceIn(0, 100))
                    }
                }
            }
            if (temp.length() < 350_000_000L) error("Файл модели скачался не полностью")
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) error("Не удалось сохранить модель")
            onProgress(100)
        } catch (e: Exception) {
            temp.delete()
            throw e
        } finally { connection.disconnect() }
    }

    @Synchronized
    fun answer(context: Context, question: String): String {
        val file = modelFile(context)
        check(isModelReady(context)) { "Сначала скачай локальную модель ИИ в приложении." }
        val history = conversation.takeLast(6).joinToString("") { (user, assistant) ->
            "<|im_start|>user\\n$user<|im_end|>\\n<|im_start|>assistant\\n$assistant<|im_end|>\\n"
        }
        val prompt = history + "<|im_start|>user\\n${question.take(900)}<|im_end|>\\n"
        val answer = generateNative(file.absolutePath, prompt)
            .replace(Regex("<\\|im_end\\|>|<\\|im_start\\|>"), "")
            .trim()
        if (answer.isNotBlank()) {
            conversation.add(question.take(900) to answer.take(1800))
            while (conversation.size > 6) conversation.removeAt(0)
        }
        return answer
    }

    @Synchronized
    fun clearConversation() {
        conversation.clear()
    }
}
