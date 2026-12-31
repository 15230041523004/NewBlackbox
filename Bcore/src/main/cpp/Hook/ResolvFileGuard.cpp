#include "ResolvFileGuard.h"
#include "Log.h"
#include "../Utils/VirtualSpoof.h"
#include "xdl.h"

#include <atomic>
#include <cstdarg>
#include <cerrno>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <unordered_set>
#include <dirent.h>
#include <dlfcn.h>
#include <elf.h>
#include <fcntl.h>
#include <link.h>
#include <linux/filter.h>
#include <linux/sched.h>
#include <linux/seccomp.h>
#include <poll.h>
#include <pthread.h>
#include <sched.h>
#include <signal.h>
#include <sys/eventfd.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/mount.h>
#include <sys/prctl.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/uio.h>
#include <unistd.h>
#include <vector>

#ifndef AT_FDCWD
#define AT_FDCWD -100
#endif

#ifndef __NR_openat2
#define __NR_openat2 437
#endif

namespace {

std::atomic<bool> g_guard_active{false};
std::atomic<bool> g_mount_ready{false};
std::atomic<bool> g_seccomp_ready{false};
std::atomic<bool> g_got_ready{false};
std::atomic<int> g_supervisor_tid{0};
std::atomic<int> g_listener_count{0};
char g_overlay[512] = {0};
int g_listeners[64];
int g_wake = -1;
thread_local bool g_thread_filtered = false;
std::mutex g_covered_mutex;
std::unordered_set<int> g_covered_tids;

void mark_thread_covered(int tid) {
    if (tid <= 0) return;
    std::lock_guard<std::mutex> lock(g_covered_mutex);
    g_covered_tids.insert(tid);
}

bool thread_has_resolv_filter(int tid) {
    std::lock_guard<std::mutex> lock(g_covered_mutex);
    return g_covered_tids.find(tid) != g_covered_tids.end();
}

int nr_open() {
#ifdef __NR_open
    return __NR_open;
#else
    return -1;
#endif
}

int nr_openat() {
#ifdef __NR_openat
    return __NR_openat;
#else
    return -1;
#endif
}

int nr_openat2() {
#ifdef __NR_openat2
    return __NR_openat2;
#else
    return -1;
#endif
}

bool path_is_resolv(const char* path) {
    if (!path) return false;
    return strcmp(path, "/etc/resolv.conf") == 0
            || strcmp(path, "/system/etc/resolv.conf") == 0
            || strcmp(path, "/etc/./resolv.conf") == 0
            || strcmp(path, "/system/etc/./resolv.conf") == 0;
}

bool dir_is_etc(const char* dir) {
    if (!dir) return false;
    return strcmp(dir, "/etc") == 0
            || strcmp(dir, "/etc/") == 0
            || strcmp(dir, "/system/etc") == 0
            || strcmp(dir, "/system/etc/") == 0;
}

bool read_remote(pid_t pid, uint64_t pointer, void* out, size_t length) {
    iovec local{out, length};
    iovec remote{reinterpret_cast<void*>(static_cast<uintptr_t>(pointer)), length};
#ifdef __NR_process_vm_readv
    return syscall(__NR_process_vm_readv, pid, &local, 1, &remote, 1, 0) == static_cast<ssize_t>(length);
#else
    return false;
#endif
}

bool read_remote_cstr(pid_t pid, uint64_t pointer, char* out, size_t capacity) {
    if (!pointer || capacity == 0) return false;
    size_t offset = 0;
    while (offset + 1 < capacity) {
        char chunk[64];
        size_t want = sizeof(chunk);
        if (want > capacity - offset - 1) want = capacity - offset - 1;
        if (!read_remote(pid, pointer + offset, chunk, want)) {
            if (offset == 0) return false;
            break;
        }
        for (size_t i = 0; i < want; ++i) {
            out[offset + i] = chunk[i];
            if (chunk[i] == '\0') return true;
        }
        offset += want;
    }
    out[capacity - 1] = '\0';
    return offset > 0;
}

bool resolve_dirfd(pid_t pid, int dirfd, char* out, size_t capacity) {
    char link[64];
    if (dirfd == AT_FDCWD) {
        snprintf(link, sizeof(link), "/proc/%d/cwd", pid);
    } else {
        snprintf(link, sizeof(link), "/proc/%d/fd/%d", pid, dirfd);
    }
    ssize_t n = readlink(link, out, capacity - 1);
    if (n <= 0) return false;
    out[n] = '\0';
    return true;
}

bool remote_path_is_resolv(pid_t pid, int dirfd, uint64_t path_ptr) {
    char path[256];
    if (!read_remote_cstr(pid, path_ptr, path, sizeof(path))) return false;
    if (path[0] == '/') return path_is_resolv(path);
    if (strcmp(path, "resolv.conf") != 0 && strcmp(path, "./resolv.conf") != 0) return false;
    char dir[256];
    if (!resolve_dirfd(pid, dirfd, dir, sizeof(dir))) return false;
    return dir_is_etc(dir);
}

bool should_deny_local(int dirfd, const char* path) {
    if (!guest_tunnel_dns_enabled()) return false;
    if (!path) return false;
    if (path[0] == '/') return path_is_resolv(path);
    if (strcmp(path, "resolv.conf") != 0 && strcmp(path, "./resolv.conf") != 0) return false;
    char dir[256];
    if (!resolve_dirfd(getpid(), dirfd, dir, sizeof(dir))) return false;
    return dir_is_etc(dir);
}

bool ensure_overlay() {
    if (g_overlay[0] == '\0') {
        char cmdline[128] = {0};
        int fd = open("/proc/self/cmdline", O_RDONLY | O_CLOEXEC);
        if (fd >= 0) {
            ssize_t n = read(fd, cmdline, sizeof(cmdline) - 1);
            close(fd);
            if (n > 0) cmdline[n] = '\0';
        }
        const char* pkg = cmdline[0] ? cmdline : "com.blacktwin";
        snprintf(g_overlay, sizeof(g_overlay), "/data/user/0/%s/cache/blackbox-dns-denied", pkg);
        mkdir(g_overlay, 0700);
        snprintf(g_overlay, sizeof(g_overlay), "/data/user/0/%s/cache/blackbox-dns-denied/resolv.conf", pkg);
    }
    int fd = open(g_overlay, O_CREAT | O_TRUNC | O_WRONLY | O_CLOEXEC, 0600);
    if (fd < 0) return false;
    close(fd);
    return true;
}

bool bind_resolv_targets() {
    if (!ensure_overlay()) {
        ALOGE("ResolvFileGuard: overlay file is unavailable");
        return false;
    }
    if (unshare(CLONE_NEWNS) != 0) {
        ALOGE("ResolvFileGuard: unshare mount namespace failed errno=%d", errno);
        return false;
    }
    if (mount("", "/", nullptr, MS_REC | MS_PRIVATE, nullptr) != 0) {
        ALOGE("ResolvFileGuard: private mount propagation failed errno=%d", errno);
        return false;
    }
    bool bound = false;
    if (mount(g_overlay, "/etc/resolv.conf", nullptr, MS_BIND, nullptr) == 0) {
        bound = true;
    } else {
        ALOGE("ResolvFileGuard: bind /etc/resolv.conf failed errno=%d", errno);
    }
    if (mount(g_overlay, "/system/etc/resolv.conf", nullptr, MS_BIND, nullptr) == 0) {
        bound = true;
    } else {
        ALOGE("ResolvFileGuard: bind /system/etc/resolv.conf failed errno=%d", errno);
    }
    return bound;
}

bool decide_open(const seccomp_notif& request) {
    int nr = request.data.nr;
    if (nr == nr_open()) {
        return !remote_path_is_resolv(request.pid, AT_FDCWD, request.data.args[0]);
    }
    if (nr == nr_openat() || nr == nr_openat2()) {
        return !remote_path_is_resolv(request.pid, static_cast<int>(request.data.args[0]), request.data.args[1]);
    }
    return true;
}

void answer_notification(int listener) {
    seccomp_notif request{};
    if (ioctl(listener, SECCOMP_IOCTL_NOTIF_RECV, &request) != 0) return;
    seccomp_notif_resp response{};
    response.id = request.id;
    if (decide_open(request)) {
        response.flags = SECCOMP_USER_NOTIF_FLAG_CONTINUE;
    } else {
        response.error = -ENOENT;
    }
    ioctl(listener, SECCOMP_IOCTL_NOTIF_SEND, &response);
}

void supervise() {
    while (true) {
        int count = g_listener_count.load();
        std::vector<pollfd> waiters;
        waiters.push_back({g_wake, POLLIN, 0});
        for (int i = 0; i < count; ++i) waiters.push_back({g_listeners[i], POLLIN, 0});
        if (poll(waiters.data(), static_cast<nfds_t>(waiters.size()), -1) < 0) {
            if (errno == EINTR) continue;
            break;
        }
        if (waiters[0].revents & POLLIN) {
            eventfd_t value = 0;
            eventfd_read(g_wake, &value);
        }
        for (size_t i = 1; i < waiters.size(); ++i) {
            if (waiters[i].revents & POLLIN) answer_notification(waiters[i].fd);
        }
    }
}

bool build_filter(std::vector<sock_filter>* filter) {
    std::vector<int> notify;
    if (nr_open() >= 0) notify.push_back(nr_open());
    if (nr_openat() >= 0) notify.push_back(nr_openat());
    if (nr_openat2() >= 0) notify.push_back(nr_openat2());
    if (notify.empty()) return false;
    filter->clear();
    filter->push_back(BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(seccomp_data, nr)));
    const size_t jumps = filter->size();
    for (size_t i = 0; i < notify.size(); ++i) {
        filter->push_back(BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, static_cast<uint32_t>(notify[i]), 0, 0));
    }
    filter->push_back(BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW));
    const size_t notify_at = filter->size();
    filter->push_back(BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_USER_NOTIF));
    for (size_t i = 0; i < notify.size(); ++i) {
        const size_t at = jumps + i;
        (*filter)[at].jt = static_cast<uint8_t>(notify_at - at - 1);
        (*filter)[at].jf = 0;
    }
    return notify_at < 256;
}

