#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include "pinyinime.h"

using namespace ime_pinyin;

namespace {
constexpr size_t kCandidateLimit = 42;
constexpr size_t kPredictionLimit = 14;
constexpr size_t kInputLimit = 32;

jstring toJava(JNIEnv* env, const char16* value) {
    return env->NewString(value, static_cast<jsize>(utf16_strlen(value)));
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_cn_lingxi_companion_LingxiPinyinEngine_nativeOpen(JNIEnv* env, jclass, jstring path) {
    const char* file = env->GetStringUTFChars(path, nullptr);
    if (!file) return JNI_FALSE;
    bool ready = im_open_decoder(file, "");
    env->ReleaseStringUTFChars(path, file);
    if (!ready) im_close_decoder();
    if (ready) im_set_max_lens(kInputLimit, kInputLimit);
    return ready;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_cn_lingxi_companion_LingxiPinyinEngine_nativeSearch(JNIEnv* env, jclass, jstring input,
                                                        jintArray consumed) {
    const char* raw = env->GetStringUTFChars(input, nullptr);
    if (!raw) return nullptr;
    size_t length = strlen(raw);
    im_reset_search();
    size_t count = im_search(raw, length);
    if (count > kCandidateLimit) count = kCandidateLimit;

    const uint16* boundaries = nullptr;
    size_t syllables = im_get_spl_start_pos(boundaries);
    char display[kInputLimit * 2 + 1] = {};
    size_t displayLength = 0;
    size_t next = 1;
    for (size_t i = 0; i < length; ++i) {
        if (next < syllables && i == boundaries[next]) {
            if (i > 0 && raw[i - 1] != '\'' && raw[i] != '\'') display[displayLength++] = '\'';
            ++next;
        }
        display[displayLength++] = raw[i];
    }

    jobjectArray output = env->NewObjectArray(static_cast<jsize>(count + 1),
                                               env->FindClass("java/lang/String"), nullptr);
    if (!output) {
        env->ReleaseStringUTFChars(input, raw);
        return nullptr;
    }
    jstring label = env->NewStringUTF(display);
    env->SetObjectArrayElement(output, 0, label);
    env->DeleteLocalRef(label);
    jint offsets[kCandidateLimit] = {};
    for (size_t i = 0; i < count; ++i) {
        char16 text[kInputLimit + 1] = {};
        if (!im_get_candidate(i, text, kInputLimit + 1)) continue;
        size_t chars = utf16_strlen(text);
        if (chars == 0 || chars > syllables) continue;
        size_t offset = boundaries[chars];
        if (offset == 0 || offset > length) continue;
        while (offset < length && raw[offset] == '\'') ++offset;
        offsets[i] = static_cast<jint>(offset);
        jstring candidate = toJava(env, text);
        env->SetObjectArrayElement(output, static_cast<jsize>(i + 1), candidate);
        env->DeleteLocalRef(candidate);
    }
    env->SetIntArrayRegion(consumed, 0, static_cast<jsize>(count), offsets);
    env->ReleaseStringUTFChars(input, raw);
    return output;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_cn_lingxi_companion_LingxiPinyinEngine_nativePredict(JNIEnv* env, jclass, jstring input) {
    char16 context[kMaxPredictSize + 1] = {};
    env->GetStringRegion(input, 0, env->GetStringLength(input), context);
    char16 (*predictions)[kMaxPredictSize + 1] = nullptr;
    size_t count = im_get_predicts(context, predictions);
    if (count > kPredictionLimit) count = kPredictionLimit;
    jobjectArray output = env->NewObjectArray(static_cast<jsize>(count),
                                               env->FindClass("java/lang/String"), nullptr);
    if (!output) return nullptr;
    for (size_t i = 0; i < count; ++i) {
        jstring candidate = toJava(env, predictions[i]);
        env->SetObjectArrayElement(output, static_cast<jsize>(i), candidate);
        env->DeleteLocalRef(candidate);
    }
    return output;
}
