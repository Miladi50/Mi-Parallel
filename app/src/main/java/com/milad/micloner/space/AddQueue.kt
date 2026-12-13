package com.milad.micloner.space

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.niunaijun.blackbox.utils.SpaceLog
import java.io.File

/** Stage of one "add to the parallel space" job, as reported by the runtime (SpaceLog state "install"). */
enum class AddStage(val progress: Float) {
    WAITING(0f), PREPARING(0.08f), VERIFY(0.22f), COPY(0.5f), REGISTER(0.82f), DONE(1f), FAILED(1f);
    val finished get() = this == DONE || this == FAILED
}

/** One app in the add queue (multi-select adds several; each has its own status). */
data class AddJob(
    val id: Long,
    val packageName: String,
    val label: String,
    val icon: Bitmap?,
    val userId: Int,
    /** An APK file picked by the user (null = an app installed on the phone). */
    val apk: File? = null,
    val stage: AddStage = AddStage.WAITING,
    val error: String? = null,
    val startedAt: Long = 0L,
    val finishedAt: Long = 0L,
)

/**
 * Mi Parallel's add queue: runs the jobs one after another and follows each one through the runtime's install stages
 * (verify → copy → register → done) by reading the state file the space server writes for it.
 */
class AddQueue(private val context: Context, private val scope: CoroutineScope, private val store: SpaceStore) {
    private val _jobs = MutableStateFlow<List<AddJob>>(emptyList())
    val jobs: StateFlow<List<AddJob>> = _jobs.asStateFlow()
    private var worker: Job? = null
    private var nextId = 1L

    val running: Boolean get() = _jobs.value.any { !it.stage.finished }

    fun enqueueInstalled(items: List<Triple<String, String, Bitmap?>>, userId: Int) {
        val fresh = items.map { (pkg, label, icon) -> AddJob(nextId++, pkg, label, icon, userId) }
        _jobs.update { old -> old + fresh }
        kick()
    }

    fun enqueueApk(apk: File, userId: Int) {
        // read the package name, label and icon from the APK itself so the progress card can show them
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val pi = runCatching { pm.getPackageArchiveInfo(apk.absolutePath, 0) }.getOrNull()
        val ai = pi?.applicationInfo?.apply { sourceDir = apk.absolutePath; publicSourceDir = apk.absolutePath }
        val label = ai?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() } ?: apk.name
        val icon = ai?.let { runCatching { SpaceStore.toBitmap(pm.getApplicationIcon(it), 144) }.getOrNull() }
        _jobs.update { it + AddJob(nextId++, pi?.packageName ?: apk.name, label, icon, userId, apk = apk) }
        kick()
    }

    /** Drops one job from the list (used by the error state on a tile). */
    fun remove(job: AddJob) = _jobs.update { list -> list.filter { it.id != job.id } }

    fun clearFinished() = _jobs.update { list -> list.filter { !it.stage.finished } }

    fun retry(job: AddJob) {
        if (!job.stage.finished || job.stage == AddStage.DONE) return
        if (job.apk != null && !job.apk.isFile) return
        set(job.id) { it.copy(stage = AddStage.WAITING, error = null, startedAt = 0, finishedAt = 0) }
        kick()
    }

    private fun set(id: Long, f: (AddJob) -> AddJob) = _jobs.update { list -> list.map { if (it.id == id) f(it) else it } }

    private fun kick() {
        if (worker?.isActive == true) return
        worker = scope.launch(Dispatchers.IO) {
            while (true) {
                val job = _jobs.value.firstOrNull { it.stage == AddStage.WAITING } ?: break
                run(job)
            }
            store.refresh()
        }
    }

    private suspend fun run(job: AddJob) {
        val start = System.currentTimeMillis()
        set(job.id) { it.copy(stage = AddStage.PREPARING, startedAt = start) }
        SpaceLog.i("add_queue", job.packageName, job.userId, "adding " + (job.apk?.name ?: "installed app"))
        val follower = scope.launch(Dispatchers.IO) {
            val f = File(File(SpaceLog.root() ?: return@launch, "state"), "${job.userId}_${job.packageName}.install")
            while (isActive) {
                readStage(f, start)?.let { st -> if (st != AddStage.DONE && st != AddStage.FAILED) set(job.id) { j -> if (j.stage.finished) j else j.copy(stage = st) } }
                delay(120)
            }
        }
        val result = if (job.apk != null) store.addApkFile(job.apk, job.userId) else store.addInstalled(job.packageName, job.userId, job.label)
        follower.cancel()
        if (job.apk != null) runCatching { job.apk.delete() }
        set(job.id) {
            when (result) {
                is AddResult.Ok -> it.copy(stage = AddStage.DONE, finishedAt = System.currentTimeMillis(), packageName = result.packageName.takeIf { p -> p.contains('.') } ?: it.packageName)
                is AddResult.Failed -> it.copy(stage = AddStage.FAILED, error = result.message, finishedAt = System.currentTimeMillis())
            }
        }
    }

    companion object {
        /** Stage from a state file written after [since], or null. */
        fun readStage(f: File, since: Long): AddStage? {
            if (!f.isFile) return null
            val lines = runCatching { f.readLines() }.getOrNull() ?: return null
            val ts = lines.getOrNull(0)?.toLongOrNull() ?: return null
            if (ts + 50 < since) return null
            return when (lines.getOrNull(1)) {
                "verify" -> AddStage.VERIFY
                "copy" -> AddStage.COPY
                "register" -> AddStage.REGISTER
                "done" -> AddStage.DONE
                "failed" -> AddStage.FAILED
                else -> null
            }
        }

        @Suppress("unused")
        val supported get() = Build.VERSION.SDK_INT >= 26
    }
}
