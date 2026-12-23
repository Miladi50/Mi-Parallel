package com.milad.micloner.space

import android.content.Context
import android.os.SystemClock
import com.milad.micloner.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import top.niunaijun.blackbox.utils.SpaceLog
import java.io.File

/** What the home grid draws on an app's icon while it starts (Play-Store-style ring) or after it failed. */
data class LaunchUi(
    val progress: Float,
    val failed: Boolean = false,
    val error: String? = null,
    val crashFile: String? = null,
    val slow: Boolean = false,
)

/**
 * Mi Parallel 1.3: launches an app from the home grid without a full-screen splash. The tile shows a progress ring
 * around its icon, fed by the launch state file the runtime writes (requested → process → app created → first screen);
 * the ring disappears when the guest's first activity is resumed and turns into an error state when the start fails
 * or crashes. A second tap while an app is already starting is ignored, so repeated taps no longer queue launches.
 */
class LaunchTracker(private val context: Context, private val scope: CoroutineScope, private val store: SpaceStore) {
    private val _states = MutableStateFlow<Map<String, LaunchUi>>(emptyMap())
    val states: StateFlow<Map<String, LaunchUi>> = _states.asStateFlow()
    private val jobs = HashMap<String, Job>()

    companion object {
        const val TIMEOUT_MS = 30_000L
        fun key(pkg: String, userId: Int) = "${userId}_$pkg"
    }

    fun isStarting(pkg: String, userId: Int): Boolean = _states.value[key(pkg, userId)]?.let { !it.failed } == true

    fun dismiss(pkg: String, userId: Int) {
        val k = key(pkg, userId)
        synchronized(jobs) { jobs.remove(k)?.cancel() }
        _states.update { it - k }
    }

    private fun put(k: String, ui: LaunchUi) = _states.update { it + (k to ui) }

    /** Starts [pkg] inside space [userId]; returns false when it was already starting (tap ignored). */
    fun launch(pkg: String, userId: Int): Boolean {
        val k = key(pkg, userId)
        synchronized(jobs) {
            if (jobs[k]?.isActive == true) return false
            put(k, LaunchUi(0.06f))
            jobs[k] = scope.launch(Dispatchers.IO) { run(pkg, userId, k) }
        }
        return true
    }

    private suspend fun run(pkg: String, userId: Int, k: String) {
        val start = System.currentTimeMillis()
        SpaceLog.i("launch_ring", pkg, userId, "launch from grid")
        val ok = store.launch(pkg, userId)
        if (!ok) {
            val st = readState(pkg, userId, start)
            put(k, LaunchUi(1f, failed = true, error = st?.second?.ifBlank { null } ?: context.getString(R.string.space_launch_failed)))
            return
        }
        put(k, LaunchUi(0.18f))
        val t0 = SystemClock.uptimeMillis()
        var slow = false
        while (true) {
            val st = readState(pkg, userId, start)
            when (st?.first) {
                "activity_resumed" -> {
                    put(k, LaunchUi(1f))
                    delay(450)
                    _states.update { it - k }
                    return
                }
                "failed" -> { put(k, LaunchUi(1f, failed = true, error = st.second)); return }
                "crashed" -> {
                    val parts = st.second.split('|', limit = 2)
                    put(k, LaunchUi(1f, failed = true, error = parts[0], crashFile = parts.getOrNull(1)))
                    return
                }
                "requested" -> bump(k, 0.28f, slow)
                "process_start" -> bump(k, 0.42f, slow)
                "binding" -> bump(k, 0.55f, slow)
                "app_created" -> bump(k, 0.78f, slow)
                "activity_created" -> bump(k, 0.92f, slow)
            }
            if (!slow && SystemClock.uptimeMillis() - t0 > TIMEOUT_MS) {
                slow = true
                _states.value[k]?.let { put(k, it.copy(slow = true)) }
            }
            // give up silently after 2 minutes so the ring never sticks forever
            if (SystemClock.uptimeMillis() - t0 > 120_000L) { _states.update { it - k }; return }
            delay(100)
        }
    }

    private fun bump(k: String, p: Float, slow: Boolean) {
        val cur = _states.value[k] ?: return
        if (p > cur.progress) put(k, cur.copy(progress = p, slow = slow))
    }

    /** (state, detail) of the launch state file when it was written after [since]. */
    private fun readState(pkg: String, userId: Int, since: Long): Pair<String, String>? {
        val root = SpaceLog.root() ?: return null
        val f = File(File(root, "state"), "${userId}_$pkg.launch")
        if (!f.isFile) return null
        val l = runCatching { f.readLines() }.getOrNull() ?: return null
        val ts = l.getOrNull(0)?.toLongOrNull() ?: return null
        if (ts + 50 < since) return null
        return (l.getOrNull(1) ?: return null) to l.getOrNull(2).orEmpty()
    }
}
