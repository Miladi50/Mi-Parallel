



#include "IO.h"
#include "Log.h"
#include <cstring>
#include <mutex>

jmethodID getAbsolutePathMethodId;

static std::mutex relocate_mutex;
list<IO::RelocateInfo> relocate_rule;

static std::string replaceAll(const char *str, const std::string &src, const std::string &dst) {
    if (!str || src.empty()) {
        return str ? std::string(str) : std::string();
    }
    std::string out(str);
    size_t pos = 0;
    while ((pos = out.find(src, pos)) != std::string::npos) {
        out.replace(pos, src.length(), dst);
        pos += dst.length();
    }
    return out;
}

const char *IO::redirectPath(const char *__path) {
    if (!__path) {
        return nullptr;
    }

    if (strstr(__path, "resource-cache")) {
        ALOGD("Blocking resource-cache path: %s", __path);
        return "/dev/null";
    }

    if (strstr(__path, "@idmap")) {
        ALOGD("Blocking idmap path: %s", __path);
        return "/dev/null";
    }

    if (strstr(__path, "systemui") && (strstr(__path, ".frro") || strstr(__path, "-accent-") || strstr(__path, "-dynamic-") || strstr(__path, "-neutral-"))) {
        ALOGD("Blocking systemui problematic path: %s", __path);
        return "/dev/null";
    }

    if (strstr(__path, "data@resource-cache@")) {
        ALOGD("Blocking data@resource-cache@ pattern: %s", __path);
        return "/dev/null";
    }

    if (strstr(__path, ".frro")) {
        ALOGD("Blocking .frro file: %s", __path);
        return "/dev/null";
    }

    if (strstr(__path, "systemui")) {
        ALOGD("Blocking systemui path: %s", __path);
        return "/dev/null";
    }

    thread_local std::string redirected;
    std::lock_guard<std::mutex> guard(relocate_mutex);
    for (const auto &info : relocate_rule) {
        if (!info.targetPath.empty() && strstr(__path, info.targetPath.c_str()) && !strstr(__path, "/blackbox/")) {
            redirected = replaceAll(__path, info.targetPath, info.relocatePath);
            return redirected.c_str();
        }
    }
    return __path;
}

jstring IO::redirectPath(JNIEnv *env, jstring path) {
    return BoxCore::redirectPathString(env, path);
}

jobject IO::redirectPath(JNIEnv *env, jobject path) {
    return BoxCore::redirectPathFile(env, path);
}

void IO::addRule(const char *targetPath, const char *relocatePath) {
    if (!targetPath || !relocatePath) {
        return;
    }
    IO::RelocateInfo info{};
    info.targetPath = targetPath;
    info.relocatePath = relocatePath;
    std::lock_guard<std::mutex> guard(relocate_mutex);
    relocate_rule.push_back(std::move(info));
}

void IO::init(JNIEnv *env) {
    jclass tmpFile = env->FindClass("java/io/File");
    if (tmpFile) {
        getAbsolutePathMethodId = env->GetMethodID(tmpFile, "getAbsolutePath", "()Ljava/lang/String;");
        env->DeleteLocalRef(tmpFile);
    }
}
