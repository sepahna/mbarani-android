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
    init { require(!useTunnel || httpPort in 1..65535) { "VPN HTTP proxy unavailable" } }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .protocols(listOf(Protocol.HTTP_1_1))
        .apply {
            if (!useTunnel) proxy(Proxy.NO_PROXY)
            if (useTunnel) {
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
            val safeUrl = if (candidate.startsWith("https://speed.cloudflare.com/__down")) {
                "https://speed.cloudflare.com/__down?bytes=25000000"
            } else candidate
            val got = singleDownload(safeUrl, maxBytes, maxNanos, shouldContinue, {})
            if (got.bytes > best.bytes) best = got
            if (got.bytes >= MIN_SAMPLE_BYTES && got.elapsedNanos > 0L) { onProgress(got); return got }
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
        var warmupElapsed = 0L
        val buffer = okio.Buffer()
        try {
            while (bytes < maxBytes && shouldContinue() && System.nanoTime() - started < maxNanos) {
                val read = source.read(buffer, 8 * 1024L)
                if (read == -1L) break
                buffer.clear()
                bytes += read
                val elapsed = (System.nanoTime() - started).coerceAtLeast(1L)
                if (warmupBytes < 0L && elapsed >= WARMUP_NANOS) { warmupBytes = bytes; warmupElapsed = elapsed }
                if (bytes % PROGRESS_STEP < read) onProgress(downloadSample(bytes, warmupBytes, warmupElapsed, elapsed))
            }
        } catch (_: Exception) {
            // Keep the bytes that arrived before the proxy closed the stream.
        }
        val elapsed = (System.nanoTime() - started).coerceAtLeast(1L)
        val measured = downloadSample(bytes, warmupBytes, warmupElapsed, elapsed)
        if (measured.bytes > 0L) onProgress(measured)
        return measured
    }

    private fun downloadSample(bytes: Long, warmupBytes: Long, warmupElapsed: Long, elapsed: Long): ByteTransfer {
        return if (warmupBytes >= 0L) {
            steadyTransfer(warmupBytes, warmupElapsed, bytes, elapsed, MIN_WINDOW_NANOS)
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
        val started = System.nanoTime()
        var acknowledged = 0L
        var blockSize = 256 * 1024L
        var lastElapsed = 0L
        val random = java.security.SecureRandom()
        while (shouldContinue() && acknowledged < maxBytes) {
            val remaining = maxNanos - (System.nanoTime() - started)
            if (remaining <= 0L) break
            val count = minOf(blockSize, maxBytes - acknowledged).toInt()
            val payload = ByteArray(count).also { random.nextBytes(it) }
            val body = object : RequestBody() {
                override fun contentType() = OCTET_STREAM
                override fun contentLength() = payload.size.toLong()
                override fun writeTo(sink: BufferedSink) { sink.write(payload) }
            }
            val call = client.newCall(request(url).post(body).build())
            call.timeout().timeout(remaining, TimeUnit.NANOSECONDS)
            val before = System.nanoTime()
            val accepted = try {
                call.execute().use { it.isSuccessful }
            } catch (_: Exception) { false }
            if (!accepted) break
            acknowledged += count
            lastElapsed = (System.nanoTime() - started).coerceAtLeast(1L)
            if (System.nanoTime() - before < 750_000_000L) {
                blockSize = (blockSize * 2).coerceAtMost(4L * 1024 * 1024)
            }
        }
        val sample = ByteTransfer(acknowledged, lastElapsed)
        if (shouldContinue() && uploadSampleAccepted(sample, MIN_WINDOW_NANOS, MIN_SAMPLE_BYTES)) {
            onProgress(sample)
            return sample
        }
        return ByteTransfer(0L, 0L)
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
