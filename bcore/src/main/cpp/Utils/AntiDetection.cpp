// Mi Parallel: native anti-virtualization hardening. See AntiDetection.h.
//
// What this hides from a guest process (banking / integrity-checked apps probe all of these through libc, below the
// ART file-redirection layer):
//   * /proc/self/cmdline (and /proc/<pid>/cmdline) -> report the guest's OWN package, not "<host>:pN".
//   * /proc/self/maps, /smaps, task/*/maps -> drop any line naming libblackbox.so, the host package, the virtual
//     root, or a known hook/root/Frida/Xposed artefact, so the app can't see it is mapped into a container.
//   * /proc/self/mounts, /mountinfo, /proc/mounts -> same line scrub (bind mounts into the virtual data dir, etc.).
//   * /proc/self/status, task/*/status -> TracerPid forced to 0 (defeat the common ptrace/debugger self-check).
//   * access()/stat()/fopen()/open()/readlink()/opendir() of su, magisk, Frida, Xposed and rival sandbox paths ->
//     ENOENT, so root/hook detectors come up clean.
//
// Installed with Dobby inline hooks on libc. On x86_64 (emulator / CI) DobbyHook is a stub that returns failure, so
// every hook install is a no-op and the guest runs exactly as before — the smoke test is unaffected.

#include <android/log.h>
#include <unistd.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/syscall.h>
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <errno.h>
#include <dirent.h>
#include <stdarg.h>
#include <string>
#include <vector>
#include <mutex>
#include "Dobby/dobby.h"
#include "xdl.h"
#include "AntiDetection.h"

#define LOG_TAG "MiParallel/Anti"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

// ---- memfd helper (serve a synthetic file as a real fd) --------------------------------------------------------
#ifndef SYS_memfd_create
#  if defined(__aarch64__)
#    define SYS_memfd_create 279
#  elif defined(__arm__)
#    define SYS_memfd_create 385
#  elif defined(__i386__)
#    define SYS_memfd_create 356
#  elif defined(__x86_64__)
#    define SYS_memfd_create 319
#  else
#    define SYS_memfd_create (-1)
#  endif
#endif

static int mp_memfd(const char *name) {
    return (int) syscall(SYS_memfd_create, name, 0u);
}

// Create a read-only fd whose contents are `data`. Returns -1 on failure.
static int serve_fd(const std::string &data) {
    int fd = mp_memfd("mp");
    if (fd < 0) return -1;
    size_t off = 0;
    while (off < data.size()) {
        ssize_t w = write(fd, data.data() + off, data.size() - off);
        if (w <= 0) {
            if (errno == EINTR) continue;
            close(fd);
            return -1;
        }
        off += (size_t) w;
    }
    lseek(fd, 0, SEEK_SET);
    return fd;
}

// ---- state ----------------------------------------------------------------------------------------------------
static std::mutex g_lock;
static bool g_enabled = false;
static bool g_installed = false;
static std::string g_guest_pkg;
static std::string g_host_pkg;
static std::vector<std::string> g_hide;   // substrings to scrub / block

static const char *const kBlocked[] = {
        // superuser / root managers
        "/su", "/sbin/su", "/system/bin/su", "/system/xbin/su", "/system/sbin/su",
        "/data/local/su", "/data/local/bin/su", "/data/local/xbin/su", "/system/bin/.ext/.su",
        "/system/usr/we-need-root/", "/cache/su", "/dev/su", "/system/bin/failsafe/su",
        "/system/app/Superuser.apk", "/system/app/SuperSU", "/system/xbin/daemonsu",
        "/system/xbin/busybox", "/system/bin/magisk", "/system/xbin/magisk", "/sbin/magisk",
        "/data/adb/magisk", "/data/adb/modules", "/data/adb/ksu", "/dev/.magisk", "/sbin/.magisk",
        "/cache/magisk.log", "/init.magisk.rc", "magisk",
        // Frida / Xposed / hooking frameworks
        "frida", "frida-server", "frida-agent", "gum-js-loop", "gmain", "linjector",
        "/data/local/tmp/re.frida.server", "libfrida", "frida-gadget",
        "XposedBridge.jar", "/system/framework/XposedBridge.jar", "/system/xposed.prop",
        "de.robv.android.xposed", "edxposed", "lsposed", "/data/adb/lspd", "riru",
        "substrate", "com.saurik.substrate",
        // rival virtual-app / dual-space sandboxes
        "/data/data/com.lody.virtual", "/data/data/io.va.exposed", "/data/data/com.lbe.parallel",
        "/data/data/com.excelliance.dualaid", "/data/data/com.dual.dualspace",
        "/data/data/com.ludashi.superboost", "/data/data/com.bly.dkplat",
        "top.niunaijun.blackbox", "com.lody.virtual",
        nullptr,
};

