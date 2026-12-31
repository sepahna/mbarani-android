package com.v2ray.ang.handler

import android.os.SystemClock
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig
import kotlinx.coroutines.*

object ConnectionMonitor {
    private val store by lazy { MMKV.mmkvWithID("connection_monitor", MMKV.MULTI_PROCESS_MODE) }
    private var job: Job? = null
    private var generation = 0L
    @Volatile private var info = SessionInfo()
    private var countdown: Job? = null
    @Volatile private var current = ""
    @Volatile private var group = ""
    @Volatile private var attempted = emptySet<String>()
    @Volatile private var lastSwitch = 0L
    @Volatile private var end: (() -> Unit)? = null
    internal fun readInfo() = SessionInfo.parse(store.decodeString("session2", "").orEmpty())
    private fun publish(next: SessionInfo) {
        info = next
        store.encode("session2", next.serialize())
    }

    @Synchronized fun control(raw: String): Boolean {
        if (job?.isActive != true) return false
        val args = raw.split('|')
        if (args.size != 3 || args[0].toLongOrNull() != info.started) return false
        if (args[1] == "smart") {
            if (args[2] != current || group.isEmpty()) return false
            publish(info.copy(smart = true))
            return true
        }
        if (args[1] == "manual") {
            publish(info.copy(smart = false))
            return true
        }
        if (args[1] != "timer") return false
        val next = info.limit(args[2].toLongOrNull() ?: return false, SystemClock.elapsedRealtime()) ?: return false
        countdown?.cancel()
        publish(next)
        if (next.deadline > 0) {
            countdown = CoroutineScope(requireNotNull(job) + Dispatchers.Main).launch {
                while (isActive) {
                    val remaining = next.deadline - SystemClock.elapsedRealtime()
                    if (remaining <= 0) break
                    delay(minOf(remaining, 15_000L))
                }
                checkLimit()
            }
        }
        return true
    }

    // Called on the daemon main thread, including after a screen wake.
    fun checkLimit() {
        val state = info
        if (state.due(SystemClock.elapsedRealtime())) {
            val stop = end ?: return
            end = null
            stop()
        }
    }

    @Synchronized fun start(guid: String, owner: String?, stopSession: () -> Unit,
                            switch: (String, String) -> Boolean) {
        stop()
        val token = ++generation
        val now = SystemClock.elapsedRealtime()
        end = stopSession
        current = guid
        group = owner.orEmpty().ifEmpty { AppConfig.DEFAULT_SUBSCRIPTION_ID }
        attempted = setOf(guid)
        lastSwitch = 0L
        publish(SessionInfo(started = now))
        store.encode("snapshot", "$now|0|0|0|0|0|")
        job = CoroutineScope(Dispatchers.IO).launch {
            val quality = QualityWindow()
            var good = 0
            var bad = 0
            var drops = 0
            var recovered = 0
            var failures = 0
            var offline = false
            val history = linkedMapOf<Long, Int>()
            var transport: OkHttpLineSpeedTransport? = null
            var credentials: Triple<Int, String?, String?>? = null
            try {
            delay(5_000L)
            while (isActive) {
                val latency = runCatching {
                    val current = Triple(SettingsManager.getHttpPort(), SettingsManager.getSocksUsername(), SettingsManager.getSocksPassword())
                    if (transport == null || credentials != current) {
                        transport?.close()
                        transport = null
                        transport = OkHttpLineSpeedTransport(current.first, current.second, current.third, true)
                        credentials = current
                    }
                    val client = requireNotNull(transport)
                    client.roundTripMillis(SettingsManager.getDelayTestUrl()).takeIf { it >= 0 } ?:
                        client.roundTripMillis(AppConfig.DELAY_TEST_URL2)
                }.getOrDefault(-1L)
                val ok = latency >= 0
                ensureActive()
                val status = if (ok) {
                    good++
                    failures = 0
                    if (offline) { offline = false; recovered++; 4 } else 1
                } else {
                    bad++
                    failures++
                    if (failures >= 2) {
                        if (!offline) { drops++; offline = true }
                        3
                    } else 2
                }
                val minute = SystemClock.elapsedRealtime() / 60000
                history[minute] = status
                history.keys.removeAll { it < minute - 59 }
                synchronized(this@ConnectionMonitor) {
                    if (generation == token) {
                        publish(quality.record(info, latency))
                        store.encode("snapshot", "$now|$good|$bad|$drops|$recovered|$status|" +
                            history.entries.joinToString(",") { "${it.key}:${it.value}" })
                    }
                }
                val saver = MmkvManager.decodeSettingsBool(SessionInfo.SAVER)
                val state = info
                val time = SystemClock.elapsedRealtime()
                if (state.smart && failures >= 2 && state.switches < 3 &&
                    (lastSwitch == 0L || time - lastSwitch >= 90_000)) {
                    val source = current
                    val id = group
                    val members = MmkvManager.decodeServerList(id)
                    val stars = MmkvManager.decodeSettingsStringSet(SessionInfo.STARS).orEmpty()
                    val delays = members.associateWith { MmkvManager.decodeServerAffiliationInfo(it)?.testDelayMillis ?: 0L }
                    val candidate = SessionInfo.best(members, stars, delays, attempted)
                    ensureActive()
                    if (candidate != null && MmkvManager.decodeServerConfig(candidate)?.let {
                            SessionInfo.member(id, it.subscriptionId)
                        } == true && MmkvManager.getSelectServer() == source
                        && synchronized(this@ConnectionMonitor) { generation == token && info.smart }
                        && switch(source, candidate)) {
                        synchronized(this@ConnectionMonitor) {
                            if (generation == token) {
                                current = candidate
                                attempted = attempted + candidate
                                lastSwitch = time
                                publish(info.switched())
                            }
                        }
                        failures = 0
                        transport?.close()
                        transport = null
                        quality.reset()
                        delay(5_000L)
                        continue
                    }
                }
                delay(when {
                    ok && !quality.ready -> 1_000L
                    failures == 1 -> 5_000L
                    saver && ok -> 180_000L
                    saver -> 60_000L
                    ok || failures >= 5 -> 60_000L
                    else -> 15_000L
                })
            }
            } finally { transport?.close() }
        }
    }
    @Synchronized fun stop() {
        generation++
        end = null
        countdown?.cancel()
        countdown = null
        info = SessionInfo()
        store.removeValueForKey("session2")
        job?.cancel()
        job = null
        store.removeValueForKey("snapshot")
    }
    fun snapshot(): String = store.decodeString("snapshot", "") ?: ""
}
