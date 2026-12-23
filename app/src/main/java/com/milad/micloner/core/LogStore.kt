package com.milad.micloner.core

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.milad.micloner.BuildConfigShim
import com.milad.micloner.space.SpaceEngine
import top.niunaijun.blackbox.utils.SpaceLog
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** One line of files/space_logs/events.log (see SpaceLog.line). */
data class LogEvent(
    val time: String,
    val level: Char,
    val process: String,
    val pid: Int,
    val type: String,
    val userId: Int,
    val pkg: String?,
    val message: String,
) {
    val levelRank: Int get() = rank(level)

    companion object {
        fun rank(l: Char): Int = when (l) { 'V' -> 0; 'D' -> 1; 'I' -> 2; 'W' -> 3; 'E' -> 4; else -> 2 }
    }
}

data class CrashReport(val file: File, val pkg: String, val userId: Int, val kind: String, val time: Long)

/**
 * Reads Mi Parallel's logs (the parallel space's event log, crash reports and per-app state) for Settings → Logs and
 * builds the shareable report. Nothing leaves the phone unless the user shares the report.
 */
object LogStore {
    fun root(context: Context): File {
        if (SpaceLog.root() == null) SpaceLog.init(context)
        return SpaceLog.root() ?: File(context.filesDir, "space_logs")
    }

    fun events(context: Context, max: Int = 4000): List<LogEvent> {
        val r = root(context)
        val lines = ArrayList<String>()
        listOf(File(r, "events.1.log"), File(r, "events.log")).forEach { f -> if (f.isFile) runCatching { lines.addAll(f.readLines()) } }
        return lines.takeLast(max).mapNotNull(::parse)
    }

    fun parse(line: String): LogEvent? {
        val p = line.split('\t', limit = 8)
        if (p.size < 8) return null
        return LogEvent(
            time = p[0], level = p[1].firstOrNull() ?: 'I', process = p[2], pid = p[3].toIntOrNull() ?: 0, type = p[4],
            userId = p[5].toIntOrNull() ?: -1, pkg = p[6].takeIf { it != "-" && it.isNotBlank() },
            message = unescape(p[7]),
        )
    }

    private fun unescape(s: String): String {
        if (!s.contains('\\')) return s
        val b = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                when (s[i + 1]) { 'n' -> b.append('\n'); '\\' -> b.append('\\'); else -> { b.append(ch); b.append(s[i + 1]) } }
                i += 2
            } else { b.append(ch); i++ }
        }
        return b.toString()
    }

    fun crashes(context: Context): List<CrashReport> {
        val dir = File(root(context), "crashes")
        return dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".txt") }.mapNotNull { f ->
            val n = CrashWatcher.parse(f.name) ?: return@mapNotNull null
            CrashReport(f, n.pkg, n.user, n.kind, f.lastModified())
        }.sortedByDescending { it.time }
    }

    fun clear(context: Context) {
        val r = root(context)
        File(r, "events.log").delete(); File(r, "events.1.log").delete()
        File(r, "crashes").deleteRecursively()
        File(r, "state").listFiles()?.filter { it.isFile }?.forEach { it.delete() }
    }

    /** Builds the report zip: summary, event log, crash reports, app states and a logcat capture of Mi Parallel's processes. */
    fun buildReport(context: Context, summary: String): File {
        val r = root(context)
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 60 * 60 * 1000L
        dir.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val out = File(dir, "miparallel-report-$stamp.zip")
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            fun put(name: String, bytes: ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
            put("report.txt", (header(context) + "\n" + summary).toByteArray())
            listOf("events.1.log", "events.log").forEach { n -> File(r, n).takeIf { it.isFile }?.let { put(n, it.readBytes()) } }
            File(r, "crashes").listFiles()?.filter { it.isFile }?.forEach { put("crashes/${it.name}", it.readBytes()) }
            File(r, "state").listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }?.forEach { put("state/${it.name}", it.readBytes()) }
            // apps in the space run in Mi Parallel's own processes (same uid), so their log lines are readable here
            captureLogcat()?.let { put("logcat.txt", it) }
        }
        return out
    }

    private fun captureLogcat(): ByteArray? = runCatching {
        val maxBytes = 2 * 1024 * 1024
        val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-t", "6000").redirectErrorStream(true).start()
        val buf = java.io.ByteArrayOutputStream()
        var truncated = false
        val reader = Thread({
            runCatching {
                p.inputStream.use { ins ->
                    val chunk = ByteArray(8192)
                    while (true) {
                        val n = ins.read(chunk)
                        if (n <= 0) break
                        val remain = maxBytes - buf.size()
                        if (remain <= 0) {
                            truncated = true
                            break
                        }
                        buf.write(chunk, 0, minOf(n, remain))
                        if (n > remain) {
                            truncated = true
                            break
                        }
                    }
                }
            }
        }, "mp-logcat-reader").apply { isDaemon = true; start() }
        try {
            if (!p.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) {
                truncated = true
                p.destroyForcibly()
            }
            reader.join(1000)
        } finally {
            runCatching { p.inputStream.close() }
            p.destroy()
        }
        if (truncated) buf.write("\n[logcat truncated]\n".toByteArray())
        buf.toByteArray()
    }.getOrNull()

    fun header(context: Context): String = buildString {
        append("Mi Parallel ").append(BuildConfigShim.versionName(context)).append(" (").append(BuildConfigShim.versionCode(context)).append(")\n")
        append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" (").append(Build.DEVICE).append(")\n")
        append("Android ").append(Build.VERSION.RELEASE).append(" / SDK ").append(Build.VERSION.SDK_INT).append(" / ").append(Build.SUPPORTED_ABIS.joinToString()).append('\n')
        append("Parallel space: ready=").append(SpaceEngine.ready).append(" reason=").append(SpaceEngine.unsupportedReason() ?: "-")
        SpaceEngine.failure?.let { append(" failure=").append(it) }
        append('\n')
        append("Time: ").append(Date()).append('\n')
    }

    fun share(context: Context, file: File, title: String) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).setType(if (file.name.endsWith(".zip")) "application/zip" else "text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, file.name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** 1.9: writes the report zip to a document the user picked (Storage Access Framework, no permission needed). */
    fun saveTo(context: Context, file: File, target: android.net.Uri): Long {
        val out = context.contentResolver.openOutputStream(target, "wt") ?: error("cannot open the chosen file")
        return out.use { o -> file.inputStream().use { it.copyTo(o) } }
    }

    /** Default file name for "Save to device": miparallel-report-<timestamp>.zip */
    fun saveName(): String = "miparallel-report-" +
        java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date()) + ".zip"

    /** Copies one crash report to the share folder (FileProvider only serves cache/reports). */
    fun shareable(context: Context, f: File): File {
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        return File(dir, f.name).also { f.copyTo(it, overwrite = true) }
    }
}
