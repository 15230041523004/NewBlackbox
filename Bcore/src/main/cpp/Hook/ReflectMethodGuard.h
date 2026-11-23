#pragma once

#include <jni.h>

namespace ReflectMethodGuard {
    // Keeps a bad jmethodID out of art::Method::CreateFromArtMethod, which aborts the guest.
    // The live JNIEnv table is the address Samsung's stripped libart actually calls.
    void install(JNIEnv *env, int apiLevel);
}
