#include <jni.h>
#include <android/asset_manager_jni.h>
#include <tinyasr.h>
#include <cstring>
#include <memory>
#include <string>
#include <vector>

namespace {
// The Kotlin engine mutex spans open through close, including cancellation.
std::unique_ptr<tinyasr_models, decltype(&tinyasr_free)> model(nullptr, tinyasr_free);
std::unique_ptr<tinyasr_session, decltype(&tinyasr_session_free)> session(nullptr, tinyasr_session_free);

// Copy before the next C call invalidates the event buffer. UTF-8 is not JNI modified UTF-8.
jbyteArray events(JNIEnv *env, const char *json) {
    if (!json) return nullptr;
    const auto size = static_cast<jsize>(std::strlen(json));
    auto bytes = env->NewByteArray(size);
    if (bytes) env->SetByteArrayRegion(bytes, 0, size, reinterpret_cast<const jbyte *>(json));
    return bytes;
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_net_matasar_keyboard_ime_SpeechEngine_open(JNIEnv *env, jobject, jobject assets) {
    if (model) return JNI_FALSE;
    auto *manager = AAssetManager_fromJava(env, assets);
    if (!manager) return JNI_FALSE;
    using Asset = std::unique_ptr<AAsset, decltype(&AAsset_close)>;
    Asset asr(AAssetManager_open(manager, "speech/tinyasr-ru-it.tzf", AASSET_MODE_BUFFER), AAsset_close);
    Asset vad(AAssetManager_open(manager, "speech/silero_vad.onnx", AASSET_MODE_BUFFER), AAsset_close);
    if (!asr || !vad) return JNI_FALSE;
    // Gradle keeps both entries uncompressed. TinyASR copies the tensors during load.
    const auto *weights = static_cast<const uint8_t *>(AAsset_getBuffer(asr.get()));
    const auto *detector = static_cast<const uint8_t *>(AAsset_getBuffer(vad.get()));
    if (!weights || !detector) return JNI_FALSE;
    model.reset(tinyasr_load(weights, AAsset_getLength(asr.get()), detector,
                            AAsset_getLength(vad.get()), nullptr, 0));
    if (model) tinyasr_set_threads(model.get(), 2);
    return model != nullptr;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_net_matasar_keyboard_ime_SpeechEngine_begin(JNIEnv *env, jobject, jstring language, jbyteArray context) {
    if (!model || session) return JNI_FALSE;
    const char *code = env->GetStringUTFChars(language, nullptr);
    if (!code) return JNI_FALSE;
    session.reset(tinyasr_session_new(model.get(), code, nullptr, 4, 0, nullptr, 0));
    env->ReleaseStringUTFChars(language, code);
    if (!session) return JNI_FALSE;
    const auto size = env->GetArrayLength(context);
    if (size) {
        try {
            std::string terms(size, '\0');
            env->GetByteArrayRegion(context, 0, size, reinterpret_cast<jbyte *>(terms.data()));
            if (env->ExceptionCheck()) return JNI_FALSE;
            tinyasr_session_set_context(session.get(), terms.c_str(), nullptr, nullptr, 1.5f);
        } catch (...) { return JNI_FALSE; }
    }
    return JNI_TRUE;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_net_matasar_keyboard_ime_SpeechEngine_push(JNIEnv *env, jobject, jfloatArray pcm) {
    if (!session) return nullptr;
    try {
        const auto count = env->GetArrayLength(pcm);
        std::vector<float> samples(count);
        env->GetFloatArrayRegion(pcm, 0, count, samples.data());
        if (env->ExceptionCheck()) return nullptr;
        return events(env, tinyasr_session_push(session.get(), samples.data(), samples.size()));
    } catch (...) { return nullptr; }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_net_matasar_keyboard_ime_SpeechEngine_finish(JNIEnv *env, jobject) {
    if (!session) return nullptr;
    auto result = events(env, tinyasr_session_finish(session.get()));
    session.reset();
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_net_matasar_keyboard_ime_SpeechEngine_close(JNIEnv *, jobject) {
    session.reset();
    model.reset();
}
