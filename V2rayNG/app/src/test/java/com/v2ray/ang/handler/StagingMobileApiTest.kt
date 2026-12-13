package com.v2ray.ang.handler

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class StagingMobileApiTest {
    @Test
    fun authenticatedEncryption() {
        val cipher = TokenCipher(javax.crypto.KeyGenerator.getInstance("AES").generateKey())
        val sealed = cipher.seal("fixture")
        assertEquals("fixture", cipher.open(sealed))
        assertFalse(sealed.contentEquals(cipher.seal("fixture")))
        sealed[0] = sealed[0].inc()
        assertThrows(java.security.GeneralSecurityException::class.java) { cipher.open(sealed) }
    }

    @Test
    fun rejectsCleartext() {
        assertThrows(IllegalArgumentException::class.java) {
            StagingMobileApi("http://example.invalid/".toHttpUrl())
        }
    }

    @Test
    fun signedOutHasNoPrivateData() = runBlocking {
        val api = StagingMobileApi("https://example.invalid/".toHttpUrl())
        assertTrue(api.profile().isFailure)
        assertTrue(api.refresh().isFailure)
        assertTrue(api.logout().isSuccess)
    }

    @Test
    fun offlineAndPublicStates() = runBlocking {
        val server = java.net.ServerSocket(0, 3, java.net.InetAddress.getByName("127.0.0.1"))
        kotlin.concurrent.thread(isDaemon = true) {
            for (payload in listOf(
                """{"plans":[],"banners":[],"announcements":[]}""",
                """{"items":[]}""",
                "{}",
                """{"plans":[],"banners":[{"id":"demo","text":"test"}],"announcements":[]}""",
                """{"items":[]}"""
            )) {
                server.accept().use { client ->
                    val reader = client.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrEmpty()) { /* Drain request headers. */ }
                    val headers = "HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: ${payload.length}\r\n\r\n"
                    client.getOutputStream().write((headers + payload).toByteArray())
                }
            }
        }
        val api = StagingMobileApi("http://127.0.0.1:${server.localPort}/".toHttpUrl())
        try {
            assertEquals(BridgeResult.Empty, api.load())
            assertEquals(BridgeResult.Error, api.load())
            assertTrue(api.load() is BridgeResult.Ready)
        } finally {
            server.close()
        }
        assertNotNull((api.load() as BridgeResult.Offline).cache)
    }

    @Test
    fun fixtureRoundTrip() = runBlocking {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getenv("BARANI_LOCAL_API") == "1")
        val vault = object : RefreshVault {
            var stored: String? = null
            override fun read() = stored
            override fun write(value: String?) { stored = value }
        }
        fun client() = StagingMobileApi("http://127.0.0.1:18331/".toHttpUrl(), vault)
        var api = client()
        assertEquals(3, (api.load() as BridgeResult.Ready).cache.snapshot.plans.size)
        assertTrue(api.login(MockIdentity.FIRST, "invalid").isFailure)
        api.login(MockIdentity.FIRST, "fixture-only").getOrThrow()
        val old = vault.read()
        api = client()
        assertTrue(api.restore().getOrThrow())
        assertTrue(old != vault.read())
        api.refresh().getOrThrow()
        assertEquals(12, api.profile().getOrThrow().account.remainingGb)
        api.logout().getOrThrow()
        assertNull(vault.read())
        assertFalse(client().restore().getOrThrow())
        assertTrue(api.profile().isFailure)
        api.login(MockIdentity.SECOND, "fixture-only").getOrThrow()
        val second = api.profile().getOrThrow()
        assertEquals("DEMO-002", second.account.id)
        assertEquals(31, second.account.remainingGb)
        assertEquals("T3", second.tickets.single().id)
        assertTrue(api.logout().isSuccess)
        vault.stored = old
        assertTrue(client().restore().isFailure)
        assertNull(vault.read())
    }

    @Test
    fun offlineLogoutDropsStoredSession() = runBlocking {
        val vault = object : RefreshVault {
            var stored: String? = "synthetic"
            override fun read() = stored
            override fun write(value: String?) { stored = value }
        }
        val port = java.net.ServerSocket(0).use { it.localPort }
        val api = StagingMobileApi("http://127.0.0.1:$port/".toHttpUrl(), vault)
        assertTrue(api.logout().isFailure)
        assertNull(vault.read())
        assertFalse(api.active())
    }
}
