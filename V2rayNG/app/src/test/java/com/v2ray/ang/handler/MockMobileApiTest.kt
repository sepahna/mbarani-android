package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class MockMobileApiTest {
    @Test
    fun fixtureIsDeterministicAndSynthetic() {
        val snapshot = MockMobileApi.bootstrap()
        assertEquals(snapshot, MockMobileApi.bootstrap())
        assertTrue(snapshot.account.id.startsWith("DEMO-"))
        assertTrue(snapshot.servers.all { it.id.startsWith("DEMO-") })
        assertTrue(snapshot.plans.all { it.gigabytes > 0 && it.priceToman > 0 })
        assertFalse(snapshot.updateAvailable)
        assertTrue(snapshot.bannerVisible)
    }

    @Test
    fun scenariosAreLocalAndExplicit() {
        assertTrue(mockBridgeResult(MockScenario.POPULATED) is BridgeResult.Ready)
        assertEquals(BridgeResult.Empty, mockBridgeResult(MockScenario.EMPTY))
        assertEquals(BridgeResult.Error, mockBridgeResult(MockScenario.ERROR))
        assertEquals(BridgeResult.Offline(MockMobileApi.bootstrap()), mockBridgeResult(MockScenario.OFFLINE))
    }

    @Test
    fun emptyAndErrorDoNotFetchData() {
        val neverCalled = object : MobileApi {
            override fun bootstrap(): MobileSnapshot = error("Unexpected fetch")
        }
        assertEquals(BridgeResult.Empty, mockBridgeResult(MockScenario.EMPTY, neverCalled))
        assertEquals(BridgeResult.Error, mockBridgeResult(MockScenario.ERROR, neverCalled))
    }
}
