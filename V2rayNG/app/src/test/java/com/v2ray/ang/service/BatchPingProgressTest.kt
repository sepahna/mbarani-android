package com.v2ray.ang.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class BatchPingProgressTest {
    @Test
    fun fixedDenominatorAndMonotonicParallelCompletion() {
        val tracker = BatchPingProgress(80)
        assertEquals("0/80", tracker.initial)
        val updates = mutableListOf<String>()
        val pool = Executors.newFixedThreadPool(8)
        try {
            val tasks = (1..80).map { pool.submit { tracker.complete { updates.add(it) } } }
            tasks.forEach { it.get(5, TimeUnit.SECONDS) }
            assertEquals((1..80).map { "$it/80" }, updates)
            tracker.complete { updates.add(it) }
            assertEquals(80, updates.size)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun oneOrNoServersAndSeparateBatches() {
        val updates = mutableListOf<String>()
        val empty = BatchPingProgress(0)
        assertEquals("0/0", empty.initial)
        empty.complete { updates.add(it) }
        assertEquals(emptyList<String>(), updates)
        val one = BatchPingProgress(1)
        val other = BatchPingProgress(3)
        one.complete { updates.add(it) }
        other.complete { updates.add(it) }
        assertEquals(listOf("1/1", "1/3"), updates)
    }
}
