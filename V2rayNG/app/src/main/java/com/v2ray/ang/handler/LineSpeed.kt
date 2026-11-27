package com.v2ray.ang.handler

import java.util.Locale
import kotlin.math.abs

data class ByteTransfer(
    val bytes: Long,
    val elapsedNanos: Long,
)

enum class LineSpeedPhase {
    Ping,
    Download,
    Upload,
    Done,
    Failed,
}

data class LineSpeedProgress(
    val phase: LineSpeedPhase,
    val pingMillis: Double? = null,
    val jitterMillis: Double? = null,
    val downloadMbps: Double? = null,
    val uploadMbps: Double? = null,
)

sealed class LineSpeedOutcome {
    data class Success(val progress: LineSpeedProgress) : LineSpeedOutcome()
    data class Failed(val progress: LineSpeedProgress) : LineSpeedOutcome()
}

/**
 * Small requests and timed transfers used by [LineSpeedTestRunner].
 * The HTTP implementation sends them through the local proxy so they cross the VPN.
 */
interface LineSpeedTransport {
    /** Elapsed time of one small request, or -1 when it fails. */
    fun roundTripMillis(url: String): Long

    fun download(
        url: String,
        maxBytes: Long,
        maxNanos: Long,
        shouldContinue: () -> Boolean,
        onProgress: (ByteTransfer) -> Unit,
    ): ByteTransfer

    fun upload(
        url: String,
        maxBytes: Long,
        maxNanos: Long,
        shouldContinue: () -> Boolean,
        onProgress: (ByteTransfer) -> Unit,
    ): ByteTransfer
}

internal fun averagePingMillis(rtts: List<Long>): Double? {
    if (rtts.size < 2 || rtts.any { it < 0L }) return null
    return rtts.average()
}

/** Mean absolute gap between consecutive round-trips. */
internal fun jitterMillis(rtts: List<Long>): Double? {
    if (rtts.size < 2 || rtts.any { it < 0L }) return null
    var sum = 0.0
    for (index in 1 until rtts.size) {
        sum += abs(rtts[index] - rtts[index - 1])
    }
    return sum / (rtts.size - 1)
}

/**
 * Upload sample that is safe to show.
 *
 * A local proxy accepts several megabytes into its buffer in a fraction of a
 * second, so bytes written divided by that instant is not the tunnel rate.
 * A sample counts only when the socket was stalled for [minWindowNanos]
 * (the buffer was full and the tunnel was pacing the write) or the origin
 * accepted the body and the wait for its response lasted that long.
 */
internal fun uploadMeasurement(
    serverAccepted: Boolean,
    stalledBytes: Long,
    stallNanos: Long,
    sentBytes: Long,
    totalNanos: Long,
    minWindowNanos: Long,
): ByteTransfer {
    if (stallNanos >= minWindowNanos && stalledBytes > 0L) {
        return ByteTransfer(stalledBytes, stallNanos)
    }
    if (serverAccepted && sentBytes > 0L && totalNanos > 0L) {
        return ByteTransfer(sentBytes, totalNanos)
    }
    return ByteTransfer(0L, 0L)
}

internal fun uploadSampleAccepted(sample: ByteTransfer, minWindowNanos: Long, minBytes: Long): Boolean =
    sample.bytes >= minBytes && sample.elapsedNanos >= minWindowNanos

/**
 * Bytes after [warmupNanos] over the remaining time.
 * The first seconds of a tunnel are TCP slow-start, which made a short download
 * report about half the rate a longer test shows.
 */
internal fun steadyTransfer(
    warmupBytes: Long,
    warmupNanos: Long,
    endBytes: Long,
    endNanos: Long,
    minWindowNanos: Long,
): ByteTransfer {
    val windowNanos = endNanos - warmupNanos
    val windowBytes = endBytes - warmupBytes
    if (warmupNanos in 1 until endNanos && windowNanos >= minWindowNanos && windowBytes > 0L) {
        return ByteTransfer(windowBytes, windowNanos)
    }
    if (endBytes > 0L && endNanos > 0L) return ByteTransfer(endBytes, endNanos)
    return ByteTransfer(0L, 0L)
}

/** Decimal megabits per second, the unit speed-test sites print. */
internal fun megabitsPerSecond(bytes: Long, elapsedNanos: Long): Double? {
    if (bytes <= 0L || elapsedNanos <= 0L) return null
    val seconds = elapsedNanos.toDouble() / 1_000_000_000.0
    return bytes.toDouble() * 8.0 / seconds / 1_000_000.0
}

internal fun formatLatencyMs(millis: Double): String =
    String.format(Locale.US, "%.2f ms", millis)

