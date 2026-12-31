#include "FileSystemHook.h"
#include "Log.h"
#include "xdl.h"
#include "../Utils/VirtualSpoof.h"
#include "Dobby/dobby.h"
#include <fcntl.h>
#include <stdarg.h>
#include <cstdio>
#include <cstring>
#include <errno.h>


static int (*orig_open)(const char *pathname, int flags, ...) = nullptr;
static int (*orig_open64)(const char *pathname, int flags, ...) = nullptr;
static int (*orig_openat)(int dirfd, const char *pathname, int flags, ...) = nullptr;
static int (*orig_openat64)(int dirfd, const char *pathname, int flags, ...) = nullptr;
static FILE* (*orig_fopen)(const char *pathname, const char *mode) = nullptr;
static FILE* (*orig_fopen64)(const char *pathname, const char *mode) = nullptr;
static bool resolv_hooks_ready = false;

static const char* redirected_resolv(const char* pathname) {
    return guest_resolv_redirect(pathname);
}

static bool deny_resolv(const char* pathname) {
    if (!guest_resolv_denied(pathname)) return false;
    errno = ENOENT;
    return true;
}

int new_open(const char *pathname, int flags, ...) {
    pathname = redirected_resolv(pathname);
    if (deny_resolv(pathname)) return -1;
    va_list args;
    va_start(args, flags);
    mode_t mode = va_arg(args, mode_t);
    va_end(args);
    if (!orig_open) {
        errno = ENOSYS;
        return -1;
    }
    return orig_open(pathname, flags, mode);
}

int new_open64(const char *pathname, int flags, ...) {
    pathname = redirected_resolv(pathname);
    if (deny_resolv(pathname)) return -1;
    va_list args;
    va_start(args, flags);
    mode_t mode = va_arg(args, mode_t);
    va_end(args);
    if (!orig_open64) {
        errno = ENOSYS;
        return -1;
    }
    return orig_open64(pathname, flags, mode);
}

static int new_openat(int dirfd, const char *pathname, int flags, ...) {
    pathname = redirected_resolv(pathname);
    if (deny_resolv(pathname)) return -1;
    va_list args;
    va_start(args, flags);
    mode_t mode = va_arg(args, mode_t);
    va_end(args);
    if (!orig_openat) {
        errno = ENOSYS;
        return -1;
    }
    return orig_openat(dirfd, pathname, flags, mode);
}

static int new_openat64(int dirfd, const char *pathname, int flags, ...) {
    pathname = redirected_resolv(pathname);
    if (deny_resolv(pathname)) return -1;
    va_list args;
    va_start(args, flags);
    mode_t mode = va_arg(args, mode_t);
    va_end(args);
    if (!orig_openat64) {
        errno = ENOSYS;
        return -1;
    }
    return orig_openat64(dirfd, pathname, flags, mode);
}

static FILE* new_fopen(const char *pathname, const char *mode) {
    pathname = redirected_resolv(pathname);
    if (deny_resolv(pathname)) return nullptr;
    if (!orig_fopen) {
        errno = ENOSYS;
        return nullptr;
    }
    return orig_fopen(pathname, mode);
}

static FILE* new_fopen64(const char *pathname, const char *mode) {
    pathname = redirected_resolv(pathname);
    if (deny_resolv(pathname)) return nullptr;
    if (!orig_fopen64) {
        errno = ENOSYS;
        return nullptr;
    }
    return orig_fopen64(pathname, mode);
}

static void* libc_symbol(void* handle, const char* name) {
    void* target = xdl_dsym(handle, name, nullptr);
    if (!target) target = xdl_sym(handle, name, nullptr);
    return target;
}

static bool hook_symbol(void* target, void* replacement, void** original, const char* name) {
    if (!target) {
        ALOGE("FileSystemHook: %s missing", name);
        return false;
    }
    if (DobbyHook(target, replacement, original) == 0) {
        return true;
    }
    ALOGE("FileSystemHook: %s hook failed, retrying", name);
    if (DobbyHook(target, replacement, original) == 0) {
        return true;
    }
    ALOGE("FileSystemHook: %s hook failed", name);
    *original = nullptr;
    return false;
}

static bool hook_required(void* target, void* replacement, void** original, const char* name) {
    return hook_symbol(target, replacement, original, name);
}

static bool hook_distinct64(void* target64, void* target, void* replacement, void** original, const char* name) {
    if (!target64 || target64 == target) {
        return true;
    }
    return hook_symbol(target64, replacement, original, name);
}

bool FileSystemHook::resolvHooksReady() {
    return resolv_hooks_ready;
}

void FileSystemHook::init() {
    ALOGD("FileSystemHook: Initializing file system hooks");
    resolv_hooks_ready = false;

    void* handle = xdl_open("libc.so", XDL_DEFAULT);
    if (!handle) {
        ALOGE("FileSystemHook: Failed to open libc.so");
        return;
    }

    void* open_target = libc_symbol(handle, "open");
    void* open64_target = libc_symbol(handle, "open64");
    void* openat_target = libc_symbol(handle, "openat");
    void* openat64_target = libc_symbol(handle, "openat64");
    void* fopen_target = libc_symbol(handle, "fopen");
    void* fopen64_target = libc_symbol(handle, "fopen64");

    bool ready = true;
    ready = hook_required(open_target, (void*)new_open, (void**)&orig_open, "open") && ready;
    ready = hook_distinct64(open64_target, open_target, (void*)new_open64, (void**)&orig_open64, "open64") && ready;
    ready = hook_required(openat_target, (void*)new_openat, (void**)&orig_openat, "openat") && ready;
    ready = hook_distinct64(openat64_target, openat_target, (void*)new_openat64, (void**)&orig_openat64, "openat64") && ready;
    ready = hook_required(fopen_target, (void*)new_fopen, (void**)&orig_fopen, "fopen") && ready;
    ready = hook_distinct64(fopen64_target, fopen_target, (void*)new_fopen64, (void**)&orig_fopen64, "fopen64") && ready;
    resolv_hooks_ready = ready;
    if (!resolv_hooks_ready) {
        ALOGE("FileSystemHook: resolv redirect hooks are not ready");
    }

    xdl_close(handle);
}
