package com.milad.micloner.space

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/**
 * Unpacks `.apk` or split-APK bundles (`.apks`, `.xapk`, `.apkm`) picked from storage
 * into a temporary directory ready for [AddQueue.enqueueApk].
 *
 * For split bundles, the base APK is saved as `base.apk` and compatible splits are saved
 * beside it as `split_*.apk` so `bcore`'s `CopyExecutor`, `ClusterParse`, and
 * `PackageManagerCompat.scanSiblingSplits` handle them natively.
 */
object SplitBundleInstaller {
    private const val MAX_ENTRIES = 250
    private const val MAX_BYTES = 1_500L * 1024L * 1024L // 1.5 GB safety cap

    sealed interface PrepareResult {
        data class Ready(val apk: File, val bundleDir: File? = null) : PrepareResult
        data class Error(val reasonKey: String) : PrepareResult
    }

    private fun displayName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull().orEmpty()

    private fun isSingleApk(file: File): Boolean = runCatching {
        ZipFile(file).use { z -> z.getEntry("AndroidManifest.xml") != null }
    }.getOrDefault(false)

    private fun isZipArchive(file: File): Boolean = runCatching {
        file.inputStream().use { ins ->
            val h = ByteArray(4)
            ins.read(h) == 4 && h[0] == 0x50.toByte() && h[1] == 0x4B.toByte()
        }
    }.getOrDefault(false)

