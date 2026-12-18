package com.milad.micloner.core

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * 1.12: "Permission check" — what the parallel space needs from the phone so apps in it can notify, keep running and
 * open their screens. Every app in every space runs as Mi Parallel, so these are Mi Parallel's own permissions.
 *
 * Xiaomi/HyperOS rows (Autostart, background pop-ups) have no public API: their state is read from MIUI's AppOps codes
 * when the phone answers (best effort, reflection) and is otherwise "please check" until the user confirms it.
 * Nothing here is ever reported as allowed when it could not be read.
 */
object PermissionCheck {
    enum class Id { NOTIFICATIONS, BATTERY, AUTOSTART, BG_POPUP, OVERLAY, STORAGE }
    enum class State { OK, MISSING, UNKNOWN }

    data class Item(val id: Id, val state: State, val required: Boolean, val confirmed: Boolean = false) {
        /** Counts as pending on the home row. An "unknown" Xiaomi row stops counting once the user confirmed it. */
        val pending: Boolean get() = state == State.MISSING || (state == State.UNKNOWN && !confirmed)
    }

    private const val PREFS = "perm_check"
    // MIUI AppOps (com.miui.permcenter): 10008 = autostart, 10021 = start activities from the background
    private const val OP_MIUI_AUTOSTART = 10008
    private const val OP_MIUI_BG_START = 10021

    fun isXiaomi(): Boolean {
        val m = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
        return m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") ||
            runCatching { !getProp("ro.miui.ui.version.name").isNullOrBlank() || !getProp("ro.mi.os.version.name").isNullOrBlank() }.getOrDefault(false)
    }

    @SuppressLint("PrivateApi")
    private fun getProp(key: String): String? = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, key) as String?
    }.getOrNull()

    fun check(ctx: Context): List<Item> {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val list = ArrayList<Item>()
        list += Item(Id.NOTIFICATIONS, if (Notifications.canPost(ctx)) State.OK else State.MISSING, true)
        val pm = ctx.getSystemService(PowerManager::class.java)
        list += Item(Id.BATTERY, if (pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true) State.OK else State.MISSING, true)
        if (isXiaomi()) {
            list += Item(Id.AUTOSTART, miuiOp(ctx, OP_MIUI_AUTOSTART), true, prefs.getBoolean("confirmed_AUTOSTART", false))
            list += Item(Id.BG_POPUP, miuiOp(ctx, OP_MIUI_BG_START), true, prefs.getBoolean("confirmed_BG_POPUP", false))
        }
        list += Item(Id.OVERLAY, if (Settings.canDrawOverlays(ctx)) State.OK else State.MISSING, false)
        list += Item(Id.STORAGE, if (storageGranted(ctx)) State.OK else State.MISSING, false)
        return list
    }

    fun pendingCount(ctx: Context): Int = check(ctx).count { it.pending }

    fun confirm(ctx: Context, id: Id, confirmed: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("confirmed_${id.name}", confirmed).apply()
    }

    /** Legacy storage (Mi Parallel targets Android 9 behaviour): the guests share READ/WRITE_EXTERNAL_STORAGE. */
    fun storagePermissions(): Array<String> =
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)

    fun storageGranted(ctx: Context): Boolean = storagePermissions().all {
        ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED
    }

    /** MIUI's own AppOps codes; UNKNOWN on any other answer or when the call is refused. */
    private fun miuiOp(ctx: Context, op: Int): State = runCatching {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val m = AppOpsManager::class.java.getMethod("checkOpNoThrow", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java)
        when (m.invoke(ops, op, Process.myUid(), ctx.packageName) as Int) {
            AppOpsManager.MODE_ALLOWED -> State.OK
            AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED -> State.MISSING
            else -> State.UNKNOWN
        }
    }.getOrDefault(State.UNKNOWN)

    /**
     * The settings screens that fix an item, best first. The first one the phone can open is used; the last is always
     * Mi Parallel's own "App info", which every phone has.
     */
    fun fixIntents(ctx: Context, id: Id): List<Intent> {
        val pkg = ctx.packageName
        val pkgUri = Uri.parse("package:$pkg")
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
        val l = ArrayList<Intent>()
        when (id) {
            Id.NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT >= 26) l += Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
                l += Intent("android.settings.APP_NOTIFICATION_SETTINGS").putExtra("app_package", pkg).putExtra("app_uid", ctx.applicationInfo.uid)
            }
            Id.BATTERY -> {
                @SuppressLint("BatteryLife")
                val req = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri)
                l += req
                if (isXiaomi()) l += Intent().setComponent(ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"))
                    .putExtra("package_name", pkg).putExtra("package_label", ctx.applicationInfo.loadLabel(ctx.packageManager).toString())
                l += Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            }
            Id.AUTOSTART -> {
                l += Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
                l += Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT)
            }
            Id.BG_POPUP -> {
                l += Intent("miui.intent.action.APP_PERM_EDITOR").setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity"))
                    .putExtra("extra_pkgname", pkg)
                l += Intent("miui.intent.action.APP_PERM_EDITOR").setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.permissions.AppPermissionsEditorActivity"))
                    .putExtra("extra_pkgname", pkg)
                l += Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", pkg)
            }
            Id.OVERLAY -> l += Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri)
            Id.STORAGE -> {}
        }
        l += details
        return l
    }

    /** The intent [open] would start, or null (for CI / tests: every row must have one the phone resolves). */
    fun resolvableFix(ctx: Context, id: Id): Intent? =
        fixIntents(ctx, id).firstOrNull { it.resolveActivity(ctx.packageManager) != null }

    /** Opens the first settings screen the phone has for [id]. */
    fun open(ctx: Context, id: Id): Boolean {
        for (i in fixIntents(ctx, id)) {
            if (i.resolveActivity(ctx.packageManager) == null) continue
            val ok = runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
            if (ok) {
                runCatching { DiagnosticsLog.event(ctx, "permission_fix", "${id.name} -> ${i.component?.flattenToShortString() ?: i.action}") }
                return true
            }
        }
        return false
    }
}
