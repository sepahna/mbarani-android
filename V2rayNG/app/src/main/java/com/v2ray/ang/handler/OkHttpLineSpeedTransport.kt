package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.Closeable
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Large transfers stay on HTTP/1.1. HTTP/2 through the local proxy answers a tiny
 * ping and then drops the download, which is what made the test stop after jitter.
 *
 * When the VPN is off the calls go out directly. When it is on they use the core's
 * loopback HTTP inbound, because this app is excluded from its own tunnel.
 * Upload bytes are not counted until the socket stalls or the origin answers,
 * because the loopback proxy accepts a multi-megabyte body in a fraction of a second.
 */
class OkHttpLineSpeedTransport(
    httpPort: Int,
    proxyUsername: String?,
    proxyPassword: String?,
    useTunnel: Boolean,
) : LineSpeedTransport, Closeable {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .protocols(listOf(Protocol.HTTP_1_1))
        .apply {
            if (useTunnel && httpPort > 0) {
                proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(AppConfig.LOOPBACK, httpPort)))
                if (!proxyUsername.isNullOrBlank() && !proxyPassword.isNullOrBlank()) {
                    proxyAuthenticator { _, response ->
                        if (response.request.header("Proxy-Authorization") != null) {
                            null
                        } else {
                            response.request.newBuilder()
                                .header("Proxy-Authorization", Credentials.basic(proxyUsername, proxyPassword))
                                .build()
                        }
                    }
                }
            }
        }
        .build()

    override fun roundTripMillis(url: String): Long {
        val started = System.nanoTime()
        return try {
            val call = client.newCall(request(url).get().build())
            call.timeout().timeout(4, TimeUnit.SECONDS)
            call.execute().use { response ->
                if (response.code !in 200..399) return -1L
                response.body?.close()
            }
            (System.nanoTime() - started) / 1_000_000L
        } catch (_: Exception) {
            -1L
        }
    }

    override fun download(
        url: String,
        maxBytes: Long,
        maxNanos: Long,
        shouldContinue: () -> Boolean,
        onProgress: (ByteTransfer) -> Unit,
    ): ByteTransfer {
        var best = ByteTransfer(0L, 0L)
        for (candidate in urlsStartingWith(url, DOWNLOAD_FALLBACKS)) {
            if (!shouldContinue()) break
            val got = parallelDownload(candidate, maxBytes, maxNanos, shouldContinue, onProgress)
            if (got.bytes > best.bytes) best = got
            if (got.bytes >= MIN_SAMPLE_BYTES) return got
        }
        return if (best.bytes >= MIN_SAMPLE_BYTES) best else ByteTransfer(0L, 0L)
    }

    override fun upload(
        url: String,
        maxBytes: Long,
        maxNanos: Long,
        shouldContinue: () -> Boolean,
        onProgress: (ByteTransfer) -> Unit,
    ): ByteTransfer {
        for (candidate in urlsStartingWith(url, UPLOAD_FALLBACKS)) {
            if (!shouldContinue()) break
            var burstCap = minOf(maxBytes, INITIAL_BURST_BYTES)
            var attempts = 0
            while (attempts < UPLOAD_ATTEMPTS && shouldContinue()) {
                attempts += 1
                val got = postUpload(candidate, maxBytes, burstCap, maxNanos, shouldContinue, onProgress)
                if (uploadSampleAccepted(got, MIN_WINDOW_NANOS, MIN_SAMPLE_BYTES)) return got
                if (got.bytes < MIN_SAMPLE_BYTES) break
                if (burstCap >= maxBytes) break
                burstCap = minOf(maxBytes, burstCap * 4)
            }
        }
        return ByteTransfer(0L, 0L)
    }

    override fun close() {
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
        client.dispatcher.executorService.shutdown()
    }

    /**
     * Several streams, then the rate after [WARMUP_NANOS]. One short stream stays in
     * TCP slow-start on a high-latency tunnel and reports roughly half the real rate.
     */
    private fun parallelDownload(
        url: String,
        maxBytes: Long,
        maxNanos: Long,
        shouldContinue: () -> Boolean,
        onProgress: (ByteTransfer) -> Unit,
    ): ByteTransfer {
        val total = AtomicLong()
        val warmupBytes = AtomicLong(-1L)
        val calls = CopyOnWriteArrayList<Call>()
        val latch = CountDownLatch(DOWNLOAD_STREAMS)
        val started = System.nanoTime()
        val deadline = started + maxNanos
        repeat(DOWNLOAD_STREAMS) {
            Thread {
                val call = client.newCall(request(url).get().build())
                calls.add(call)
                try {
                    call.timeout().timeout(25, TimeUnit.SECONDS)
                    val response = call.execute()
                    try {
                        if (response.isSuccessful) {
                            readStream(response, total, warmupBytes, started, deadline, maxBytes, shouldContinue)
                        }
                    } finally {
                        response.closeQuietly()
                    }
                } catch (_: Exception) {
                } finally {
                    latch.countDown()
                }
            }.also { it.isDaemon = true }.start()
        }
        val stepNanos = 500_000_000L
        while (!latch.await(stepNanos, TimeUnit.NANOSECONDS)) {
            if (!shouldContinue() || System.nanoTime() >= deadline) {
                calls.forEach { it.cancel() }
            } else {
                reportDownload(total.get(), warmupBytes.get(), started, onProgress)
            }
        }
        calls.forEach { it.cancel() }
        val measured = reportDownload(total.get(), warmupBytes.get(), started, onProgress)
        return measured
    }

    private fun readStream(
        response: Response,
        total: AtomicLong,
        warmupBytes: AtomicLong,
        started: Long,
        deadline: Long,
        maxBytes: Long,
        shouldContinue: () -> Boolean,
    ) {
        val source = response.body?.source() ?: return
        val buffer = okio.Buffer()
        while (shouldContinue() && System.nanoTime() < deadline && total.get() < maxBytes) {
            val read = source.read(buffer, 8 * 1024L)
            if (read == -1L) break
            buffer.clear()
            val nowBytes = total.addAndGet(read)
            if (System.nanoTime() - started >= WARMUP_NANOS) {
                warmupBytes.compareAndSet(-1L, nowBytes)
            }
        }
    }

    private fun reportDownload(
        endBytes: Long,
        warmupMark: Long,
        started: Long,
        onProgress: (ByteTransfer) -> Unit,
    ): ByteTransfer {
        val elapsed = (System.nanoTime() - started).coerceAtLeast(1L)
        val measured = if (warmupMark >= 0L) {
            steadyTransfer(warmupMark, WARMUP_NANOS, endBytes, elapsed, MIN_WINDOW_NANOS)
        } else {
            steadyTransfer(0L, 0L, endBytes, elapsed, MIN_WINDOW_NANOS)
        }
        if (measured.bytes > 0L) onProgress(measured)
        return measured
    }

    private fun postUpload(
        url: String,
        maxBytes: Long,
        burstCap: Long,
        maxNanos: Long,
        shouldContinue: () -> Boolean,
        onProgress: (ByteTransfer) -> Unit,
    ): ByteTransfer {
        var sent = 0L
        var started = 0L
        var stalled = false
        var stallMarkNanos = 0L
        var stallMarkBytes = 0L
        val wrote = AtomicBoolean(false)
        val chunk = ByteArray(64 * 1024)
        val body = object : RequestBody() {
            override fun contentType() = OCTET_STREAM

            override fun writeTo(sink: BufferedSink) {
                if (!wrote.compareAndSet(false, true)) return
                started = System.nanoTime()
                while (sent < maxBytes && shouldContinue()) {
                    val elapsed = System.nanoTime() - started
                    if (stalled && elapsed >= maxNanos) break
                    if (!stalled && sent >= burstCap) break
                    val count = minOf(chunk.size.toLong(), maxBytes - sent).toInt()
                    val before = System.nanoTime()
                    sink.write(chunk, 0, count)
                    sink.flush()
                    val flushNanos = System.nanoTime() - before
                    sent += count
                    if (flushNanos >= STALL_NANOS) {
                        if (!stalled) {
                            stalled = true
                            stallMarkNanos = System.nanoTime() - started
                            stallMarkBytes = sent
                        }
                    }
                    if (stalled) {
                        val windowNanos = System.nanoTime() - started - stallMarkNanos
                        val windowBytes = sent - stallMarkBytes
                        if (windowNanos >= MIN_WINDOW_NANOS && windowBytes > 0L) {
                            onProgress(ByteTransfer(windowBytes, windowNanos))
                        }
                    }
                }
            }
        }
        val call = client.newCall(request(url).post(body).build())
        call.timeout().timeout(25, TimeUnit.SECONDS)
        var serverAccepted = false
        try {
            val response = call.execute()
            try {
                serverAccepted = response.code in 200..299
            } finally {
                response.closeQuietly()
            }
        } catch (_: Exception) {
            // A full buffer means the tunnel already paced the write. The response
            // itself is required only when every flush returned immediately.
        }
        if (started == 0L) return ByteTransfer(0L, 0L)
        val totalNanos = (System.nanoTime() - started).coerceAtLeast(1L)
        val stallNanos = if (stalled) totalNanos - stallMarkNanos else 0L
        val stallBytes = if (stalled) sent - stallMarkBytes else 0L
        val measured = uploadMeasurement(
            serverAccepted = serverAccepted,
            stalledBytes = stallBytes,
            stallNanos = stallNanos,
            sentBytes = sent,
            totalNanos = totalNanos,
            minWindowNanos = MIN_WINDOW_NANOS,
        )
        if (uploadSampleAccepted(measured, MIN_WINDOW_NANOS, MIN_SAMPLE_BYTES)) onProgress(measured)
        return measured
    }

    private fun request(url: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("Accept-Encoding", "identity")
            .header("Cache-Control", "no-store")

    private fun Response.closeQuietly() {
        try {
            close()
        } catch (_: Exception) {
        }
    }

    private companion object {
        val OCTET_STREAM = "application/octet-stream".toMediaType()
        const val MIN_SAMPLE_BYTES = 128L * 1024L
        const val DOWNLOAD_STREAMS = 4
        const val WARMUP_NANOS = 2_000_000_000L
        const val MIN_WINDOW_NANOS = 2_000_000_000L
        const val INITIAL_BURST_BYTES = 2L * 1024L * 1024L
        const val UPLOAD_ATTEMPTS = 3
        const val STALL_NANOS = 15_000_000L
        val DOWNLOAD_FALLBACKS = listOf(
            AppConfig.SPEED_DOWNLOAD_URL,
            AppConfig.SPEED_DOWNLOAD_URL_2,
            AppConfig.SPEED_DOWNLOAD_URL_3,
        )
        val UPLOAD_FALLBACKS = listOf(
            AppConfig.SPEED_UPLOAD_URL,
            AppConfig.SPEED_UPLOAD_URL_2,
        )

        fun urlsStartingWith(first: String, fallbacks: List<String>): List<String> {
            val urls = LinkedHashSet<String>()
            if (first.isNotBlank()) urls.add(first)
            urls.addAll(fallbacks)
            return urls.toList()
        }
    }
}