    private fun sanitizeName(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_').ifBlank { "part" }

    private val knownAbiTokens = mapOf(
        "arm64_v8a" to "arm64-v8a",
        "arm64-v8a" to "arm64-v8a",
        "armeabi_v7a" to "armeabi-v7a",
        "armeabi-v7a" to "armeabi-v7a",
        "armeabi" to "armeabi",
        "x86_64" to "x86_64",
        "x86" to "x86",
    )

    private fun abiOfSplit(name: String): String? {
        val lower = name.lowercase()
        return knownAbiTokens.entries.firstOrNull { (token, _) ->
            lower.contains(".$token.") || lower.endsWith(".$token.apk") ||
                lower.contains("_$token.") || lower.endsWith("_$token.apk") ||
                lower.contains("-$token.") || lower.endsWith("-$token.apk")
        }?.value
    }

    /** Copies a picked URI into cache and unpacks it if it is a `.apks` / `.xapk` / `.apkm` bundle. */
    fun prepare(context: Context, uri: Uri): PrepareResult {
        val importRoot = File(context.cacheDir, "space-import").apply { mkdirs() }
        val ext = displayName(context, uri).substringAfterLast('.', "").lowercase()
        val tempFile = File(importRoot, "import_${java.util.UUID.randomUUID()}.${if (ext.isNotBlank()) ext else "apk"}")
        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { ins ->
                var total = 0L
                tempFile.outputStream().use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_BYTES) error("too_large")
                        out.write(buf, 0, n)
                    }
                }
            } ?: error("open_failed")
            true
        }
        if (copied.isFailure) {
            tempFile.delete()
            val msg = copied.exceptionOrNull()?.message
            return PrepareResult.Error(if (msg == "too_large") "too_large" else "bad_zip")
        }

        if (!isZipArchive(tempFile)) {
            tempFile.delete()
            return PrepareResult.Error("bad_zip")
        }

        // Plain single APK: hand straight to AddQueue unchanged.
        if (isSingleApk(tempFile)) {
            return PrepareResult.Ready(tempFile, bundleDir = null)
        }

        // Bundle (.apks / .xapk / .apkm): unpack nested .apk entries safely.
        val bundleDir = File(importRoot, "bundle_${java.util.UUID.randomUUID()}").apply { mkdirs() }
        val rawDir = File(bundleDir, "raw").apply { mkdirs() }
        val extractedApks = ArrayList<File>()
        val usedRawNames = HashSet<String>()
        var manifestJson: JSONObject? = null
        var failedKey: String? = null

        val unpack = runCatching {
            val canonicalRaw = rawDir.canonicalPath + File.separator
            var entries = 0
            var totalBytes = 0L
            ZipInputStream(tempFile.inputStream().buffered()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entries++
                    if (entries > MAX_ENTRIES) {
                        failedKey = "too_large"
                        return@runCatching
                    }
                    if (entry.isDirectory) {
                        zis.closeEntry()
                        continue
                    }
                    val name = entry.name
                    val isApk = name.lowercase().endsWith(".apk")
                    val isManifest = name.equals("manifest.json", ignoreCase = true)
                    if (!isApk && !isManifest) {
                        zis.closeEntry()
                        continue
                    }
                    val baseName = sanitizeName(File(name).name)
                    var uniqueName = baseName
                    if (isApk) {
                        val stem = baseName.replace(Regex("\\.apk$", RegexOption.IGNORE_CASE), "")
                        var idx = 2
                        while (!usedRawNames.add(uniqueName.lowercase())) {
                            uniqueName = "${stem}_$idx.apk"
                            idx++
                        }
                    }
                    val dest = File(rawDir, uniqueName)
                    if (!dest.canonicalPath.startsWith(canonicalRaw)) {
                        failedKey = "bad_zip"
                        return@runCatching
                    }
                    var entryBytes = 0L
                    dest.outputStream().buffered().use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            entryBytes += n
                            totalBytes += n
                            if (totalBytes > MAX_BYTES || (isManifest && entryBytes > 1024L * 1024L)) {
                                failedKey = "too_large"
                                return@runCatching
                            }
                            out.write(buf, 0, n)
                        }
                    }
                    zis.closeEntry()
                    if (isManifest) {
                        manifestJson = runCatching { JSONObject(dest.readText(Charsets.UTF_8)) }.getOrNull()
                    } else if (isSingleApk(dest)) {
                        extractedApks.add(dest)
                    }
                }
            }
        }
        tempFile.delete()

        if (unpack.isFailure || failedKey != null) {
            bundleDir.deleteRecursively()
            return PrepareResult.Error(failedKey ?: "bad_zip")
        }
        if (extractedApks.isEmpty()) {
            bundleDir.deleteRecursively()
            return PrepareResult.Error("no_base")
        }

        // Single APK wrapped in a zip/xapk: no split staging needed.
        if (extractedApks.size == 1) {
            val only = extractedApks.first()
            val out = File(bundleDir, "base.apk")
            if (!only.renameTo(out)) only.copyTo(out, overwrite = true)
            rawDir.deleteRecursively()
            return PrepareResult.Ready(out, bundleDir = bundleDir)
        }

        // Identify base APK (prefer manifest.json id="base", then exact base.apk, then package-matching non-split).
        val baseHint = manifestJson?.optJSONArray("split_apks")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .firstOrNull { it.optString("id").equals("base", ignoreCase = true) }
                ?.optString("file")?.let { File(it).name }
        }
        val pm = context.packageManager
        val pkgHint = manifestJson?.optString("package_name")?.takeIf { it.isNotBlank() }

        val baseSrc = extractedApks.firstOrNull { baseHint != null && it.name.equals(sanitizeName(baseHint), ignoreCase = true) }
            ?: extractedApks.firstOrNull { it.name.equals("base.apk", ignoreCase = true) }
            ?: extractedApks.firstOrNull { f ->
                pkgHint != null && runCatching { pm.getPackageArchiveInfo(f.absolutePath, 0)?.packageName == pkgHint }.getOrDefault(false)
            }
            ?: extractedApks.firstOrNull { f ->
                val n = f.name.lowercase()
                !n.startsWith("split_") && !n.startsWith("config.") && abiOfSplit(n) == null
            }
            ?: extractedApks.maxByOrNull { it.length() }

        if (baseSrc == null) {
            bundleDir.deleteRecursively()
            return PrepareResult.Error("no_base")
        }

        val finalBase = File(bundleDir, "base.apk")
        if (!baseSrc.renameTo(finalBase)) baseSrc.copyTo(finalBase, overwrite = true)

        // Filter ABI splits to the device's supported ABIs when ABI splits are present and at least one matches.
        val rest = extractedApks.filter { it != baseSrc }
        val supported = Build.SUPPORTED_ABIS.toSet()
        val matchingAbi = rest.filter { f -> abiOfSplit(f.name) in supported }
        val hasAnyAbiSplit = rest.any { abiOfSplit(it.name) != null }
        val chosenSplits = rest.filter { f ->
            val abi = abiOfSplit(f.name)
            abi == null || !hasAnyAbiSplit || matchingAbi.isEmpty() || abi in supported
        }

        val usedNames = HashSet<String>()
        for (s in chosenSplits) {
            val clean = sanitizeName(s.name.replace(Regex("\\.apk$", RegexOption.IGNORE_CASE), ""))
            var splitName = if (clean.startsWith("split_")) "$clean.apk" else "split_$clean.apk"
            var n = 2
            while (!usedNames.add(splitName)) {
                splitName = "split_${clean}_$n.apk"
                n++
            }
            val dst = File(bundleDir, splitName)
            if (!s.renameTo(dst)) s.copyTo(dst, overwrite = true)
        }
        rawDir.deleteRecursively()
        return PrepareResult.Ready(finalBase, bundleDir = bundleDir)
    }

    /** Removes staged bundle directory (or single temp APK) after AddQueue finishes. */
    fun cleanup(apk: File?) {
        if (apk == null) return
        val parent = apk.parentFile
        if (parent != null && parent.name.startsWith("bundle_")) {
            runCatching { parent.deleteRecursively() }
        } else {
            runCatching { apk.delete() }
        }
    }
}