// A path probe is blocked when it names a root/hook/rival artefact, OR names the host / virtual root (g_hide).
static bool should_block(const char *path) {
    if (!path || !g_enabled) return false;
    // never interfere with the guest's own virtualized storage reads
    if (strstr(path, "/proc/net/")) return false;
    for (int i = 0; kBlocked[i]; ++i) {
        if (strstr(path, kBlocked[i])) return true;
    }
    std::lock_guard<std::mutex> l(g_lock);
    for (const auto &w : g_hide) {
        if (!w.empty() && strstr(path, w.c_str())) return true;
    }
    return false;
}

// classify a /proc path we synthesize
static int my_pid_cached = 0;
static bool is_cmdline_path(const char *p) {
    if (!p) return false;
    if (!strcmp(p, "/proc/self/cmdline")) return true;
    char buf[64];
    snprintf(buf, sizeof(buf), "/proc/%d/cmdline", my_pid_cached);
    return !strcmp(p, buf);
}
static bool ends_with(const char *p, const char *suf) {
    size_t lp = strlen(p), ls = strlen(suf);
    return lp >= ls && !strcmp(p + lp - ls, suf);
}
static bool is_proc_self(const char *p) {
    if (!p) return false;
    if (!strncmp(p, "/proc/self/", 11)) return true;
    char buf[32];
    snprintf(buf, sizeof(buf), "/proc/%d/", my_pid_cached);
    return !strncmp(p, buf, strlen(buf));
}
static bool is_maps_path(const char *p) {
    return is_proc_self(p) && (ends_with(p, "/maps") || ends_with(p, "/smaps") || ends_with(p, "/smaps_rollup"));
}
static bool is_mounts_path(const char *p) {
    if (!p) return false;
    if (!strcmp(p, "/proc/mounts")) return true;
    return is_proc_self(p) && (ends_with(p, "/mounts") || ends_with(p, "/mountinfo"));
}
static bool is_status_path(const char *p) {
    return is_proc_self(p) && ends_with(p, "/status");
}

// ---- synthetic content -----------------------------------------------------------------------------------------
static std::string read_fd_all(int fd) {
    std::string out;
    char buf[8192];
    ssize_t n;
    while ((n = read(fd, buf, sizeof(buf))) > 0) out.append(buf, (size_t) n);
    return out;
}

static bool line_is_hidden(const std::string &line) {
    std::lock_guard<std::mutex> l(g_lock);
    for (const auto &w : g_hide) {
        if (!w.empty() && line.find(w) != std::string::npos) return true;
    }
    if (!g_host_pkg.empty() && line.find(g_host_pkg) != std::string::npos) return true;
    static const char *art[] = {"libblackbox", "niunaijun", "blackbox", "frida", "xposed", "lspd",
                                "magisk", "substrate", "riru", nullptr};
    for (int i = 0; art[i]; ++i) if (line.find(art[i]) != std::string::npos) return true;
    return false;
}

static std::string scrub_lines(const std::string &in) {
    std::string out;
    size_t start = 0;
    while (start <= in.size()) {
        size_t nl = in.find('\n', start);
        std::string line = (nl == std::string::npos) ? in.substr(start) : in.substr(start, nl - start);
        if (!line.empty() && !line_is_hidden(line)) {
            out += line;
            if (nl != std::string::npos) out += '\n';
        } else if (line.empty() && nl != std::string::npos) {
            // keep a bare blank line only if original had one mid-file (rare); skip trailing
        }
        if (nl == std::string::npos) break;
        start = nl + 1;
    }
    return out;
}

// TracerPid -> 0 so a debugger/ptrace self-check reads clean
static std::string scrub_status(const std::string &in) {
    std::string out = in;
    size_t pos = out.find("TracerPid:");
    if (pos != std::string::npos) {
        size_t eol = out.find('\n', pos);
        std::string repl = "TracerPid:\t0";
        out.replace(pos, (eol == std::string::npos ? out.size() : eol) - pos, repl);
    }
    return out;
}

// Build the fd for a /proc path we intercept, or -1 if we don't synthesize it.
static int synth_proc_fd(const char *path) {
    if (is_cmdline_path(path)) {
        std::string cmd;
        { std::lock_guard<std::mutex> l(g_lock); cmd = g_guest_pkg; }
        cmd.push_back('\0');
        return serve_fd(cmd);
    }
    if (is_maps_path(path) || is_mounts_path(path) || is_status_path(path)) {
        int real = -1;
        // read the genuine file through the raw syscall to avoid our own open hook
        real = (int) syscall(SYS_openat, AT_FDCWD, path, O_RDONLY | O_CLOEXEC, 0);
        if (real < 0) return -1;
        std::string content = read_fd_all(real);
        close(real);
        std::string fixed = is_status_path(path) ? scrub_status(content) : scrub_lines(content);
        return serve_fd(fixed);
    }
    return -1;
}

