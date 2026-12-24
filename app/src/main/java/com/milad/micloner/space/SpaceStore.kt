package com.milad.micloner.space

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.entity.location.BLocation
import top.niunaijun.blackbox.fake.frameworks.BLocationManager
import java.io.File

/** One parallel space (a virtual user of the runtime). */
data class SpaceInfo(val id: Int, val name: String, val color: Int)

/** 1.10: progress of "Reset space to factory" (one space, every app in it). */
data class SpaceResetState(
    val userId: Int,
    val total: Int,
    val done: Int = 0,
    val current: String? = null,
    val finished: Boolean = false,
    val reset: Int = 0,
    val accounts: Int = 0,
    val failed: Int = 0,
)

/** An app added to a space. */
data class SpaceApp(
    val packageName: String,
    val userId: Int,
    val label: String,
    val customLabel: String?,
    val icon: Bitmap?,
    val versionName: String?,
    val locked: Boolean,
    val hidden: Boolean,
    val fakeLocation: Pair<Double, Double>?,
    val ringColor: Int? = null,
    val badge: String? = null,
    val gmsUnfoldered: Boolean = false,
) {
    val title: String get() = customLabel?.takeIf { it.isNotBlank() } ?: label
    val key: String get() = "$userId/$packageName"
}

sealed interface AddResult {
    data class Ok(val packageName: String) : AddResult
    data class Failed(val packageName: String, val message: String) : AddResult
}

/**
 * Mi Parallel's parallel-space state: spaces (virtual users) with their names and colours, the apps inside each space
 * and per-app settings (custom name, lock, hide from the grid, fake location, icon/badge/ring). Runtime calls go to
 * [BlackBoxCore]; Mi Parallel's own metadata lives in shared preferences ("space_meta").
 */
const val LAYOUT_GRID = "grid"
const val LAYOUT_CARDS = "cards"

