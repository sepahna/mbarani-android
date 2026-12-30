package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class GroupLocksTest {
    private var record: String? = null
    private fun submit(op: PinOperation, old: String = "", pin: String = "", repeat: String = pin, now: Long = 1L) =
        GroupLocks.apply(record, op, old, pin, repeat, now) { record = it; true }

    @Test fun lockChangeAndUnlockRequireMatchingCodes() {
        assertEquals(PinResult.INVALID, submit(PinOperation.LOCK))
        assertEquals(PinResult.INVALID, submit(PinOperation.LOCK, pin = "xyz0"))
        assertEquals(PinResult.INVALID, submit(PinOperation.LOCK, pin = "123"))
        assertEquals(PinResult.INVALID, submit(PinOperation.LOCK, pin = "0011", repeat = "0012"))
        assertNull(record)
        assertEquals(PinResult.OK, submit(PinOperation.LOCK, pin = "0011"))
        assertNotEquals("0011", record)
        assertEquals(PinResult.FAILED, submit(PinOperation.LOCK, pin = "2222"))
        assertEquals(PinResult.WRONG, submit(PinOperation.CHANGE, "9999", "4444"))
        assertEquals(PinResult.OK, submit(PinOperation.CHANGE, "0011", "4444"))
        assertEquals(PinResult.WRONG, submit(PinOperation.UNLOCK, "0011"))
        assertEquals(PinResult.OK, submit(PinOperation.UNLOCK, "4444"))
        assertNull(record)
    }

    @Test fun cooldownPersistsInRecordAndExpires() {
        submit(PinOperation.LOCK, pin = "012345")
        repeat(4) { assertEquals(PinResult.WRONG, submit(PinOperation.UNLOCK, "4444")) }
        assertEquals(PinResult.WAIT, submit(PinOperation.UNLOCK, "4444"))
        assertEquals(PinResult.WAIT, submit(PinOperation.UNLOCK, "012345", now = 60_000L))
        assertEquals(PinResult.OK, submit(PinOperation.UNLOCK, "012345", now = 60_001L))
    }

    @Test fun storageFailureCannotReportSuccess() {
        assertEquals(PinResult.FAILED, GroupLocks.apply(null, PinOperation.LOCK, "", "1234", "1234", 1) { false })
    }

    @Test fun legacyDefaultAndAllViewsRespectOwnership() {
        val ids = setOf(AppConfig.DEFAULT_SUBSCRIPTION_ID, "a")
        assertTrue(GroupLocks.protects(ids, null))
        assertTrue(GroupLocks.protects(ids, ""))
        assertTrue(GroupLocks.protects(ids, "a"))
        assertFalse(GroupLocks.protects(ids, "b"))
        assertFalse(GroupLocks.protects(emptySet(), "a"))
    }

    @Test fun updateOnlyBlocksImplicitDismissDuringDownload() {
        val ui = AppUpdateUi("2.3.53")
        assertTrue(ui.downloading)
        assertTrue(ui.copy(received = 99, total = 100).downloading)
        assertFalse(ui.copy(awaitingChoice = true).downloading)
        assertFalse(ui.copy(error = "").downloading)
        assertFalse(ui.copy(finished = true).downloading)
    }
}
