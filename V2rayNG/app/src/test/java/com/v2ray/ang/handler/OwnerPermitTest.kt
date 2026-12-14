package com.v2ray.ang.handler

import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class OwnerPermitTest {
    private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private fun encode(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private val modulus = encode((keys.public as RSAPublicKey).modulus.toByteArray().takeLast(256).toByteArray())
    private fun digest(s: String) = encode(MessageDigest.getInstance("SHA-256").digest("fixture|$s".toByteArray()))
    private fun file(): ByteArray {
        val body = "A5|2000|fixture|${digest("mobile|fixture")}|${digest("id|7")}"
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(keys.private)
        signer.update(body.toByteArray())
        return "$body|${encode(signer.sign())}".toByteArray()
    }

    @Test fun signatureAndExpiry() {
        val bytes = file()
        val p = OwnerPermit.parse(bytes, modulus, 1000)
        assertTrue(p.phone("fixture") && p.subject(7))
        assertFalse(p.phone("unknown") || p.subject(8))
        assertThrows(IllegalArgumentException::class.java) { OwnerPermit.parse(bytes, modulus, 2000) }
        bytes[4] = '9'.code.toByte()
        assertThrows(IllegalArgumentException::class.java) { OwnerPermit.parse(bytes, modulus, 1000) }
    }

    @Test fun subjectAndDeadline() {
        val p = OwnerPermit.parse(file(), modulus, 1000)
        fun claims(id: Long, role: String, expires: Long): Pair<Long, Long> {
            val value = """{"sub":"$id","role":"$role","exp":$expires}"""
            val part = Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray())
            return AccountMapping.claims("x.$part.x", p, 1000)
        }
        assertEquals(1600L, claims(7,"user",3000).second)
        assertEquals(1100L, claims(7,"user",1100).second)
        assertThrows(AccountDenied::class.java) { claims(8,"user",1100) }
        assertThrows(AccountDenied::class.java) { claims(7,"admin",1100) }
        assertThrows(SessionEnded::class.java) { claims(7,"user",1000) }
    }

    @Test fun isolatePrivateRows() {
        val unread = JsonParser.parseString("""{"count":1,"peek":{"body":"preview"}}""").asJsonObject
        assertEquals("preview", AccountMapping.unread(unread).latest)
        unread.addProperty("count", 0)
        assertEquals("", AccountMapping.unread(unread).latest)
        val rows = JsonParser.parseString("""[{"id":11,"user_id":7,"amount":25,"subject":"ticket","status":"approved","config_disabled":0,"provision_client":"issued"}]""")
        assertTrue(AccountMapping.orders(rows,7).single().issued)
        assertEquals(11L, AccountMapping.tickets(rows,7).single().id)
        assertThrows(AccountDenied::class.java) { AccountMapping.orders(rows,8) }
        assertThrows(AccountDenied::class.java) { AccountMapping.tickets(rows,8) }
    }

    @Test fun rejectMismatchedOrEstimatedUsage() {
        val row = JsonParser.parseString("""{"order_id":11,"live":false,"used_bytes":0,"remaining_bytes":0}""").asJsonObject
        assertThrows(AccountDenied::class.java) { AccountMapping.usage(row,12) }
        assertNull(AccountMapping.usage(row,11).used)
        row.addProperty("live", true)
        row.addProperty("used_bytes", 2048)
        row.addProperty("limit_bytes", 4096)
        row.addProperty("remaining_bytes", 2048)
        assertEquals(2048L, AccountMapping.usage(row,11).remaining)
    }
}
