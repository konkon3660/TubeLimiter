package com.tubelimiter.app.limit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

// 같은 상황을 extension/test/weeklyReport.test.js가 덮는다.
class WeeklyReportTest {

    private val minute = 60_000L
    private val utc = ZoneOffset.UTC

    // 2026-11-30은 월요일 — 지난주는 11/23(월) ~ 11/29(일), 전주는 11/16 ~ 11/22.
    private val monday = LocalDate.of(2026, 11, 30)

    @Test
    fun `last week is summed against the week before with its busiest day`() {
        val usage = mapOf(
            "2026-11-16" to 100 * minute,
            "2026-11-24" to 180 * minute,
            "2026-11-29" to 60 * minute,
            "2026-11-30" to 999 * minute, // 이번 주는 안 들어간다
        )
        val report = buildWeeklyReport(usage, emptyList(), monday.plusDays(2), utc)!!
        assertEquals(LocalDate.of(2026, 11, 23), report.weekStart)
        assertEquals(240 * minute, report.totalMillis)
        assertEquals(100 * minute, report.previousTotalMillis)
        assertEquals(LocalDate.of(2026, 11, 24), report.peakDate)
        assertEquals(180 * minute, report.peakMillis)
    }

    @Test
    fun `raise reasons come from last week only, by the 4 AM cutoff`() {
        fun at(iso: String) = java.time.Instant.parse(iso).toEpochMilli()
        val log = listOf(
            LimitRaiseLogEntry(at("2026-11-23T03:00:00Z"), "전주 일요일 밤"), // 4시 전 = 11/22 몫
            LimitRaiseLogEntry(at("2026-11-25T20:00:00Z"), "피곤함"),
            LimitRaiseLogEntry(at("2026-11-30T05:00:00Z"), "이번 주"),
        )
        val report = buildWeeklyReport(mapOf("2026-11-25" to minute), log, monday, utc)!!
        assertEquals(listOf("피곤함"), report.raiseReasons)
    }

    @Test
    fun `two empty weeks make no report`() {
        assertNull(buildWeeklyReport(emptyMap(), emptyList(), monday, utc))
    }
}
