package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LineSpeedTest {

    @Test
    fun pingIsTheAverageAndJitterIsTheMeanGap() {
        val samples = listOf(100L, 110L, 90L, 100L, 80L, 120L)
        assertEquals(100.0, averagePingMillis(samples)!!, 0.001)
        assertEquals(20.0, jitterMillis(samples)!!, 0.001)
        assertNull(averagePingMillis(listOf(90L)))
        assertNull(jitterMillis(listOf(90L)))
    }

    @Test
    fun bytesBecomeDecimalMegabits() {
        assertEquals(18.27, megabitsPerSecond(2_283_750L, 1_000_000_000L)!!, 0.001)
        assertEquals(18.67, megabitsPerSecond(2_333_750L, 1_000_000_000L)!!, 0.001)
        assertNull(megabitsPerSecond(0L, 1_000_000_000L))
        assertEquals("93.60 ms", formatLatencyMs(93.6))
        assertEquals("18.27 Mbps", formatMegabits(18.27))
    }

    @Test
    fun aFullRunReportsPingJitterDownloadAndUpload() {
        val transport = FakeTransport(
            trips = mutableListOf(50L, 100L, 110L, 90L, 100L, 80L, 120L),
            download = ByteTransfer(2_283_750L, 1_000_000_000L),
            upload = ByteTransfer(2_333_750L, 1_000_000_000L),
        )
        val outcome = LineSpeedTestRunner(
            transport = transport,
            pingUrl = "https://ping",
            downloadUrl = "https://down",
            uploadUrl = "https://up",
        ).run(isActive = { true }, onUpdate = {})

        val success = outcome as LineSpeedOutcome.Success
        assertEquals(LineSpeedPhase.Done, success.progress.phase)
        assertEquals(100.0, success.progress.pingMillis!!, 0.001)
        assertEquals(20.0, success.progress.jitterMillis!!, 0.001)
        assertEquals(18.27, success.progress.downloadMbps!!, 0.001)
        assertEquals(18.67, success.progress.uploadMbps!!, 0.001)
        assertEquals(7, transport.tripsTaken)
        assertEquals(1, transport.downloads)
        assertEquals(1, transport.uploads)
    }

    @Test
    fun bufferedUploadIsNotAResultUntilTheServerAnswersSlowlyEnough() {
        val minWindow = 2_000_000_000L
        val buffered = uploadMeasurement(
            serverAccepted = false,
            stalledBytes = 0L,
            stallNanos = 0L,
            sentBytes = 6_000_000L,
            totalNanos = 223_000_000L,
            minWindowNanos = minWindow,
        )
        assertEquals(0L, buffered.bytes)
        assertEquals(false, uploadSampleAccepted(buffered, minWindow, 128L * 1024L))

        val confirmed = uploadMeasurement(
            serverAccepted = true,
            stalledBytes = 0L,
            stallNanos = 0L,
            sentBytes = 2_000_000L,
            totalNanos = 3_200_000_000L,
            minWindowNanos = minWindow,
        )
        assertEquals(5.0, megabitsPerSecond(confirmed.bytes, confirmed.elapsedNanos)!!, 0.05)
        assertEquals(true, uploadSampleAccepted(confirmed, minWindow, 128L * 1024L))
    }

    @Test
    fun stalledUploadIgnoresTheLocalBurst() {
        val sample = uploadMeasurement(
            serverAccepted = true,
            stalledBytes = 5_000_000L,
            stallNanos = 8_000_000_000L,
            sentBytes = 20_000_000L,
            totalNanos = 8_200_000_000L,
            minWindowNanos = 2_000_000_000L,
        )
        assertEquals(5_000_000L, sample.bytes)
        assertEquals(8_000_000_000L, sample.elapsedNanos)
    }

    @Test
    fun downloadDropsTheSlowStartWindow() {
        val sample = steadyTransfer(
            warmupBytes = 2_000_000L,
            warmupNanos = 2_000_000_000L,
            endBytes = 12_000_000L,
            endNanos = 8_000_000_000L,
            minWindowNanos = 2_000_000_000L,
        )
        assertEquals(10_000_000L, sample.bytes)
        assertEquals(6_000_000_000L, sample.elapsedNanos)
    }

    @Test
    fun aMeasuredDownloadIsKeptWhenUploadCannotBeConfirmed() {
        val transport = FakeTransport(
            trips = mutableListOf(50L, 100L, 110L, 90L, 100L, 80L, 120L),
            download = ByteTransfer(2_283_750L, 1_000_000_000L),
            upload = ByteTransfer(0L, 0L),
        )
        val outcome = LineSpeedTestRunner(
            transport = transport,
            pingUrl = "https://ping",
            downloadUrl = "https://down",
            uploadUrl = "https://up",
        ).run(isActive = { true }, onUpdate = {})

        val success = outcome as LineSpeedOutcome.Success
        assertEquals(18.27, success.progress.downloadMbps!!, 0.001)
        assertNull(success.progress.uploadMbps)
    }

    @Test
    fun failedPingDoesNotSpendTransferData() {
        val transport = FakeTransport(
            trips = MutableList(7) { -1L },
            download = ByteTransfer(2_283_750L, 1_000_000_000L),
            upload = ByteTransfer(2_333_750L, 1_000_000_000L),
        )
        val outcome = LineSpeedTestRunner(
            transport = transport,
            pingUrl = "https://ping",
            downloadUrl = "https://down",
            uploadUrl = "https://up",
        ).run(isActive = { true }, onUpdate = {})

        assertTrue(outcome is LineSpeedOutcome.Failed)
        assertEquals(0, transport.downloads)
        assertEquals(0, transport.uploads)
    }

    private class FakeTransport(
        private val trips: MutableList<Long>,
        private val download: ByteTransfer,
        private val upload: ByteTransfer,
    ) : LineSpeedTransport {
        var tripsTaken = 0
        var downloads = 0
        var uploads = 0

        override fun roundTripMillis(url: String): Long {
            tripsTaken += 1
            return trips.removeAt(0)
        }

        override fun download(
            url: String,
            maxBytes: Long,
            maxNanos: Long,
            shouldContinue: () -> Boolean,
            onProgress: (ByteTransfer) -> Unit,
        ): ByteTransfer {
            downloads += 1
            onProgress(download)
            return download
        }

        override fun upload(
            url: String,
            maxBytes: Long,
            maxNanos: Long,
            shouldContinue: () -> Boolean,
            onProgress: (ByteTransfer) -> Unit,
        ): ByteTransfer {
            uploads += 1
            onProgress(upload)
            return upload
        }
    }
}