bool install_listener_here(const std::vector<sock_filter>& filter) {
    if (g_thread_filtered) return true;
    if (prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) != 0) return false;
    sock_fprog program{static_cast<unsigned short>(filter.size()), const_cast<sock_filter*>(filter.data())};
    int listener = static_cast<int>(syscall(__NR_seccomp, SECCOMP_SET_MODE_FILTER,
                                            SECCOMP_FILTER_FLAG_NEW_LISTENER, &program));
    if (listener < 0) return false;
    int slot = g_listener_count.fetch_add(1);
    if (slot >= 64) {
        close(listener);
        return false;
    }
    g_listeners[slot] = listener;
    g_thread_filtered = true;
    mark_thread_covered(static_cast<int>(syscall(__NR_gettid)));
    if (g_wake >= 0) eventfd_write(g_wake, 1);
    return true;
}

std::vector<sock_filter> g_filter;

void guard_signal(int) {
    install_listener_here(g_filter);
}

int guard_signal_number() {
    return SIGRTMIN + 7;
}

bool cover_existing_threads() {
    DIR* dir = opendir("/proc/self/task");
    if (!dir) return false;
    pid_t self = static_cast<pid_t>(syscall(__NR_gettid));
    while (dirent* entry = readdir(dir)) {
        int tid = atoi(entry->d_name);
        if (tid <= 0 || tid == self || tid == g_supervisor_tid.load() || thread_has_resolv_filter(tid)) continue;
        syscall(__NR_tgkill, getpid(), tid, guard_signal_number());
    }
    closedir(dir);
    for (int attempt = 0; attempt < 50; ++attempt) {
        bool pending = false;
        dir = opendir("/proc/self/task");
        if (!dir) break;
        while (dirent* entry = readdir(dir)) {
            int tid = atoi(entry->d_name);
            if (tid > 0 && tid != g_supervisor_tid.load() && !thread_has_resolv_filter(tid)) pending = true;
        }
        closedir(dir);
        if (!pending) return true;
        usleep(20000);
    }
    return false;
}

