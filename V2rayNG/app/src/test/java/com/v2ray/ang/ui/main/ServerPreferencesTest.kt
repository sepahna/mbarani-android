package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class ServerPreferencesTest {
    @Test fun independentMarks() {
        val prefs = ServerPreferences().toggle("a", false).toggle("a", true).toggle("a", true)
        assertEquals(setOf("a"), prefs.stars)
        assertEquals(emptySet<String>(), prefs.pins)
        assertEquals(ServerPreferences(), prefs.toggle("a", false))
    }

    @Test fun stablePinsInFilteredList() {
        val prefs = ServerPreferences(pins = setOf("d", "b", "missing"))
        assertEquals(listOf("b", "d", "a", "c"), prefs.ordered(listOf("a", "b", "c", "d")) { it })
    }

    @Test fun reuseRowsAcrossDisplayModes() {
        data class Row(val guid: String)
        val rows = List(80) { Row(it.toString()) }
        for (mode in ListDensity.entries) {
            val prefs = ServerPreferences(density = mode, stars = setOf("30"))
            assertSame(rows, prefs.ordered(rows) { it.guid })
            val pinned = prefs.toggle("79", true).ordered(rows) { it.guid }
            assertSame(rows.last(), pinned.first())
            rows.dropLast(1).forEachIndexed { index, row -> assertSame(row, pinned[index + 1]) }
        }
    }

    @Test fun dailyChanges() {
        assertNull(dailyDifference(9, 0))
        assertEquals(4L, dailyDifference(9, 5))
        assertEquals(-5L, dailyDifference(0, 5))
        assertEquals(0L, dailyDifference(5, 5))
    }
}
