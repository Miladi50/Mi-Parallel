package com.milad.micloner.core.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.milad.micloner.BuildConfigShim
import com.milad.micloner.core.AppGraph
import com.milad.micloner.core.DiagnosticsLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Self-update. The INTERNET permission of Mi Parallel itself is used ONLY here: one GET to the GitHub releases API
 * (or, when the API is rate limited, the github.com "latest release" redirect) and, when the user taps Download,
 * the APK asset. The download is installed only if its signer is Mi Parallel's release certificate.
 */
object SelfUpdater {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: SelfUpdate.Release) : State
        data class Downloading(val release: SelfUpdate.Release, val fraction: Float) : State
        data class Installing(val release: SelfUpdate.Release) : State
        /** [rateLimitedUntil] > 0: GitHub's API refused (rate limit); the check is retried after that time. */
        data class Failed(val reason: String, val rateLimitedUntil: Long = 0) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    /** The release the "update available" dialog should show (null = no dialog). */
    val prompt = MutableStateFlow<SelfUpdate.Release?>(null)

    const val THROTTLE_MS = 12L * 60 * 60 * 1000
    private const val ACTION_INSTALL_STATUS = "com.milad.miparallel.UPDATE_STATUS"

    private val stateLock = Any()

    private fun tryEnter(newState: State): State? = synchronized(stateLock) {
        val cur = _state.value
        if (cur is State.Downloading || cur is State.Installing) return@synchronized cur
        _state.value = newState
        null
    }

    private fun open(url: String, ctx: Context, accept: String = "application/vnd.github+json", followRedirects: Boolean = true): HttpURLConnection {
        var current = url
        var hops = 0
        while (true) {
            require(SelfUpdate.allowedUrl(current)) { "blocked host" }
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = false
                setRequestProperty("Accept", accept)
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "MiParallel/" + BuildConfigShim.versionName(ctx))
            }
            if (!followRedirects) return conn
            val code = try {
                conn.responseCode
            } catch (t: Throwable) {
                conn.disconnect()
                throw t
            }
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                require(!loc.isNullOrBlank() && hops < 5) { "invalid redirect" }
                current = URL(URL(current), loc).toString()
                hops++
                continue
            }
            return conn
        }
    }

    /** Launch check: at most once per [THROTTLE_MS], only when the setting is on. */
    suspend fun maybeCheckOnLaunch(graph: AppGraph) {
        val s = graph.settings.settings.first()
        if (!s.updateChecks) return
        if (System.currentTimeMillis() - s.lastUpdateCheck < THROTTLE_MS) return
        check(graph, manual = false)
    }

    /** Latest tag from the github.com redirect (no API, no rate limit). */
    private fun latestTagFromWeb(ctx: Context): String? = runCatching {
        val c = open(SelfUpdate.WEB_LATEST, ctx, accept = "text/html", followRedirects = false)
        try {
            val loc = c.getHeaderField("Location") ?: return null
            loc.substringAfter("/releases/tag/", "").substringBefore('?').takeIf { it.isNotBlank() }
        } finally { c.disconnect() }
    }.getOrNull()

    /** Asks GitHub for the latest release. [manual] = the user tapped "Check for updates" (ignores skip/later). */
    suspend fun check(graph: AppGraph, manual: Boolean): State = withContext(Dispatchers.IO) {
        tryEnter(State.Checking)?.let { return@withContext it }
        val ctx = graph.context
        val mine = BuildConfigShim.versionName(ctx)
        val result: State = try {
            val c = open(SelfUpdate.API_LATEST, ctx)
            try {
                when (val code = c.responseCode) {
                    200 -> {
                        val body = c.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
                        val rel = SelfUpdate.parseRelease(body)
                        if (rel == null) State.Failed("no release")
                        else if (SelfUpdate.isNewer(rel.tag, mine)) State.Available(rel) else State.UpToDate
                    }
                    403, 429 -> {
                        // Rate limited (60 requests/hour per IP without a token; shared mobile IPs hit it often).
                        val reset = c.getHeaderField("X-RateLimit-Reset")?.toLongOrNull()?.times(1000)
                            ?: (System.currentTimeMillis() + 60 * 60 * 1000)
                        val tag = latestTagFromWeb(ctx)
                        when {
                            tag == null -> State.Failed("rate_limit", reset)
                            SelfUpdate.isNewer(tag, mine) -> State.Available(SelfUpdate.fromTag(tag))
                            else -> State.UpToDate
                        }
                    }
                    404 -> State.UpToDate
                    else -> State.Failed("HTTP $code")
                }
            } finally { c.disconnect() }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            if (_state.value is State.Checking) _state.value = State.Idle
            throw ce
        } catch (t: Throwable) {
            State.Failed(t.message ?: t.javaClass.simpleName)
        }
        // a rate-limited automatic check is retried after the reset instead of 12 h later
        val stamp = if (result is State.Failed && result.rateLimitedUntil > 0) result.rateLimitedUntil - THROTTLE_MS else System.currentTimeMillis()
        graph.settings.setLastUpdateCheck(stamp)
        DiagnosticsLog.event(ctx, "update", "self-update check (${if (manual) "manual" else "launch"}): $result")
        // automatic checks never surface errors; the manual one shows them in Settings → Updates
        _state.value = if (!manual && result is State.Failed) State.Idle else result
        if (result is State.Available) {
            val s = graph.settings.settings.first()
            val muted = !manual && (s.skippedUpdate == result.release.tag || System.currentTimeMillis() < s.remindUpdateAfter)
            if (!muted) prompt.value = result.release
        }
        result
    }

    suspend fun later(graph: AppGraph) { graph.settings.setRemindUpdateAfter(System.currentTimeMillis() + 24L * 60 * 60 * 1000); prompt.value = null }
    suspend fun skip(graph: AppGraph, tag: String) { graph.settings.setSkippedUpdate(tag); prompt.value = null }

    /** Downloads the APK asset with progress, verifies package, version and signer, then installs it. */
    suspend fun downloadAndInstall(graph: AppGraph, rel: SelfUpdate.Release): State = withContext(Dispatchers.IO) {
        tryEnter(State.Downloading(rel, 0f))?.let { return@withContext it }
        val ctx = graph.context
        val url = rel.apkUrl ?: return@withContext State.Failed("no APK in this release").also { _state.value = it }
        val dir = File(ctx.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "MiParallel-${rel.tag}.apk")
        val dlErr: String? = try {
            val c = open(url, ctx, accept = "application/octet-stream")
            try {
                if (c.responseCode != 200) error("HTTP ${c.responseCode}")
                val total = c.contentLengthLong.takeIf { it > 0 } ?: rel.apkSize
                c.inputStream.use { inp ->
                    out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024); var done = 0L; var last = 0L
                        while (true) {
                            val n = inp.read(buf); if (n < 0) break
                            o.write(buf, 0, n); done += n
                            if (total > 0 && done - last > 128 * 1024) { last = done; _state.value = State.Downloading(rel, (done.toFloat() / total).coerceIn(0f, 1f)) }
                        }
                    }
                }
            } finally { c.disconnect() }
            null
        } catch (ce: kotlinx.coroutines.CancellationException) {
            out.delete()
            _state.value = State.Available(rel)
            throw ce
        } catch (t: Throwable) {
            t.message ?: t.javaClass.simpleName
        }
        if (dlErr != null) {
            out.delete()
            return@withContext State.Failed("download failed: $dlErr").also { _state.value = it }
        }
        val pm = ctx.packageManager
        val info = pm.getPackageArchiveInfo(out.path, 0)
        val code = info?.let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong() } ?: -1
        val problem = when {
            info == null -> "the file is not a valid APK"
            info.packageName != ctx.packageName -> "wrong package ${info.packageName}"
            code <= BuildConfigShim.versionCode(ctx) -> "not newer (versionCode $code)"
            !SelfUpdate.isOfficial(ctx, out) -> "signature does not match Mi Parallel's release certificate"
            else -> null
        }
        if (problem != null) {
            DiagnosticsLog.event(ctx, "update", "self-update rejected: $problem")
            out.delete()
            return@withContext State.Failed(problem).also { _state.value = it }
        }
        DiagnosticsLog.event(ctx, "update", "self-update ${rel.tag} verified (cert ${SelfUpdate.RELEASE_CERT_SHA256.take(8)}…), installing")
        _state.value = State.Installing(rel)
        val final = runCatching { install(ctx, out); State.Installing(rel) as State }.getOrElse {
            out.delete()
            State.Failed(it.message ?: "install failed")
        }
        _state.value = final
        final
    }

    /** PackageInstaller session; the system shows its confirmation (started by [StatusReceiver]). */
    private fun install(ctx: Context, apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(apk.length())
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                apk.inputStream().use { inp -> session.openWrite("base.apk", 0, apk.length()).use { o -> inp.copyTo(o); session.fsync(o) } }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val pi = PendingIntent.getBroadcast(ctx, id, Intent(ACTION_INSTALL_STATUS).setPackage(ctx.packageName), flags)
                session.commit(pi.intentSender)
            }
        } catch (t: Throwable) {
            runCatching { installer.abandonSession(id) }
            throw t
        }
    }

    /** Receives the session status: starts the system confirmation, reports failures. */
    class StatusReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                    if (confirm == null) {
                        _state.value = State.Failed("missing install confirmation intent")
                        return
                    }
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirm) }.onFailure { e ->
                        DiagnosticsLog.event(context, "update", "self-update confirmation blocked: ${e.message}")
                        _state.value = State.Failed("could not open installer: ${e.message ?: e.javaClass.simpleName}")
                    }
                }
                PackageInstaller.STATUS_SUCCESS -> {
                    runCatching { File(context.cacheDir, "update").deleteRecursively() }
                    _state.value = State.Idle
                }
                else -> {
                    runCatching { File(context.cacheDir, "update").deleteRecursively() }
                    val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
                    DiagnosticsLog.event(context, "update", "self-update install failed: $msg")
                    _state.value = State.Failed(msg)
                }
            }
        }
    }
}
