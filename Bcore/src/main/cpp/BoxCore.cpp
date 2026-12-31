



#include "BoxCore.h"
#include "Log.h"
#include "IO.h"
#include <jni.h>
#include <JniHook/JniHook.h>
#include <Hook/VMClassLoaderHook.h>
#include <Hook/UnixFileSystemHook.h>
#include <Hook/FileSystemHook.h>
#include <Hook/BinderHook.h>
#include <Hook/DexFileHook.h>
#include <Hook/ObbMethodHook.h>
#include <Hook/RuntimeHook.h>
#include "Utils/HexDump.h"
#include "hidden_api.h"
#include "Utils/VirtualSpoof.h"
#include "Utils/SpoofAudioHook.h"
#include "Hook/ReflectMethodGuard.h"

struct {
    JavaVM *vm;
    jclass NativeCoreClass;
    jmethodID getCallingUidId;
    jmethodID redirectPathString;
    jmethodID redirectPathFile;
    jmethodID loadEmptyDex;
    jmethodID loadEmptyDexL;
    int api_level;
} VMEnv;


JNIEnv *getEnv() {
    JNIEnv *env;
    VMEnv.vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6);
    return env;
}

JNIEnv *ensureEnvCreated() {
    JNIEnv *env = getEnv();
    if (env == NULL) {
        VMEnv.vm->AttachCurrentThread(&env, NULL);
    }
    return env;
}

int BoxCore::getCallingUid(JNIEnv *env, int orig) {
    env = ensureEnvCreated();
    return env->CallStaticIntMethod(VMEnv.NativeCoreClass, VMEnv.getCallingUidId, orig);
}

jstring BoxCore::redirectPathString(JNIEnv *env, jstring path) {
    env = ensureEnvCreated();
    return (jstring) env->CallStaticObjectMethod(VMEnv.NativeCoreClass, VMEnv.redirectPathString, path);
}

jobject BoxCore::redirectPathFile(JNIEnv *env, jobject path) {
    env = ensureEnvCreated();
    return env->CallStaticObjectMethod(VMEnv.NativeCoreClass, VMEnv.redirectPathFile, path);
}

jlongArray BoxCore::loadEmptyDex(JNIEnv *env) {
    env = ensureEnvCreated();
    return (jlongArray) env->CallStaticObjectMethod(VMEnv.NativeCoreClass, VMEnv.loadEmptyDex);
}

int BoxCore::getApiLevel() {
    return VMEnv.api_level;
}

JavaVM *BoxCore::getJavaVM() {
    return VMEnv.vm;
}

void nativeHook(JNIEnv *env) {
    BaseHook::init(env);
    UnixFileSystemHook::init(env);
    FileSystemHook::init();
    VMClassLoaderHook::init(env);

    BinderHook::init(env);
    DexFileHook::init(env);
    ObbMethodHook::init(env);
}

void hideXposed(JNIEnv *env, jclass clazz) {
    ALOGD("set hideXposed");
    VMClassLoaderHook::hideXposed();
}

void init(JNIEnv *env, jobject clazz, jint api_level) {
    ALOGD("NativeCore init.");
    VMEnv.api_level = api_level;
    VMEnv.NativeCoreClass = (jclass) env->NewGlobalRef(env->FindClass(VMCORE_CLASS));
    VMEnv.getCallingUidId = env->GetStaticMethodID(VMEnv.NativeCoreClass, "getCallingUid", "(I)I");
    VMEnv.redirectPathString = env->GetStaticMethodID(VMEnv.NativeCoreClass, "redirectPath",
                                                      "(Ljava/lang/String;)Ljava/lang/String;");
    VMEnv.redirectPathFile = env->GetStaticMethodID(VMEnv.NativeCoreClass, "redirectPath",
                                                    "(Ljava/io/File;)Ljava/io/File;");
    VMEnv.loadEmptyDex = env->GetStaticMethodID(VMEnv.NativeCoreClass, "loadEmptyDex",
                                                "()[J");

    JniHook::InitJniHook(env, api_level);
    ReflectMethodGuard::install(env, api_level);
}

void addIORule(JNIEnv *env, jclass clazz, jstring target_path,
               jstring relocate_path) {
    ALOGD("set addIORule");
    IO::addRule(env->GetStringUTFChars(target_path, JNI_FALSE),
                env->GetStringUTFChars(relocate_path, JNI_FALSE));
}

void enableIO(JNIEnv *env, jclass clazz) {
    ALOGD("set enableIO");
    IO::init(env);
    nativeHook(env);
}

jboolean resolvHooksReady(JNIEnv*, jclass) {
    return FileSystemHook::resolvHooksReady() ? JNI_TRUE : JNI_FALSE;
}

bool disableHiddenApi(JNIEnv *env, jclass clazz) {
    ALOGD("set disableHiddenApi");
    if(!disable_hidden_api(env)){
        ALOGD("set disableHiddenApi Fail!!!");
        return false;
    }
    return true;
}

