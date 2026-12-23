package com.milad.micloner.space

import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.configuration.ClientConfiguration
import java.io.File

/**
 * Mi Parallel 1.0: glue between the app and the parallel-space runtime (module :bcore, adapted from NewBlackbox /
 * BlackBox, Apache-2.0). Apps added to a space are not installed in Android: their original APK runs inside Mi
 * Parallel's own stub processes (`:p0`…`:p49`), with system services proxied and file paths redirected per space.
 *
 * Everything here is defensive: a failure to start the runtime leaves Mi Parallel's UI working, and the Space screen
 * shows why the parallel space is unavailable.
 */
object SpaceEngine {
    private const val TAG = "MiParallel/Space"
    const val PREFS = "space_engine"

    @Volatile var attached = false
        private set
    @Volatile var created = false
        private set
    @Volatile var failure: Throwable? = null
        private set

    /** null when the runtime can run on this phone, else a short reason key (see [reasonText]). */
    fun unsupportedReason(): String? = when {
        Build.VERSION.SDK_INT < 26 -> "android_old"
        Build.SUPPORTED_ABIS.none { it == "arm64-v8a" || it == "armeabi-v7a" } -> "abi"
        else -> null
    }

    fun processName(ctx: Context): String {
        if (Build.VERSION.SDK_INT >= 28) Application.getProcessName()?.let { return it }
        return runCatching { File("/proc/self/cmdline").readText().trim('\u0000', ' ', '\n') }.getOrDefault(ctx.packageName)
    }

    private val stubProcess = Regex(""":p\d+$""")

    /** The runtime's own processes: the space server (`:black`) and the app processes (`:p0`…). */
    fun isEngineProcess(ctx: Context): Boolean {
        val p = processName(ctx)
        return p != ctx.packageName && (p.endsWith(":black") || stubProcess.containsMatchIn(p))
    }

    fun isMainProcess(ctx: Context): Boolean = processName(ctx) == ctx.packageName

    /** Called from Application.attachBaseContext in every process. */
    fun attach(app: Application, base: Context) {
        if (unsupportedReason() != null) return
        try {
            BlackBoxCore.get().doAttachBaseContext(base, Config(base))
            attached = true
        } catch (t: Throwable) {
            failure = t
            Log.e(TAG, "space runtime attach failed", t)
        }
    }

    /** Called from Application.onCreate in every process (after [attach]). */
    fun create() {
        if (!attached) return
        try {
            BlackBoxCore.get().doCreate()
            created = true
        } catch (t: Throwable) {
            failure = t
            Log.e(TAG, "space runtime create failed", t)
        }
    }

    /** true when the Space tab can install / launch apps. */
    val ready: Boolean get() = attached && created

    private class Config(private val base: Context) : ClientConfiguration() {
        private val prefs get() = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        override fun getHostPackageName(): String = base.packageName
        override fun isHideRoot(): Boolean = prefs.getBoolean("hide_root", false)
        override fun isDisableFlagSecure(): Boolean = prefs.getBoolean("allow_screenshots", false)
        override fun isEnableDaemonService(): Boolean = prefs.getBoolean("keep_alive", true)
        override fun isEnableLauncherActivity(): Boolean = !prefs.getBoolean("skip_splash", false)
        /** Never: Mi Parallel does not send logs anywhere. */
        override fun getLogSenderChatId(): String? = null
        override fun requestInstallPackage(file: File?, userId: Int): Boolean = false
    }
}
