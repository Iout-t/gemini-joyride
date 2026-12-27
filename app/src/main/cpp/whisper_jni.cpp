#include <jni.h>
#include <algorithm>
#include <string>
#include <vector>
#include "whisper.h"

namespace {
struct Engine {
    whisper_context *whisper;
    whisper_vad_context *vad;
};

std::vector<float> samplesOf(JNIEnv *env, jfloatArray array) {
    std::vector<float> samples(env->GetArrayLength(array));
    env->GetFloatArrayRegion(array, 0, samples.size(), samples.data());
    return samples;
}

std::string textOf(JNIEnv *env, jstring value) {
    const char *chars = env->GetStringUTFChars(value, nullptr);
    std::string copy(chars);
    env->ReleaseStringUTFChars(value, chars);
    return copy;
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_geminijoyride_WhisperNative_load(JNIEnv *env, jobject, jstring model, jstring vadModel) {
    // whisper.cpp logs every detector call otherwise
    whisper_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    whisper_context *whisper = whisper_init_from_file_with_params(textOf(env, model).c_str(), params);
    if (!whisper) return 0;
    // The detector is tiny: more than one thread only makes it wait on itself
    whisper_vad_context_params vadParams = whisper_vad_default_context_params();
    vadParams.n_threads = 1;
    whisper_vad_context *vad = whisper_vad_init_from_file_with_params(
        textOf(env, vadModel).c_str(), vadParams);
    if (!vad) {
        whisper_free(whisper);
        return 0;
    }
    return reinterpret_cast<jlong>(new Engine{whisper, vad});
}

// How likely the end of this short window is speech, from 0 to 1
extern "C" JNIEXPORT jfloat JNICALL
Java_com_example_geminijoyride_WhisperNative_speechProbability(JNIEnv *env, jobject, jlong handle, jfloatArray audio) {
    Engine *engine = reinterpret_cast<Engine *>(handle);
    std::vector<float> samples = samplesOf(env, audio);
    if (!whisper_vad_detect_speech(engine->vad, samples.data(), samples.size())) return 0;
    const int count = whisper_vad_n_probs(engine->vad);
    const float *probs = whisper_vad_probs(engine->vad);
    float best = 0;
    for (int i = std::max(0, count - 4); i < count; i++) best = std::max(best, probs[i]);
    return best;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_geminijoyride_WhisperNative_transcribe(JNIEnv *env, jobject, jlong handle, jfloatArray audio, jint threads) {
    Engine *engine = reinterpret_cast<Engine *>(handle);
    std::vector<float> samples = samplesOf(env, audio);
    // Whisper needs at least one second
    if (samples.size() < 17600) samples.resize(17600, 0.0f);

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = threads;
    params.language = "en";
    params.no_context = true;
    params.no_timestamps = true;
    params.single_segment = true;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.print_special = false;
    // Short sentences need only part of Whisper's 30 second window, which is much faster
    params.audio_ctx = std::min(1500, std::max(768, static_cast<int>(samples.size() / 320) + 128));

    std::string text;
    if (whisper_full(engine->whisper, params, samples.data(), samples.size()) == 0) {
        for (int i = 0; i < whisper_full_n_segments(engine->whisper); i++) {
            text += whisper_full_get_segment_text(engine->whisper, i);
        }
    }
    jbyteArray bytes = env->NewByteArray(text.size());
    env->SetByteArrayRegion(bytes, 0, text.size(), reinterpret_cast<const jbyte *>(text.data()));
    return bytes;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_geminijoyride_WhisperNative_free(JNIEnv *, jobject, jlong handle) {
    Engine *engine = reinterpret_cast<Engine *>(handle);
    whisper_vad_free(engine->vad);
    whisper_free(engine->whisper);
    delete engine;
}