bool disableResourceLoading(JNIEnv *env, jclass clazz) {
    ALOGD("set disableResourceLoading");
    if(!disable_resource_loading()){
        ALOGD("set disableResourceLoading Fail!!!");
        return false;
    }
    return true;
}

void setHideAdb(JNIEnv*, jclass, jboolean enabled) {
    set_guest_adb_hidden(enabled == JNI_TRUE);
}

void setGuestTunnelDns(JNIEnv*, jclass, jboolean enabled) {
    set_guest_tunnel_dns(enabled == JNI_TRUE);
}

void setResolvGuardOverlay(JNIEnv *env, jclass, jstring path) {
    if (!path) {
        set_guest_resolv_overlay("");
        return;
    }
    const char *value = env->GetStringUTFChars(path, nullptr);
    set_guest_resolv_overlay(value ? value : "");
    if (value) env->ReleaseStringUTFChars(path, value);
}

jboolean installResolvFileGuard(JNIEnv*, jclass) {
    return guest_resolv_file_guard_install() ? JNI_TRUE : JNI_FALSE;
}

jboolean resolvFileGuardActive(JNIEnv*, jclass) {
    return guest_resolv_file_guard_active() ? JNI_TRUE : JNI_FALSE;
}

void setGuestResolvPath(JNIEnv *env, jclass, jstring path) {
    if (!path) {
        set_guest_resolv_path("");
        return;
    }
    const char *value = env->GetStringUTFChars(path, nullptr);
    set_guest_resolv_path(value ? value : "");
    if (value) env->ReleaseStringUTFChars(path, value);
}

void updateSpoofedProperty(JNIEnv *env, jclass, jstring key, jstring value) {
    if (!key) return;
    const char *k = env->GetStringUTFChars(key, nullptr);
    const char *v = value ? env->GetStringUTFChars(value, nullptr) : nullptr;
    set_spoofed_property(k, v);
    env->ReleaseStringUTFChars(key, k);
    if (v) env->ReleaseStringUTFChars(value, v);
}

static JNINativeMethod gMethods[] = {
        {"updateSpoofedProperty", "(Ljava/lang/String;Ljava/lang/String;)V", (void *) updateSpoofedProperty},
        {"setHideAdb", "(Z)V",                                    (void *) setHideAdb},
        {"setGuestTunnelDns", "(Z)V",                             (void *) setGuestTunnelDns},
        {"setGuestResolvPath", "(Ljava/lang/String;)V",           (void *) setGuestResolvPath},
        {"setResolvGuardOverlay", "(Ljava/lang/String;)V",        (void *) setResolvGuardOverlay},
        {"installResolvFileGuard", "()Z",                         (void *) installResolvFileGuard},
        {"resolvFileGuardActive", "()Z",                          (void *) resolvFileGuardActive},
        {"disableHiddenApi", "()Z",                               (void *) disableHiddenApi},
        {"disableResourceLoading", "()Z",                         (void *) disableResourceLoading},
        {"hideXposed", "()V",                                     (void *) hideXposed},
        {"addIORule",  "(Ljava/lang/String;Ljava/lang/String;)V", (void *) addIORule},
        {"enableIO",   "()V",                                     (void *) enableIO},
        {"resolvHooksReady", "()Z",                               (void *) resolvHooksReady},
        {"enableMicTap", "(Ljava/lang/String;[BIIIIFFFZ)Z",      (void *) enableMicTap},
        {"processMicBytes", "([BIIII)V",                         (void *) processMicBytes},
        {"processMicShorts", "([SIIII)V",                        (void *) processMicShorts},
        {"processMicFloats", "([FIIII)V",                        (void *) processMicFloats},
        {"processMicDirect", "(Ljava/nio/ByteBuffer;IIIZ)V",      (void *) processMicDirect},
        {"enableCameraBlock", "()Z",                             (void *) enableCameraBlock},
        {"init",       "(I)V",                                    (void *) init},
};

int registerNativeMethods(JNIEnv *env, const char *className,
                          JNINativeMethod *gMethods, int numMethods) {
    jclass clazz;
    clazz = env->FindClass(className);
    if (clazz == nullptr) {
        return JNI_FALSE;
    }
    if (env->RegisterNatives(clazz, gMethods, numMethods) < 0) {
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

int registerNatives(JNIEnv *env) {
    if (!registerNativeMethods(env, VMCORE_CLASS, gMethods,
                               sizeof(gMethods) / sizeof(gMethods[0])))
        return JNI_FALSE;
    return JNI_TRUE;
}

void registerMethod(JNIEnv *jenv) {
    registerNatives(jenv);
}

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *reserved) {
    JNIEnv *env;
    VMEnv.vm = vm;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return JNI_EVERSION;
    }
    registerMethod(env);
    return JNI_VERSION_1_6;
}
