package com.milad.micloner.core

import android.content.Context
import android.os.FileObserver
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.utils.SpaceLog
import java.io.File
import java.util.concurrent.Executors

/**
 * Turns a crash report of an app in the parallel space (written by the runtime into files/space_logs/crashes/) into a
 * notification "<app> stopped" with a "View log" button. Runs in the space server process (alive while apps in the
 * space run) and in Mi Parallel's main process; a marker file makes sure each crash is announced only once.
 */
object CrashWatcher {
    @Volatile private var observer: FileObserver? = null
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mp-crash-watcher").apply { isDaemon = true }
    }

    /** crash file name: yyyyMMdd-HHmmss-SSS_<user>_<pkg>_<kind>.txt */
    data class CrashName(val user: Int, val pkg: String, val kind: String)

    fun parse(name: String): CrashName? {
        val base = name.removeSuffix(".txt")
        val parts = base.split('_')
        if (parts.size < 4) return null
        val user = parts[1].toIntOrNull() ?: return null
        val kind = parts.last()
        val pkg = parts.subList(2, parts.size - 1).joinToString("_")
        return CrashName(user, pkg, kind)
    }

    @Synchronized
    fun start(context: Context) {
        if (observer != null) return
        val root = SpaceLog.root() ?: run { SpaceLog.init(context); SpaceLog.root() } ?: return
        val dir = File(root, "crashes").apply { mkdirs() }
        val app = context.applicationContext ?: context
        @Suppress("DEPRECATION")
        val o = object : FileObserver(dir.absolutePath, CLOSE_WRITE or MOVED_TO) {
            override fun onEvent(event: Int, path: String?) {
                if (path == null || !path.endsWith(".txt")) return
                executor.execute { runCatching { announce(app, root, path) } }
            }
        }
        o.startWatching()
        observer = o
        // crashes written while nothing was watching (e.g. the space server itself restarted)
        executor.execute {
            runCatching {
                val recent = System.currentTimeMillis() - 10 * 60 * 1000L
                dir.listFiles()?.filter { it.lastModified() > recent }?.forEach { announce(app, root, it.name) }
            }
        }
    }

    private fun announce(context: Context, root: File, fileName: String) {
        val c = parse(fileName) ?: return
        if (c.pkg == "host" || c.pkg == "unknown") return
        val marks = File(root, "state/notified").apply { mkdirs() }
        if (!File(marks, fileName).createNewFile()) return
        val now = System.currentTimeMillis()
        val cutoff = now - 60 * 60 * 1000L
        val existing = marks.listFiles()?.filter { it.isFile }.orEmpty()
        val (old, recent) = existing.partition { it.lastModified() < cutoff }
        old.forEach { it.delete() }
        if (recent.size > 200) {
            recent.sortedBy { it.lastModified() }.take(recent.size - 200).forEach { it.delete() }
        }
        val label = labelOf(context, c.pkg, c.user)
        Notifications.createChannels(context)
        Notifications.postGuestCrash(context, label, fileName)
    }

    fun labelOf(context: Context, pkg: String, user: Int): String {
        runCatching {
            val pm = context.packageManager
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }
        runCatching {
            val ai = BlackBoxCore.getBPackageManager().getApplicationInfo(pkg, 0, user)
            if (ai != null) return BlackBoxCore.getPackageManager().getApplicationLabel(ai).toString()
        }
        return pkg
    }
}
