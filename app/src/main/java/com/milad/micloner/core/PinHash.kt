package com.milad.micloner.core

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PIN hashing for Mi Parallel.
 *
 * New hashes use PBKDF2-HMAC-SHA256 (`pbkdf2$<iterations>$<saltHex>$<hashHex>`).
 * Legacy salted SHA-256 hashes (`<saltHex>:<hashHex>`) remain verifiable so existing users
 * are never locked out, and are transparently upgraded on the next successful unlock.
 */
object PinHash {
    private const val PREFIX = "pbkdf2$"
    private const val ITERATIONS = 30_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }

    private fun fromHex(s: String): ByteArray? {
        if (s.isEmpty() || s.length % 2 != 0) return null
        val out = ByteArray(s.length / 2)
        for (i in out.indices) {
            val hi = s[i * 2].digitToIntOrNull(16) ?: return null
            val lo = s[i * 2 + 1].digitToIntOrNull(16) ?: return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun pbkdf2(pin: String, salt: ByteArray, iterations: Int, keyBytes: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, keyBytes * 8)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun sha(salt: String, pin: String) =
        hex(MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray(Charsets.UTF_8)))

    fun make(pin: String): String {
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val hash = pbkdf2(pin, salt, ITERATIONS, KEY_BITS / 8)
        return "$PREFIX$ITERATIONS$${hex(salt)}$${hex(hash)}"
    }

    fun needsUpgrade(stored: String?): Boolean = !stored.isNullOrEmpty() && !stored.startsWith(PREFIX)

    fun verify(pin: String, stored: String?): Boolean {
        if (stored.isNullOrEmpty()) return false
        if (stored.startsWith(PREFIX)) {
            val parts = stored.split('$')
            if (parts.size != 4) return false
            val iterations = parts[1].toIntOrNull() ?: return false
            if (iterations !in 1_000..1_000_000) return false
            val salt = fromHex(parts[2]) ?: return false
            val expected = fromHex(parts[3]) ?: return false
            if (expected.isEmpty()) return false
            val actual = runCatching { pbkdf2(pin, salt, iterations, expected.size) }.getOrNull() ?: return false
            return MessageDigest.isEqual(actual, expected)
        }
        // Legacy format: "<saltHex>:<sha256Hex>"
        val i = stored.indexOf(':')
        if (i <= 0) return false
        return MessageDigest.isEqual(
            sha(stored.substring(0, i), pin).toByteArray(Charsets.UTF_8),
            stored.substring(i + 1).toByteArray(Charsets.UTF_8),
        )
    }
}

/** Short, non-permanent cooldown after repeated wrong PIN entries (persisted across process restarts). */
object PinBackoff {
    private const val PREFS = "mp_pin_backoff"
    private const val KEY_FAILS = "fails"
    private const val KEY_UNTIL = "until"
    private const val MAX_COOLDOWN_SEC = 60

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun remainingSeconds(context: Context): Int {
        val p = prefs(context)
        val until = p.getLong(KEY_UNTIL, 0L)
        if (until <= 0L) return 0
        val diff = until - System.currentTimeMillis()
        if (diff <= 0L || diff > MAX_COOLDOWN_SEC * 1000L + 2_000L) {
            p.edit().remove(KEY_UNTIL).apply()
            return 0
        }
        return ((diff + 999L) / 1000L).toInt()
    }

    fun recordFailure(context: Context): Int {
        val p = prefs(context)
        val fails = p.getInt(KEY_FAILS, 0) + 1
        val cooldownSec = when {
            fails < 5 -> 0
            fails == 5 -> 5
            fails == 6 -> 15
            fails == 7 -> 30
            else -> MAX_COOLDOWN_SEC
        }
        val edit = p.edit().putInt(KEY_FAILS, fails)
        if (cooldownSec > 0) edit.putLong(KEY_UNTIL, System.currentTimeMillis() + cooldownSec * 1000L)
        edit.apply()
        return cooldownSec
    }

    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
