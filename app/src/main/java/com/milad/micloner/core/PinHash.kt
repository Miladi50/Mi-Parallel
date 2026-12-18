package com.milad.micloner.core

import java.security.MessageDigest
import java.security.SecureRandom

/** Salted SHA-256 of the PIN that opens Mi Parallel ("salt:hash"). */
object PinHash {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun sha(salt: String, pin: String) = hex(MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()))
    fun make(pin: String): String {
        val salt = hex(ByteArray(16).also { SecureRandom().nextBytes(it) })
        return "$salt:${sha(salt, pin)}"
    }
    fun verify(pin: String, stored: String?): Boolean {
        if (stored == null) return false
        val i = stored.indexOf(':'); if (i <= 0) return false
        return MessageDigest.isEqual(sha(stored.substring(0, i), pin).toByteArray(), stored.substring(i + 1).toByteArray())
    }
}
