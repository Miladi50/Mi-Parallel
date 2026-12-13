package com.milad.micloner.core

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * v1.5.0 #77 "Official build ✓": compares the certificate this copy of Mi Parallel is signed with against the pinned
 * release certificate (the same SHA-256 published with every GitHub release). Pattern: Canta / Obtainium /
 * TwinnDroid "verified" badges — reimplemented with PackageManager signing info.
 */
object OfficialBuild {
    const val RELEASE_CERT_SHA256 = "e35f9c3f7d99f620ac1881335346dd2198be14e85a34829ca4f1c0c541c37876"

    enum class State { OFFICIAL, OTHER, UNKNOWN }
    data class Result(val state: State, val sha256: String?)

    fun check(c: Context): Result = runCatching {
        val certs = if (Build.VERSION.SDK_INT >= 28) {
            val si = c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
                ?: return Result(State.UNKNOWN, null)
            if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_SIGNATURES).signatures
        }
        val hashes = certs.orEmpty().map { sig -> MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) } }
        val current = hashes.lastOrNull()
        Result(if (hashes.any { it == RELEASE_CERT_SHA256 }) State.OFFICIAL else State.OTHER, current)
    }.getOrElse { Result(State.UNKNOWN, null) }

    /** "12:D3:50:…" for display. */
    fun pretty(sha: String): String = sha.uppercase().chunked(2).joinToString(":")
}
