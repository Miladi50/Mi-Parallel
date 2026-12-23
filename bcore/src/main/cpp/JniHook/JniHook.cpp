



#include <jni.h>
#include "JniHook.h"
#include "Log.h"
#include "ArtMethod.h"

static struct {
    int api_level;
    unsigned int art_field_size;
    int art_field_flags_offset;

    unsigned int art_method_size;
    int art_method_flags_offset;
    int art_method_native_offset;

    int class_flags_offset;

    jclass method_utils_class;
    jmethodID get_method_desc_id;
    jmethodID get_method_declaring_class_id;
    jmethodID get_method_name_id;

} HookEnv;

inline static uint32_t GetAccessFlags(const char *art_method) {
    return *reinterpret_cast<const uint32_t *>(art_method + HookEnv.art_method_flags_offset);
}

inline static bool SetAccessFlags(char *art_method, uint32_t flags) {
    *reinterpret_cast<uint32_t *>(art_method + HookEnv.art_method_flags_offset) = flags;
    return true;
}

inline static bool AddAccessFlag(char *art_method, uint32_t flag) {
    uint32_t old_flag = GetAccessFlags(art_method);
    uint32_t new_flag = old_flag | flag;
    return new_flag != old_flag && SetAccessFlags(art_method, new_flag);
}

inline static bool ClearAccessFlag(char *art_method, uint32_t flag) {
    uint32_t old_flag = GetAccessFlags(art_method);
    uint32_t new_flag = old_flag & ~flag;
    return new_flag != old_flag && SetAccessFlags(art_method, new_flag);
}

inline static bool HasAccessFlag(char *art_method, uint32_t flag) {
    uint32_t flags = GetAccessFlags(art_method);
    ALOGD("AccessFlag:flags = 0x%x,flag = 0x%x",flags,flag);
    return (flags & flag) == flag;
}


inline static bool IsNativeMethod(char *art_method) {
    try {
        return HasAccessFlag(art_method, kAccNative);
    } catch (...) {
        ALOGD("NativeCore: Error checking native method flag, assuming not native");
        return false;
    }
}

inline static bool ClearFastNativeFlag(char *art_method) {
    
    return HookEnv.api_level < __ANDROID_API_P__ && ClearAccessFlag(art_method, kAccFastNative);
}

static void *GetArtMethod(JNIEnv *env, jclass clazz, jmethodID methodId, bool isStatic) {
    if (HookEnv.api_level >= __ANDROID_API_Q__) {
        jclass executable = env->FindClass("java/lang/reflect/Executable");
        if (!executable) { env->ExceptionClear(); return nullptr; }
        jfieldID artId = env->GetFieldID(executable, "artMethod", "J");
        if (!artId) { env->ExceptionClear(); env->DeleteLocalRef(executable); return nullptr; }
        jobject method = env->ToReflectedMethod(clazz, methodId, isStatic);
        if (!method) { env->ExceptionClear(); env->DeleteLocalRef(executable); return nullptr; }
        void *res = reinterpret_cast<void *>(env->GetLongField(method, artId));
        env->DeleteLocalRef(method);
        env->DeleteLocalRef(executable);
        return res;
    } else {
        return methodId;
    }
}

static void *GetFieldMethod(JNIEnv *env, jobject field) {
    if (!field) return nullptr;
    if (HookEnv.api_level >= __ANDROID_API_Q__) {
        jclass fieldClass = env->FindClass("java/lang/reflect/Field");
        if (!fieldClass) { env->ExceptionClear(); return nullptr; }
        jmethodID getArtField = env->GetMethodID(fieldClass, "getArtField", "()J");
        if (!getArtField) { env->ExceptionClear(); env->DeleteLocalRef(fieldClass); return nullptr; }
        void *res = reinterpret_cast<void *>(env->CallLongMethod(field, getArtField));
        env->DeleteLocalRef(fieldClass);
        return res;
    } else {
        return env->FromReflectedField(field);
    }
}

bool CheckFlags(void *artMethod) {
    if (!artMethod) return false;
    char *method = static_cast<char *>(artMethod);

    try {
        if (!HasAccessFlag(method, kAccNative)) {
            ALOGD("Method is not native, skipping hook");
            return false;
        }
        ClearFastNativeFlag(method);
        return true;
    } catch (...) {
        ALOGD("Error checking method flags, assuming not native");
        return false;
    }
}