bool install_seccomp() {
    if (g_seccomp_ready.load()) return true;
    if (!build_filter(&g_filter)) return false;
    g_wake = eventfd(0, EFD_CLOEXEC);
    if (g_wake < 0) return false;
    struct sigaction action{};
    action.sa_handler = guard_signal;
    sigemptyset(&action.sa_mask);
    action.sa_flags = SA_RESTART;
    if (sigaction(guard_signal_number(), &action, nullptr) != 0) return false;
    pthread_t thread;
    pthread_create(&thread, nullptr, [](void*) -> void* {
        g_supervisor_tid.store(static_cast<int>(syscall(__NR_gettid)));
        supervise();
        return nullptr;
    }, nullptr);
    pthread_detach(thread);
    for (int attempt = 0; attempt < 50 && g_supervisor_tid.load() == 0; ++attempt) usleep(1000);
    if (!install_listener_here(g_filter)) {
        const int saved = errno;
        void *runtime = dlopen("libnetwork_runtime.so", RTLD_NOW);
        if (runtime != nullptr) {
            auto covered = reinterpret_cast<bool (*)()>(dlsym(runtime, "bt_gateway_resolv_covered"));
            if (covered != nullptr && covered()) {
                ALOGD("ResolvFileGuard: open notify stacked on the guest socket listener");
                return true;
            }
        }
        ALOGE("ResolvFileGuard: seccomp listener unavailable errno=%d", saved);
        return false;
    }
    if (!cover_existing_threads()) {
        ALOGE("ResolvFileGuard: seccomp left an unfiltered thread");
        return false;
    }
    return true;
}

