package com.tubelimiter.app.limit

import com.tubelimiter.app.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.LocalDate

// 같은 상황을 extension/test/taper.test.js가 덮는다.
class TaperTest {

    // 2026-11-23은 월요일.
    private val monday = LocalDate.of(2026, 11, 23)
    private val goal = TaperGoal(LimitFrequency.DAILY, startMinutes = 500, targetMinutes = 120, weeks = 8, startWeek = "2026-11-23")

    @Test
    fun `the limit steps down evenly each week and stops at the target`() {
        assertEquals(500, goal.scheduledMinutes(monday))
        assertEquals(500, goal.scheduledMinutes(monday.plusDays(6)))
        assertEquals(452, goal.scheduledMinutes(monday.plusWeeks(1)))
        assertEquals(310, goal.scheduledMinutes(monday.plusWeeks(4)))
        assertEquals(120, goal.scheduledMinutes(monday.plusWeeks(8)))
        assertEquals(120, goal.scheduledMinutes(monday.plusWeeks(20)))
    }

    @Test
    fun `starting takes the current limit, and an unlimited start goes straight to the target`() {
        val wednesday = monday.plusDays(2)
        assertEquals(goal, startTaper(LimitConfig(dailyLimitMinutes = 500), 120, 8, wednesday))
        assertEquals(120, startTaper(LimitConfig(dailyLimitMinutes = 0), 120, 8, wednesday)?.startMinutes)
        // 이미 목표 이하면 시작할 게 없다. 요일별은 대상이 아니다.
        assertNull(startTaper(LimitConfig(dailyLimitMinutes = 100), 120, 8, wednesday))
        assertNull(startTaper(LimitConfig(frequency = LimitFrequency.BY_DAY), 120, 8, wednesday))
    }

    @Test
    fun `applying lowers only when above this week's step`() {
        val settings = Settings(limit = LimitConfig(dailyLimitMinutes = 500), taperGoal = goal)
        assertSame(settings, applyTaper(settings, monday))
        assertEquals(452, applyTaper(settings, monday.plusWeeks(1)).limit.dailyLimitMinutes)
        // 직접 더 낮춰 둔 값은 건드리지 않는다.
        val lower = settings.copy(limit = LimitConfig(dailyLimitMinutes = 200))
        assertSame(lower, applyTaper(lower, monday.plusWeeks(1)))
        // 목표를 정할 때와 모드가 다르면 아무것도 안 한다.
        val weekly = settings.copy(limit = LimitConfig(weeklyLimitMinutes = 9000, frequency = LimitFrequency.WEEKLY))
        assertSame(weekly, applyTaper(weekly, monday.plusWeeks(4)))
    }

    @Test
    fun `on a raised day the step lands on the limit to go back to`() {
        val raised = Settings(
            limit = LimitConfig(dailyLimitMinutes = 600),
            limitBoostDate = "2026-11-30",
            limitBase = LimitConfig(dailyLimitMinutes = 500),
            taperGoal = goal,
        )
        val tapered = applyTaper(raised, monday.plusWeeks(1))
        assertEquals(600, tapered.limit.dailyLimitMinutes)
        assertEquals(452, tapered.limitBase?.dailyLimitMinutes)
    }

    @Test
    fun `hardcore keeps a running goal from being dropped or changed`() {
        val locked = Settings(hardcoreMode = true, taperGoal = goal)
        assertEquals(listOf(HardcoreViolation.TAPER), isHardcoreChangeAllowed(locked, locked.copy(taperGoal = null)).violations)
        val starting = Settings(hardcoreMode = true)
        assertEquals(emptyList<HardcoreViolation>(), isHardcoreChangeAllowed(starting, starting.copy(taperGoal = goal)).violations)
    }
}