void JniHook::HookJniFun(JNIEnv *env, jobject java_method, void *new_fun,
                         void **orig_fun, bool is_static) {
    auto dc = reinterpret_cast<jstring>(env->CallStaticObjectMethod(
            HookEnv.method_utils_class, HookEnv.get_method_declaring_class_id, java_method));
    auto mn = reinterpret_cast<jstring>(env->CallStaticObjectMethod(
            HookEnv.method_utils_class, HookEnv.get_method_name_id, java_method));
    auto sg = reinterpret_cast<jstring>(env->CallStaticObjectMethod(
            HookEnv.method_utils_class, HookEnv.get_method_desc_id, java_method));
    if (!dc || !mn || !sg) {
        if (dc) env->DeleteLocalRef(dc);
        if (mn) env->DeleteLocalRef(mn);
        if (sg) env->DeleteLocalRef(sg);
        return;
    }
    const char *class_name = env->GetStringUTFChars(dc, JNI_FALSE);
    const char *method_name = env->GetStringUTFChars(mn, JNI_FALSE);
    const char *sign = env->GetStringUTFChars(sg, JNI_FALSE);
    if (class_name && method_name && sign) {
        HookJniFun(env, class_name, method_name, sign, new_fun, orig_fun, is_static);
    }
    if (class_name) env->ReleaseStringUTFChars(dc, class_name);
    if (method_name) env->ReleaseStringUTFChars(mn, method_name);
    if (sign) env->ReleaseStringUTFChars(sg, sign);
    env->DeleteLocalRef(dc);
    env->DeleteLocalRef(mn);
    env->DeleteLocalRef(sg);
}

void
JniHook::HookJniFun(JNIEnv *env, const char *class_name, const char *method_name, const char *sign,
                    void *new_fun, void **orig_fun, bool is_static) {
    if (HookEnv.art_method_native_offset == 0 || HookEnv.art_method_flags_offset == 0) {
        return;
    }
    jclass clazz = env->FindClass(class_name);
    if (!clazz) {
        ALOGD("findClass fail: %s %s", class_name, method_name);
        env->ExceptionClear();
        return;
    }
    jmethodID method = nullptr;
    if (is_static) {
        method = env->GetStaticMethodID(clazz, method_name, sign);
    } else {
        method = env->GetMethodID(clazz, method_name, sign);
    }
    if (!method) {
        env->ExceptionClear();
        ALOGD("get method id fail: %s %s", class_name, method_name);
        env->DeleteLocalRef(clazz);
        return;
    }
    JNINativeMethod gMethods[] = {
            {method_name, sign, (void *) new_fun},
    };

    auto artMethod = reinterpret_cast<uintptr_t *>(GetArtMethod(env, clazz, method, is_static));
    if (!CheckFlags(artMethod)) {
        ALOGD("Skipping hook for non-native method: %s.%s", class_name, method_name);
        env->DeleteLocalRef(clazz);
        return;
    }
    *orig_fun = reinterpret_cast<void *>(artMethod[HookEnv.art_method_native_offset]);
    if (env->RegisterNatives(clazz, gMethods, 1) < 0) {
        ALOGE("jni hook error. class：%s, method：%s", class_name, method_name);
        env->DeleteLocalRef(clazz);
        return;
    }

    if (HookEnv.api_level == __ANDROID_API_O__ || HookEnv.api_level == __ANDROID_API_O_MR1__) {
        AddAccessFlag((char *) artMethod, kAccFastNative);
    }
    env->DeleteLocalRef(clazz);
    ALOGD("register class：%s, method：%s success!", class_name, method_name);
}

__attribute__((section (".mytext")))  JNICALL void native_offset
        (JNIEnv *env, jclass obj) {
}

__attribute__((section (".mytext")))  JNICALL void native_offset2
        (JNIEnv *env, jclass obj) {
}

__attribute__((section (".mytext")))  JNICALL void set_method_accessible
        (JNIEnv *env, jclass obj, jclass clazz, jobject method) {
    if (HookEnv.art_method_flags_offset == 0 || !method) return;
    jmethodID methodId = env->FromReflectedMethod(method);
    if (!methodId) { env->ExceptionClear(); return; }
    jclass modifierCls = env->FindClass("java/lang/reflect/Modifier");
    jclass methodCls = env->GetObjectClass(method);
    if (!modifierCls || !methodCls) {
        env->ExceptionClear();
        if (modifierCls) env->DeleteLocalRef(modifierCls);
        if (methodCls) env->DeleteLocalRef(methodCls);
        return;
    }
    jmethodID getMods = env->GetMethodID(methodCls, "getModifiers", "()I");
    jmethodID isStaticId = env->GetStaticMethodID(modifierCls, "isStatic", "(I)Z");
    env->DeleteLocalRef(methodCls);
    if (!getMods || !isStaticId) {
        env->ExceptionClear();
        env->DeleteLocalRef(modifierCls);
        return;
    }
    jint mods = env->CallIntMethod(method, getMods);
    bool isStatic = env->CallStaticBooleanMethod(modifierCls, isStaticId, mods) == JNI_TRUE;
    env->DeleteLocalRef(modifierCls);
    char *art_method = static_cast<char *>(GetArtMethod(env, clazz, methodId, isStatic));
    if (!art_method) return;
    AddAccessFlag(art_method, kAccPublic);
    if (HookEnv.api_level >= __ANDROID_API_Q__) {
        AddAccessFlag(art_method, kAccPublicApi);
    }
}