class SpaceStore(private val context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("space_meta", Context.MODE_PRIVATE)
    private val lock = Mutex()

    private val _spaces = MutableStateFlow<List<SpaceInfo>>(emptyList())
    val spaces: StateFlow<List<SpaceInfo>> = _spaces.asStateFlow()

    /** userId → apps (null until loaded). */
    private val _apps = MutableStateFlow<Map<Int, List<SpaceApp>>?>(null)
    val apps: StateFlow<Map<Int, List<SpaceApp>>?> = _apps.asStateFlow()

    /** "userId/pkg" → active notification count tracked by the engine. */
    private val _notifCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val notifCounts: StateFlow<Map<String, Int>> = _notifCounts.asStateFlow()

    /** Set of muted space userIds (mirrors SpaceUiConfig). */
    private val _mutedSpaces = MutableStateFlow<Set<Int>>(emptySet())
    val mutedSpaces: StateFlow<Set<Int>> = _mutedSpaces.asStateFlow()

    private val _busy = MutableStateFlow<String?>(null)
    /** Label of a long space-wide task (Google services, backup/restore) for its progress card. */
    val busy: StateFlow<String?> = _busy.asStateFlow()
    fun setBusy(label: String?) { _busy.value = label }

    private val _spaceReset = MutableStateFlow<SpaceResetState?>(null)
    /** 1.10: non-null while (and right after) a whole space is being reset to factory. */
    val spaceReset: StateFlow<SpaceResetState?> = _spaceReset.asStateFlow()
    fun dismissSpaceReset() { if (_spaceReset.value?.finished == true) _spaceReset.value = null }

    /** Apps being added (one card per app with its stage; multi-select adds several). */
    val queue = AddQueue(context, scope, this)

    /** Apps starting from the grid (progress ring on the icon) and their failures. */
    val launches = LaunchTracker(context, scope, this)

    val available: Boolean get() = SpaceEngine.ready
    val unavailableReason: String?
        get() = SpaceEngine.unsupportedReason() ?: when {
            SpaceEngine.failure != null -> "failed"
            !SpaceEngine.ready -> "not_started"
            else -> null
        }

    // ---- metadata ---------------------------------------------------------------------------------------------

    private val metaLock = Any()
    private fun meta(): JSONObject = synchronized(metaLock) { runCatching { JSONObject(prefs.getString("meta", "{}")!!) }.getOrDefault(JSONObject()) }
    private fun saveMeta(o: JSONObject) = synchronized(metaLock) { prefs.edit().putString("meta", o.toString()).apply() }
    private fun spaceMeta(id: Int): JSONObject = meta().optJSONObject("s$id") ?: JSONObject()
    private fun appMeta(userId: Int, pkg: String): JSONObject = meta().optJSONObject("a$userId/$pkg") ?: JSONObject()
    private fun editApp(userId: Int, pkg: String, f: (JSONObject) -> Unit) = synchronized(metaLock) {
        val m = meta(); val a = m.optJSONObject("a$userId/$pkg") ?: JSONObject(); f(a); m.put("a$userId/$pkg", a); saveMeta(m)
    }
    private fun editSpace(id: Int, f: (JSONObject) -> Unit) = synchronized(metaLock) {
        val m = meta(); val s = m.optJSONObject("s$id") ?: JSONObject(); f(s); m.put("s$id", s); saveMeta(m)
    }

    var showHidden: Boolean
        get() = prefs.getBoolean("show_hidden", false)
        set(v) { prefs.edit().putBoolean("show_hidden", v).apply(); refreshAsync() }

    var onboardingDone: Boolean
        get() = prefs.getBoolean("onboarding_done", false)
        set(v) { prefs.edit().putBoolean("onboarding_done", v).apply() }

    /** 1.11: home layout — "grid" (the app grid of one space, default) or "cards" (every space as a card). */
    private val _homeLayout = MutableStateFlow(prefs.getString("home_layout", LAYOUT_GRID) ?: LAYOUT_GRID)
    val homeLayout: kotlinx.coroutines.flow.StateFlow<String> = _homeLayout
    fun setHomeLayout(v: String) {
        val value = if (v == LAYOUT_CARDS) LAYOUT_CARDS else LAYOUT_GRID
        prefs.edit().putString("home_layout", value).apply()
        _homeLayout.value = value
    }

    var selectedSpace: Int
        get() = prefs.getInt("selected_space", 0)
        set(v) { prefs.edit().putInt("selected_space", v).apply() }

    // ---- loading ----------------------------------------------------------------------------------------------

    /**
     * Runs work that must outlive the sheet that started it (a sheet's own scope is cancelled the moment it is
     * dismissed, which would drop the result toast of a reset or a batch clear).
     */
    fun launchDetached(block: suspend () -> Unit) { scope.launch(Dispatchers.Main) { block() } }

    fun refreshAsync() { scope.launch(Dispatchers.IO) { refresh() } }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        if (!available) { _spaces.value = listOf(SpaceInfo(0, "", 0)); _apps.value = emptyMap(); return@withContext }
        lock.withLock {
            val core = BlackBoxCore.get()
            var users = runCatching { core.users }.getOrNull().orEmpty().map { it.id }.distinct().sorted()
            if (0 !in users) { runCatching { core.createUser(0) }; users = (users + 0).sorted() }
            _spaces.value = users.map { id ->
                val sm = spaceMeta(id)
                SpaceInfo(id, sm.optString("name", ""), sm.optInt("color", id % SPACE_COLORS))
            }
            // 1.12: the engine shows space names in notifications and on the launch splash
            runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.setSpaceNames(_spaces.value.filter { it.name.isNotBlank() }.associate { it.id to it.name }) }
            _mutedSpaces.value = users.filter { runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.isSpaceMuted(it) }.getOrDefault(false) }.toSet()
            refreshNotifCountsLocked()
            val pm = context.packageManager
            val result = HashMap<Int, List<SpaceApp>>()
            for (id in users) {
                val list = runCatching { core.getInstalledApplications(0, id) }.getOrNull().orEmpty()
                val order = spaceMeta(id).optJSONArray("order")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                result[id] = list.filterNotNull().filter { !it.packageName.isNullOrBlank() }.map { ai -> toApp(ai, id, pm) }
                    .sortedWith(compareBy<SpaceApp>({ order.indexOf(it.packageName).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.title.lowercase() }))
            }
            _apps.value = result
        }
    }

    private fun refreshNotifCountsLocked() {
        val raw = runCatching { top.niunaijun.blackbox.fake.frameworks.BNotificationManager.get().activeNotificationCounts }.getOrNull().orEmpty()
        val map = HashMap<String, Int>()
        for (line in raw) {
            val eq = line.lastIndexOf('=')
            if (eq <= 0 || eq >= line.length - 1) continue
            val count = line.substring(eq + 1).toIntOrNull() ?: continue
            if (count > 0) map[line.substring(0, eq)] = count
        }
        _notifCounts.value = map
    }

    fun refreshNotifCountsAsync() {
        if (!available) return
        scope.launch(Dispatchers.IO) { refreshNotifCountsLocked() }
    }

    fun customIconFile(userId: Int, pkg: String): File {
        val safePkg = pkg.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(File(context.filesDir, "space_icons"), "${userId}_$safePkg.png")
    }

    private fun toApp(ai: ApplicationInfo, userId: Int, pm: android.content.pm.PackageManager): SpaceApp {
        val m = appMeta(userId, ai.packageName)
        // label / icon: from the copy the runtime keeps, else from the phone's installed app of the same package
        val label = runCatching { BlackBoxCore.getPackageManager().getApplicationLabel(ai).toString() }.getOrNull()
            ?: runCatching { pm.getApplicationLabel(pm.getApplicationInfo(ai.packageName, 0)).toString() }.getOrNull()
            ?: ai.packageName
        val customIcon = customIconFile(userId, ai.packageName).takeIf { it.isFile }?.let { f ->
            decodeBoundedBitmap(maxPx = 256) { f.inputStream() }
        }
        val icon = if (customIcon != null) customIcon else (
            runCatching { BlackBoxCore.getPackageManager().getApplicationIcon(ai) }.getOrNull()
                ?: runCatching { pm.getApplicationIcon(ai.packageName) }.getOrNull()
        )?.let { toBitmap(it, 144) }
        val version = runCatching { BlackBoxCore.getBPackageManager().getPackageInfo(ai.packageName, 0, userId)?.versionName }.getOrNull()
        val loc = if (m.has("lat") && m.has("lng")) m.optDouble("lat") to m.optDouble("lng") else null
        val ringColor = if (m.has("ring_color")) m.optInt("ring_color") else null
        val badge = trimBadge(m.optString("badge", ""))
        return SpaceApp(
            packageName = ai.packageName, userId = userId, label = label, customLabel = m.optString("label", "").ifBlank { null },
            icon = icon, versionName = version, locked = m.optBoolean("locked", false),
            hidden = m.optBoolean("hidden", false), fakeLocation = loc, ringColor = ringColor, badge = badge,
            gmsUnfoldered = m.optBoolean("gms_unfoldered", false),
        )
    }

    // ---- spaces -----------------------------------------------------------------------------------------------

    suspend fun createSpace(name: String): Int = withContext(Dispatchers.IO) {
        val id = lock.withLock {
            val core = BlackBoxCore.get()
            val ids = runCatching { core.users }.getOrNull().orEmpty().map { it.id }.toSet()
            val next = (0..ids.size + 1).first { it !in ids }
            val created = runCatching { core.createUser(next) }.getOrNull() != null
            if (!created) return@withLock -1
            editSpace(next) { it.put("name", name); it.put("color", next % SPACE_COLORS) }
            next
        }
        if (id >= 0) refresh()
        id
    }

    suspend fun renameSpace(id: Int, name: String) = withContext(Dispatchers.IO) { editSpace(id) { it.put("name", name) }; refresh() }
    suspend fun recolorSpace(id: Int, color: Int) = withContext(Dispatchers.IO) { editSpace(id) { it.put("color", color) }; refresh() }

    /** Removes the space with every app and all their data in it (space 0 can only be emptied). */
    suspend fun deleteSpace(id: Int) = withContext(Dispatchers.IO) {
        val core = BlackBoxCore.get()
        val cached = _apps.value?.get(id).orEmpty()
        val installed = runCatching { core.getInstalledApplications(0, id) }.getOrNull().orEmpty().mapNotNull { it?.packageName }
        (cached.map { it.packageName } + installed).filter { it.isNotBlank() }.distinct().forEach { pkg ->
            runCatching { core.uninstallPackageAsUser(pkg, id) }
            clearAppEngineConfigs(id, pkg)
        }
        cached.forEach { removeShortcut(it) }
        setSpaceMuted(id, false)
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.clearSpaceSettings(id) }
        if (id != 0) runCatching { core.deleteUser(id) }
        synchronized(metaLock) {
            val m = meta()
            m.remove("s$id")
            m.keys().asSequence().toList().filter { it.startsWith("a$id/") }.forEach { m.remove(it) }
            saveMeta(m)
        }
        if (selectedSpace == id) selectedSpace = 0
        refresh()
    }

    // ---- apps -------------------------------------------------------------------------------------------------

    fun isAdded(pkg: String, userId: Int): Boolean = _apps.value?.get(userId)?.any { it.packageName == pkg } == true

    /** Adds a phone app to the space: the runtime uses the installed APKs (base + splits) in place, nothing is copied. */
    suspend fun addInstalled(pkg: String, userId: Int, label: String): AddResult = withContext(Dispatchers.IO) {
        if (pkg == context.packageName) return@withContext AddResult.Failed(pkg, "self")
        try {
            val r = BlackBoxCore.get().installPackageAsUser(pkg, userId)
            if (r != null && r.success) {
                editSpace(userId) { s ->
                    val a = s.optJSONArray("order") ?: JSONArray()
                    if ((0 until a.length()).none { a.optString(it) == pkg }) a.put(pkg)
                    s.put("order", a)
                }
                AddResult.Ok(pkg)
            } else AddResult.Failed(pkg, r?.msg ?: "unknown")
        } catch (t: Throwable) {
            AddResult.Failed(pkg, t.message ?: t.javaClass.simpleName)
        } finally {
            refresh()
        }
    }

    /** Adds an APK file (an app that is not installed on the phone: incognito install). */
    suspend fun addApkFile(apk: File, userId: Int): AddResult = withContext(Dispatchers.IO) {
        try {
            val r = BlackBoxCore.get().installPackageAsUser(apk, userId)
            if (r != null && r.success) {
                r.packageName?.let { pkg ->
                    editSpace(userId) { s ->
                        val a = s.optJSONArray("order") ?: JSONArray()
                        if ((0 until a.length()).none { a.optString(it) == pkg }) a.put(pkg)
                        s.put("order", a)
                    }
                }
                AddResult.Ok(r.packageName ?: apk.name)
            } else AddResult.Failed(apk.name, r?.msg ?: "unknown")
        } catch (t: Throwable) {
            AddResult.Failed(apk.name, t.message ?: t.javaClass.simpleName)
        } finally {
            refresh()
        }
    }

    /** Starts the app inside its space. Returns false when the runtime could not resolve a launcher activity. */
    suspend fun launch(pkg: String, userId: Int): Boolean = withContext(Dispatchers.IO) {
        runCatching { BlackBoxCore.get().launchApk(pkg, userId) }.getOrDefault(false)
    }

    suspend fun stop(app: SpaceApp) = withContext(Dispatchers.IO) { runCatching { BlackBoxCore.get().stopPackage(app.packageName, app.userId) } }

    suspend fun clearData(app: SpaceApp) = withContext(Dispatchers.IO) { runCatching { BlackBoxCore.get().clearPackage(app.packageName, app.userId) }; Unit }

    private fun removeAppMeta(userId: Int, pkg: String) = synchronized(metaLock) {
        val m = meta()
        m.remove("a$userId/$pkg")
        m.optJSONObject("s$userId")?.optJSONArray("order")?.let { arr ->
            val kept = JSONArray()
            for (i in 0 until arr.length()) {
                val p = arr.optString(i)
                if (p.isNotBlank() && p != pkg) kept.put(p)
            }
            m.optJSONObject("s$userId")?.put("order", kept)
        }
        saveMeta(m)
    }

    private fun clearAppEngineConfigs(userId: Int, pkg: String) {
        runCatching { top.niunaijun.blackbox.core.env.AntiDetectConfig.remove(pkg, userId) }
        runCatching { top.niunaijun.blackbox.core.env.DeviceProfile.remove(pkg, userId) }
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.setMuted(pkg, userId, false) }
        runCatching { customIconFile(userId, pkg).delete() }
    }

    fun isSpaceMuted(userId: Int): Boolean =
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.isSpaceMuted(userId) }.getOrDefault(false)

    fun setSpaceMuted(userId: Int, muted: Boolean) {
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.setSpaceMuted(userId, muted) }
        _mutedSpaces.value = if (muted) _mutedSpaces.value + userId else _mutedSpaces.value - userId
    }

    suspend fun setAppearance(app: SpaceApp, ringColor: Int?, badge: String?) = withContext(Dispatchers.IO) {
        editApp(app.userId, app.packageName) {
            if (ringColor == null) it.remove("ring_color") else it.put("ring_color", ringColor)
            val b = trimBadge(badge)
            if (b == null) it.remove("badge") else it.put("badge", b)
        }
        refresh()
    }

    suspend fun saveCustomIcon(app: SpaceApp, uri: android.net.Uri): Boolean = withContext(Dispatchers.IO) {
        val ok = runCatching {
            val raw = decodeBoundedBitmap(maxPx = 256) { context.contentResolver.openInputStream(uri) }
                ?: return@runCatching false
            var sq: Bitmap? = null
            var scaled: Bitmap? = null
            try {
                // Center-crop to square and scale to 192x192 PNG
                val side = minOf(raw.width, raw.height).coerceAtLeast(1)
                val x = (raw.width - side) / 2
                val y = (raw.height - side) / 2
                sq = Bitmap.createBitmap(raw, x, y, side, side)
                scaled = Bitmap.createScaledBitmap(sq, 192, 192, true)
                val out = customIconFile(app.userId, app.packageName)
                out.parentFile?.mkdirs()
                out.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 95, it) }
                true
            } finally {
                if (scaled != null && scaled !== sq && scaled !== raw) scaled.recycle()
                if (sq != null && sq !== raw) sq.recycle()
                raw.recycle()
            }
        }.getOrDefault(false)
        if (ok) refresh()
        ok
    }

    suspend fun clearCustomIcon(app: SpaceApp) = withContext(Dispatchers.IO) {
        runCatching { customIconFile(app.userId, app.packageName).delete() }
        refresh()
    }

    fun restoreAppMeta(
        userId: Int,
        pkg: String,
        customLabel: String?,
        locked: Boolean,
        hidden: Boolean,
        ringColor: Int?,
        badge: String?,
        fakeLocation: Pair<Double, Double>?,
    ) {
        editApp(userId, pkg) {
            if (customLabel.isNullOrBlank()) it.remove("label") else it.put("label", customLabel)
            it.put("locked", locked)
            it.put("hidden", hidden)
            if (ringColor == null) it.remove("ring_color") else it.put("ring_color", ringColor)
            val b = trimBadge(badge)
            if (b == null) it.remove("badge") else it.put("badge", b)
            if (fakeLocation == null) {
                it.remove("lat"); it.remove("lng")
            } else {
                it.put("lat", fakeLocation.first); it.put("lng", fakeLocation.second)
            }
        }
        runCatching {
            val lm = BLocationManager.get()
            if (fakeLocation == null) lm.setPattern(userId, pkg, BLocationManager.CLOSE_MODE)
            else {
                lm.setLocation(userId, pkg, BLocation(fakeLocation.first, fakeLocation.second))
                lm.setPattern(userId, pkg, BLocationManager.OWN_MODE)
            }
        }
    }

    suspend fun remove(app: SpaceApp) = withContext(Dispatchers.IO) {
        runCatching { BlackBoxCore.get().uninstallPackageAsUser(app.packageName, app.userId) }
        removeShortcut(app)
        removeAppMeta(app.userId, app.packageName)
        clearAppEngineConfigs(app.userId, app.packageName)
        refresh()
    }

    /**
     * Reset one cloned app to how it was the moment it was added: data, caches, databases, shared prefs and any
     * account signed in inside the space. The APK stays installed and the user's own settings for it (name,
     * lock, hidden, device profile) are kept, so the next launch is a first launch.
     */
    suspend fun resetToFactory(app: SpaceApp): Boolean = withContext(Dispatchers.IO) {
        val ok = runCatching { BlackBoxCore.get().resetPackage(app.packageName, app.userId) }.isSuccess
        refresh()
        ok
    }

    /**
     * 1.10: "Reset space to factory" — the per-app "Reset to factory" (BlackBoxCore.resetPackage: stop, remove the
     * app's accounts, delete data, device-protected data, external data and OBB) for EVERY app in one space. The apps
     * stay installed in the space; the user's own Mi Parallel settings for them (name, lock, hidden, device profile)
     * are kept. Runs on the app scope, so closing the sheet does not cancel it; progress is in [spaceReset].
     */
    suspend fun resetSpace(userId: Int): SpaceResetState = withContext(Dispatchers.IO) {
        val core = BlackBoxCore.get()
        val pkgs = runCatching { core.getInstalledApplications(0, userId) }.getOrNull().orEmpty()
            .mapNotNull { it?.packageName }.filter { it.isNotBlank() }.distinct()
        val labels = _apps.value?.get(userId).orEmpty().associate { it.packageName to it.title }
        var st = SpaceResetState(userId, pkgs.size)
        _spaceReset.value = st
        top.niunaijun.blackbox.utils.SpaceLog.i("space_reset", null, userId, "reset space to factory: ${pkgs.size} app(s)")
        for (pkg in pkgs) {
            st = st.copy(current = labels[pkg] ?: pkg)
            _spaceReset.value = st
            val r = runCatching { core.resetPackage(pkg, userId) }
            st = if (r.isSuccess) st.copy(done = st.done + 1, reset = st.reset + 1, accounts = st.accounts + (r.getOrNull() ?: 0))
            else {
                top.niunaijun.blackbox.utils.SpaceLog.w("space_reset", pkg, userId, "reset failed", r.exceptionOrNull())
                st.copy(done = st.done + 1, failed = st.failed + 1)
            }
            _spaceReset.value = st
        }
        st = st.copy(current = null, finished = true)
        _spaceReset.value = st
        top.niunaijun.blackbox.utils.SpaceLog.i("space_reset", null, userId,
            "done: ${st.reset} of ${st.total} app(s) reset, ${st.accounts} account(s) removed, ${st.failed} failed")
        refresh()
        st
    }

    /** Locks every app in one space behind the Mi Parallel PIN. Returns how many were newly locked. */
    suspend fun lockAll(apps: List<SpaceApp>): Int = withContext(Dispatchers.IO) {
        var n = 0
        for (app in apps) if (!app.locked) { editApp(app.userId, app.packageName) { it.put("locked", true) }; n++ }
        refresh()
        n
    }

    /** Group actions from the grid's selection mode. Each returns how many apps it touched. */
    suspend fun stopAll(apps: List<SpaceApp>): Int = withContext(Dispatchers.IO) {
        apps.count { runCatching { BlackBoxCore.get().stopPackage(it.packageName, it.userId) }.isSuccess }
    }

    suspend fun clearAll(apps: List<SpaceApp>): Int = withContext(Dispatchers.IO) {
        val n = apps.count { runCatching { BlackBoxCore.get().clearPackage(it.packageName, it.userId) }.isSuccess }
        refresh()
        n
    }

    suspend fun removeAll(apps: List<SpaceApp>): Int = withContext(Dispatchers.IO) {
        var n = 0
        for (app in apps) {
            runCatching { BlackBoxCore.get().uninstallPackageAsUser(app.packageName, app.userId) }.onSuccess { n++ }
            removeShortcut(app)
            removeAppMeta(app.userId, app.packageName)
            clearAppEngineConfigs(app.userId, app.packageName)
        }
        refresh()
        n
    }

    suspend fun rename(app: SpaceApp, label: String?) = withContext(Dispatchers.IO) { editApp(app.userId, app.packageName) { it.put("label", label ?: "") }; refresh() }
    suspend fun setLocked(app: SpaceApp, locked: Boolean) = withContext(Dispatchers.IO) { editApp(app.userId, app.packageName) { it.put("locked", locked) }; refresh() }
    suspend fun setHidden(app: SpaceApp, hidden: Boolean) = withContext(Dispatchers.IO) { editApp(app.userId, app.packageName) { it.put("hidden", hidden) }; refresh() }
    suspend fun setGmsUnfoldered(app: SpaceApp, out: Boolean) = withContext(Dispatchers.IO) { editApp(app.userId, app.packageName) { it.put("gms_unfoldered", out) }; refresh() }

    /** 1.12: per-app notifications on/off in a space (enforced in the app's own process; see GuestNotificationFixer). */
    fun notificationsOn(app: SpaceApp): Boolean =
        runCatching { !top.niunaijun.blackbox.core.env.SpaceUiConfig.isMuted(app.packageName, app.userId) }.getOrDefault(true)

    fun setNotificationsOn(app: SpaceApp, on: Boolean) {
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.setMuted(app.packageName, app.userId, !on) }
    }

    var notificationLabel: Boolean
        get() = runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.isLabelOn() }.getOrDefault(true)
        set(v) { runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.setLabelOn(v) } }

    fun isLocked(pkg: String, userId: Int): Boolean = appMeta(userId, pkg).optBoolean("locked", false)

    /** "Bypass detection" (Java-level only) for one app in one space. OFF by default; stored per space+package in the engine.
     *  Takes effect the next time the app is launched (it is read in the guest process at bind time). */
    fun isAntiDetect(pkg: String, userId: Int = 0): Boolean =
        runCatching { top.niunaijun.blackbox.core.env.AntiDetectConfig.isEnabled(pkg, userId) }.getOrDefault(false)

    suspend fun setAntiDetect(app: SpaceApp, enabled: Boolean) = withContext(Dispatchers.IO) {
        runCatching { top.niunaijun.blackbox.core.env.AntiDetectConfig.setEnabled(app.packageName, app.userId, enabled) }
        // Restart the app so the change applies on next launch.
        runCatching { BlackBoxCore.get().stopPackage(app.packageName, app.userId) }
        Unit
    }

    /** Device profile (reported phone model) for one app in one space. "off" = report the real device. Applies on next launch. */
    fun deviceProfile(pkg: String, userId: Int = 0): String =
        runCatching { top.niunaijun.blackbox.core.env.DeviceProfile.get(pkg, userId) }.getOrDefault("off")

    /** The name to show for the profile an app currently has ("off" = the real device). */
    fun deviceProfileName(pkg: String, userId: Int = 0): String? = profileNameOf(deviceProfile(pkg, userId))

    fun profileNameOf(id: String): String? {
        if (id == "off") return null
        return DeviceCatalog.displayOf(id)
            ?: runCatching { top.niunaijun.blackbox.core.env.DeviceProfile.displayName(id) }.getOrNull()
    }

    /** Picks one of the catalogue's devices for an app (applies on next launch). */
    suspend fun setDeviceModel(app: SpaceApp, model: DeviceCatalog.Model) =
        setDeviceProfile(app, DeviceCatalog.spec(app.packageName, model))

    suspend fun setDeviceProfile(app: SpaceApp, profileId: String) = withContext(Dispatchers.IO) {
        runCatching { top.niunaijun.blackbox.core.env.DeviceProfile.set(app.packageName, app.userId, profileId) }
        runCatching { BlackBoxCore.get().stopPackage(app.packageName, app.userId) }
        Unit
    }

    // ---- 1.11: storage of one app inside its space -------------------------------------------------------------

    data class AppStorage(val data: Long, val cache: Long, val external: Long, val internalCache: Long = 0L) {
        val total: Long get() = data + external
        /** Internal app data excluding internal cache (never subtracting external cache from internal data). */
        val appData: Long get() = (data - internalCache).coerceAtLeast(0L)
    }

    private fun dirSize(f: java.io.File?): Long = runCatching {
        if (f == null || !f.exists()) 0L else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }.getOrDefault(0L)

    /** Bytes the app uses in this space: its data dir (incl. internal cache), its total cache dirs, and its external dir + OBB. */
    suspend fun storageOf(app: SpaceApp): AppStorage = withContext(Dispatchers.IO) {
        val data = dirSize(top.niunaijun.blackbox.core.env.BEnvironment.getDataDir(app.packageName, app.userId)) +
            dirSize(top.niunaijun.blackbox.core.env.BEnvironment.getDeDataDir(app.packageName, app.userId))
        val intCache = internalCacheDirs(app).sumOf { dirSize(it) }
        val extCache = dirSize(top.niunaijun.blackbox.core.env.BEnvironment.getExternalDataCacheDir(app.packageName, app.userId))
        val ext = dirSize(top.niunaijun.blackbox.core.env.BEnvironment.getExternalDataDir(app.packageName, app.userId)) +
            dirSize(top.niunaijun.blackbox.core.env.BEnvironment.getExternalObbDir(app.packageName, app.userId))
        AppStorage(data = data, cache = intCache + extCache, external = ext, internalCache = intCache)
    }

    private fun internalCacheDirs(app: SpaceApp): List<java.io.File> {
        val d = top.niunaijun.blackbox.core.env.BEnvironment.getDataDir(app.packageName, app.userId)
        val de = top.niunaijun.blackbox.core.env.BEnvironment.getDeDataDir(app.packageName, app.userId)
        return listOf(
            java.io.File(d, "cache"), java.io.File(d, "code_cache"),
            java.io.File(de, "cache"), java.io.File(de, "code_cache"),
        )
    }

    private fun cacheDirs(app: SpaceApp): List<java.io.File> =
        internalCacheDirs(app) + top.niunaijun.blackbox.core.env.BEnvironment.getExternalDataCacheDir(app.packageName, app.userId)

    /** Empties the app's cache folders only (logins, settings and files stay). Returns the bytes freed. */
    suspend fun clearCache(app: SpaceApp): Long = withContext(Dispatchers.IO) {
        runCatching { BlackBoxCore.get().stopPackage(app.packageName, app.userId) }
        var freed = 0L
        for (dir in cacheDirs(app)) {
            if (!dir.isDirectory) continue
            dir.listFiles()?.forEach { child ->
                val before = dirSize(child)
                child.deleteRecursively()
                val after = dirSize(child)
                freed += (before - after).coerceAtLeast(0L)
            }
        }
        runCatching { top.niunaijun.blackbox.utils.SpaceLog.i("cache_cleared", app.packageName, app.userId, "freed $freed bytes") }
        freed
    }

    /** Fake GPS position for one app in one space (null = real location). */
    suspend fun setFakeLocation(app: SpaceApp, latLng: Pair<Double, Double>?) = withContext(Dispatchers.IO) {
        runCatching {
            val lm = BLocationManager.get()
            if (latLng == null) lm.setPattern(app.userId, app.packageName, BLocationManager.CLOSE_MODE)
            else {
                lm.setLocation(app.userId, app.packageName, BLocation(latLng.first, latLng.second))
                lm.setPattern(app.userId, app.packageName, BLocationManager.OWN_MODE)
            }
        }
        editApp(app.userId, app.packageName) { if (latLng == null) { it.remove("lat"); it.remove("lng") } else { it.put("lat", latLng.first); it.put("lng", latLng.second) } }
        refresh()
    }

    /** Applies the same fake GPS location (or clears it) for every app currently in [spaceId]. */
    suspend fun setSpaceFakeLocation(spaceId: Int, latLng: Pair<Double, Double>?): Int = withContext(Dispatchers.IO) {
        val list = _apps.value?.get(spaceId).orEmpty()
        val lm = runCatching { BLocationManager.get() }.getOrNull() ?: return@withContext 0
        val updated = mutableListOf<String>()
        for (app in list) {
            val ok = runCatching {
                if (latLng == null) lm.setPattern(app.userId, app.packageName, BLocationManager.CLOSE_MODE)
                else {
                    lm.setLocation(app.userId, app.packageName, BLocation(latLng.first, latLng.second))
                    lm.setPattern(app.userId, app.packageName, BLocationManager.OWN_MODE)
                }
            }.isSuccess
            if (ok) updated.add(app.packageName)
        }
        if (updated.isNotEmpty()) {
            synchronized(metaLock) {
                val m = meta()
                for (pkg in updated) {
                    val key = "a$spaceId/$pkg"
                    val o = m.optJSONObject(key) ?: JSONObject()
                    if (latLng == null) { o.remove("lat"); o.remove("lng") }
                    else { o.put("lat", latLng.first); o.put("lng", latLng.second) }
                    m.put(key, o)
                }
                saveMeta(m)
            }
            refresh()
        }
        updated.size
    }

    /** Stops every app in [spaceId] immediately to free memory and battery. */
    suspend fun freezeSpace(spaceId: Int): Int = withContext(Dispatchers.IO) {
        val list = _apps.value?.get(spaceId).orEmpty()
        list.count { runCatching { BlackBoxCore.get().stopPackage(it.packageName, it.userId) }.isSuccess }
    }

    fun engineFlag(key: String, default: Boolean): Boolean =
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.getFlag(key, default) }.getOrDefault(default)

    fun setEngineFlag(key: String, value: Boolean) {
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.setFlag(key, value) }
    }

    fun spaceLang(spaceId: Int): String =
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.getSpaceLang(spaceId) }.getOrDefault("")
    fun setSpaceLang(spaceId: Int, lang: String) {
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.setSpaceLang(spaceId, lang) }
    }
    fun spaceTz(spaceId: Int): String =
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.getSpaceTz(spaceId) }.getOrDefault("")
    fun setSpaceTz(spaceId: Int, tz: String) {
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.setSpaceTz(spaceId, tz) }
    }
    fun spaceOrientation(spaceId: Int): Int =
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.getSpaceOrientation(spaceId) }.getOrDefault(0)
    fun setSpaceOrientation(spaceId: Int, mode: Int) {
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.setSpaceOrientation(spaceId, mode) }
    }
    fun spaceFontScale(spaceId: Int): Float =
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.getSpaceFontScale(spaceId) }.getOrDefault(0f)
    fun setSpaceFontScale(spaceId: Int, scale: Float) {
        runCatching { top.niunaijun.blackbox.core.env.SpaceUiConfig.setSpaceFontScale(spaceId, scale) }
    }

    suspend fun moveTo(app: SpaceApp, index: Int) = withContext(Dispatchers.IO) {
        val list = _apps.value?.get(app.userId).orEmpty().map { it.packageName }.toMutableList()
        list.remove(app.packageName); list.add(index.coerceIn(0, list.size), app.packageName)
        editSpace(app.userId) { it.put("order", JSONArray(list)) }
        refresh()
    }

    // ---- Google services --------------------------------------------------------------------------------------

    val gmsSupported: Boolean get() = available && runCatching { BlackBoxCore.get().isSupportGms }.getOrDefault(false)
    fun gmsInstalled(userId: Int): Boolean = available && runCatching { BlackBoxCore.get().isInstallGms(userId) }.getOrDefault(false)
    /** 1.9: null when Google services were added, otherwise the reason (shown in the toast). */
    suspend fun installGms(userId: Int): String? = withContext(Dispatchers.IO) {
        _busy.value = "Google Play services"
        try {
            val r = runCatching { BlackBoxCore.get().installGms(userId) }
            when {
                r.isFailure -> gmsReason(null, r.exceptionOrNull()?.toString())
                r.getOrNull() == null -> gmsReason(null, "no answer from the engine")
                r.getOrNull()!!.success -> null
                else -> gmsReason(r.getOrNull()!!.packageName, r.getOrNull()!!.msg)
            }
        } finally { _busy.value = null; refresh() }
    }
    /** 1.9: null when removed, otherwise the reason. */
    suspend fun removeGms(userId: Int): String? = withContext(Dispatchers.IO) {
        val r = runCatching { BlackBoxCore.get().uninstallGms(userId) }
        refresh()
        when {
            r.isFailure -> gmsReason(null, r.exceptionOrNull()?.toString())
            r.getOrNull() == true -> null
            else -> gmsReason(null, "still installed after removal")
        }
    }

    private fun gmsReason(pkg: String?, msg: String?): String {
        var m = (msg ?: "unknown error").lineSequence().firstOrNull().orEmpty()
        m = m.removePrefix("install failed: ").replace(Regex("^[a-zA-Z0-9_.]+(Exception|Error): "), "")
        if (m.length > 160) m = m.take(157) + "…"
        return if (pkg.isNullOrBlank()) m else "$pkg — $m"
    }

    /** The app as the space shows it (null when it is not in that space). */
    fun find(pkg: String, userId: Int): SpaceApp? = _apps.value?.get(userId)?.firstOrNull { it.packageName == pkg }

    fun spaceName(userId: Int): String? = _spaces.value.firstOrNull { it.id == userId }?.name?.takeIf { it.isNotBlank() }

    // ---- shortcuts --------------------------------------------------------------------------------------------

    fun shortcutId(app: SpaceApp) = "space_${app.userId}_${app.packageName}"

    fun launchIntent(pkg: String, userId: Int): Intent = Intent(context, SpaceLaunchActivity::class.java)
        .setAction(SpaceLaunchActivity.ACTION)
        .putExtra(SpaceLaunchActivity.EXTRA_PKG, pkg)
        .putExtra(SpaceLaunchActivity.EXTRA_USER, userId)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)

    /** Pins a launcher shortcut that opens the app in its space (through the lock when it is locked). */
    fun pinShortcut(app: SpaceApp, spaceName: String?): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        val label = if (spaceName.isNullOrBlank()) app.title else "${app.title} · $spaceName"
        val icon = app.icon?.let { bmp ->
            val decorated = decorateShortcutIcon(bmp, app)
            IconCompat.createWithAdaptiveBitmap(padForAdaptive(decorated))
        } ?: IconCompat.createWithResource(context, com.milad.micloner.R.mipmap.ic_launcher)
        val info = ShortcutInfoCompat.Builder(context, shortcutId(app))
            .setShortLabel(label.take(24)).setLongLabel(label)
            .setIcon(icon)
            .setIntent(launchIntent(app.packageName, app.userId))
            .build()
        return runCatching { ShortcutManagerCompat.requestPinShortcut(context, info, null) }.getOrDefault(false)
    }

    private fun decorateShortcutIcon(src: Bitmap, app: SpaceApp): Bitmap {
        val ringIdx = app.ringColor
        val badgeText = app.badge?.takeIf { it.isNotBlank() }
        if (ringIdx == null && badgeText == null) return src
        val spaceColorIdx = _spaces.value.firstOrNull { it.id == app.userId }?.color ?: app.userId
        val ringArgb = ringIdx?.let { com.milad.micloner.ui.space.spaceColor(it).toArgb() }
        val badgeBg = ringArgb ?: com.milad.micloner.ui.space.spaceColor(spaceColorIdx).toArgb()
        val size = src.width.coerceAtLeast(144)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val scaled = if (src.width != size || src.height != size) Bitmap.createScaledBitmap(src, size, size, true) else src
        val inset = if (ringArgb != null) size * 0.06f else 0f
        canvas.drawBitmap(scaled, null, android.graphics.RectF(inset, inset, size - inset, size - inset), paint)
        if (scaled !== src) scaled.recycle()
        if (ringArgb != null) {
            paint.style = android.graphics.Paint.Style.STROKE
            paint.strokeWidth = size * 0.06f
            paint.color = ringArgb
            val r = size * 0.2f
            canvas.drawRoundRect(inset, inset, size - inset, size - inset, r, r, paint)
        }
        if (badgeText != null) {
            val br = size * 0.22f
            val cx = size - br - size * 0.02f
            val cy = size - br - size * 0.02f
            paint.style = android.graphics.Paint.Style.FILL
            paint.color = android.graphics.Color.WHITE
            canvas.drawCircle(cx, cy, br * 1.12f, paint)
            paint.color = badgeBg
            canvas.drawCircle(cx, cy, br, paint)
            paint.color = android.graphics.Color.WHITE
            paint.textAlign = android.graphics.Paint.Align.CENTER
            paint.textSize = br * 1.0f
            val fm = paint.fontMetrics
            canvas.drawText(badgeText, cx, cy - (fm.ascent + fm.descent) / 2f, paint)
        }
        return out
    }

    private fun removeShortcut(app: SpaceApp) {
        runCatching {
            val id = shortcutId(app)
            ShortcutManagerCompat.disableShortcuts(context, listOf(id), context.getString(com.milad.micloner.R.string.space_shortcut_gone))
            ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(id))
        }
    }

    companion object {
        const val SPACE_COLORS = 6

        /** Trims a badge string to at most 3 Unicode code points (never splits emoji surrogate pairs). */
        fun trimBadge(raw: String?): String? {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return null
            val end = s.offsetByCodePoints(0, minOf(3, s.codePointCount(0, s.length)))
            return s.substring(0, end).takeIf { it.isNotBlank() }
        }

        /** Safely decodes a bitmap bounded by [maxPx] using inJustDecodeBounds + inSampleSize to prevent OOM. */
        fun decodeBoundedBitmap(maxPx: Int, openStream: () -> java.io.InputStream?): Bitmap? = runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream()?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) } ?: return@runCatching null
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0 || w > 12_000 || h > 12_000) return@runCatching null
            var sample = 1
            while (w / (sample * 2) >= maxPx && h / (sample * 2) >= maxPx) sample *= 2
            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            openStream()?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull()

        fun toBitmap(d: Drawable, px: Int): Bitmap {
            if (d is BitmapDrawable && d.bitmap != null && d.bitmap.width <= px * 2) return d.bitmap
            val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val c = Canvas(b); d.setBounds(0, 0, px, px); d.draw(c); return b
        }

        /** Adaptive icons draw the middle 72/108 of the bitmap: add the safe-zone margin around a legacy icon. */
        fun padForAdaptive(src: Bitmap): Bitmap {
            val size = (src.width * 108f / 72f).toInt().coerceAtLeast(1)
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(out); c.drawColor(android.graphics.Color.WHITE)
            val off = (size - src.width) / 2f
            c.drawBitmap(src, off, off, null)
            return out
        }
    }
}
