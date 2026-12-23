package com.milad.micloner.space

import android.content.Context
import android.net.Uri
import android.system.Os
import org.json.JSONArray
import org.json.JSONObject
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.core.env.AntiDetectConfig
import top.niunaijun.blackbox.core.env.BEnvironment
import top.niunaijun.blackbox.core.env.DeviceProfile
import top.niunaijun.blackbox.core.env.SpaceUiConfig
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Exports and restores a space's (or single app's) settings and internal data as a `.zip`
 * archive via Storage Access Framework. Cache directories and symlinks are skipped, and
 * restore strictly enforces canonical-path zip-slip checks and size/entry caps.
 */
object SpaceBackup {
    private const val FORMAT_VERSION = 1
    private const val MAX_ENTRIES = 25_000
    private const val MAX_BYTES = 1_500L * 1024L * 1024L // 1.5 GB safety cap

    data class ExportResult(val appCount: Int, val bytesWritten: Long)
    data class ImportResult(val restored: Int, val skipped: Int)

    private val skipDirNames = setOf("cache", "code_cache", "no_backup")

    private fun isSymlink(file: File): Boolean = runCatching {
        val st = Os.lstat(file.absolutePath)
        (st.st_mode and 0xF000) == 0xA000 // S_IFLNK
    }.getOrDefault(false)

