package com.milad.micloner.space

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.utils.SpaceLog
import java.io.File

/**
 * Test hook for the CI emulator smoke test (and for developers with adb). Only the adb shell (uid 2000) or root may
 * call it; every other caller gets a SecurityException, so it exposes nothing to other apps.
 *
 *   adb shell content call --uri content://com.milad.miparallel.spacetest --method add --arg <installed package> [--extra user:i:0]
 *   adb shell content write --uri content://com.milad.miparallel.spacetest/apk/test.apk < test.apk
 *   adb shell content call --uri content://com.milad.miparallel.spacetest --method addApk --arg test.apk
 *   adb shell content call --uri content://com.milad.miparallel.spacetest --method launch --arg <package>
 *   adb shell content call --uri content://com.milad.miparallel.spacetest --method state --arg <package>
 *   adb shell content call --uri content://com.milad.miparallel.spacetest --method events
 *   adb shell content call --uri content://com.milad.miparallel.spacetest --method fakecrash --arg <package>
 */
class SpaceTestProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun enforceShell() {
        val uid = Binder.getCallingUid()
        if (uid != Process.SHELL_UID && uid != 0) throw SecurityException("adb shell only")
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        enforceShell()
        val ctx = context!!
        val user = extras?.getInt("user", 0) ?: 0
        val out = Bundle()
        val id = Binder.clearCallingIdentity()
        try {
            when (method) {
                "status" -> out.putString("result", "ready=${SpaceEngine.ready} attached=${SpaceEngine.attached} created=${SpaceEngine.created} " +
                    "hiddenApi=${BlackBoxCore.isHiddenApiExempt()} failure=${SpaceEngine.failure}")
                "add" -> {
                    val pkg = arg ?: error("package missing")
                    ensureSpace(user)
                    val r = BlackBoxCore.get().installPackageAsUser(pkg, user)
                    out.putString("result", if (r != null && r.success) "OK $pkg" else "FAIL ${r?.msg}")
                    (ctx.applicationContext as? com.milad.micloner.MiParallelApp)?.space?.refreshAsync()
                }
                "profile" -> {
                    // adb hook: set the per-app device profile from the ported catalogue, by model name.
                    val pkg = arg ?: error("package missing")
                    val store = (ctx.applicationContext as? com.milad.micloner.MiParallelApp)?.space ?: error("space not ready")
                    val app = store.find(pkg, user) ?: error("not in space")
                    val wanted = extras?.getString("model")
                    if (wanted.isNullOrBlank() || wanted == "off") {
                        kotlinx.coroutines.runBlocking { store.setDeviceProfile(app, "off") }
                        out.putString("result", "profile off")
                    } else {
                        DeviceCatalog.load(ctx)
                        val m = DeviceCatalog.search(wanted).firstOrNull() ?: error("no model matching $wanted")
                        kotlinx.coroutines.runBlocking { store.setDeviceModel(app, m) }
                        out.putString("result", "profile ${m.brand} ${m.name} (${m.model}) -> ${store.deviceProfileName(pkg, user)}")
                    }
                }
                "reset" -> {
                    // adb hook: "reset to factory" for one cloned app, the same call the sheet's button makes.
                    val pkg = arg ?: error("package missing")
                    val store = (ctx.applicationContext as? com.milad.micloner.MiParallelApp)?.space ?: error("space not ready")
                    val app = store.find(pkg, user) ?: error("not in space")
                    val ok = kotlinx.coroutines.runBlocking { store.resetToFactory(app) }
                    out.putString("result", "reset=$ok files=" + dataFileCount(pkg, user))
                }
                "datafiles" -> out.putString("result", "files=" + dataFileCount(arg ?: error("package missing"), user))
                "accounts" -> out.putString("result", "accounts=" + top.niunaijun.blackbox.fake.frameworks.BAccountManager.get()
                    .countAccountsForPackage(arg ?: error("package missing"), user))
                "plant" -> {
                    // 1.10 CI: give a cloned app data (a file) and, when it has an authenticator, an account in space N
                    val pkg = arg ?: error("package missing")
                    val dir = File(top.niunaijun.blackbox.core.env.BEnvironment.getDataDir(pkg, user), "files").apply { mkdirs() }
                    File(dir, "mp_plant").writeText("plant")
                    val acc = top.niunaijun.blackbox.fake.frameworks.BAccountManager.get().addAccountForPackage(pkg, "mp-plant-$user", user)
                    out.putString("result", "planted files=" + dataFileCount(pkg, user) + " account=$acc")
                }
                "resetspace" -> {
                    // 1.10: the space settings' "Reset space to factory", the same call the sheet makes
                    val store = (ctx.applicationContext as? com.milad.micloner.MiParallelApp)?.space ?: error("space not ready")
                    val r = kotlinx.coroutines.runBlocking { store.refresh(); store.resetSpace(user) }
                    out.putString("result", "reset=${r.reset} of ${r.total} accounts=${r.accounts} failed=${r.failed}")
                }
                "fre" -> {
                    // 1.10: open the guest's Chromium-style first-run flow (FreHostActivity) inside the space
                    val pkg = arg ?: "com.miladi.mptest.guest"
                    val i = android.content.Intent().setClassName(pkg, "$pkg.FreHostActivity")
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    BlackBoxCore.get().startActivity(i, user)
                    out.putString("result", "fre started")
                }
                "perms" -> {
                    // 1.12: the Permission check list as the home row computes it, with the settings screen each "Fix" opens
                    val items = com.milad.micloner.core.PermissionCheck.check(ctx)
                    out.putString("result", "pending=" + items.count { it.pending } + " " + items.joinToString(" ") { item ->
                        val fix = com.milad.micloner.core.PermissionCheck.resolvableFix(ctx, item.id)
                        val target = fix?.resolveActivity(ctx.packageManager)?.flattenToShortString() ?: "none"
                        "${item.id}=${item.state}${if (item.required) "" else "(rec)"}@$target"
                    })
                }
                "notifmute" -> {
                    // 1.12: per-app notifications switch (arg = package, extra on:b, user)
                    val pkg = arg ?: error("package missing")
                    val on = extras?.getBoolean("on", true) ?: true
                    top.niunaijun.blackbox.core.env.SpaceUiConfig.setMuted(pkg, user, !on)
                    out.putString("result", "notifications $pkg user $user on=$on")
                }
                "guestact" -> {
                    // 1.12: start one of the guest test app's activities in space N (arg = class simple name),
                    // with optional string extra k/v and long extra delay
                    val pkg = extras?.getString("pkg") ?: "com.miladi.mptest.guest"
                    val i = android.content.Intent().setClassName(pkg, "$pkg.${arg ?: error("class missing")}")
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    extras?.getString("k")?.let { k -> i.putExtra(k, extras.getString("v")) }
                    if (extras?.containsKey("delay") == true) i.putExtra("delay", extras.getInt("delay").toLong())
                    BlackBoxCore.get().startActivity(i, user)
                    out.putString("result", "guestact $arg started in user $user")
                }
                "addacct" -> {
                    // 1.11.2: the guest starts Settings.ACTION_ADD_ACCOUNT for an account type (Chrome "Add account to device")
                    val pkg = "com.miladi.mptest.guest"
                    val i = android.content.Intent().setClassName(pkg, "$pkg.AddAcctActivity")
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (arg != null) i.putExtra("type", arg)
                    BlackBoxCore.get().startActivity(i, user)
                    out.putString("result", "addacct started type=$arg")
                }
                "group" -> {
                    // adb hook: the grid's selection-mode actions. arg = comma separated packages.
                    val pkgs = (arg ?: error("packages missing")).split(',').filter { it.isNotBlank() }
                    val store = (ctx.applicationContext as? com.milad.micloner.MiParallelApp)?.space ?: error("space not ready")
                    val apps = pkgs.mapNotNull { store.find(it, user) }
                    val n = kotlinx.coroutines.runBlocking {
                        when (extras?.getString("action")) {
                            "stop" -> store.stopAll(apps)
                            "clear" -> store.clearAll(apps)
                            else -> store.removeAll(apps)
                        }
                    }
                    out.putString("result", "touched=$n of ${pkgs.size}")
                }
                "onboarded" -> {
                    // adb hook for the CI UI test: mark the welcome card as seen, so the grid (and its Add
                    // tile) is what the space screen shows.
                    val store = (ctx.applicationContext as? com.milad.micloner.MiParallelApp)?.space ?: error("space not ready")
                    store.onboardingDone = extras?.getBoolean("on", true) ?: true
                    out.putString("result", "onboardingDone=${store.onboardingDone}")
                }
                "addq" -> {
                    // adb hook for the CI test: add through the REAL add pipeline the Add button uses
                    // (SpaceStore.queue), not the engine call underneath it, so a tap that queues nothing
                    // or a worker that dies on one bad job shows up as a failing build.
                    val pkg = arg ?: error("package missing")
                    val store = (ctx.applicationContext as? com.milad.micloner.MiParallelApp)?.space ?: error("space not ready")
                    val label = runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
                    val before = store.queue.jobs.value.size
                    store.queue.enqueueInstalled(listOf(Triple(pkg, label, null)), user)
                    val after = store.queue.jobs.value.size
                    out.putString("result", if (after > before) "queued $pkg" else "deduped $pkg (already in flight)")
                }
                "jobs" -> {
                    val store = (ctx.applicationContext as? com.milad.micloner.MiParallelApp)?.space
                    out.putString("result", store?.queue?.jobs?.value?.joinToString(";") {
                        "${it.packageName}=${it.stage}${it.error?.let { e -> "(${e.take(60)})" } ?: ""}"
                    }.orEmpty().ifEmpty { "none" })
                }
                "addApk" -> {
                    val f = File(File(ctx.cacheDir, "spacetest"), arg ?: error("file missing"))
                    val r = BlackBoxCore.get().installPackageAsUser(f, user)
                    out.putString("result", if (r != null && r.success) "OK ${r.packageName}" else "FAIL ${r?.msg}")
                    (ctx.applicationContext as? com.milad.micloner.MiParallelApp)?.space?.refreshAsync()
                }
                "launch" -> {
                    val pkg = arg ?: error("package missing")
                    if (extras?.getBoolean("direct", false) == true) {
                        out.putString("result", "launchApk=" + BlackBoxCore.get().launchApk(pkg, user))
                    } else {
                        val store = (ctx.applicationContext as? com.milad.micloner.MiParallelApp)?.space
                        val i = store?.launchIntent(pkg, user)
                            ?: android.content.Intent(ctx, SpaceLaunchActivity::class.java)
                                .setAction(SpaceLaunchActivity.ACTION)
                                .putExtra(SpaceLaunchActivity.EXTRA_PKG, pkg).putExtra(SpaceLaunchActivity.EXTRA_USER, user)
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(i)
                        out.putString("result", "started")
                    }
                }
                "chromeflags" -> {
                    // adb hook for CI diagnostics: extra Chromium switches for Chromium guests (empty arg clears)
                    val f = top.niunaijun.blackbox.core.env.ChromiumFlags.extraFile()
                    if (arg.isNullOrBlank()) f.delete() else { f.parentFile?.mkdirs(); f.writeText(arg.replace(';', ' ')) }
                    extras?.getString("pkg")?.let { p -> runCatching { BlackBoxCore.get().stopPackage(p, user) } }
                    out.putString("result", "chromeflags=" + (if (f.isFile()) f.readText() else ""))
                }
                "bypass" -> {
                    // adb hook for the CI test: turn the per-app "Bypass detection" on or off.
                    val pkg = arg ?: error("package missing")
                    val on = extras?.getBoolean("on", true) ?: true
                    top.niunaijun.blackbox.core.env.AntiDetectConfig.setEnabled(pkg, user, on)
                    runCatching { BlackBoxCore.get().stopPackage(pkg, user) }
                    out.putString("result", "bypass $pkg=" + top.niunaijun.blackbox.core.env.AntiDetectConfig.isEnabled(pkg, user))
                }
                "stop" -> {
                    val pkg = arg ?: error("package missing")
                    runCatching { BlackBoxCore.get().stopPackage(pkg, user) }
                    out.putString("result", "stopped $pkg")
                }
                "list" -> out.putString("result", runCatching {
                    BlackBoxCore.get().getInstalledApplications(0, user).joinToString(",") { it.packageName }
                }.getOrElse { "error $it" })
                "state" -> {
                    val f = File(File(SpaceLog.root(), "state"), "${user}_$arg.${extras?.getString("channel") ?: "launch"}")
                    out.putString("result", if (f.isFile) f.readText().replace('\n', '|') else "none")
                }
                "events" -> {
                    val f = File(SpaceLog.root(), "events.log")
                    out.putString("result", if (f.isFile) f.readLines().takeLast(extras?.getInt("lines", 80) ?: 80).joinToString("\n") else "none")
                }
                "fakecrash" -> {
                    // writes a crash report like the runtime does and checks that CrashWatcher announced it
                    val f = SpaceLog.crashFile(arg ?: "com.miladi.mptest.guest", user, "test", "Mi Parallel crash report (test)\n")
                    var marked = false
                    for (i in 0 until 30) {
                        if (f != null && File(File(SpaceLog.root(), "state/notified"), f.name).isFile) { marked = true; break }
                        Thread.sleep(100)
                    }
                    out.putString("result", "file=${f?.name} notified=$marked")
                }
                "view" -> {
                    // 1.6: open a web address in a browser inside the space (the CI browser test)
                    val pkg = arg ?: error("package missing")
                    val url = extras?.getString("url") ?: "https://example.com/"
                    val i = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))
                        .setPackage(pkg).addCategory(android.content.Intent.CATEGORY_BROWSABLE)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    BlackBoxCore.get().startActivity(i, user)
                    out.putString("result", "view $pkg $url")
                }
                "hang" -> {
                    // 1.6: block Mi Parallel's main thread on purpose so CI can prove the hang watchdog reports it
                    val ms = (extras?.getInt("ms", 6000) ?: 6000).toLong()
                    android.os.Handler(android.os.Looper.getMainLooper()).post { Thread.sleep(ms) }
                    out.putString("result", "blocking main thread for $ms ms")
                }
                "gms" -> {
                    // 1.9: the space settings' "Google services in this space" switch, for CI
                    val core = BlackBoxCore.get()
                    ensureSpace(user)
                    if (!core.isSupportGms) out.putString("result", "SKIP gms not on this device")
                    else if (arg == "off") out.putString("result", if (core.uninstallGms(user)) "OK removed" else "FAIL still installed")
                    else {
                        val r = core.installGms(user)
                        out.putString("result", if (r != null && r.success) "OK installed=${core.isInstallGms(user)}" else "FAIL ${r?.packageName} ${r?.msg}")
                    }
                }
                "storage" -> {
                    // 1.11: per-app storage as the options sheet shows it
                    val store = (ctx.applicationContext as? com.milad.micloner.MiParallelApp)?.space ?: error("space not ready")
                    val app = store.find(arg ?: error("package missing"), user) ?: error("not in space")
                    val st = kotlinx.coroutines.runBlocking { store.storageOf(app) }
                    out.putString("result", "data=${st.data} cache=${st.cache} external=${st.external}")
                }
                "plantcache" -> {
                    val pkg = arg ?: error("package missing")
                    val dir = File(top.niunaijun.blackbox.core.env.BEnvironment.getDataDir(pkg, user), "cache").apply { mkdirs() }
                    File(dir, "mp_cache_blob").writeBytes(ByteArray(256 * 1024))
                    out.putString("result", "planted cache files=" + dataFileCount(pkg, user))
                }
                "clearcache" -> {
                    val store = (ctx.applicationContext as? com.milad.micloner.MiParallelApp)?.space ?: error("space not ready")
                    val pkg = arg ?: error("package missing")
                    val app = store.find(pkg, user) ?: error("not in space")
                    val freed = kotlinx.coroutines.runBlocking { store.clearCache(app) }
                    val markKept = File(top.niunaijun.blackbox.core.env.BEnvironment.getDataDir(pkg, user), "files/mp_mark").isFile
                    out.putString("result", "freed=$freed files=" + dataFileCount(pkg, user) + " mark_kept=$markKept")
                }
                "fakeloc" -> {
                    // 1.11: set (lat,lng extras as strings) or clear (no extras) the fake location of one app
                    val store = (ctx.applicationContext as? com.milad.micloner.MiParallelApp)?.space ?: error("space not ready")
                    val app = store.find(arg ?: error("package missing"), user) ?: error("not in space")
                    val lat = extras?.getString("lat")?.toDoubleOrNull()
                    val lng = extras?.getString("lng")?.toDoubleOrNull()
                    kotlinx.coroutines.runBlocking { store.setFakeLocation(app, if (lat != null && lng != null) lat to lng else null) }
                    runCatching { BlackBoxCore.get().stopPackage(app.packageName, app.userId) }
                    out.putString("result", "fakeloc=" + (if (lat != null) "$lat,$lng" else "off"))
                }
                "layout" -> {
                    // 1.11: home layout (grid | cards), the same call the settings switch makes
                    val store = (ctx.applicationContext as? com.milad.micloner.MiParallelApp)?.space ?: error("space not ready")
                    if (arg != null) store.setHomeLayout(arg)
                    out.putString("result", "layout=" + store.homeLayout.value)
                }
                "uninstall" -> {
                    BlackBoxCore.get().uninstallPackageAsUser(arg, user)
                    out.putString("result", "OK")
                }
                else -> out.putString("result", "unknown method $method")
            }
        } catch (t: Throwable) {
            out.putString("result", "ERROR $t" + generateSequence(t.cause) { it.cause }.joinToString("") { " <- $it" })
        } finally {
            Binder.restoreCallingIdentity(id)
        }
        return out
    }

    /** 1.9: CI uses a second space (user 1); create it like the app's "new space" does. */
    private fun ensureSpace(user: Int) {
        if (user == 0) return
        val core = BlackBoxCore.get()
        val have = runCatching { core.users.any { it.id == user } }.getOrDefault(false)
        if (!have) runCatching { core.createUser(user) }
    }

    /** How many files the guest's own data directory holds inside the space (0 = factory fresh). */
    private fun dataFileCount(pkg: String, user: Int): Int = runCatching {
        top.niunaijun.blackbox.core.env.BEnvironment.getDataDir(pkg, user).walkTopDown().count { it.isFile }
    }.getOrDefault(-1)

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        enforceShell()
        val name = uri.lastPathSegment ?: throw IllegalArgumentException("name")
        if (name.contains('/') || name.startsWith(".")) throw IllegalArgumentException("name")
        val dir = File(context!!.cacheDir, "spacetest").apply { mkdirs() }
        val f = File(dir, name)
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode))
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?): Int = 0
}
