package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class HomeBannerTest {

    @Test
    fun activeBannerKeepsHttpsImageAndLink() {
        val banner = parseHomeBanner(
            """{"image":"https://mbarani.ir/uploads/app-banner/banner.jpg","link":"https://mbarani.ir/"}"""
        )
        assertEquals("https://mbarani.ir/uploads/app-banner/banner.jpg", banner?.imageUrl)
        assertEquals("https://mbarani.ir/", banner?.linkUrl)
    }

    @Test
    fun emptyImageIsNotASlide() {
        assertNull(parseHomeBanner("""{"image":"","link":"https://mbarani.ir/"}"""))
        assertNull(parseHomeBanner(""))
    }
}