#if defined(__aarch64__)
#define RELOC_JUMP_SLOT R_AARCH64_JUMP_SLOT
#define RELOC_GLOB_DAT R_AARCH64_GLOB_DAT
#elif defined(__arm__)
#define RELOC_JUMP_SLOT R_ARM_JUMP_SLOT
#define RELOC_GLOB_DAT R_ARM_GLOB_DAT
#elif defined(__x86_64__)
#define RELOC_JUMP_SLOT R_X86_64_JUMP_SLOT
#define RELOC_GLOB_DAT R_X86_64_GLOB_DAT
#elif defined(__i386__)
#define RELOC_JUMP_SLOT R_386_JMP_SLOT
#define RELOC_GLOB_DAT R_386_GLOB_DAT
#endif

using open_fn = int (*)(const char*, int, ...);
using openat_fn = int (*)(int, const char*, int, ...);
using fopen_fn = FILE* (*)(const char*, const char*);

open_fn g_orig_open = nullptr;
openat_fn g_orig_openat = nullptr;
fopen_fn g_orig_fopen = nullptr;

int hooked_open(const char* path, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) {
        va_list args;
        va_start(args, flags);
        mode = static_cast<mode_t>(va_arg(args, int));
        va_end(args);
    }
    if (should_deny_local(AT_FDCWD, path)) {
        errno = ENOENT;
        return -1;
    }
    if (g_orig_open) return g_orig_open(path, flags, mode);
    return static_cast<int>(syscall(nr_openat() >= 0 ? nr_openat() : nr_open(), AT_FDCWD, path, flags, mode));
}

int hooked_openat(int dirfd, const char* path, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) {
        va_list args;
        va_start(args, flags);
        mode = static_cast<mode_t>(va_arg(args, int));
        va_end(args);
    }
    if (should_deny_local(dirfd, path)) {
        errno = ENOENT;
        return -1;
    }
    if (g_orig_openat) return g_orig_openat(dirfd, path, flags, mode);
    return static_cast<int>(syscall(nr_openat(), dirfd, path, flags, mode));
}

FILE* hooked_fopen(const char* path, const char* mode) {
    if (should_deny_local(AT_FDCWD, path)) {
        errno = ENOENT;
        return nullptr;
    }
    if (g_orig_fopen) return g_orig_fopen(path, mode);
    int flags = O_RDONLY;
    if (mode && strchr(mode, '+')) flags = O_RDWR;
    else if (mode && (strchr(mode, 'w') || strchr(mode, 'a'))) flags = O_WRONLY;
    int fd = hooked_openat(AT_FDCWD, path, flags);
    if (fd < 0) return nullptr;
    FILE* file = fdopen(fd, mode ? mode : "r");
    if (!file) close(fd);
    return file;
}

bool protect_write(void* addr, void* value) {
    uintptr_t page = reinterpret_cast<uintptr_t>(addr) & ~static_cast<uintptr_t>(4095);
    if (mprotect(reinterpret_cast<void*>(page), 4096, PROT_READ | PROT_WRITE) != 0) return false;
    *reinterpret_cast<void**>(addr) = value;
    mprotect(reinterpret_cast<void*>(page), 4096, PROT_READ);
    return true;
}

void maybe_replace(const char* name, void** slot) {
    if (!name || !slot) return;
    if (strcmp(name, "open") == 0 || strcmp(name, "open64") == 0) {
        if (!g_orig_open) g_orig_open = reinterpret_cast<open_fn>(*slot);
        protect_write(slot, reinterpret_cast<void*>(hooked_open));
    } else if (strcmp(name, "openat") == 0 || strcmp(name, "openat64") == 0) {
        if (!g_orig_openat) g_orig_openat = reinterpret_cast<openat_fn>(*slot);
        protect_write(slot, reinterpret_cast<void*>(hooked_openat));
    } else if (strcmp(name, "fopen") == 0 || strcmp(name, "fopen64") == 0) {
        if (!g_orig_fopen) g_orig_fopen = reinterpret_cast<fopen_fn>(*slot);
        protect_write(slot, reinterpret_cast<void*>(hooked_fopen));
    }
}