internal fun formatMegabits(megabitsPerSecond: Double): String =
    String.format(Locale.US, "%.2f Mbps", megabitsPerSecond)

class LineSpeedTestRunner(
    private val transport: LineSpeedTransport,
    private val pingUrl: String,
    private val downloadUrl: String,
    private val uploadUrl: String,
    private val extraPingUrls: List<String> = emptyList(),
    private val pingSamples: Int = PING_SAMPLES,
    private val downloadMaxBytes: Long = DOWNLOAD_MAX_BYTES,
    private val uploadMaxBytes: Long = UPLOAD_MAX_BYTES,
    private val transferMaxNanos: Long = TRANSFER_MAX_NANOS,
) {
    fun run(
        isActive: () -> Boolean,
        onUpdate: (LineSpeedProgress) -> Unit,
    ): LineSpeedOutcome {
        val samples = ArrayList<Long>(pingSamples)
        var progress = LineSpeedProgress(phase = LineSpeedPhase.Ping)
        onUpdate(progress)
        if (!isActive()) return LineSpeedOutcome.Failed(progress.copy(phase = LineSpeedPhase.Failed))

        val pingTarget = choosePingTarget(isActive)
        transport.roundTripMillis(pingTarget)
        repeat(pingSamples) {
            if (!isActive()) return LineSpeedOutcome.Failed(progress.copy(phase = LineSpeedPhase.Failed))
            val rtt = transport.roundTripMillis(pingTarget)
            if (rtt >= 0L) samples += rtt
            progress = progress.copy(
                pingMillis = if (samples.isEmpty()) null else samples.average(),
                jitterMillis = jitterMillis(samples),
            )
            onUpdate(progress)
        }
        val ping = averagePingMillis(samples) ?: return LineSpeedOutcome.Failed(
            progress.copy(phase = LineSpeedPhase.Failed)
        )
        val jitter = jitterMillis(samples) ?: return LineSpeedOutcome.Failed(
            progress.copy(phase = LineSpeedPhase.Failed)
        )
        progress = progress.copy(pingMillis = ping, jitterMillis = jitter, phase = LineSpeedPhase.Download)
        onUpdate(progress)

        val download = try {
            transport.download(downloadUrl, downloadMaxBytes, transferMaxNanos, isActive) { partial ->
                val live = megabitsPerSecond(partial.bytes, partial.elapsedNanos) ?: return@download
                progress = progress.copy(downloadMbps = live)
                onUpdate(progress)
            }
        } catch (_: Exception) {
            if (progress.downloadMbps == null) {
                return LineSpeedOutcome.Failed(progress.copy(phase = LineSpeedPhase.Failed))
            }
            null
        }
        val downloadMbps = download?.let { megabitsPerSecond(it.bytes, it.elapsedNanos) }
            ?: progress.downloadMbps
            ?: return LineSpeedOutcome.Failed(progress.copy(phase = LineSpeedPhase.Failed))
        progress = progress.copy(downloadMbps = downloadMbps, phase = LineSpeedPhase.Upload)
        onUpdate(progress)

        val upload = try {
            transport.upload(uploadUrl, uploadMaxBytes, transferMaxNanos, isActive) { partial ->
                val live = megabitsPerSecond(partial.bytes, partial.elapsedNanos) ?: return@upload
                progress = progress.copy(uploadMbps = live)
                onUpdate(progress)
            }
        } catch (_: Exception) {
            if (progress.uploadMbps == null) {
                return LineSpeedOutcome.Failed(progress.copy(phase = LineSpeedPhase.Failed))
            }
            null
        }
        val uploadMbps = upload?.let { megabitsPerSecond(it.bytes, it.elapsedNanos) }
            ?: progress.uploadMbps
            ?: return LineSpeedOutcome.Failed(progress.copy(phase = LineSpeedPhase.Failed))
        progress = progress.copy(uploadMbps = uploadMbps, phase = LineSpeedPhase.Done)
        onUpdate(progress)
        return LineSpeedOutcome.Success(progress)
    }

    /** One probe per address. Samples stay on the first address that answers. */
    private fun choosePingTarget(isActive: () -> Boolean): String {
        val targets = listOf(pingUrl) + extraPingUrls.filter { it.isNotBlank() && it != pingUrl }
        if (targets.size == 1) return pingUrl
        for (target in targets) {
            if (!isActive()) return target
            if (transport.roundTripMillis(target) >= 0L) return target
        }
        return pingUrl
    }

    private companion object {
        const val PING_SAMPLES = 6
        const val DOWNLOAD_MAX_BYTES = 100_000_000L
        const val UPLOAD_MAX_BYTES = 32L * 1024L * 1024L
        const val TRANSFER_MAX_NANOS = 10_000_000_000L
    }
}
