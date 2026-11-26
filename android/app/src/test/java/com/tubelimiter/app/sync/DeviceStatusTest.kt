package com.tubelimiter.app.sync

import org.junit.Assert.assertEquals
import org.junit.Test

// 같은 상황을 extension/test/deviceStatus.test.js가 덮는다.
class DeviceStatusTest {

    private val now = 100 * 60 * 60_000L
    private fun device(level: Int = FEATURE_LEVEL, seenAgo: Long = 60_000L, monitoring: Boolean = true) =
        DeviceStatus("pc", DEVICE_KIND_EXTENSION, "Windows", level, monitoring, now - seenAgo)

    @Test
    fun `a healthy device raises nothing`() {
        assertEquals(emptyList<DeviceWarning>(), deviceWarnings(listOf(device()), FEATURE_LEVEL, now))
    }

    @Test
    fun `each device gets its most urgent warning only`() {
        val silent = device(level = FEATURE_LEVEL - 1, seenAgo = DEVICE_SILENT_MILLIS + 60 * 60_000L)
        assertEquals(listOf(DeviceWarning.Silent(silent, 13)), deviceWarnings(listOf(silent), FEATURE_LEVEL, now))

        val outdated = device(level = FEATURE_LEVEL - 1, monitoring = false)
        assertEquals(listOf(DeviceWarning.Outdated(outdated)), deviceWarnings(listOf(outdated), FEATURE_LEVEL, now))

        val off = device(monitoring = false)
        assertEquals(listOf(DeviceWarning.NotMonitoring(off)), deviceWarnings(listOf(off), FEATURE_LEVEL, now))
    }

    @Test
    fun `a newer device means this one needs updating`() {
        val newer = device(level = FEATURE_LEVEL + 1)
        assertEquals(listOf(DeviceWarning.ThisDeviceOutdated), deviceWarnings(listOf(newer), FEATURE_LEVEL, now))
    }

    @Test
    fun `the cache survives storage`() {
        val devices = listOf(device(), device(monitoring = false).copy(deviceId = "x", label = "SM-S921N"))
        assertEquals(devices, decodeDevices(encodeDevices(devices)))
        assertEquals(emptyList<DeviceStatus>(), decodeDevices(null))
    }
}
