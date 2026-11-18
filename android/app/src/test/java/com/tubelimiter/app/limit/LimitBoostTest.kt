package com.tubelimiter.app.limit

import com.tubelimiter.app.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 같은 상황을 extension/test/limitBoost.test.js가 덮는다.
class LimitBoostTest {

    private val today = "2026-11-19"
    private val daily30 = LimitConfig(dailyLimitMinutes = 30)
    private val base = Settings(limit = daily30)

    private fun daily(minutes: Int) = daily30.copy(dailyLimitMinutes = minutes)

    @Test
    fun `raising the limit applies to today only and remembers the original`() {
        val saved = planLimitBoost(base, base.copy(limit = daily(500)), today)
        assertEquals(today, saved.limitBoostDate)
        assertEquals(daily30, saved.limitBase)
        assertEquals(daily(500), saved.limit)
    }

    @Test
    fun `lowering is permanent, also below the original on a raised day`() {
        assertNull(planLimitBoost(base, base.copy(limit = daily(20)), today).limitBoostDate)

        val raised = planLimitBoost(base, base.copy(limit = daily(500)), today)
        // 올린 날 원래(30분)보다는 높게 내리면 여전히 오늘만이고, 원래 값은 그대로다.
        val stillHigh = planLimitBoost(raised, raised.copy(limit = daily(200)), today)
        assertEquals(daily30, stillHigh.limitBase)
        // 원래보다 낮게 내리면 그 값이 영구값이 된다.
        val belowBase = planLimitBoost(raised, raised.copy(limit = daily(20)), today)
        assertNull(belowBase.limitBoostDate)
        assertNull(belowBase.limitBase)
        assertEquals(daily(20), belowBase.limit)
    }

    @Test
    fun `the next day goes back, and an edit then does not re-arm yesterday's raise`() {
        val raised = planLimitBoost(base, base.copy(limit = daily(500)), "2026-11-18")
        assertEquals(raised, raised.withExpiredBoostReverted("2026-11-18"))

        val reverted = raised.withExpiredBoostReverted(today)
        assertEquals(daily30, reverted.limit)
        assertNull(reverted.limitBoostDate)
        // 저장 관문은 되돌린 값 위에서 편집한다 — 다른 설정만 바꿔도 500분이 하루 더 가지 않는다.
        val edited = planLimitBoost(reverted, reverted.copy(emergencyAllowance = 1), today)
        assertEquals(daily30, edited.limit)
        assertNull(edited.limitBoostDate)
    }

    @Test
    fun `changing the style with the same week total is a permanent change`() {
        val weekly210 = LimitConfig(dailyLimitMinutes = 30, weeklyLimitMinutes = 210, frequency = LimitFrequency.WEEKLY)
        assertFalse(raisesLimit(daily30, weekly210))
        assertTrue(raisesLimit(daily30, weekly210.copy(weeklyLimitMinutes = 500)))
        // 매일 모드에서 안 보이는 주간 칸만 바꾼 건 올린 게 아니다.
        assertFalse(raisesLimit(daily30, daily30.copy(weeklyLimitMinutes = 9999)))
    }
}
