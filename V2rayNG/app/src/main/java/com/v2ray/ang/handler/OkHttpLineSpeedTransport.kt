package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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
            val got = singleDownload(candidate, maxBytes, maxNanos, shouldContinue, onProgress)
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
            val got = postUpload(candidate, maxBytes, maxNanos, shouldContinue, onProgress)
            if (uploadSampleAccepted(got, MIN_WINDOW_NANOS, MIN_SAMPLE_BYTES)) return got
        }
        return ByteTransfer(0L, 0L)
    }

    override fun close() {
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
        client.dispatcher.executorService.shutdown()
    }

    private fun singleDownload(
        url: String,
        maxBytes: Long,
        maxNanos: Long,
        shouldContinue: () -> Boolean,
        onProgress: (ByteTransfer) -> Unit,
    ): ByteTransfer {
        val call = client.newCall(request(url).get().build())
        call.timeout().timeout(20, TimeUnit.SECONDS)
        return try {
            val response = call.execute()
            try {
                if (!response.isSuccessful) ByteTransfer(0L, 0L)
                else readBody(response, maxBytes, maxNanos, shouldContinue, onProgress)
            } finally {
                response.closeQuietly()
            }
        } catch (_: Exception) {
            ByteTransfer(0L, 0L)
        }
    }

    private fun readBody(
        response: Response,
        maxBytes: Long,
        maxNanos: Long,
        shouldContinue: () -> Boolean,
        onProgress: (ByteTransfer) -> Unit,
    ): ByteTransfer {
        val source = response.body?.source() ?: return ByteTransfer(0L, 0L)
        val started = System.nanoTime()
        var bytes = 0L
        var warmupBytes = -1L
        val buffer = okio.Buffer()
        try {
            while (bytes < maxBytes && shouldContinue() && System.nanoTime() - started < maxNanos) {
                val read = source.read(buffer, 8 * 1024L)
                if (read == -1L) break
                buffer.clear()
                bytes += read
                val elapsed = (System.nanoTime() - started).coerceAtLeast(1L)
                if (warmupBytes < 0L && elapsed >= WARMUP_NANOS) warmupBytes = bytes
                if (bytes % PROGRESS_STEP < read) onProgress(downloadSample(bytes, warmupBytes, elapsed))
            }
        } catch (_: Exception) {
            // Keep the bytes that arrived before the proxy closed the stream.
        }
        val elapsed = (System.nanoTime() - started).coerceAtLeast(1L)
        val measured = downloadSample(bytes, warmupBytes, elapsed)
        if (measured.bytes > 0L) onProgress(measured)
        return measured
    }

    private fun downloadSample(bytes: Long, warmupBytes: Long, elapsed: Long): ByteTransfer {
        return if (warmupBytes >= 0L) {
            steadyTransfer(warmupBytes, WARMUP_NANOS, bytes, elapsed, MIN_WINDOW_NANOS)
        } else {
            steadyTransfer(0L, 0L, bytes, elapsed, MIN_WINDOW_NANOS)
        }
    }

    /**
     * Writes until the time limit. Bytes copied into the local proxy buffer are not
     * the result: the sample starts after two slow flushes, which means the tunnel
     * is pacing the socket. A missing HTTP response still counts.
     */
    private fun postUpload(
        url: String,
        maxBytes: Long,
        maxNanos: Long,
        shouldContinue: () -> Boolean,
        onProgress: (ByteTransfer) -> Unit,
    ): ByteTransfer {
        var sent = 0L
        var started = 0L
        var writeEndedNanos = 0L
        var stalled = false
        var slowStreak = 0
        var stallMarkNanos = 0L
        var stallMarkBytes = 0L
        val wrote = AtomicBoolean(false)
        val chunk = ByteArray(256 * 1024)
        val body = object : RequestBody() {
            override fun contentType() = OCTET_STREAM

            override fun writeTo(sink: BufferedSink) {
                if (!wrote.compareAndSet(false, true)) return
                started = System.nanoTime()
                try {
                    while (sent < maxBytes && shouldContinue() && System.nanoTime() - started < maxNanos) {
                        val count = minOf(chunk.size.toLong(), maxBytes - sent).toInt()
                        val before = System.nanoTime()
                        sink.write(chunk, 0, count)
                        sink.flush()
                        val flushNanos = System.nanoTime() - before
                        sent += count
                        if (!stalled) {
                            if (flushNanos >= STALL_NANOS) {
                                slowStreak += 1
                                if (slowStreak >= 2) {
                                    stalled = true
                                    stallMarkNanos = System.nanoTime() - started
                                    stallMarkBytes = sent
                                }
                            } else {
                                slowStreak = 0
                            }
                        } else {
                            val windowNanos = System.nanoTime() - started - stallMarkNanos
                            val windowBytes = sent - stallMarkBytes
                            if (windowNanos >= MIN_WINDOW_NANOS && windowBytes > 0L) {
                                onProgress(ByteTransfer(windowBytes, windowNanos))
                            }
                        }
                    }
                } finally {
                    if (started != 0L) writeEndedNanos = System.nanoTime() - started
                }
            }
        }
        val call = client.newCall(request(url).post(body).build())
        call.timeout().timeout(18, TimeUnit.SECONDS)
        var serverAccepted = false
        try {
            val response = call.execute()
            try {
                serverAccepted = response.code in 200..299
            } finally {
                response.closeQuietly()
            }
        } catch (_: Exception) {
            // The local proxy often resets the body when we stop. A stalled window
            // already measured the tunnel and does not need that response.
        }
        if (started == 0L) return ByteTransfer(0L, 0L)
        val totalNanos = (System.nanoTime() - started).coerceAtLeast(1L)
        val stallNanos = if (stalled) (writeEndedNanos - stallMarkNanos).coerceAtLeast(0L) else 0L
        val stallBytes = if (stalled) (sent - stallMarkBytes).coerceAtLeast(0L) else 0L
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
        const val PROGRESS_STEP = 256L * 1024L
        const val WARMUP_NANOS = 2_000_000_000L
        const val MIN_WINDOW_NANOS = 1_500_000_000L
        const val STALL_NANOS = 20_000_000L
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
