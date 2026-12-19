package com.v2ray.ang.handler

import android.content.ContentResolver
import android.os.SystemClock
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Base64

class SiteLoginAlpha6FixtureTest {
    @Test
    fun purchaseCouponApprovalAndDeliveryUseSyntheticAlpha6Contract() {
        assumeTrue(System.getenv("BARANI_ALPHA6_FIXTURE") == "1")
        val clock = mockStatic(SystemClock::class.java)
        clock.`when`<Long> { SystemClock.elapsedRealtime() }.thenReturn(1_000L)
        try {
            val vault = object : RefreshVault {
                var value: String? = null
                override fun read() = value
                override fun write(value: String?) { this.value = value }
            }
            val api = SiteLogin(vault, mock(ContentResolver::class.java),
                "http://127.0.0.1:18332/".toHttpUrl())
            val features = api.features()
            assertTrue(features.checkout && features.commerce)
            api.submit("login", "09120000001", "synthetic-only-1".toCharArray(), "", "", "")
            val page = api.read()
            assertEquals("Alpha Tester One", page.name)
            assertEquals("09120000001", page.mobile)
            assertEquals(450_000L, api.quote(1, "TEST10").amount)
            val orderId = api.checkout(CheckoutRequest("purchase-alpha8-android-001", 1, false,
                "TEST10", "synthetic transfer", null))
            assertTrue(orderId > 0)
            val rows = api.refreshOrders()
            assertEquals("approved", rows.single { it.id == orderId }.status)
            val delivery = api.delivery(orderId)
            assertTrue(delivery.startsWith("http://127.0.0.1:18332/sub/"))
            val payload = OkHttpClient().newCall(Request.Builder().url(delivery).build()).execute().use {
                Base64.getDecoder().decode(it.body.string()).decodeToString()
            }
            assertTrue(payload.startsWith("vless://fixture-"))
            assertEquals(orderId, api.renew(orderId,
                RenewalRequest("renew-alpha8-android-001", true, "", null)))
            val renewed = api.refreshOrders()
            assertEquals(1, renewed.size)
            assertEquals(orderId, renewed.single().id)
            api.logout()
            assertEquals(null, vault.read())
        } finally {
            clock.close()
        }
    }
}