    private fun addDirToZip(
        zip: ZipOutputStream,
        root: File,
        zipPrefix: String,
        counter: LongArray,
    ) {
        if (!root.isDirectory || isSymlink(root)) return
        val stack = ArrayDeque<Pair<File, String>>()
        stack.addLast(root to "")
        val buf = ByteArray(16 * 1024)
        while (stack.isNotEmpty()) {
            val (dir, rel) = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (isSymlink(child)) continue
                val childRel = if (rel.isEmpty()) child.name else "$rel/${child.name}"
                if (child.isDirectory) {
                    if (child.name in skipDirNames && rel.isEmpty()) continue
                    stack.addLast(child to childRel)
                } else if (child.isFile) {
                    if (counter[0] >= MAX_BYTES) error("backup exceeds size limit")
                    zip.putNextEntry(ZipEntry("$zipPrefix/$childRel"))
                    child.inputStream().buffered().use { ins ->
                        while (true) {
                            val n = ins.read(buf)
                            if (n <= 0) break
                            counter[0] += n
                            if (counter[0] > MAX_BYTES) error("backup exceeds size limit")
                            zip.write(buf, 0, n)
                        }
                    }
                    zip.closeEntry()
                }
            }
        }
    }

    fun export(
        context: Context,
        store: SpaceStore,
        userId: Int,
        onlyPkg: String? = null,
        targetUri: Uri,
    ): ExportResult {
        val apps = store.apps.value?.get(userId).orEmpty()
            .filter { onlyPkg == null || it.packageName == onlyPkg }
        val space = store.spaces.value.firstOrNull { it.id == userId }
        val core = BlackBoxCore.get()

        // Stop running guests briefly so SQLite WAL/prefs flush cleanly.
        apps.forEach { runCatching { core.stopPackage(it.packageName, userId) } }

        val manifest = JSONObject().apply {
            put("version", FORMAT_VERSION)
            put("app", "Mi Parallel")
            put("createdAt", System.currentTimeMillis())
            put("spaceName", space?.name.orEmpty())
            put("spaceColor", space?.color ?: 0)
            put("spaceMuted", runCatching { SpaceUiConfig.isSpaceMuted(userId) }.getOrDefault(false))
            put("singleApp", onlyPkg != null)
        }

        val appsArr = JSONArray()
        val counter = LongArray(1)
        val outStream = context.contentResolver.openOutputStream(targetUri, "wt")
            ?: error("cannot open target file")

        outStream.use { rawOut ->
            ZipOutputStream(rawOut.buffered()).use { zip ->
                for (app in apps) {
                    val pkg = app.packageName
                    val obj = JSONObject().apply {
                        put("pkg", pkg)
                        put("customLabel", app.customLabel ?: "")
                        put("locked", app.locked)
                        put("hidden", app.hidden)
                        app.ringColor?.let { put("ringColor", it) }
                        app.badge?.let { put("badge", it) }
                        app.fakeLocation?.let {
                            put("lat", it.first)
                            put("lng", it.second)
                        }
                        put("antiDetect", store.isAntiDetect(pkg, userId))
                        put("deviceProfile", store.deviceProfile(pkg, userId))
                        put("muted", runCatching { !store.notificationsOn(app) }.getOrDefault(false))
                    }
                    appsArr.put(obj)

                    // Custom icon PNG (if present)
                    val iconFile = store.customIconFile(userId, pkg)
                    if (iconFile.isFile && counter[0] + iconFile.length() <= MAX_BYTES) {
                        val bytes = iconFile.readBytes()
                        counter[0] += bytes.size
                        zip.putNextEntry(ZipEntry("icons/$pkg.png"))
                        zip.write(bytes)
                        zip.closeEntry()
                    }

                    // Internal CE + DE app data
                    val dataDir = BEnvironment.getDataDir(pkg, userId)
                    val deDir = BEnvironment.getDeDataDir(pkg, userId)
                    addDirToZip(zip, dataDir, "data/$pkg/internal", counter)
                    addDirToZip(zip, deDir, "data/$pkg/de", counter)
                }
                manifest.put("apps", appsArr)
                val metaBytes = manifest.toString(2).toByteArray(Charsets.UTF_8)
                counter[0] += metaBytes.size
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(metaBytes)
                zip.closeEntry()
            }
        }
        return ExportResult(appCount = apps.size, bytesWritten = counter[0])
    }

    private val pkgRegex = Regex("^[A-Za-z0-9._]+$")
    private val protectedInternalRoots = setOf("cache", "code_cache", "no_backup", "lib")

    private fun isProtectedRestoreEntry(entryName: String): Boolean {
        val parts = entryName.split('/')
        if (parts.size >= 4 && parts[0] == "data") {
            val topDir = parts[3]
            if (parts[2] == "internal" && topDir in protectedInternalRoots) return true
            if (parts[2] == "de" && topDir in skipDirNames) return true
        }
        return false
    }

    private fun restoreDataDirSafely(srcDir: File, dstDir: File, protected: Set<String>) {
        if (!srcDir.isDirectory) return
        dstDir.mkdirs()
        val backupDir = File(dstDir.parentFile, "${dstDir.name}.bak_${System.currentTimeMillis()}").apply { mkdirs() }
        val moved = ArrayList<Pair<File, File>>()
        val copied = ArrayList<File>()
        try {
            // Move existing unprotected entries aside (never touch protected dirs or symlinks like lib)
            dstDir.listFiles()?.forEach { child ->
                if (child.name in protected || isSymlink(child)) return@forEach
                val saved = File(backupDir, child.name)
                if (child.renameTo(saved)) moved.add(saved to child)
                else child.deleteRecursively()
            }
            // Copy restored entries into place
            srcDir.listFiles()?.forEach { child ->
                if (child.name in protected || isSymlink(child)) return@forEach
                val target = File(dstDir, child.name)
                copied.add(target)
                child.copyRecursively(target, overwrite = true)
            }
            backupDir.deleteRecursively()
        } catch (t: Throwable) {
            copied.forEach { runCatching { it.deleteRecursively() } }
            moved.forEach { (saved, orig) -> runCatching { saved.renameTo(orig) } }
            backupDir.deleteRecursively()
            throw t
        }
    }

    suspend fun import(
        context: Context,
        store: SpaceStore,
        userId: Int,
        sourceUri: Uri,
    ): ImportResult {
        val stage = File(context.cacheDir, "space-restore-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        try {
            val canonicalStage = stage.canonicalPath + File.separator
            val input = context.contentResolver.openInputStream(sourceUri) ?: error("cannot open backup file")
            var entries = 0
            var totalBytes = 0L
            val buf = ByteArray(16 * 1024)
            input.use { rawIn ->
                ZipInputStream(rawIn.buffered()).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        entries++
                        if (entries > MAX_ENTRIES) error("too many files in backup")
                        if (entry.isDirectory || isProtectedRestoreEntry(entry.name)) {
                            zis.closeEntry()
                            continue
                        }
                        val dest = File(stage, entry.name)
                        if (!dest.canonicalPath.startsWith(canonicalStage)) {
                            error("invalid path in backup")
                        }
                        dest.parentFile?.mkdirs()
                        dest.outputStream().buffered().use { out ->
                            while (true) {
                                val n = zis.read(buf)
                                if (n <= 0) break
                                totalBytes += n
                                if (totalBytes > MAX_BYTES) error("backup exceeds size limit")
                                out.write(buf, 0, n)
                            }
                        }
                        zis.closeEntry()
                    }
                }
            }

            val manifestFile = File(stage, "manifest.json")
            if (!manifestFile.isFile || manifestFile.length() > 2L * 1024L * 1024L) error("missing or invalid manifest.json")
            val manifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
            val version = manifest.optInt("version", 0)
            if (version != FORMAT_VERSION) error("unsupported backup format ($version)")

            val core = BlackBoxCore.get()
            val appsArr = manifest.optJSONArray("apps") ?: JSONArray()
            var restored = 0
            var skipped = 0
            for (i in 0 until appsArr.length()) {
                val obj = appsArr.optJSONObject(i) ?: continue
                val pkg = obj.optString("pkg").takeIf { it.matches(pkgRegex) && !it.contains("..") } ?: continue
                val installed = runCatching { core.isInstalled(pkg, userId) }.getOrDefault(false)
                if (!installed) {
                    skipped++
                    continue
                }
                runCatching { core.stopPackage(pkg, userId) }

                restoreDataDirSafely(File(stage, "data/$pkg/internal"), BEnvironment.getDataDir(pkg, userId), protectedInternalRoots)
                restoreDataDirSafely(File(stage, "data/$pkg/de"), BEnvironment.getDeDataDir(pkg, userId), skipDirNames)

                // Restore per-app metadata & engine configs
                store.restoreAppMeta(
                    userId = userId,
                    pkg = pkg,
                    customLabel = obj.optString("customLabel", "").takeIf { it.isNotBlank() },
                    locked = obj.optBoolean("locked", false),
                    hidden = obj.optBoolean("hidden", false),
                    ringColor = if (obj.has("ringColor")) obj.optInt("ringColor") else null,
                    badge = SpaceStore.trimBadge(obj.optString("badge", "")),
                    fakeLocation = if (obj.has("lat") && obj.has("lng")) obj.optDouble("lat") to obj.optDouble("lng") else null,
                )
                runCatching { AntiDetectConfig.setEnabled(pkg, userId, obj.optBoolean("antiDetect", false)) }
                runCatching { DeviceProfile.set(pkg, userId, obj.optString("deviceProfile", "off")) }
                runCatching { SpaceUiConfig.setMuted(pkg, userId, obj.optBoolean("muted", false)) }

                val iconSrc = File(stage, "icons/$pkg.png")
                if (iconSrc.isFile && iconSrc.length() <= 2L * 1024L * 1024L) {
                    val safeBmp = SpaceStore.decodeBoundedBitmap(maxPx = 192) { iconSrc.inputStream() }
                    if (safeBmp != null) {
                        try {
                            val iconDst = store.customIconFile(userId, pkg)
                            iconDst.parentFile?.mkdirs()
                            iconDst.outputStream().use { safeBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 95, it) }
                        } finally {
                            safeBmp.recycle()
                        }
                    }
                }
                restored++
            }

            // Apply space-level settings only when at least one app was restored.
            val singleApp = manifest.optBoolean("singleApp", false)
            if (!singleApp && restored > 0) {
                val spaceName = manifest.optString("spaceName", "")
                if (spaceName.isNotBlank()) store.renameSpace(userId, spaceName)
                if (manifest.has("spaceColor")) store.recolorSpace(userId, manifest.optInt("spaceColor", userId))
                if (manifest.has("spaceMuted")) {
                    store.setSpaceMuted(userId, manifest.optBoolean("spaceMuted", false))
                }
            }
            store.refresh()
            return ImportResult(restored = restored, skipped = skipped)
        } finally {
            stage.deleteRecursively()
        }
    }

    fun defaultFileName(label: String): String {
        val clean = label.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_').ifBlank { "space" }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date())
        return "miparallel-$clean-$stamp.zip"
    }
}
