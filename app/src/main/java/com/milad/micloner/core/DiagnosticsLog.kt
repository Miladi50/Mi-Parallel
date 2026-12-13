package com.milad.micloner.core

import android.content.Context
import top.niunaijun.blackbox.utils.SpaceLog

/**
 * Mi Parallel's own events (update checks, UI errors, crashes of Mi Parallel itself). Since 1.1.0 they go into the
 * same event log as the parallel space (SpaceLog → Settings → Logs) so one report covers everything.
 */
object DiagnosticsLog {
    fun event(c: Context, tag: String, message: String, t: Throwable? = null) {
        if (SpaceLog.root() == null) SpaceLog.init(c)
        SpaceLog.event(if (t != null || tag == "crash") "E" else "I", "app_$tag", null, -1, message, t)
    }

    fun stackTrace(t: Throwable): String = SpaceLog.stackTrace(t)
}