int patch_module(dl_phdr_info* info) {
    if (!info || !info->dlpi_phdr) return 0;
    const ElfW(Phdr)* dynamic = nullptr;
    for (ElfW(Half) i = 0; i < info->dlpi_phnum; ++i) {
        if (info->dlpi_phdr[i].p_type == PT_DYNAMIC) {
            dynamic = &info->dlpi_phdr[i];
            break;
        }
    }
    if (!dynamic) return 0;
    auto* dyn = reinterpret_cast<ElfW(Dyn)*>(info->dlpi_addr + dynamic->p_vaddr);
    ElfW(Sym)* symtab = nullptr;
    const char* strtab = nullptr;
    void* jmprel = nullptr;
    size_t pltrelsz = 0;
    bool plt_is_rela = true;
    for (; dyn->d_tag != DT_NULL; ++dyn) {
        if (dyn->d_tag == DT_SYMTAB) symtab = reinterpret_cast<ElfW(Sym)*>(info->dlpi_addr + dyn->d_un.d_ptr);
        if (dyn->d_tag == DT_STRTAB) strtab = reinterpret_cast<const char*>(info->dlpi_addr + dyn->d_un.d_ptr);
        if (dyn->d_tag == DT_JMPREL) jmprel = reinterpret_cast<void*>(info->dlpi_addr + dyn->d_un.d_ptr);
        if (dyn->d_tag == DT_PLTRELSZ) pltrelsz = dyn->d_un.d_val;
        if (dyn->d_tag == DT_PLTREL) plt_is_rela = dyn->d_un.d_val == DT_RELA;
    }
    if (!symtab || !strtab || !jmprel || pltrelsz == 0) return 0;
    if (plt_is_rela) {
        auto* rela = reinterpret_cast<ElfW(Rela)*>(jmprel);
        size_t count = pltrelsz / sizeof(ElfW(Rela));
        for (size_t i = 0; i < count; ++i) {
#if defined(__LP64__)
            unsigned type = ELF64_R_TYPE(rela[i].r_info);
            unsigned sym = ELF64_R_SYM(rela[i].r_info);
#else
            unsigned type = ELF32_R_TYPE(rela[i].r_info);
            unsigned sym = ELF32_R_SYM(rela[i].r_info);
#endif
            if (type != RELOC_JUMP_SLOT && type != RELOC_GLOB_DAT) continue;
            maybe_replace(strtab + symtab[sym].st_name,
                          reinterpret_cast<void**>(info->dlpi_addr + rela[i].r_offset));
        }
    } else {
        auto* rel = reinterpret_cast<ElfW(Rel)*>(jmprel);
        size_t count = pltrelsz / sizeof(ElfW(Rel));
        for (size_t i = 0; i < count; ++i) {
            unsigned type = ELF32_R_TYPE(rel[i].r_info);
            unsigned sym = ELF32_R_SYM(rel[i].r_info);
            if (type != RELOC_JUMP_SLOT && type != RELOC_GLOB_DAT) continue;
            maybe_replace(strtab + symtab[sym].st_name,
                          reinterpret_cast<void**>(info->dlpi_addr + rel[i].r_offset));
        }
    }
    return 0;
}

int iterate_cb(dl_phdr_info* info, size_t, void*) {
    return patch_module(info);
}

bool install_got() {
    xdl_iterate_phdr(iterate_cb, nullptr, XDL_DEFAULT);
    return g_orig_open || g_orig_openat || g_orig_fopen;
}

}  // namespace

void resolv_file_guard_set_overlay(const char* path) {
    if (!path || !path[0]) return;
    strncpy(g_overlay, path, sizeof(g_overlay) - 1);
    g_overlay[sizeof(g_overlay) - 1] = '\0';
}

bool resolv_file_guard_active() {
    return g_guard_active.load();
}

bool resolv_file_guard_install() {
    if (!guest_tunnel_dns_enabled()) return false;
    if (g_guard_active.load()) return true;

    bool mounted = bind_resolv_targets();
    g_mount_ready.store(mounted);
    bool filtered = install_seccomp();
    g_seccomp_ready.store(filtered);
    bool got = install_got();
    g_got_ready.store(got);

    bool active = mounted || filtered;
    g_guard_active.store(active);
    if (!active) {
        ALOGE("ResolvFileGuard: resolv reads are not covered mount=%d seccomp=%d got=%d",
              mounted ? 1 : 0, filtered ? 1 : 0, got ? 1 : 0);
    } else {
        ALOGD("ResolvFileGuard: resolv reads fail closed mount=%d seccomp=%d got=%d",
              mounted ? 1 : 0, filtered ? 1 : 0, got ? 1 : 0);
    }
    return active;
}
