package com.tubelimiter.app.limit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LimitRulesTest {

    @Test
    fun `switching the limit mode carries the weekly total instead of a stale default`() {
        val daily = LimitConfig(dailyLimitMinutes = 120, weeklyLimitMinutes = DEFAULT_WEEKLY_LIMIT_MINUTES)
        val weekly = daily.switchedTo(LimitFrequency.WEEKLY)
        assertEquals(LimitFrequency.WEEKLY, weekly.frequency)
        assertEquals(840, weekly.weeklyLimitMinutes)
        assertFalse(raisesLimit(daily, weekly))
        assertFalse(raisesLimit(weekly, daily))

        assertEquals(List(7) { 120 }, daily.switchedTo(LimitFrequency.BY_DAY).byDayMinutes)
        // 7로 안 나누어 떨어지면 내림 — 올리기로 잡히지 않는다.
        val odd = LimitConfig(weeklyLimitMinutes = 1000, frequency = LimitFrequency.WEEKLY)
        assertEquals(142, odd.switchedTo(LimitFrequency.DAILY).dailyLimitMinutes)
        assertEquals(List(7) { 142 }, odd.switchedTo(LimitFrequency.BY_DAY).byDayMinutes)
        assertFalse(raisesLimit(odd, odd.switchedTo(LimitFrequency.DAILY)))
        // 무제한은 무제한으로, 아주 작은 주간 한도도 일일 0(=무제한)으로 떨어지지 않는다.
        assertEquals(0, LimitConfig(dailyLimitMinutes = 0).switchedTo(LimitFrequency.WEEKLY).weeklyLimitMinutes)
        assertEquals(
            List(7) { UNLIMITED_MINUTES },
            LimitConfig(dailyLimitMinutes = 0).switchedTo(LimitFrequency.BY_DAY).byDayMinutes,
        )
        assertEquals(1, LimitConfig(weeklyLimitMinutes = 5, frequency = LimitFrequency.WEEKLY).switchedTo(LimitFrequency.DAILY).dailyLimitMinutes)
        assertEquals(daily, daily.switchedTo(LimitFrequency.DAILY))
    }

    // 2026-09-02 is a Wednesday; 2026-09-06 is a Sunday.
    private val wednesday = LocalDate.of(2026, 9, 2)
    private val sunday = LocalDate.of(2026, 9, 6)

    @Test
    fun `daily frequency ignores the per-day table`() {
        val config = LimitConfig(
            dailyLimitMinutes = 45,
            byDayMinutes = List(7) { 5 },
            frequency = LimitFrequency.DAILY,
        )
        assertEquals(minutesToMillis(45), computeLimitMillis(config, wednesday, emptyMap()))
    }

    @Test
    fun `a zero daily limit means unlimited, not blocked-always`() {
        val config = LimitConfig(dailyLimitMinutes = 0, frequency = LimitFrequency.DAILY)
        assertTrue(isUnlimited(computeLimitMillis(config, wednesday, emptyMap())))
    }

    @Test
    fun `per-day limits are indexed with Sunday first`() {
        val byDay = listOf(10, 20, 30, 40, 50, 60, 70)
        val config = LimitConfig(byDayMinutes = byDay, frequency = LimitFrequency.BY_DAY)

        assertEquals(minutesToMillis(10), computeLimitMillis(config, sunday, emptyMap()))
        assertEquals(minutesToMillis(40), computeLimitMillis(config, wednesday, emptyMap()))
    }

    @Test
    fun `the per-day sentinel means unlimited`() {
        val byDay = List(7) { UNLIMITED_MINUTES }
        val config = LimitConfig(byDayMinutes = byDay, frequency = LimitFrequency.BY_DAY)
        assertTrue(isUnlimited(computeLimitMillis(config, wednesday, emptyMap())))
    }

    @Test
    fun `limit state reports remaining time and floors at zero`() {
        val under = LimitState(minutesToMillis(20), minutesToMillis(60), inForeground = true)
        assertFalse(under.isOverLimit())
        assertEquals(minutesToMillis(40), under.remainingMillis())

        val over = LimitState(minutesToMillis(90), minutesToMillis(60), inForeground = true)
        assertTrue(over.isOverLimit())
        assertEquals(0L, over.remainingMillis())
    }

    @Test
    fun `an unlimited day is never over limit`() {
        val state = LimitState(minutesToMillis(600), UNLIMITED_MILLIS, inForeground = true)
        assertFalse(state.isOverLimit())
    }

    @Test
    fun `weekly mode leaves today what the earlier days of this week did not use`() {
        val config = LimitConfig(weeklyLimitMinutes = 300, frequency = LimitFrequency.WEEKLY)
        val usage = mapOf(
            "2026-08-30" to minutesToMillis(500), // 지난주 일요일 — 이번 주(8/31 월요일~)가 아니다
            "2026-08-31" to minutesToMillis(100),
            "2026-09-01" to minutesToMillis(50),
            "2026-09-02" to minutesToMillis(999), // 오늘 몫은 한도 계산에 안 들어간다
        )
        assertEquals(minutesToMillis(150), computeLimitMillis(config, wednesday, usage))
        // 월요일은 앞 날짜가 없어 주간 한도 전부다.
        assertEquals(minutesToMillis(300), computeLimitMillis(config, LocalDate.of(2026, 8, 31), usage))
    }

    @Test
    fun `weekly mode floors at zero and treats zero as unlimited`() {
        val usage = mapOf("2026-08-31" to minutesToMillis(400))
        val over = LimitConfig(weeklyLimitMinutes = 300, frequency = LimitFrequency.WEEKLY)
        assertEquals(0L, computeLimitMillis(over, wednesday, usage))
        val unlimited = LimitConfig(weeklyLimitMinutes = 0, frequency = LimitFrequency.WEEKLY)
        assertTrue(isUnlimited(computeLimitMillis(unlimited, wednesday, usage)))
    }

    @Test
    fun `weekly progress shows the week total, not today's share`() {
        val config = LimitConfig(weeklyLimitMinutes = 300, frequency = LimitFrequency.WEEKLY)
        val usage = mapOf("2026-08-31" to minutesToMillis(100))
        val progress = limitProgress(config, wednesday, minutesToMillis(20), usage)
        assertEquals(LimitProgress(minutesToMillis(120), minutesToMillis(300), weekly = true), progress)

        val daily = LimitConfig(dailyLimitMinutes = 45)
        assertEquals(
            LimitProgress(minutesToMillis(20), minutesToMillis(45), weekly = false),
            limitProgress(daily, wednesday, minutesToMillis(20), usage),
        )
    }
}
