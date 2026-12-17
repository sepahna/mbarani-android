package com.v2ray.ang.handler

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class OrderParityTest {
    private fun order(volume: String) = AccountMapping.orders(JsonParser.parseString(
        """[{"id":2,"user_id":1,"amount":10,"config_disabled":0,"status":"pending","volume_gb":$volume}]"""
    ),1).single()

    @Test fun purchasedVolume() { assertEquals(30.5, order("30.5").volumeGb!!, 0.0) }
    @Test fun unlimitedIsExplicit() {
        assertEquals(0.0, order("0").volumeGb!!, 0.0)
        assertNull(order("null").volumeGb)
        assertNull(order("-1").volumeGb)
    }
    @Test fun pendingUntilIssued() {
        val pending = order("0")
        val approved = pending.copy(status="approved")
        assertTrue(pending.waitingForService)
        assertTrue(approved.waitingForService)
        assertFalse(approved.copy(issued=true).waitingForService)
        assertFalse(approved.copy(disabled=true).waitingForService)
        assertFalse(pending.copy(status="rejected").waitingForService)
    }
}