// ---- libc hooks -----------------------------------------------------------------------------------------------
static int (*orig_open)(const char *, int, ...) = nullptr;
static int (*orig_openat)(int, const char *, int, ...) = nullptr;
static FILE *(*orig_fopen)(const char *, const char *) = nullptr;
static int (*orig_access)(const char *, int) = nullptr;
static int (*orig_faccessat)(int, const char *, int, int) = nullptr;
static int (*orig_stat)(const char *, struct stat *) = nullptr;
static int (*orig_lstat)(const char *, struct stat *) = nullptr;
static ssize_t (*orig_readlink)(const char *, char *, size_t) = nullptr;
static DIR *(*orig_opendir)(const char *) = nullptr;

static int my_open(const char *path, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) {
        va_list ap; va_start(ap, flags); mode = (mode_t) va_arg(ap, int); va_end(ap);
    }
    if (g_enabled && path) {
        if (should_block(path)) { errno = ENOENT; return -1; }
        int fd = synth_proc_fd(path);
        if (fd >= 0) return fd;
    }
    return orig_open ? orig_open(path, flags, mode) : -1;
}

static int my_openat(int dirfd, const char *path, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) {
        va_list ap; va_start(ap, flags); mode = (mode_t) va_arg(ap, int); va_end(ap);
    }
    if (g_enabled && path && (dirfd == AT_FDCWD || path[0] == '/')) {
        if (should_block(path)) { errno = ENOENT; return -1; }
        int fd = synth_proc_fd(path);
        if (fd >= 0) return fd;
    }
    return orig_openat ? orig_openat(dirfd, path, flags, mode) : -1;
}

static FILE *my_fopen(const char *path, const char *mode) {
    if (g_enabled && path) {
        if (should_block(path)) { errno = ENOENT; return nullptr; }
        int fd = synth_proc_fd(path);
        if (fd >= 0) {
            FILE *f = fdopen(fd, "r");
            if (!f) close(fd);
            return f;
        }
    }
    return orig_fopen ? orig_fopen(path, mode) : nullptr;
}

static int my_access(const char *path, int md) {
    if (should_block(path)) { errno = ENOENT; return -1; }
    return orig_access ? orig_access(path, md) : -1;
}
static int my_faccessat(int dirfd, const char *path, int md, int flg) {
    if (should_block(path)) { errno = ENOENT; return -1; }
    return orig_faccessat ? orig_faccessat(dirfd, path, md, flg) : -1;
}
static int my_stat(const char *path, struct stat *st) {
    if (should_block(path)) { errno = ENOENT; return -1; }
    return orig_stat ? orig_stat(path, st) : -1;
}
static int my_lstat(const char *path, struct stat *st) {
    if (should_block(path)) { errno = ENOENT; return -1; }
    return orig_lstat ? orig_lstat(path, st) : -1;
}
static ssize_t my_readlink(const char *path, char *buf, size_t sz) {
    if (should_block(path)) { errno = ENOENT; return -1; }
    return orig_readlink ? orig_readlink(path, buf, sz) : -1;
}
static DIR *my_opendir(const char *path) {
    if (should_block(path)) { errno = ENOENT; return nullptr; }
    return orig_opendir ? orig_opendir(path) : nullptr;
}

static void hook_one(void *handle, const char *sym, void *repl, void **orig) {
    void *target = xdl_dsym(handle, sym, nullptr);
    if (!target) target = xdl_sym(handle, sym, nullptr);
    if (!target) { LOGD("sym not found: %s", sym); return; }
    if (DobbyHook(target, repl, orig) != 0) {
        LOGD("hook failed (ABI stub?): %s", sym);
    }
}

static void install_hooks() {
    if (g_installed) return;
    void *handle = xdl_open("libc.so", XDL_DEFAULT);
    if (!handle) { LOGD("xdl_open libc failed"); return; }
    hook_one(handle, "open", (void *) my_open, (void **) &orig_open);
    hook_one(handle, "openat", (void *) my_openat, (void **) &orig_openat);
    hook_one(handle, "fopen", (void *) my_fopen, (void **) &orig_fopen);
    hook_one(handle, "access", (void *) my_access, (void **) &orig_access);
    hook_one(handle, "faccessat", (void *) my_faccessat, (void **) &orig_faccessat);
    hook_one(handle, "stat", (void *) my_stat, (void **) &orig_stat);
    hook_one(handle, "lstat", (void *) my_lstat, (void **) &orig_lstat);
    hook_one(handle, "readlink", (void *) my_readlink, (void **) &orig_readlink);
    hook_one(handle, "opendir", (void *) my_opendir, (void **) &orig_opendir);
    xdl_close(handle);
    g_installed = true;
    LOGD("anti-detection hooks installed");
}

void antidetect_enable(const std::string &guestPkg, const std::string &hostPkg,
                       const std::vector<std::string> &hideWords) {
    {
        std::lock_guard<std::mutex> l(g_lock);
        g_guest_pkg = guestPkg;
        g_host_pkg = hostPkg;
        g_hide = hideWords;
        g_enabled = true;
    }
    my_pid_cached = getpid();
    install_hooks();
    LOGD("anti-detection enabled for %s (host %s, %zu hide words)", guestPkg.c_str(), hostPkg.c_str(), hideWords.size());
}