__attribute__((section (".mytext")))  JNICALL void set_field_accessible
        (JNIEnv *env, jclass obj, jclass clazz, jobject field) {
    if (HookEnv.art_field_flags_offset == 0) return;
    char *artField = static_cast<char *>(GetFieldMethod(env, field));
    if (!artField) return;
    AddAccessFlag(artField, kAccPublic);
    if (HookEnv.api_level >= __ANDROID_API_Q__) {
        AddAccessFlag(artField, kAccPublicApi);
    }
    ClearAccessFlag(artField, kAccFinal);
}

void registerNative(JNIEnv *env) {
    jclass clazz = env->FindClass("top/niunaijun/jnihook/jni/JniHook");
    if (!clazz) { env->ExceptionClear(); return; }
    JNINativeMethod gMethods[] = {
            {"nativeOffset",  "()V",                                            (void *) native_offset},
            {"nativeOffset2", "()V",                                            (void *) native_offset2},
            {"setAccessible", "(Ljava/lang/Class;Ljava/lang/reflect/Method;)V", (void *) set_method_accessible},
            {"setAccessible", "(Ljava/lang/Class;Ljava/lang/reflect/Field;)V",  (void *) set_field_accessible},
    };
    if (env->RegisterNatives(clazz, gMethods, sizeof(gMethods) / sizeof(gMethods[0])) < 0) {
        ALOGE("jni register error.");
    }
    env->DeleteLocalRef(clazz);
}

