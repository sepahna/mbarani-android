package com.v2ray.ang.util

import android.content.Context
import com.tencent.mmkv.MMKV
import java.util.Calendar
import java.util.Locale

object TrafficLedger {
    data class Usage(val up: Long = 0, val down: Long = 0) {
        val total get() = up + down
        operator fun plus(other: Usage) = Usage(up + other.up, down + other.down)
    }
    // Only the daemon writes. Read RC2 values until each counter has been updated.
    private val counters by lazy { MMKV.mmkvWithID("barani_traffic", MMKV.MULTI_PROCESS_MODE) }
    private fun prefs(context: Context) = context.getSharedPreferences("vpn_traffic_ledger", Context.MODE_PRIVATE)
    private fun key(c: Calendar) = String.format(Locale.US, "%04d%02d%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH)+1, c.get(Calendar.DAY_OF_MONTH))
    @Synchronized fun record(context: Context, up: Long, down: Long) {
        if (up <= 0 && down <= 0) return
        val p = prefs(context)
        val c = Calendar.getInstance()
        val k = key(c)
        val h = k + "_" + c.get(Calendar.HOUR_OF_DAY)
        fun add(id: String, delta: Long) {
            counters.encode(id, counters.decodeLong(id, p.getLong(id, 0)) + delta.coerceAtLeast(0))
        }
        for (id in listOf(k,h)) {
            add(id+"u", up)
            add(id+"d", down)
        }

    }
    fun read(context: Context, period: Int): List<Usage> {
        val p = prefs(context)
        val c = Calendar.getInstance()
        fun count(id: String) = counters.decodeLong(id, p.getLong(id, 0))
        fun get(k: String) = Usage(count(k+"u"), count(k+"d"))
        return when(period) {
            0 -> (0..23).map { get(key(c)+"_"+it) }
            1 -> (6 downTo 0).map { n -> val d = c.clone() as Calendar; d.add(Calendar.DAY_OF_YEAR,-n); get(key(d)) }
            else -> (1..c.get(Calendar.DAY_OF_MONTH)).map { n -> val d = c.clone() as Calendar; d.set(Calendar.DAY_OF_MONTH,n); get(key(d)) }
        }
    }
}
