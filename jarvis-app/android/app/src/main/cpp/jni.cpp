// Java bridge for com.jithish.jarvis.offline.LlamaNative.
#include <jni.h>
#include <algorithm>
#include <thread>

#include "jarvis_llm.h"

using jarvis::ChatMsg;
using jarvis::LocalLlm;

static std::string to_std(JNIEnv* env, jstring s) {
    if (!s) return {};
    // Read as UTF-16 and convert, so real UTF-8 (not Java's modified UTF-8) reaches the model.
    const jsize n = env->GetStringLength(s);
    const jchar* chars = env->GetStringChars(s, nullptr);
    std::string out;
    out.reserve(n * 3);
    for (jsize i = 0; i < n; ++i) {
        uint32_t c = chars[i];
        if (c >= 0xD800 && c <= 0xDBFF && i + 1 < n) {
            uint32_t lo = chars[i + 1];
            if (lo >= 0xDC00 && lo <= 0xDFFF) { c = 0x10000 + ((c - 0xD800) << 10) + (lo - 0xDC00); ++i; }
        }
        if (c < 0x80) out += (char)c;
        else if (c < 0x800) { out += (char)(0xC0 | (c >> 6)); out += (char)(0x80 | (c & 0x3F)); }
        else if (c < 0x10000) { out += (char)(0xE0 | (c >> 12)); out += (char)(0x80 | ((c >> 6) & 0x3F)); out += (char)(0x80 | (c & 0x3F)); }
        else { out += (char)(0xF0 | (c >> 18)); out += (char)(0x80 | ((c >> 12) & 0x3F)); out += (char)(0x80 | ((c >> 6) & 0x3F)); out += (char)(0x80 | (c & 0x3F)); }
    }
    env->ReleaseStringChars(s, chars);
    return out;
}

static jbyteArray to_bytes(JNIEnv* env, const std::string& s) {
    jbyteArray arr = env->NewByteArray((jsize)s.size());
    env->SetByteArrayRegion(arr, 0, (jsize)s.size(), reinterpret_cast<const jbyte*>(s.data()));
    return arr;
}

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_jithish_jarvis_offline_LlamaNative_load(JNIEnv* env, jobject, jstring path, jint nCtx, jint nThreads, jobjectArray errorOut) {
    std::string error;
    int threads = nThreads > 0 ? nThreads : (int)std::max(2u, std::min(6u, std::thread::hardware_concurrency()));
    LocalLlm* llm = LocalLlm::load(to_std(env, path), nCtx, threads, error);
    if (!llm && errorOut && env->GetArrayLength(errorOut) > 0) env->SetObjectArrayElement(errorOut, 0, env->NewStringUTF(error.c_str()));
    return reinterpret_cast<jlong>(llm);
}

JNIEXPORT jbyteArray JNICALL
Java_com_jithish_jarvis_offline_LlamaNative_generate(JNIEnv* env, jobject, jlong handle, jobjectArray roles, jobjectArray contents,
                                                    jint maxTokens, jfloat temperature, jobject callback, jobjectArray errorOut) {
    auto* llm = reinterpret_cast<LocalLlm*>(handle);
    if (!llm) return to_bytes(env, "");
    std::vector<ChatMsg> chat;
    const jsize n = env->GetArrayLength(roles);
    for (jsize i = 0; i < n; ++i) {
        auto r = (jstring)env->GetObjectArrayElement(roles, i);
        auto c = (jstring)env->GetObjectArrayElement(contents, i);
        chat.push_back({to_std(env, r), to_std(env, c)});
        env->DeleteLocalRef(r); env->DeleteLocalRef(c);
    }
    jclass cls = env->GetObjectClass(callback);
    jmethodID onBytes = env->GetMethodID(cls, "onBytes", "([B)Z");
    std::string error;
    std::string reply = llm->generate(chat, maxTokens, temperature, [&](const std::string& piece) {
        jbyteArray b = to_bytes(env, piece);
        jboolean go = env->CallBooleanMethod(callback, onBytes, b);
        env->DeleteLocalRef(b);
        if (env->ExceptionCheck()) { env->ExceptionClear(); return false; }
        return go == JNI_TRUE;
    }, error);
    if (!error.empty() && errorOut && env->GetArrayLength(errorOut) > 0) env->SetObjectArrayElement(errorOut, 0, env->NewStringUTF(error.c_str()));
    return to_bytes(env, reply);
}

JNIEXPORT void JNICALL
Java_com_jithish_jarvis_offline_LlamaNative_stop(JNIEnv*, jobject, jlong handle) {
    if (auto* llm = reinterpret_cast<LocalLlm*>(handle)) llm->stop();
}

JNIEXPORT void JNICALL
Java_com_jithish_jarvis_offline_LlamaNative_free(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<LocalLlm*>(handle);
}

}  // extern "C"
