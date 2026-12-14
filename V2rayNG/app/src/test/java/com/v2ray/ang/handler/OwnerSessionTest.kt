package com.v2ray.ang.handler

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class OwnerSessionTest {
    private class Reads : WebsiteReads {
        var user = 7L
        var accesses = 0
        override suspend fun me() = AccountSummary(user, "")
        override suspend fun orders() = listOf(OwnedOrder(42, "", null))
        override suspend fun usage(orderId: Long): Entitlement {
            accesses++
            return Entitlement(orderId, 10, null)
        }
        override suspend fun tickets() = emptyList<OwnedTicket>()
    }

    @Test fun onlyEnrolledSession() {
        val api = Reads()
        val session = OwnerSession(7, api)
        api.user = 8
        assertThrows(IllegalStateException::class.java) { runBlocking { session.tickets() } }
        api.user = 7
        assertThrows(IllegalStateException::class.java) { runBlocking { session.orders() } }
    }

    @Test fun usageRequiresOwnedOrder() {
        val api = Reads()
        val session = OwnerSession(7, api)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { session.usage(1) } }
        assertEquals(0, api.accesses)
        assertEquals(10L, runBlocking { session.usage(42).remainingBytes })
        session.invalidate()
        assertThrows(IllegalStateException::class.java) { runBlocking { session.usage(42) } }
    }
}
