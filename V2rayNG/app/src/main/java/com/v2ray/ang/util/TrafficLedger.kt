package com.v2ray.ang.util

import android.content.Context
import java.util.Calendar
import java.util.Locale

object TrafficLedger {
    data class Usage(val up: Long = 0, val down: Long = 0) {
        val total get() = up + down
        operator fun plus(other: Usage) = Usage(up + other.up, down + other.down)
    }
    private fun prefs(context: Context) = context.getSharedPreferences("vpn_traffic_ledger", Context.MODE_PRIVATE)
    private fun key(c: Calendar) = String.format(Locale.US, "%04d%02d%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH)+1, c.get(Calendar.DAY_OF_MONTH))
    @Synchronized fun record(context: Context, up: Long, down: Long) {
        if (up <= 0 && down <= 0) return
        val p = prefs(context)
        val c = Calendar.getInstance()
        val k = key(c)
        val h = k + "_" + c.get(Calendar.HOUR_OF_DAY)
        val e = p.edit()
        for (id in listOf(k,h)) {
            e.putLong(id+"u", p.getLong(id+"u",0)+up.coerceAtLeast(0))
            e.putLong(id+"d", p.getLong(id+"d",0)+down.coerceAtLeast(0))
        }
        e.apply()
    }
    fun read(context: Context, period: Int): List<Usage> {
        val p = prefs(context)
        val c = Calendar.getInstance()
        fun get(k: String) = Usage(p.getLong(k+"u",0),p.getLong(k+"d",0))
        return when(period) {
            0 -> (0..23).map { get(key(c)+"_"+it) }
            1 -> (6 downTo 0).map { n -> val d = c.clone() as Calendar; d.add(Calendar.DAY_OF_YEAR,-n); get(key(d)) }
            else -> (1..c.get(Calendar.DAY_OF_MONTH)).map { n -> val d = c.clone() as Calendar; d.set(Calendar.DAY_OF_MONTH,n); get(key(d)) }
        }
    }
}
