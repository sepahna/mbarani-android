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
 */
class OkHttpLineSpeedTransport(
    httpPort: Int,
    proxyUsername: String?,
    proxyPassword: String?,
    useTunnel: Boolean,
) : LineSpeedTransport, Closeable {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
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
            val got = transfer(candidate, upload = false, maxBytes, maxNanos, shouldContinue, onProgress)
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
        var best = ByteTransfer(0L, 0L)
        for (candidate in urlsStartingWith(url, UPLOAD_FALLBACKS)) {
            if (!shouldContinue()) break
            val got = transfer(candidate, upload = true, maxBytes, maxNanos, shouldContinue, onProgress)
            if (got.bytes > best.bytes) best = got
            if (got.bytes >= MIN_SAMPLE_BYTES) return got
        }
        return if (best.bytes >= MIN_SAMPLE_BYTES) best else ByteTransfer(0L, 0L)
    }

    override fun close() {
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
        client.dispatcher.executorService.shutdown()
    }

    private fun transfer(
        url: String,
        upload: Boolean,
        maxBytes: Long,
        maxNanos: Long,
        shouldContinue: () -> Boolean,
        onProgress: (ByteTransfer) -> Unit,
    ): ByteTransfer {
        if (upload) return postUpload(url, maxBytes, maxNanos, shouldContinue, onProgress)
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

    private fun postUpload(
        url: String,
        maxBytes: Long,
        maxNanos: Long,
        shouldContinue: () -> Boolean,
        onProgress: (ByteTransfer) -> Unit,
    ): ByteTransfer {
        var sent = 0L
        var started = 0L
        var ended = 0L
        val wrote = AtomicBoolean(false)
        val chunk = ByteArray(16 * 1024)
        val body = object : RequestBody() {
            override fun contentType() = OCTET_STREAM

            override fun writeTo(sink: BufferedSink) {
                if (!wrote.compareAndSet(false, true)) return
                started = System.nanoTime()
                while (sent < maxBytes && System.nanoTime() - started < maxNanos && shouldContinue()) {
                    val count = minOf(chunk.size.toLong(), maxBytes - sent).toInt()
                    sink.write(chunk, 0, count)
                    sent += count
                    if (sent % PROGRESS_STEP == 0L) {
                        sink.flush()
                        val soFar = ByteTransfer(sent, (System.nanoTime() - started).coerceAtLeast(1L))
                        onProgress(soFar)
                    }
                }
                sink.flush()
                ended = System.nanoTime()
            }
        }
        val call = client.newCall(request(url).post(body).build())
        call.timeout().timeout(20, TimeUnit.SECONDS)
        try {
            val response = call.execute()
            response.closeQuietly()
        } catch (_: Exception) {
            // A proxy often resets the body once we stop. Bytes already written still count.
        }
        if (started == 0L || sent <= 0L) return ByteTransfer(0L, 0L)
        val transfer = ByteTransfer(sent, (ended - started).coerceAtLeast(1L))
        if (transfer.bytes >= MIN_SAMPLE_BYTES) onProgress(transfer)
        return transfer
    }

    private fun readBody(
        response: Response,
        maxBytes: Long,
        maxNanos: Long,
        shouldContinue: () -> Boolean,
        onProgress: (ByteTransfer) -> Unit,
    ): ByteTransfer {
        val body = response.body ?: return ByteTransfer(0L, 0L)
        val source = body.source()
        val started = System.nanoTime()
        var bytes = 0L
        val buffer = okio.Buffer()
        try {
            while (bytes < maxBytes && shouldContinue()) {
                if (System.nanoTime() - started >= maxNanos) break
                val read = source.read(buffer, 8 * 1024L)
                if (read == -1L) break
                bytes += read
                buffer.clear()
                if (bytes % PROGRESS_STEP < read) {
                    onProgress(ByteTransfer(bytes, (System.nanoTime() - started).coerceAtLeast(1L)))
                }
            }
        } catch (_: Exception) {
            // Keep whatever arrived before the proxy closed the stream.
        }
        val transfer = ByteTransfer(bytes, (System.nanoTime() - started).coerceAtLeast(1L))
        if (transfer.bytes > 0L) onProgress(transfer)
        return transfer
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
        const val PROGRESS_STEP = 32L * 1024L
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
