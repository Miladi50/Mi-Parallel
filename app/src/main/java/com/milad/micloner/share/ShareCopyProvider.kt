package com.milad.micloner.share

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.util.UUID

/**
 * 1.12: files shared into a space from an app on the phone. The phone app's provider (its FileProvider) is not
 * reachable from inside the space, and when the same app is also in the space its authority even points at the
 * space's own copy of the app. So "Share to an app in Mi Parallel" copies each shared file into Mi Parallel's cache
 * and hands the app in the space content://<host>.sharecopy/<id>/<name>, served read-only from here. Copies older
 * than a day are removed on the next share.
 */
class ShareCopyProvider : ContentProvider() {
    companion object {
        private const val KEEP_MS = 24L * 60 * 60 * 1000
        private val ID = Regex("^[0-9a-f-]{36}$")

        fun authority(ctx: Context) = ctx.packageName + ".sharecopy"
        private fun root(ctx: Context) = File(ctx.cacheDir, "share-in")

        /** Copies [src] into the cache; null when it cannot be read (the caller keeps the original). */
        fun copyIn(ctx: Context, src: Uri, fallbackType: String?): Uri? {
            val cr = ctx.contentResolver
            var name: String? = null
            runCatching {
                cr.query(src, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) name = c.getString(0)
                }
            }
            var safe = (name ?: src.lastPathSegment ?: "shared").replace('/', '_').replace('\\', '_').replace('\u0000', '_').trim().take(120)
            if (safe.isEmpty()) safe = "shared"
            if (safe.startsWith(".")) safe = "_$safe"
            val dir = File(root(ctx), UUID.randomUUID().toString())
            if (!dir.mkdirs()) return null
            val f = File(dir, safe)
            val ok = runCatching {
                (cr.openInputStream(src) ?: return@runCatching false).use { i -> FileOutputStream(f).use { o -> i.copyTo(o, 64 * 1024) } }
                true
            }.getOrDefault(false)
            if (!ok) { dir.deleteRecursively(); return null }
            val type = runCatching { cr.getType(src) }.getOrNull() ?: fallbackType
            if (type != null && type != "*/*") runCatching { File(dir, ".type").writeText(type) }
            return Uri.Builder().scheme("content").authority(authority(ctx)).appendPath(dir.name).appendPath(safe).build()
        }

        fun prune(ctx: Context) {
            val now = System.currentTimeMillis()
            root(ctx).listFiles()?.forEach { d -> if (now - d.lastModified() > KEEP_MS) d.deleteRecursively() }
        }
    }

    override fun onCreate() = true

    private fun fileOf(uri: Uri): File? {
        val ctx = context ?: return null
        val seg = uri.pathSegments
        if (seg.size != 2 || !ID.matches(seg[0]) || seg[1].startsWith(".")) return null
        val base = root(ctx).canonicalFile
        val f = File(File(base, seg[0]), seg[1]).canonicalFile
        if (!f.path.startsWith(base.path + File.separator) || !f.isFile) return null
        return f
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode.contains('w') || mode.contains('a') || mode.contains('t')) throw FileNotFoundException("read-only: $uri")
        val f = fileOf(uri) ?: throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? {
        val f = fileOf(uri) ?: return null
        runCatching { File(f.parentFile, ".type").takeIf { it.isFile }?.readText()?.trim() }.getOrNull()?.let { if (it.isNotEmpty()) return it }
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val f = fileOf(uri) ?: return null
        val cols = (projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
            .filter { it == OpenableColumns.DISPLAY_NAME || it == OpenableColumns.SIZE }.toTypedArray()
        val c = MatrixCursor(cols, 1)
        c.addRow(cols.map { if (it == OpenableColumns.SIZE) f.length() else f.name }.toTypedArray())
        return c
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
