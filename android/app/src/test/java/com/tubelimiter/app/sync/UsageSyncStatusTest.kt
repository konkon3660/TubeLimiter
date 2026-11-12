package com.tubelimiter.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsageSyncStatusTest {
    @Test
    fun `split excludes reported local time and shows unsent time`() {
        val status = usageSyncStatus("2026-10-06", 120_000, "2026-10-06", 90_000, 390_000, 1000)
        assertEquals(120_000L, status.localMillis)
        assertEquals(300_000L, status.otherDevicesMillis)
        assertEquals(30_000L, status.pendingMillis)
        assertEquals(1000L, status.lastSuccessAtMillis)
    }

    @Test
    fun `previous day or first sync cannot establish other device usage`() {
        for (date in listOf(null, "2026-10-05")) {
            val status = usageSyncStatus("2026-10-06", 120_000, date, 90_000, 390_000, null)
            assertNull(status.otherDevicesMillis)
            assertEquals(120_000L, status.pendingMillis)
        }
    }

    @Test
    fun `lower server or local reading cannot produce negative figures`() {
        val status = usageSyncStatus("2026-10-06", 10_000, "2026-10-06", 20_000, 5000, null)
        assertEquals(0L, status.otherDevicesMillis)
        assertEquals(0L, status.pendingMillis)
    }
}
