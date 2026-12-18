// Mi Parallel: system-property spoofing for apps running in a parallel space.
// Upstream (NewBlackbox) hooked __system_property_get from a library constructor, i.e. in EVERY process that loaded
// libblackbox.so - including Mi Parallel itself - and always reported a Pixel 6 on Android 12. That made the host
// lie about its own device and gave guests an inconsistent picture (Android 12 release string on an SDK 34 runtime).
// Now nothing happens until the runtime calls NativeCore.setSpoofProps() inside a guest process with the device
// profile the user picked for that app; with no profile the hook is never installed.
#include <sys/system_properties.h>
#include <cstring>
#include <string>
#include <map>
#include <mutex>
#include "./xdl.h"
#include <android/log.h>
#include <dlfcn.h>
#include "Dobby/dobby.h"
#include "VirtualSpoof.h"

#define LOG_TAG "MiParallel/Spoof"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

static std::map<std::string, std::string> g_props;
static std::mutex g_lock;
static bool g_hooked = false;
static int (*orig_system_property_get)(const char *name, char *value) = nullptr;

static int my_system_property_get(const char *name, char *value) {
    if (name != nullptr && value != nullptr) {
        std::lock_guard<std::mutex> l(g_lock);
        auto it = g_props.find(name);
        if (it != g_props.end()) {
            size_t n = it->second.size();
            if (n >= PROP_VALUE_MAX) n = PROP_VALUE_MAX - 1;
            memcpy(value, it->second.c_str(), n);
            value[n] = '\0';
            return (int) n;
        }
    }
    if (orig_system_property_get) return orig_system_property_get(name, value);
    if (value) value[0] = '\0';
    return 0;
}

static bool install_property_get_hook() {
    if (g_hooked) return true;
    void *handle = xdl_open("libc.so", XDL_DEFAULT);
    if (!handle) return false;
    void *target = xdl_dsym(handle, "__system_property_get", nullptr);
    if (!target) target = xdl_sym(handle, "__system_property_get", nullptr);
    bool ok = false;
    if (target && DobbyHook(target, (void *) my_system_property_get, (void **) &orig_system_property_get) == 0) {
        ok = true;
    }
    xdl_close(handle);
    g_hooked = ok;
    LOGD("property hook %s", ok ? "installed" : "unavailable on this ABI");
    return ok;
}

bool virtual_spoof_set(const std::map<std::string, std::string> &props) {
    {
        std::lock_guard<std::mutex> l(g_lock);
        g_props = props;
    }
    if (props.empty()) return true;
    return install_property_get_hook();
}
