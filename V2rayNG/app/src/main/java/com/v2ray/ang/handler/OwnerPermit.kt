package com.v2ray.ang.handler

import java.math.BigInteger
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import okio.ByteString.Companion.decodeBase64

/** Detached owner enrollment. The signature covers the mobile and subject digests. */
internal class OwnerPermit private constructor(
    private val salt: String, private val phoneHash: String, private val subjectHash: String,
    val expires: Long
) {
    private fun matches(input: String, expected: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256").digest("$salt|$input".toByteArray())
        return MessageDigest.isEqual(digest, expected.decodeBase64()?.toByteArray() ?: return false)
    }

    fun phone(value: String) = matches("mobile|$value", phoneHash)
    fun subject(id: Long) = id > 0 && matches("id|$id", subjectHash)

    companion object {
        fun parse(bytes: ByteArray, modulus: String, now: Long): OwnerPermit {
            require(bytes.size in 360..1024)
            val fields = bytes.decodeToString().trim().split('|')
            require(fields.size == 6 && fields[0] == "A5")
            val key = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(
                BigInteger(1, requireNotNull(modulus.decodeBase64()).toByteArray()), BigInteger.valueOf(65537)))
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(key)
            verifier.update(fields.take(5).joinToString("|").toByteArray())
            require(verifier.verify(requireNotNull(fields.last().decodeBase64()).toByteArray()))
            val expires = fields[1].toLong()
            require(expires > now && expires - now <= 7 * 86400L)
            return OwnerPermit(fields[2], fields[3], fields[4], expires)
        }

        fun normalize(input: String): String {
            val digits = input.trim().removePrefix("+").map {
                it.digitToInt().digitToChar()
            }.joinToString("")
            val phone = when {
                digits.startsWith("98") && digits.length == 12 -> "0" + digits.drop(2)
                digits.length == 10 -> "0$digits"
                else -> digits
            }
            require(Regex("09[0-9]{9}").matches(phone))
            return phone
        }
    }
}
