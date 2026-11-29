package com.v2ray.ang.handler

import android.os.SystemClock
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig
import kotlinx.coroutines.*

object ConnectionMonitor {
    private val store by lazy { MMKV.mmkvWithID("connection_monitor", MMKV.MULTI_PROCESS_MODE) }
    private var job: Job? = null
    private var generation = 0L
    @Synchronized fun start() {
        stop()
        val token = ++generation
        val now = SystemClock.elapsedRealtime()
        store.encode("snapshot", "$now|0|0|0|0|0|")
        job = CoroutineScope(Dispatchers.IO).launch {
            var good = 0
            var bad = 0
            var drops = 0
            var recovered = 0
            var failures = 0
            var offline = false
            val history = linkedMapOf<Long, Int>()
            while (isActive) {
                val ok = runCatching {
                    OkHttpLineSpeedTransport(SettingsManager.getHttpPort(), SettingsManager.getSocksUsername(), SettingsManager.getSocksPassword(), true).use {
                        it.roundTripMillis(SettingsManager.getDelayTestUrl()) >= 0 ||
                            it.roundTripMillis(AppConfig.DELAY_TEST_URL2) >= 0
                    }
                }.getOrDefault(false)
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
                        store.encode("snapshot", "$now|$good|$bad|$drops|$recovered|$status|" +
                            history.entries.joinToString(",") { "${it.key}:${it.value}" })
                    }
                }
                delay(if (ok) 60000L else 15000L)
            }
        }
    }
    @Synchronized fun stop() {
        generation++
        job?.cancel()
        job = null
        store.removeValueForKey("snapshot")
    }
    fun snapshot(): String = store.decodeString("snapshot", "") ?: ""
}
