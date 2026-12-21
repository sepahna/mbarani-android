package com.v2ray.ang.ui.main

import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.handler.SpeedtestManager.resolveProxyEndpoint
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class HomeEndpointTest {
    private val request = UrlContentRequest("https://api.ip.sb/geoip", httpPort = 10809,
        proxyUsername = "test", proxyPassword = "sample")
    private val v6 = """{"ip":"2001:db8::1","country_code":"DE"}"""

    @Test fun preferV4AndPreserveProxy() {
        val result = resolveProxyEndpoint(request, true) {
            assertEquals(request, it.copy(url = request.url, timeout = request.timeout))
            when (it.url) {
                "https://api-ipv4.ip.sb/ip" -> "192.0.2.1\n"
                "https://api.ip.sb/geoip/192.0.2.1" -> """{"ip":"192.0.2.1","country_code":"DE"}"""
                else -> error("Unexpected URL")
            }
        }
        assertEquals("192.0.2.1", result?.ipAddress)
        assertEquals("DE", result?.country)
        assertEquals("IPv4", ipVersionLabel(result?.ipAddress))
    }

    @Test fun fallbackUsesSameProxy() {
        for (invalid in listOf(null, "unavailable", "999.1.1.1", "2001:db8::1")) {
            val result = resolveProxyEndpoint(request, true) {
                assertEquals(request.httpPort, it.httpPort)
                if (it == request) v6 else invalid
            }
            assertEquals("2001:db8::1", result?.ipAddress)
            assertEquals("IPv6", ipVersionLabel(result?.ipAddress))
        }
    }

    @Test fun missingProxyNeverConnectsDirectly() {
        assertNull(resolveProxyEndpoint(request.copy(httpPort = 0), true) { error("Direct request") })
    }

    @Test fun customProviderAndPingStayUnchanged() {
        for (req in listOf(request, request.copy(url = "https://example.test/geo"))) {
            resolveProxyEndpoint(req, req != request) {
                assertEquals(req, it)
                v6
            }
        }
    }

    @Test fun failedGeolocationKeepsV4() {
        val result = resolveProxyEndpoint(request, true) {
            if (it.url?.endsWith("/ip") == true) "192.0.2.1" else null
        }
        assertEquals("192.0.2.1", result?.ipAddress)
        assertNull(result?.country)
    }

    @Test fun switchingClearsPreviousAddressAndCountry() {
        val pending = HomeLineState(throughVpn = true, ipAddress = "192.0.2.1", countryCode = "DE").awaitingEndpoint()
        assertTrue(pending.checking)
        assertNull(pending.ipAddress)
        assertNull(ipVersionLabel(pending.ipAddress))
        assertNull(pending.countryCode)
    }
}
