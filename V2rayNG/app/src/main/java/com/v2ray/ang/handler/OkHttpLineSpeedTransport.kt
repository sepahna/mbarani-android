package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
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
 * The app itself is excluded from the VPN, so a direct request would measure the
 * local line. These calls go through the core's loopback HTTP inbound instead.
 */
class OkHttpLineSpeedTransport(
    httpPort: Int,
    proxyUsername: String?,
    proxyPassword: String?,
) : LineSpeedTransport, Closeable {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(AppConfig.LOOPBACK, httpPort)))
        .apply {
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
        .build()

    override fun roundTripMillis(url: String): Long {
        val started = System.nanoTime()
        return try {
            val call = client.newCall(Request.Builder().url(url).get().build())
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
        client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
            if (!response.isSuccessful) return ByteTransfer(0L, 0L)
            return readBody(response, maxBytes, maxNanos, shouldContinue, onProgress)
        }
    }

    override fun upload(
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
                    if (sent % (64 * 1024L) == 0L) {
                        sink.flush()
                        onProgress(ByteTransfer(sent, System.nanoTime() - started))
                    }
                }
                sink.flush()
                ended = System.nanoTime()
                onProgress(ByteTransfer(sent, (ended - started).coerceAtLeast(0L)))
            }
        }
        client.newCall(Request.Builder().url(url).post(body).build()).execute().use { response ->
            if (!response.isSuccessful || started == 0L) return ByteTransfer(0L, 0L)
            response.body?.close()
            return ByteTransfer(sent, (ended - started).coerceAtLeast(0L))
        }
    }

    override fun close() {
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
        client.dispatcher.executorService.shutdown()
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
        while (bytes < maxBytes && shouldContinue()) {
            val elapsed = System.nanoTime() - started
            if (elapsed >= maxNanos) break
            val read = source.read(buffer, 8 * 1024L)
            if (read == -1L) break
            bytes += read
            buffer.clear()
            if (bytes % (64 * 1024L) < read) {
                onProgress(ByteTransfer(bytes, System.nanoTime() - started))
            }
        }
        val transfer = ByteTransfer(bytes, (System.nanoTime() - started).coerceAtLeast(0L))
        if (transfer.bytes > 0L) onProgress(transfer)
        return transfer
    }

    private companion object {
        val OCTET_STREAM = "application/octet-stream".toMediaType()
    }
}