void JniHook::InitJniHook(JNIEnv *env, int api_level) {
    registerNative(env);
    HookEnv.api_level = api_level;

    jclass clazz = env->FindClass("top/niunaijun/jnihook/jni/JniHook");
    if (!clazz) { env->ExceptionClear(); return; }
    jmethodID nativeOffsetId = env->GetStaticMethodID(clazz, "nativeOffset", "()V");
    jmethodID nativeOffset2Id = env->GetStaticMethodID(clazz, "nativeOffset2", "()V");

    jfieldID nativeOffsetFieldId = env->GetStaticFieldID(clazz, "NATIVE_OFFSET", "I");
    jfieldID nativeOffsetField2Id = env->GetStaticFieldID(clazz, "NATIVE_OFFSET_2", "I");
    if (!nativeOffsetId || !nativeOffset2Id || !nativeOffsetFieldId || !nativeOffsetField2Id) {
        env->ExceptionClear();
        env->DeleteLocalRef(clazz);
        return;
    }

    jobject f1 = env->ToReflectedField(clazz, nativeOffsetFieldId, true);
    jobject f2 = env->ToReflectedField(clazz, nativeOffsetField2Id, true);
    void *nativeOffsetField = GetFieldMethod(env, f1);
    void *nativeOffsetField2 = GetFieldMethod(env, f2);
    env->DeleteLocalRef(f1);
    env->DeleteLocalRef(f2);
    auto fieldAddr1 = reinterpret_cast<uintptr_t>(nativeOffsetField);
    auto fieldAddr2 = reinterpret_cast<uintptr_t>(nativeOffsetField2);
    if (fieldAddr2 <= fieldAddr1 || (fieldAddr2 - fieldAddr1) > 256) {
        ALOGE("init jni hook error. unexpected art_field_size!");
        env->DeleteLocalRef(clazz);
        return;
    }
    HookEnv.art_field_size = static_cast<unsigned int>(fieldAddr2 - fieldAddr1);

    void *nativeOffset = GetArtMethod(env, clazz, nativeOffsetId, true);
    void *nativeOffset2 = GetArtMethod(env, clazz, nativeOffset2Id, true);
    auto methodAddr1 = reinterpret_cast<uintptr_t>(nativeOffset);
    auto methodAddr2 = reinterpret_cast<uintptr_t>(nativeOffset2);
    if (methodAddr2 <= methodAddr1 || (methodAddr2 - methodAddr1) > 256) {
        ALOGE("init jni hook error. unexpected art_method_size!");
        env->DeleteLocalRef(clazz);
        return;
    }
    HookEnv.art_method_size = static_cast<unsigned int>(methodAddr2 - methodAddr1);

    size_t maxPtrSlots = HookEnv.art_method_size / sizeof(uintptr_t);
    auto artMethod = reinterpret_cast<uintptr_t *>(nativeOffset);
    size_t i = 0;
    for (i = 0; i < maxPtrSlots; ++i) {
        if (reinterpret_cast<void *>(artMethod[i]) == native_offset) {
            HookEnv.art_method_native_offset = static_cast<int>(i);
            break;
        }
    }
    if (i == maxPtrSlots) {
        ALOGE("init jni hook error. art_method_native_offset not found!");
        env->DeleteLocalRef(clazz);
        return;
    }

    uint32_t baseFlags = kAccPublic | kAccStatic | kAccNative | kAccFinal;
    uint32_t flags = baseFlags;
    if (api_level >= __ANDROID_API_Q__) {
        flags |= kAccPublicApi;
    }
    uint32_t flagsWithNterp = flags;
    if (api_level >= __ANDROID_API_S__) {
        flagsWithNterp |= kAccNterpInvokeFastPathFlag;
    }

    size_t maxMethodU32Slots = HookEnv.art_method_size / sizeof(uint32_t);
    char *start = reinterpret_cast<char *>(artMethod);
    int foundMethodFlags = 0;
    for (i = 1; i < maxMethodU32Slots; ++i) {
        auto value = *reinterpret_cast<uint32_t *>(start + i * sizeof(uint32_t));
        if (value == flagsWithNterp || value == flags) {
            foundMethodFlags = static_cast<int>(i * sizeof(uint32_t));
            break;
        }
    }
    if (foundMethodFlags == 0) {
        // Fallback for newer ART versions adding internal access flag bits.
        for (i = 1; i < maxMethodU32Slots; ++i) {
            auto value = *reinterpret_cast<uint32_t *>(start + i * sizeof(uint32_t));
            if ((value & baseFlags) == baseFlags && (value & 0x0000FE00u) == 0u) {
                foundMethodFlags = static_cast<int>(i * sizeof(uint32_t));
                break;
            }
        }
    }
    if (foundMethodFlags == 0) {
        ALOGE("init jni hook error. art_method_flags_offset not found!");
        HookEnv.art_method_native_offset = 0;
        env->DeleteLocalRef(clazz);
        return;
    }
    HookEnv.art_method_flags_offset = foundMethodFlags;

    uint32_t fieldBaseFlags = kAccPublic | kAccStatic | kAccFinal;
    uint32_t fieldFlags = fieldBaseFlags;
    if (api_level >= __ANDROID_API_Q__) {
        fieldFlags |= kAccPublicApi;
    }
    size_t maxFieldU32Slots = HookEnv.art_field_size / sizeof(uint32_t);
    char *fieldStart = reinterpret_cast<char *>(nativeOffsetField);
    int foundFieldFlags = 0;
    for (i = 1; i < maxFieldU32Slots; ++i) {
        auto value = *reinterpret_cast<uint32_t *>(fieldStart + i * sizeof(uint32_t));
        if (value == fieldFlags || value == fieldBaseFlags) {
            foundFieldFlags = static_cast<int>(i * sizeof(uint32_t));
            break;
        }
    }
    if (foundFieldFlags == 0) {
        ALOGE("init jni hook error. art_field_flags_offset not found!");
        HookEnv.art_method_native_offset = 0;
        HookEnv.art_method_flags_offset = 0;
        env->DeleteLocalRef(clazz);
        return;
    }
    HookEnv.art_field_flags_offset = foundFieldFlags;

    jclass localUtils = env->FindClass("top/niunaijun/jnihook/MethodUtils");
    if (localUtils) {
        HookEnv.method_utils_class = reinterpret_cast<jclass>(env->NewGlobalRef(localUtils));
        HookEnv.get_method_desc_id = env->GetStaticMethodID(HookEnv.method_utils_class, "getDesc",
                                                            "(Ljava/lang/reflect/Method;)Ljava/lang/String;");
        HookEnv.get_method_declaring_class_id = env->GetStaticMethodID(HookEnv.method_utils_class,
                                                                       "getDeclaringClass",
                                                                       "(Ljava/lang/reflect/Method;)Ljava/lang/String;");
        HookEnv.get_method_name_id = env->GetStaticMethodID(HookEnv.method_utils_class, "getMethodName",
                                                            "(Ljava/lang/reflect/Method;)Ljava/lang/String;");
        env->DeleteLocalRef(localUtils);
    }
    env->DeleteLocalRef(clazz);
}

