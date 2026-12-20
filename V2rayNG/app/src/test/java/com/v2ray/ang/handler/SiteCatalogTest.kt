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

    @Test fun sitePlanPresentationComesFromPublicApi() {
        val catalog = SitePublicApi.products(
            """[{"id":7,"name":"Category","badge":"Popular","is_active":1}]""",
            """[{"id":9,"name":"P","description":"Short details","is_active":1,"category_id":7,"price":90,"original_price":120,"discount_title":"Weekend","volume_gb":"10","duration_days":30,"users_count":2,"in_stock":1}]""",
        )
        assertEquals("Popular", catalog.categoryBadges[7])
        assertEquals("Short details", catalog.plans.single().description)
        assertEquals(120L, catalog.plans.single().originalPrice)
        assertEquals("Weekend", catalog.plans.single().discountTitle)
    }

    @Test fun homeShortcutsAreActiveAndInternalLinksStayLocal() {
        val catalog = SitePublicApi.home("""{
            "quick_sections":[{"id":"quick","title":"Quick","columns":4,"is_active":1,"items":[
              {"id":"plans","title":"Plans","action":"link","href":"/plans","is_active":1},
              {"id":"evil","title":"Bad","action":"link","href":"//evil.example/path","is_active":1},
              {"id":"hidden","title":"Hidden","action":"link","href":"/hidden","is_active":0}
            ]}],
            "blog":[{"title":"Guide","link":"/plans","is_active":1},{"title":"Bad","link":"https://evil.example","is_active":1}],
            "top_users_month":[{"title":"not parsed"}]
        }""")
        assertEquals(listOf("plans", "evil"), catalog.quickSections.single().items.map { it.id })
        assertEquals("", catalog.quickSections.single().items.last().href)
        assertTrue(catalog.articles.any { it.title == "Guide" })
        assertFalse(catalog.articles.any { it.link.startsWith("https:") })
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

    @Test fun channelPreservesSupportedMediaAndDropsUntrustedMetadata() {
        val posts = SitePublicApi.parseChannel("""{"posts":[
            {"id":7,"kind":"video","body":"Clip","media_type":"video","media_name":"clip.mov",
             "media_url":"/uploads/channel/clip.mov","media_poster":"/uploads/channel/poster.jpg",
             "media_thumb":"data:image/jpeg;base64,QUJD","more_url":"https://mbarani.ir/market",
             "reactions":[{"emoji":"❤","count":2},{"emoji":"x","count":-1}]},
            {"id":8,"kind":"photo","body":"No external media","media_type":"image","media_url":"https://evil.example/x.jpg",
             "media_poster":"//evil.example/p.jpg","media_thumb":"data:text/html;base64,PHNjcmlwdD4=",
             "more_url":"https://mbarani.ir.evil.invalid/market"}
        ]}""")
        assertEquals(2, posts.size)
        assertEquals("https://mbarani.ir/uploads/channel/clip.mov", posts[0].mediaUrl)
        assertEquals("https://mbarani.ir/uploads/channel/poster.jpg", posts[0].poster)
        assertEquals("data:image/jpeg;base64,QUJD", posts[0].thumbnail)
        assertEquals("https://mbarani.ir/market", posts[0].moreUrl)
        assertEquals(listOf(SitePublicApi.ChannelReaction("❤", 2)), posts[0].reactions)
        assertNull(posts[1].mediaUrl)
        assertNull(posts[1].poster)
        assertNull(posts[1].thumbnail)
        assertNull(posts[1].moreUrl)
    }

    @Test fun publicHomeStoriesAndTemporaryNoticeAreBoundedToSiteMediaPaths() {
        val catalog = SitePublicApi.home("""{
            "stories":[
              {"id":"one","title":"How to connect","type":"video","video_url":"/uploads/stories/s_ab12.mov","cover_url":"/uploads/stories/cover.jpg","is_active":1},
              {"id":"bad","title":"Outside","type":"video","video_url":"https://evil.invalid/x.mp4","cover_url":"//evil.invalid/a.jpg","is_active":1},
              {"id":"off","title":"Hidden","video_url":"/uploads/stories/s_off.mp4","is_active":0}
            ],
            "temp_notices":{"title":"Maintenance","body":"Short notice","is_active":1}
        }""")
        assertEquals(2, catalog.stories.size)
        assertEquals("https://mbarani.ir/uploads/stories/s_ab12.mov", catalog.stories.first().mediaUrl)
        assertEquals("https://mbarani.ir/uploads/stories/cover.jpg", catalog.stories.first().coverUrl)
        assertNull(catalog.stories.last().mediaUrl)
        assertNull(catalog.stories.last().coverUrl)
        assertEquals(listOf(SiteText("Maintenance", "Short notice")), catalog.homeNotices)
    }

    @Test fun publicLeaderboardsKeepOnlyRankAndDisplayName() {
        val catalog = SitePublicApi.home("""{
            "top_users_month":[
              {"rank":1,"name":"Public Name","user_id":1234,"mobile_masked":"0912***","avatar_url":"https://x.invalid/a","orders_count":8,"amount_total":9000},
              {"rank":1,"name":"Duplicate rank","user_id":999},
              {"rank":101,"name":"Out of range"},
              {"rank":2,"name":"Second"},
              {"rank":3,"name":"Bad\\u202eName"},
              {"rank":1e99,"name":"Huge rank"}
            ],
            "top_users_year":[{"rank":"3","name":"Invalid rank type"}],
            "top_users_popular":[{"rank":1,"name":"Popular"}]
        }""")
        assertEquals(listOf("month", "popular"), catalog.leaderboards.map { it.id })
        assertEquals(listOf(PublicLeader(1, "Public Name"), PublicLeader(2, "Second"), PublicLeader(3, "BadName")),
            catalog.leaderboards.first().entries)
        assertEquals(listOf(PublicLeader(1, "Popular")), catalog.leaderboards.last().entries)
    }

    @Test fun publicWebsiteContract() {
        if (System.getenv("BARANI_PUBLIC_SMOKE") != "1") return
        val data = runBlocking(Dispatchers.IO) { SitePublicApi.fetch() }
        println("Public counts ${data.categories.size} ${data.plans.size} ${data.notices.size} ${data.help.size} ${data.banners.count { it.bytes != null }}")
        assertTrue(data.plans.isNotEmpty() && data.help.isNotEmpty() && data.banners.isNotEmpty())
        assertTrue(data.quickSections.isNotEmpty())
        assertFalse(data.incomplete)
    }
}
