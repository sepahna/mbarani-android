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

    @Test fun qualityRecoversAfterOutage() {
        val initial = SessionInfo(started = 100)
        assertEquals(LinkQuality.WAIT, initial.quality)
        assertEquals(LinkQuality.FAIR, initial.sample(175).quality)
        assertEquals(LinkQuality.WEAK, initial.sample(351).quality)
        assertEquals(LinkQuality.WEAK, initial.sample(300).sample(90).quality)
        val lost = initial.sample(90).sample(-1).sample(-1)
        assertEquals(LinkQuality.LOST, lost.quality)
        assertEquals(LinkQuality.GOOD, lost.sample(130).quality)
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
