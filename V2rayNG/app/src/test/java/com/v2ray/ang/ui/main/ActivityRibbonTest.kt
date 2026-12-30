package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ActivityRibbonTest {
    @Test fun selectionClampsToData() {
        assertNull(ribbonIndex(.5f, 0))
        assertNull(ribbonIndex(Float.NaN, 5))
        assertEquals(0, ribbonIndex(1f, 1))
        assertEquals(0, ribbonIndex(-.2f, 24))
        assertEquals(3, ribbonIndex(.5f, 7))
        assertEquals(39, ribbonIndex(1.2f, 40))
    }
    @Test fun timestampsStayAlignedAfterInvalidGapsAndOverflow() {
        var line = HomeLineState()
        repeat(50) { line = line.withTraffic(100, 200, 1000, 100, 200, it.toLong()) }
        line = line.withTraffic(100, 200, 9000, 100, 200, 99)
        assertEquals((10L..49L).toList(), line.sampleTimes)
        assertEquals(line.downloadHistory.size, line.sampleTimes.size)
        assertTrue(line.clearedTraffic().sampleTimes.isEmpty())
    }

    @Test fun comparisonHandlesNoBaseline() {
        assertNull(ribbonChange(1L, null))
        assertNull(ribbonChange(1L, 0L))
        assertEquals(-100L, ribbonChange(0L, 5L))
        assertEquals(25L, ribbonChange(5L, 4L))
    }
}
