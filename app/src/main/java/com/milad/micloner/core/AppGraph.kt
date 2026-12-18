package com.milad.micloner.core

import android.content.Context
import com.milad.micloner.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Tiny manual DI container, created once in [com.milad.micloner.MiParallelApp] (main process only). */
class AppGraph(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** The phone's installed apps (for "Add apps"); loading starts at process start. */
    val apps = InstalledApps(context, scope).also { it.start() }
    val settings = SettingsRepository(context)
    /** Appearance settings (themes, text size, layout, motion, font). */
    val v150 by lazy { V150Prefs(context) }
}
