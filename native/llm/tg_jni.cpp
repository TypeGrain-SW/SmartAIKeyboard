// JNI bridge for com.github.dm17ryk.smartaikeyboard.llm.NativeLlm. Runs in the app's ":llm" process.
#include <jni.h>

#include <android/log.h>
#include <cstdlib>
#include <string>

#include "llama.h"
#include "tg_engine.h"

namespace {

constexpr const char * kTag = "TypegrainLlm";
std::string g_last_error;

void log_to_logcat(ggml_log_level level, const char * text, void *) {
    int prio = ANDROID_LOG_DEBUG;
    if (level == GGML_LOG_LEVEL_ERROR) {
        prio = ANDROID_LOG_ERROR;
    } else if (level == GGML_LOG_LEVEL_WARN) {
        prio = ANDROID_LOG_WARN;
    } else if (level == GGML_LOG_LEVEL_INFO) {
        prio = ANDROID_LOG_INFO;
    }
    __android_log_write(prio, kTag, text);
}

std::string to_string(JNIEnv * env, jstring value) {
    if (value == nullptr) {
        return "";
    }
    const char * chars = env->GetStringUTFChars(value, nullptr);
    std::string out(chars);
    env->ReleaseStringUTFChars(value, chars);
    return out;
}

// Kotlin strings can hold emoji; modified UTF-8 cannot, so text crosses the boundary as bytes.
std::string to_utf8(JNIEnv * env, jbyteArray bytes) {
    const jsize n = env->GetArrayLength(bytes);
    std::string out(n, '\0');
    env->GetByteArrayRegion(bytes, 0, n, reinterpret_cast<jbyte *>(out.data()));
    return out;
}

jbyteArray to_bytes(JNIEnv * env, const std::string & text) {
    jbyteArray array = env->NewByteArray((jsize) text.size());
    env->SetByteArrayRegion(array, 0, (jsize) text.size(), reinterpret_cast<const jbyte *>(text.data()));
    return array;
}

tg::Engine * engine_of(jlong handle) {
    return reinterpret_cast<tg::Engine *>(handle);
}

}  // namespace

extern "C" {

// Must run before anything else touches ggml: the backends read these at registration.
JNIEXPORT void JNICALL Java_com_github_dm17ryk_smartaikeyboard_llm_NativeLlm_nativeInit(
        JNIEnv * env, jobject, jstring native_lib_dir) {
    const std::string dir = to_string(env, native_lib_dir);
    // FastRPC loads the NPU half (libggml-htp-v*.so) from here; the app extracts its libraries.
    setenv("ADSP_LIBRARY_PATH", dir.c_str(), 1);
    setenv("GGML_HEXAGON_LIBHTP_DIR", dir.c_str(), 1);
    // FP16 matrix multiply on the NPU: same speed as the default W8A8 and cleaner text (bake-off, #131).
    setenv("GGML_HEXAGON_MM_SELECT", "2", 0);
    llama_log_set(log_to_logcat, nullptr);
}

JNIEXPORT jstring JNICALL Java_com_github_dm17ryk_smartaikeyboard_llm_NativeLlm_nativeDevices(JNIEnv * env, jobject) {
    return env->NewStringUTF(tg::list_devices().c_str());
}

JNIEXPORT jlong JNICALL Java_com_github_dm17ryk_smartaikeyboard_llm_NativeLlm_nativeLoad(
        JNIEnv * env, jobject, jstring path, jint device, jint n_ctx, jint n_threads) {
    tg::LoadOptions options;
    options.model_path = to_string(env, path);
    options.device = static_cast<tg::Device>(device);
    options.n_ctx = n_ctx;
    options.n_threads = n_threads;
    tg::Engine * engine = tg::load(options, g_last_error);
    return reinterpret_cast<jlong>(engine);
}

JNIEXPORT jstring JNICALL Java_com_github_dm17ryk_smartaikeyboard_llm_NativeLlm_nativeLastError(JNIEnv * env, jobject) {
    return env->NewStringUTF(g_last_error.c_str());
}

JNIEXPORT jstring JNICALL Java_com_github_dm17ryk_smartaikeyboard_llm_NativeLlm_nativeUsedDevice(
        JNIEnv * env, jobject, jlong handle) {
    return env->NewStringUTF(tg::used_device(engine_of(handle)).c_str());
}

// Streams the answer through callback.onPiece(byte[]): Boolean and returns
// "promptTokens generatedTokens promptMs generateMs", or null on failure (see nativeLastError).
JNIEXPORT jstring JNICALL Java_com_github_dm17ryk_smartaikeyboard_llm_NativeLlm_nativeGenerate(
        JNIEnv * env, jobject, jlong handle, jbyteArray prompt, jint max_tokens, jint n_ctx, jfloat temperature,
        jfloat top_p, jint seed, jobject callback) {
    jclass cls = env->GetObjectClass(callback);
    jmethodID on_piece = env->GetMethodID(cls, "onPiece", "([B)Z");
    if (on_piece == nullptr) {
        g_last_error = "The callback has no onPiece(byte[]).";
        return nullptr;
    }

    tg::GenerateOptions options;
    options.max_tokens = max_tokens;
    options.n_ctx = n_ctx;
    options.temperature = temperature;
    options.top_p = top_p;
    options.seed = (uint32_t) seed;

    tg::Stats stats;
    const bool ok = tg::generate(
            engine_of(handle), to_utf8(env, prompt), options,
            [&](const std::string & piece) {
                jbyteArray bytes = to_bytes(env, piece);
                const jboolean go_on = env->CallBooleanMethod(callback, on_piece, bytes);
                env->DeleteLocalRef(bytes);
                if (env->ExceptionCheck()) {
                    env->ExceptionClear();
                    return false;
                }
                return go_on == JNI_TRUE;
            },
            stats, g_last_error);
    if (!ok) {
        return nullptr;
    }
    const std::string summary = std::to_string(stats.prompt_tokens) + " " + std::to_string(stats.generated_tokens) +
                                " " + std::to_string((long) stats.prompt_ms) + " " +
                                std::to_string((long) stats.generate_ms);
    return env->NewStringUTF(summary.c_str());
}

JNIEXPORT void JNICALL Java_com_github_dm17ryk_smartaikeyboard_llm_NativeLlm_nativeCancel(JNIEnv *, jobject, jlong handle) {
    tg::cancel(engine_of(handle));
}

JNIEXPORT void JNICALL Java_com_github_dm17ryk_smartaikeyboard_llm_NativeLlm_nativeResetCancel(JNIEnv *, jobject, jlong handle) {
    tg::reset_cancel(engine_of(handle));
}

JNIEXPORT void JNICALL Java_com_github_dm17ryk_smartaikeyboard_llm_NativeLlm_nativeSetThreads(
        JNIEnv *, jobject, jlong handle, jint n_threads) {
    tg::set_threads(engine_of(handle), n_threads);
}

JNIEXPORT void JNICALL Java_com_github_dm17ryk_smartaikeyboard_llm_NativeLlm_nativeRelease(JNIEnv *, jobject, jlong handle) {
    tg::release(engine_of(handle));
}

}  // extern "C"
