#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <string>
#include <vector>
#include "llama.h"

#define LOG_TAG "ALICE_BUDS_AI"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static llama_model *g_model = nullptr;
static llama_context *g_ctx = nullptr;
static std::string g_model_path;
static bool g_backend_ready = false;

static void release_model() {
    if (g_ctx) { llama_free(g_ctx); g_ctx = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
    g_model_path.clear();
}

static bool ensure_model(const std::string &path) {
    if (g_model && g_ctx && g_model_path == path) return true;
    release_model();

    if (!g_backend_ready) {
        llama_backend_init();
        g_backend_ready = true;
    }

    auto model_params = llama_model_default_params();
    model_params.n_gpu_layers = 0;
    g_model = llama_model_load_from_file(path.c_str(), model_params);
    if (!g_model) {
        LOGE("Could not load GGUF model: %s", path.c_str());
        return false;
    }

    auto ctx_params = llama_context_default_params();
    ctx_params.n_ctx = 2048;
    ctx_params.n_batch = 512;
    ctx_params.n_ubatch = 512;
    ctx_params.n_threads = 4;
    ctx_params.n_threads_batch = 4;
    g_ctx = llama_init_from_model(g_model, ctx_params);
    if (!g_ctx) {
        LOGE("Could not create llama context");
        release_model();
        return false;
    }

    g_model_path = path;
    return true;
}

extern "C" JNIEXPORT jstring JNICALL
Java_ru_alicebuds_LocalAiBridge_generateNative(JNIEnv *env, jobject, jstring model_path, jstring question) {
    const char *path_chars = env->GetStringUTFChars(model_path, nullptr);
    const char *question_chars = env->GetStringUTFChars(question, nullptr);
    std::string path(path_chars ? path_chars : "");
    std::string user_question(question_chars ? question_chars : "");
    if (path_chars) env->ReleaseStringUTFChars(model_path, path_chars);
    if (question_chars) env->ReleaseStringUTFChars(question, question_chars);

    if (user_question.empty() || !ensure_model(path)) {
        return env->NewStringUTF("Не удалось загрузить локальную модель ИИ.");
    }

    const std::string prompt =
        "<|im_start|>system\n"
        "Ты голосовая помощница ALICE BUDS. Всегда отвечай по-русски естественно и понятно. "
        "Поддерживай свободный разговор, учитывай предыдущие реплики и отвечай на уточнения. "
        "Не ограничивайся командами. Обычно отвечай кратко, по делу и без повторения вопроса. "
        "Если не знаешь ответ, честно скажи об этом. Не утверждай, что выполнила действие на телефоне, если приложение его не выполнило. "
        "Не выдумывай текущие факты.\n<|im_end|>\n"
        + user_question
        + "<|im_start|>assistant\n";

    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    int required = -llama_tokenize(vocab, prompt.c_str(), (int) prompt.size(), nullptr, 0, true, true);
    if (required <= 0) {
        LOGE("Could not determine prompt token count");
        return env->NewStringUTF("Не получилось обработать вопрос.");
    }

    std::vector<llama_token> tokens((size_t) required);
    int token_count = llama_tokenize(vocab, prompt.c_str(), (int) prompt.size(),
                                     tokens.data(), (int) tokens.size(), true, true);
    if (token_count < 0) {
        tokens.resize((size_t) -token_count);
        token_count = llama_tokenize(vocab, prompt.c_str(), (int) prompt.size(),
                                     tokens.data(), (int) tokens.size(), true, true);
    }
    if (token_count <= 0) return env->NewStringUTF("Не получилось обработать вопрос.");
    tokens.resize((size_t) token_count);

    // Keep room for generated tokens and retain the beginning (system instructions)
    // plus the newest part of the conversation if a prompt is unexpectedly too long.
    const size_t max_prompt_tokens = 1800;
    if (tokens.size() > max_prompt_tokens) {
        std::vector<llama_token> trimmed;
        trimmed.reserve(max_prompt_tokens);
        trimmed.insert(trimmed.end(), tokens.begin(), tokens.begin() + 128);
        trimmed.insert(trimmed.end(), tokens.end() - (max_prompt_tokens - 128), tokens.end());
        tokens.swap(trimmed);
    }

    llama_memory_clear(llama_get_memory(g_ctx), true);

    // The context accepts at most n_batch tokens per decode call. Process long prompts
    // in consecutive chunks instead of sending the entire prompt as one oversized batch.
    const int batch_limit = 512;
    for (size_t offset = 0; offset < tokens.size(); offset += batch_limit) {
        const int count = (int) std::min((size_t) batch_limit, tokens.size() - offset);
        llama_batch batch = llama_batch_init(count, 0, 1);
        for (int i = 0; i < count; ++i) {
            const size_t token_index = offset + (size_t) i;
            batch.token[i] = tokens[token_index];
            batch.pos[i] = (llama_pos) token_index;
            batch.n_seq_id[i] = 1;
            batch.seq_id[i][0] = 0;
            batch.logits[i] = (token_index == tokens.size() - 1);
        }
        batch.n_tokens = count;
        const int result = llama_decode(g_ctx, batch);
        llama_batch_free(batch);
        if (result != 0) {
            LOGE("Prompt decode failed at token %zu with code %d", offset, result);
            return env->NewStringUTF("Не получилось запустить локальную модель. Попробуй задать вопрос короче.");
        }
    }

    std::string answer;
    std::vector<char> piece(512);
    const int max_new_tokens = 180;
    for (int step = 0; step < max_new_tokens; ++step) {
        const float *logits = llama_get_logits_ith(g_ctx, -1);
        if (!logits) break;
        const int vocab_size = llama_vocab_n_tokens(vocab);
        llama_token next = 0;
        for (int i = 1; i < vocab_size; ++i) {
            if (logits[i] > logits[next]) next = i;
        }
        if (llama_vocab_is_eog(vocab, next)) break;

        const int piece_size = llama_token_to_piece(vocab, next, piece.data(), (int) piece.size(), 0, true);
        if (piece_size > 0) answer.append(piece.data(), (size_t) piece_size);

        llama_batch next_batch = llama_batch_init(1, 0, 1);
        next_batch.token[0] = next;
        next_batch.pos[0] = (llama_pos) (tokens.size() + (size_t) step);
        next_batch.n_seq_id[0] = 1;
        next_batch.seq_id[0][0] = 0;
        next_batch.logits[0] = true;
        next_batch.n_tokens = 1;
        const int decode_result = llama_decode(g_ctx, next_batch);
        llama_batch_free(next_batch);
        if (decode_result != 0) {
            LOGE("Generation decode failed at step %d with code %d", step, decode_result);
            break;
        }
    }

    if (answer.empty()) answer = "Не получилось сформировать ответ. Попробуй спросить иначе.";
    return env->NewStringUTF(answer.c_str());
}
