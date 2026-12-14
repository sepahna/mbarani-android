package com.v2ray.ang.handler

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SiteCatalogTest {
    private val group = """[{"id":7,"name":"A","is_active":1}]"""
    private val plan = """{"id":9,"name":"P","is_active":1,"category_id":7,"price":12345678901,"volume_gb":"0.25","duration_days":5,"users_count":1,"in_stock":0}"""

    @Test fun exactPublicValues() {
        val p = SitePublicApi.products(group, "[$plan]").plans.single()
        assertEquals(12345678901L, p.price)
        assertEquals("0.25", p.volume)
        assertFalse(p.available)
        assertTrue(SitePublicApi.products(group, "[]").plans.isEmpty())
    }

    @Test fun rejectInvalidCatalog() {
        val hidden = plan.replace(":7", ":8")
        assertTrue(SitePublicApi.products(group, "[$hidden]").plans.isEmpty())
        for (invalid in listOf("$plan,$plan", plan.replace("12345678901", "-1"))) {
            assertThrows(IllegalArgumentException::class.java) { SitePublicApi.products(group, "[$invalid]") }
        }
    }

    @Test fun publicOnly() {
        assertTrue(SitePublicApi.notices("""[{"is_active":1,"audience":"members"},{"is_active":0,"audience":"all"}]""").isEmpty())
        assertEquals(SiteCatalog(), SitePublicApi.home("""{"top_users_month":[{"title":"excluded"}]}"""))
        for (url in listOf("https://mbarani.ir.invalid/uploads/hero/a.png", "/uploads/hero/../a.png",
            "http://mbarani.ir/uploads/hero/a.png", "/uploads/hero/a.png?x=1")) {
            assertNull(SitePublicApi.imagePath(url))
        }
    }

    @Test fun publicWebsiteContract() {
        if (System.getenv("BARANI_PUBLIC_SMOKE") != "1") return
        val data = runBlocking(Dispatchers.IO) { SitePublicApi.fetch() }
        println("Public counts ${data.categories.size} ${data.plans.size} ${data.notices.size} ${data.help.size} ${data.banners.count { it.bytes != null }}")
        assertTrue(data.plans.isNotEmpty() && data.help.isNotEmpty() && data.banners.isNotEmpty())
        assertFalse(data.incomplete)
    }
}
