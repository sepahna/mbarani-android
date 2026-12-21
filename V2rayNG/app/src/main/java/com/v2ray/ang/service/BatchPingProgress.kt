package com.v2ray.ang.service

/** One fixed denominator per batch; serialize publication, not just incrementing, across workers. */
internal class BatchPingProgress(private val total: Int) {
    init { require(total >= 0) }

    private var completed = 0
    val initial: String get() = "0/$total"

    @Synchronized
    fun complete(publish: (String) -> Unit) {
        if (completed >= total) return
        completed++
        publish("$completed/$total")
    }
}
