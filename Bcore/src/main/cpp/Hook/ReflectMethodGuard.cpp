#include "ReflectMethodGuard.h"

#include <android/log.h>
#include <cerrno>
#include <cstdint>
#include <cstring>
#include <jni.h>
#include <sys/mman.h>
#include <unistd.h>

#include "Dobby/dobby.h"
#include "xdl.h"

#define LOG_TAG "ReflectMethodGuard"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace {

using ToReflectedMethodFn = jobject (*)(JNIEnv *, jclass, jmethodID, jboolean);

ToReflectedMethodFn gOriginal = nullptr;

size_t pageSize() {
    long size = sysconf(_SC_PAGESIZE);
    if (size <= 0) return 4096;
    return static_cast<size_t>(size);
}

bool pageReadable(uintptr_t address) {
    size_t size = pageSize();
    if (address < size) return false;
    unsigned char present = 0;
    void *page = reinterpret_cast<void *>(address & ~(size - 1));
    return mincore(page, size, &present) == 0;
}

// ArtMethod::declaring_class_ is the first compressed reference. A zero class
// makes CreateFromArtMethod abort the process on Android 15. libpsdk passes
// the same ArtMethod with the low bit set; ART does not clear it and faults.
bool artMethodSafeToReflect(const void *method, const void **normalized) {
    uintptr_t address = reinterpret_cast<uintptr_t>(method);
    if (method == nullptr) return false;
    if ((address & 1u) != 0) address &= ~uintptr_t{1};
    if ((address % alignof(void *)) != 0) return false;
    if (!pageReadable(address) || !pageReadable(address + 3)) return false;
    uint32_t declaringClass = 0;
    std::memcpy(&declaringClass, reinterpret_cast<const void *>(address), sizeof(declaringClass));
    if (declaringClass == 0) return false;
    *normalized = reinterpret_cast<const void *>(address);
    return true;
}

jobject guardedToReflectedMethod(JNIEnv *env, jclass clazz, jmethodID method, jboolean isStatic) {
    const void *normalized = nullptr;
    if (!artMethodSafeToReflect(method, &normalized)) {
        LOGW("TLS_REFLECT_METHOD_SKIPPED method=%p static=%d", method, isStatic == JNI_TRUE);
        return nullptr;
    }
    auto id = reinterpret_cast<jmethodID>(const_cast<void *>(normalized));
    if (id != method) {
        LOGW("TLS_REFLECT_METHOD_REALIGNED method=%p aligned=%p static=%d",
             method, id, isStatic == JNI_TRUE);
    }
    return gOriginal(env, clazz, id, isStatic);
}

void *findToReflectedMethodSymbol() {
    void *art = xdl_open("libart.so", XDL_DEFAULT);
    if (art == nullptr) return nullptr;
    const char *symbols[] = {
            "_ZN3art3JNIILb0EE18ToReflectedMethodEP7_JNIEnvP7_jclassP10_jmethodIDh",
            "_ZN3art3JNIILb1EE18ToReflectedMethodEP7_JNIEnvP7_jclassP10_jmethodIDh",
            "_ZN3art3JNI18ToReflectedMethodEP7_JNIEnvP7_jclassP10_jmethodIDh",
    };
    void *found = nullptr;
    for (const char *symbol : symbols) {
        found = xdl_sym(art, symbol, nullptr);
        if (found == nullptr) found = xdl_dsym(art, symbol, nullptr);
        if (found != nullptr) break;
    }
    xdl_close(art);
    return found;
}

void *findToReflectedMethod(JNIEnv *env) {
    if (env != nullptr && env->functions != nullptr &&
        env->functions->ToReflectedMethod != nullptr) {
        return reinterpret_cast<void *>(env->functions->ToReflectedMethod);
    }
    return findToReflectedMethodSymbol();
}

}  // namespace

bool patchJniSlot(JNIEnv *env) {
    if (env == nullptr || env->functions == nullptr || env->functions->ToReflectedMethod == nullptr) {
        return false;
    }
    auto *slot = const_cast<ToReflectedMethodFn *>(&env->functions->ToReflectedMethod);
    size_t size = pageSize();
    uintptr_t start = reinterpret_cast<uintptr_t>(slot) & ~(size - 1);
    if (mprotect(reinterpret_cast<void *>(start), size, PROT_READ | PROT_WRITE) != 0) {
        LOGW("TLS_REFLECT_METHOD_GUARD_SLOT_PROTECT_FAILED errno=%d", errno);
        return false;
    }
    gOriginal = *slot;
    *slot = guardedToReflectedMethod;
    mprotect(reinterpret_cast<void *>(start), size, PROT_READ);
    return gOriginal != nullptr;
}

void ReflectMethodGuard::install(JNIEnv *env, int apiLevel) {
    if (apiLevel < 35 || gOriginal != nullptr) return;
    void *target = findToReflectedMethod(env);
    if (target == nullptr) {
        LOGW("TLS_REFLECT_METHOD_GUARD_MISSING");
        return;
    }
    if (DobbyHook(target, reinterpret_cast<void *>(guardedToReflectedMethod),
                  reinterpret_cast<void **>(&gOriginal)) == 0 && gOriginal != nullptr) {
        LOGI("TLS_REFLECT_METHOD_GUARD_INSTALLED target=%p", target);
        return;
    }
    gOriginal = nullptr;
    if (patchJniSlot(env)) {
        LOGI("TLS_REFLECT_METHOD_GUARD_INSTALLED_SLOT");
        return;
    }
    LOGW("TLS_REFLECT_METHOD_GUARD_HOOK_FAILED");
}
