package com.milad.micloner.core.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.milad.micloner.stub.Json
import java.io.File
import java.net.URI
import java.security.MessageDigest

/**
 * Self-update from GitHub releases of Miladi50/Mi-Parallel (pure logic; HTTP + install in [SelfUpdater]).
 * A downloaded APK is installed only when its signer is Mi Parallel's release certificate.
 */
object SelfUpdate {
    const val REPO = "Miladi50/Mi-Parallel"
    const val API_LATEST = "https://api.github.com/repos/$REPO/releases/latest"
    /** Not rate limited: answers with a redirect to /releases/tag/<tag>. Used when the API is rate limited. */
    const val WEB_LATEST = "https://github.com/$REPO/releases/latest"
    const val RELEASES_PAGE = "https://github.com/$REPO/releases"
    /** Mi Parallel's release certificate. */
    const val RELEASE_CERT_SHA256 = "e35f9c3f7d99f620ac1881335346dd2198be14e85a34829ca4f1c0c541c37876"
    private val ALLOWED_HOSTS = setOf("github.com", "api.github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")

    data class Release(val tag: String, val version: String, val name: String, val notes: String, val htmlUrl: String?,
                       val apkName: String?, val apkUrl: String?, val apkSize: Long, val publishedAt: String?)

    private fun parts(v: String): List<Int>? {
        val t = v.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
        if (t.isEmpty()) return null
        return t.split('.').map { it.toIntOrNull() ?: return null }
    }

    /** true when [remote] (tag like "v1.1.1") is a higher version than [local] ("1.1.0"). Unparseable → false. */
    fun isNewer(remote: String, local: String): Boolean {
        val a = parts(remote) ?: return false
        val b = parts(local) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    fun allowedUrl(url: String): Boolean = runCatching {
        val u = URI(url)
        u.scheme == "https" && u.host != null && (u.host in ALLOWED_HOSTS || u.host.endsWith(".githubusercontent.com"))
    }.getOrDefault(false)

    /** Parses /releases/latest. Drafts and prereleases are ignored (null). */
    fun parseRelease(json: String): Release? = runCatching {
        val o = Json.obj(Json.parse(json))
        if (o["draft"] == true || o["prerelease"] == true) return null
        val tag = Json.str(o, "tag_name") ?: return null
        val assets = (o["assets"] as? List<*>).orEmpty().map { Json.obj(it) }
        val apk = assets.filter { (Json.str(it, "name") ?: "").endsWith(".apk", ignoreCase = true) }
            .sortedByDescending { (Json.str(it, "name") ?: "").contains("MiParallel", ignoreCase = true) }.firstOrNull()
        Release(
            tag = tag, version = tag.removePrefix("v").removePrefix("V"), name = Json.str(o, "name") ?: tag,
            notes = Json.str(o, "body") ?: "", htmlUrl = Json.str(o, "html_url"),
            apkName = apk?.let { Json.str(it, "name") }, apkUrl = apk?.let { Json.str(it, "browser_download_url") }?.takeIf { allowedUrl(it) },
            apkSize = (apk?.get("size") as? Number)?.toLong() ?: 0L, publishedAt = Json.str(o, "published_at"),
        )
    }.getOrNull()

    /** Minimal release built from the web redirect (no notes): the CI always names the asset MiParallel-<tag>.apk. */
    fun fromTag(tag: String): Release = Release(
        tag = tag, version = tag.removePrefix("v"), name = "Mi Parallel $tag", notes = "", htmlUrl = "$RELEASES_PAGE/tag/$tag",
        apkName = "MiParallel-$tag.apk", apkUrl = "https://github.com/$REPO/releases/download/$tag/MiParallel-$tag.apk", apkSize = 0, publishedAt = null,
    )

    /** SHA-256 of the signer certificate of an APK file (null when it has none or several). */
    @Suppress("DEPRECATION")
    fun signerSha256(context: Context, apk: File): String? = runCatching {
        val pm = context.packageManager
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES) ?: return null
            val si = info.signingInfo ?: return null
            if (si.hasMultipleSigners()) return null
            si.signingCertificateHistory?.lastOrNull()?.let { arrayOf(it) } ?: si.apkContentsSigners
        } else {
            pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES)?.signatures
        }
        val one = sigs?.singleOrNull() ?: return null
        MessageDigest.getInstance("SHA-256").digest(one.toByteArray()).joinToString("") { "%02x".format(it) }
    }.getOrNull()

    fun isOfficial(context: Context, apk: File): Boolean = signerSha256(context, apk) == RELEASE_CERT_SHA256
}
