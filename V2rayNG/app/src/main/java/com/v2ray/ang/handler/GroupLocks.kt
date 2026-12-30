package com.v2ray.ang.handler

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

enum class PinOperation { LOCK, CHANGE, UNLOCK }
enum class PinResult { OK, INVALID, WRONG, WAIT, FAILED }

// A verifier, retry counter and cooldown are committed together for one subscription ID.
internal object GroupLocks {
    fun protects(ids: Set<String>, subscription: String?): Boolean =
        (subscription?.takeIf { it.isNotEmpty() } ?: com.v2ray.ang.AppConfig.DEFAULT_SUBSCRIPTION_ID) in ids

    private const val PAUSE = 60_000L
    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 210_000, 160)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun valid(pin: String) = pin.length in 4..16 && pin.all { it in '0'..'9' }

    fun apply(record: String?, op: PinOperation, old: String, pin: String, repeat: String,
              now: Long, write: (String?) -> Boolean): PinResult {
        if ((record == null) != (op == PinOperation.LOCK)) return PinResult.FAILED
        if (op != PinOperation.UNLOCK && (!valid(pin) || repeat != pin)) return PinResult.INVALID
        if (record != null) {
            val (salt, hash, failures, until) = record.split(':')
            if (until.toLong() > now) return PinResult.WAIT
            if (!valid(old)) return PinResult.INVALID
            val saltBytes = decodeHex(salt)
            if (!MessageDigest.isEqual(derive(old, saltBytes), decodeHex(hash))) {
                val count = failures.toInt() + 1
                val pause = count >= 5
                val next = if (pause) "0:${now + PAUSE}" else "$count:0"
                if (!write("$salt:$hash:$next")) return PinResult.FAILED
                return if (pause) PinResult.WAIT else PinResult.WRONG
            }
        }
        val value = if (op == PinOperation.UNLOCK) null else {
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            "${salt.hex()}:${derive(pin, salt).hex()}:0:0"
        }
        return if (write(value)) PinResult.OK else PinResult.FAILED
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    private fun decodeHex(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
