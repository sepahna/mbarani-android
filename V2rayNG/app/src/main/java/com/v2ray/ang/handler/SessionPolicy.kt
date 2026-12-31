package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import java.util.Locale
import kotlin.math.abs

internal enum class LinkQuality { WAIT, EXCELLENT, GOOD, FAIR, WEAK, VERY_WEAK, LOST }

// All times are elapsedRealtime values. Limits apply only to the current daemon session.
internal data class SessionInfo(
    val started: Long = 0, val latency: Long = -1, val jitter: Long = 0, val failures: Int = 0,
    val deadline: Long = 0, val smart: Boolean = false, val switches: Int = 0
) {
    val quality get() = when {
        failures >= 2 -> LinkQuality.LOST
        latency < 0 -> LinkQuality.WAIT
        latency > 1000 -> LinkQuality.VERY_WEAK
        latency > 600 -> LinkQuality.WEAK
        latency > 300 -> if (jitter > 120) LinkQuality.WEAK else LinkQuality.FAIR
        latency >= 150 -> if (jitter > 120) LinkQuality.FAIR else LinkQuality.GOOD
        jitter > 60 -> LinkQuality.GOOD
        else -> LinkQuality.EXCELLENT
    }

    fun switched() = copy(switches = switches + 1, latency = -1, failures = 0, jitter = 0)

    fun due(now: Long) = deadline > 0 && now >= deadline

    fun limit(minutes: Long, now: Long): SessionInfo? {
        if (minutes !in 0..1440) return null
        return copy(deadline = if (minutes == 0L) 0 else now + minutes * 60_000)
    }

    fun serialize() = listOf(started, latency, jitter, failures, deadline, if (smart) 1 else 0, switches).joinToString("|")

    companion object {
        const val SAVER = "session_battery_saver"
        const val MOTION = "graph_motion"
        const val STYLE = "graph_style"
        const val STARS = "barani_server_stars"
        fun parse(raw: String): SessionInfo {
            val p = raw.split('|').map { it.toLongOrNull() ?: return SessionInfo() }
            return if (p.size == 7) SessionInfo(p[0],p[1],p[2],p[3].toInt(),p[4],p[5]==1L,p[6].toInt())
                else SessionInfo()
        }
        fun time(ms: Long): String {
            val s = ms.coerceAtLeast(0) / 1000
            return String.format(Locale.US, "%02d:%02d:%02d", s/3600, s/60%60, s%60)
        }
        fun member(group: String, owner: String?) = group.isNotEmpty() &&
            group == owner?.takeIf { it.isNotEmpty() }.orEmpty().ifEmpty { AppConfig.DEFAULT_SUBSCRIPTION_ID }

        fun best(members: List<String>, stars: Set<String>, delays: Map<String, Long>, excluded: Set<String> = emptySet()) =
            members.asSequence().filter { it !in excluded && (delays[it] ?: 0) > 0 }
                .minWithOrNull(compareBy<String> { it !in stars }.thenBy { delays[it] })
    }
}

// Owned by one monitor job. Only the aggregate is shared with the UI process.
internal class QualityWindow {
    private val samples = ArrayDeque<Long>(3)
    val ready get() = samples.size == 3

    fun reset() = samples.clear()

    fun record(state: SessionInfo, ms: Long): SessionInfo {
        if (ms < 0) {
            val failures = state.failures + 1
            if (failures == 1) return state.copy(failures = failures)
            reset()
            return state.copy(latency = -1, jitter = 0, failures = failures)
        }
        if (ready) samples.removeFirst()
        samples.addLast(ms)
        if (!ready) return state.copy(failures = 0, latency = -1, jitter = 0)
        val median = samples.sorted()[1]
        // Median absolute deviation ignores a single handshake spike.
        val deviation = samples.map { abs(it - median) }.sorted()[1]
        return state.copy(latency = median, jitter = deviation, failures = 0)
    }
}
