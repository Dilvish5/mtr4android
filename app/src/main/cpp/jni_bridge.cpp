// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors.
#include "probe_engine.h"

#include <jni.h>
#include <exception>
#include <string>

namespace {
jstring failure(JNIEnv* environment, const char* description) {
    mtr::Result result;
    result.status = mtr::Status::LocalError;
    result.detail = description;
    const auto json = result.json();
    return environment->NewStringUTF(json.c_str());
}

class UtfChars {
public:
    UtfChars(JNIEnv* environment, jstring source) : environment_(environment), source_(source) {
        if (source_) data_ = environment_->GetStringUTFChars(source_, nullptr);
    }
    ~UtfChars() { if (data_) environment_->ReleaseStringUTFChars(source_, data_); }
    const char* get() const { return data_; }
private:
    JNIEnv* environment_;
    jstring source_;
    const char* data_ = nullptr;
};
} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_cy_ionescu_mtr_engine_NativeBridge_nativeCreate(JNIEnv*, jobject, jlong network_handle) {
    try { return static_cast<jlong>(mtr::create_session(static_cast<std::uint64_t>(network_handle))); }
    catch (...) { return 0; }
}

extern "C" JNIEXPORT jstring JNICALL
Java_cy_ionescu_mtr_engine_NativeBridge_nativeProbe(JNIEnv* environment, jobject, jlong handle,
                                                jstring address, jint scope_id, jint family,
                                                jint protocol, jint port, jint ttl,
                                                jint timeout_ms, jint sequence) {
    try {
        if (address == nullptr || environment->GetStringUTFLength(address) > 64) {
            return failure(environment, "Invalid numeric address");
        }
        UtfChars utf(environment, address);
        if (!utf.get()) return nullptr; // Preserve pending JVM allocation exception.
        mtr::Request request;
        request.address = utf.get();
        request.scope_id = scope_id;
        request.family = family;
        request.stable_udp = protocol == 4;
        request.protocol = request.stable_udp ? 2 : protocol;
        request.port = port;
        request.ttl = ttl;
        request.timeout_ms = timeout_ms;
        request.sequence = sequence;
        const auto result = mtr::probe(static_cast<std::uint64_t>(handle), request);
        const auto json = result.json();
        return environment->NewStringUTF(json.c_str());
    } catch (const std::exception&) {
        return failure(environment, "Native probe could not be completed");
    } catch (...) {
        return failure(environment, "Unexpected native probe failure");
    }
}

extern "C" JNIEXPORT void JNICALL
Java_cy_ionescu_mtr_engine_NativeBridge_nativeCancel(JNIEnv*, jobject, jlong handle) {
    try { mtr::cancel_session(static_cast<std::uint64_t>(handle)); } catch (...) {}
}

extern "C" JNIEXPORT void JNICALL
Java_cy_ionescu_mtr_engine_NativeBridge_nativeDestroy(JNIEnv*, jobject, jlong handle) {
    try { mtr::destroy_session(static_cast<std::uint64_t>(handle)); } catch (...) {}
}
