package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SessionPolicyTest {
    @Test fun smartIsStrictlyScoped() {
        assertFalse(SessionInfo.member("", ""))
        assertFalse(SessionInfo.member("paid", "free"))
        assertTrue(SessionInfo.member(AppConfig.DEFAULT_SUBSCRIPTION_ID, ""))
        assertTrue(SessionInfo.member("paid", "paid"))
        val results = mapOf("a" to 24L, "b" to 90L, "c" to -1L, "other" to 1L)
        val members = listOf("a","b","c","missing")
        assertEquals("b", SessionInfo.best(members, setOf("b","other"), results))
        assertEquals("a", SessionInfo.best(members, setOf("c"), results))
        assertEquals("a", SessionInfo.best(members, setOf("b"), results, setOf("b")))
        assertNull(SessionInfo.best(members, emptySet(), results, setOf("a","b")))
    }

    private fun measure(vararg values: Long): SessionInfo {
        val window = QualityWindow()
        return values.fold(SessionInfo(started = 100), window::record)
    }

    @Test fun stableLatencyBoundaries() {
        mapOf(0L to LinkQuality.EXCELLENT, 149L to LinkQuality.EXCELLENT,
            150L to LinkQuality.GOOD, 182L to LinkQuality.GOOD, 300L to LinkQuality.GOOD,
            301L to LinkQuality.FAIR, 600L to LinkQuality.FAIR,
            601L to LinkQuality.WEAK, 1000L to LinkQuality.WEAK,
            1001L to LinkQuality.VERY_WEAK, 1134L to LinkQuality.VERY_WEAK
        ).forEach { (ms, expected) ->
            val result = measure(ms, ms, ms)
            assertEquals(expected, result.quality)
            assertEquals(ms, result.latency)
            assertEquals(result, SessionInfo.parse(result.serialize()))
        }
    }

    @Test fun medianFiltersColdHandshakeAndOneSpike() {
        assertEquals(LinkQuality.WAIT, measure(1500, 182).quality)
        val result = measure(1500, 182, 180)
        assertEquals(182L, result.latency)
        assertEquals(LinkQuality.GOOD, result.quality)
        assertEquals(182L, measure(1500, 182, 180, 2000).latency)
        assertEquals(LinkQuality.FAIR, measure(40, 200, 380).quality)
        assertEquals(LinkQuality.VERY_WEAK, measure(182, 181, 182, 1134, 1150).quality)
    }

    @Test fun failuresAndRecoveryRequireConfirmation() {
        assertEquals(LinkQuality.WAIT, measure(-1).quality)
        assertEquals(LinkQuality.GOOD, measure(181, 182, 184, -1).quality)
        val lost = measure(181, 182, 184, -1, -1)
        assertEquals(LinkQuality.LOST, lost.quality)
        assertEquals(-1L, lost.latency)
        assertEquals(LinkQuality.WAIT, measure(181,182,184,-1,-1,110).quality)
        assertEquals(LinkQuality.EXCELLENT, measure(181,182,184,-1,-1,110,111,112).quality)
    }

    @Test fun switchKeepsTimerAndClearsOldLatency() {
        val window = QualityWindow()
        val active = listOf(1120L, 1134L, 1180L).fold(SessionInfo(5, deadline = 10000, smart = true), window::record)
        window.reset()
        val next = window.record(active.switched(), 182)
        assertEquals(LinkQuality.WAIT, next.quality)
        assertEquals(10000L, next.deadline)
        assertEquals(1, next.switches)
        assertTrue(next.smart)
    }

    @Test fun timerIsMeasuredFromRequestAndSurvivesSwitch() {
        val start = SessionInfo(started = 5000, smart = true)
        val timed = start.limit(1,10000)!!.copy(switches = 1)
        assertFalse(timed.due(69999))
        assertTrue(timed.due(70000))
        assertEquals(timed, SessionInfo.parse(timed.serialize()))
        assertFalse(timed.limit(0,60000)!!.due(80000))
        assertNull(start.limit(-1,0))
        assertNull(start.limit(1441,0))
        assertEquals(SessionInfo(), SessionInfo.parse("corrupt"))
    }

    @Test fun durationDoesNotWrapAtMidnight() {
        assertEquals("00:00:00", SessionInfo.time(-1))
        assertEquals("25:01:02", SessionInfo.time(90062000))
    }
}
