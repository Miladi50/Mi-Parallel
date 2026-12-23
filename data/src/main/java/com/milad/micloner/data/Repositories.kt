package com.milad.micloner.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// The store keeps its historical file name so settings survive the update from Mi Parallel 1.0.
private val Context.store: DataStore<Preferences> by preferencesDataStore(name = "micloner")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Mi Parallel's app-wide settings (the parallel space's own state lives in SpaceStore). */
data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val amoled: Boolean = false,
    val dynamicColor: Boolean = false,
    /** Show system apps in the "Add apps" picker. */
    val showSystemApps: Boolean = false,
    /** PBKDF2 (or legacy "salt:sha256") hash of the PIN that opens Mi Parallel itself, or null when no PIN is set. */
    val lockPin: String? = null,
    /** Auto-lock after leaving Mi Parallel: 0 = off, -1 = immediately, >0 = seconds in background. */
    val autoLockSec: Int = 0,
    /** First-run hints already shown. */
    val hintsSeen: Set<String> = emptySet(),
    /** Self-update: check GitHub releases (default on; the only network use of Mi Parallel itself). */
    val updateChecks: Boolean = true,
    val lastUpdateCheck: Long = 0,
    /** Self-update: "Skip this version" tag and "Later" (remind after this time). */
    val skippedUpdate: String? = null,
    val remindUpdateAfter: Long = 0,
    /** First-launch notification card answered (shown once; re-offered in Settings). */
    val notifAsked: Boolean = false,
    /** Record a logcat capture for every launch of an app in the space (Settings → Logs). */
    val launchLogs: Boolean = true,
)

class SettingsRepository(private val context: Context) {
    private val kTheme = stringPreferencesKey("theme")
    private val kAmoled = booleanPreferencesKey("amoled")
    private val kDynamic = booleanPreferencesKey("dynamic")
    private val kSystem = booleanPreferencesKey("show_system")
    private val kPin = stringPreferencesKey("lock_pin")
    private val kAutoLock = intPreferencesKey("auto_lock_sec")
    private val kHints = stringSetPreferencesKey("hints_seen")
    private val kUpdChecks = booleanPreferencesKey("update_checks")
    private val kUpdLast = longPreferencesKey("update_last")
    private val kUpdSkip = stringPreferencesKey("update_skip")
    private val kUpdRemind = longPreferencesKey("update_remind")
    private val kNotifAsked = booleanPreferencesKey("notif_asked")
    private val kLaunchLogs = booleanPreferencesKey("launch_logs")

    val settings: Flow<AppSettings> = context.store.data.map { p ->
        AppSettings(
            theme = runCatching { ThemeMode.valueOf(p[kTheme] ?: "SYSTEM") }.getOrDefault(ThemeMode.SYSTEM),
            amoled = p[kAmoled] ?: false,
            dynamicColor = p[kDynamic] ?: false,
            showSystemApps = p[kSystem] ?: false,
            lockPin = p[kPin],
            autoLockSec = p[kAutoLock] ?: 0,
            hintsSeen = p[kHints] ?: emptySet(),
            updateChecks = p[kUpdChecks] ?: true,
            lastUpdateCheck = p[kUpdLast] ?: 0L,
            skippedUpdate = p[kUpdSkip],
            remindUpdateAfter = p[kUpdRemind] ?: 0L,
            notifAsked = p[kNotifAsked] ?: false,
            launchLogs = p[kLaunchLogs] ?: true,
        )
    }

    suspend fun setTheme(t: ThemeMode) = context.store.edit { it[kTheme] = t.name }
    suspend fun setAmoled(v: Boolean) = context.store.edit { it[kAmoled] = v }
    suspend fun setDynamic(v: Boolean) = context.store.edit { it[kDynamic] = v }
    suspend fun setShowSystem(v: Boolean) = context.store.edit { it[kSystem] = v }
    suspend fun setLockPin(hash: String?) = context.store.edit { if (hash == null) it.remove(kPin) else it[kPin] = hash }
    suspend fun setAutoLockSec(sec: Int) = context.store.edit { it[kAutoLock] = sec }
    suspend fun markHint(id: String) = context.store.edit { it[kHints] = (it[kHints] ?: emptySet()) + id }
    suspend fun resetHints() = context.store.edit { it.remove(kHints) }
    suspend fun setUpdateChecks(v: Boolean) = context.store.edit { it[kUpdChecks] = v }
    suspend fun setLastUpdateCheck(t: Long) = context.store.edit { it[kUpdLast] = t }
    suspend fun setSkippedUpdate(tag: String?) = context.store.edit { if (tag == null) it.remove(kUpdSkip) else it[kUpdSkip] = tag }
    suspend fun setRemindUpdateAfter(t: Long) = context.store.edit { it[kUpdRemind] = t }
    suspend fun setNotifAsked(v: Boolean) = context.store.edit { it[kNotifAsked] = v }
    suspend fun setLaunchLogs(v: Boolean) = context.store.edit { it[kLaunchLogs] = v }
}
