package com.tubelimiter.app.limit

import com.tubelimiter.app.data.Settings
import com.tubelimiter.app.data.decodeLimitRaiseLog
import com.tubelimiter.app.data.decodeLimitRaiseRequest
import com.tubelimiter.app.data.encodeLimitRaiseLog
import com.tubelimiter.app.data.encodeLimitRaiseRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 같은 상황을 extension/test/limitRaise.test.js가 덮는다.
class LimitRaiseTest {

    private val today = "2026-11-27"
    private val now = 1_000_000_000L
    private val base = Settings(limit = LimitConfig(dailyLimitMinutes = 30))

    private fun raiseTo(minutes: Int): (Settings) -> Settings = { it.copy(limit = it.limit.copy(dailyLimitMinutes = minutes)) }

    @Test
    fun `raising needs a reason and then only queues - the limit stays`() {
        assertEquals(SettingsEditPlan.NeedsRaiseReason, planSettingsEdit(base, raiseTo(500), today, now, null))
        assertEquals(SettingsEditPlan.NeedsRaiseReason, planSettingsEdit(base, raiseTo(500), today, now, "  "))

        val plan = planSettingsEdit(base, raiseTo(500), today, now, "친구랑 같이 봄") as SettingsEditPlan.Save
        assertTrue(plan.raiseQueued)
        assertEquals(30, plan.next.limit.dailyLimitMinutes)
        assertEquals(500, plan.next.limitRaiseRequest?.limit?.dailyLimitMinutes)
        assertEquals(now + LIMIT_RAISE_DELAY_MILLIS, plan.next.limitRaiseRequest?.readyAtMillis)
    }

    @Test
    fun `lowering applies at once and hardcore refuses a raise before it waits`() {
        val lowered = planSettingsEdit(base, raiseTo(20), today, now, null) as SettingsEditPlan.Save
        assertEquals(20, lowered.next.limit.dailyLimitMinutes)
        assertNull(lowered.next.limitRaiseRequest)

        val locked = base.copy(hardcoreMode = true)
        val refused = planSettingsEdit(locked, raiseTo(500), today, now, "이유")
        assertEquals(SettingsEditPlan.Rejected(listOf(HardcoreViolation.DAILY_LIMIT)), refused)
    }

    @Test
    fun `after ten minutes the raise applies for today only and leaves its reason`() {
        val queued = (planSettingsEdit(base, raiseTo(500), today, now, "피곤함") as SettingsEditPlan.Save).next
        assertEquals(queued, settleSettings(queued, today, now + LIMIT_RAISE_DELAY_MILLIS - 1))

        val applied = settleSettings(queued, today, now + LIMIT_RAISE_DELAY_MILLIS)
        assertEquals(500, applied.limit.dailyLimitMinutes)
        assertNull(applied.limitRaiseRequest)
        assertEquals(today, applied.limitBoostDate)
        assertEquals(30, applied.limitBase?.dailyLimitMinutes)
        assertEquals(listOf(LimitRaiseLogEntry(now, "피곤함")), applied.limitRaiseLog)
        // 다른 기기가 같은 요청을 또 적용해도 이유는 한 줄이다.
        val again = settleSettings(queued.copy(limitRaiseLog = applied.limitRaiseLog), today, now + LIMIT_RAISE_DELAY_MILLIS)
        assertEquals(1, again.limitRaiseLog.size)
    }

    private fun defaultTo(minutes: Int): (Settings) -> Settings =
        { it.copy(limit = it.defaultLimit.copy(dailyLimitMinutes = minutes)) }

    /** 30분 기본에 오늘만 60분으로 올라가 있는 상태. */
    private fun raisedForToday(): Settings = settleSettings(
        (planSettingsEdit(base, raiseTo(60), today, now, "오늘만") as SettingsEditPlan.Save).next,
        today,
        now + LIMIT_RAISE_DELAY_MILLIS,
    )

    @Test
    fun `editing the default under today's raise keeps today and changes where it returns`() {
        val boosted = raisedForToday()
        assertEquals(30, boosted.defaultLimit.dailyLimitMinutes)
        // 오늘 60분 안쪽이라 이유도 대기도 없다.
        val edited = (planSettingsEdit(boosted, defaultTo(45), today, now, null, asDefault = true) as SettingsEditPlan.Save).next
        assertEquals(60, edited.limit.dailyLimitMinutes)
        assertEquals(45, edited.defaultLimit.dailyLimitMinutes)
        assertEquals(45, settleSettings(edited, "2026-11-28", now).limit.dailyLimitMinutes)
        // 하드코어 중에는 내일부터 느슨해지는 것도 막는다.
        val locked = planSettingsEdit(boosted.copy(hardcoreMode = true), defaultTo(45), today, now, null, asDefault = true)
        assertTrue(locked is SettingsEditPlan.Rejected)
    }

    @Test
    fun `raising the default past today waits ten minutes and then stays`() {
        val boosted = raisedForToday()
        assertEquals(
            SettingsEditPlan.NeedsRaiseReason,
            planSettingsEdit(boosted, defaultTo(500), today, now, null, asDefault = true),
        )
        val queued = (planSettingsEdit(boosted, defaultTo(500), today, now, "주간으로", asDefault = true) as SettingsEditPlan.Save).next
        assertTrue(queued.limitRaiseRequest!!.keep)
        assertEquals(60, queued.limit.dailyLimitMinutes)
        val applied = settleSettings(queued, today, now + 2 * LIMIT_RAISE_DELAY_MILLIS)
        assertEquals(500, applied.limit.dailyLimitMinutes)
        assertNull(applied.limitBoostDate)
        assertNull(applied.limitBase)
        assertEquals(500, settleSettings(applied, "2026-11-28", now + 2 * LIMIT_RAISE_DELAY_MILLIS).limit.dailyLimitMinutes)
    }

    @Test
    fun `lowering the default applies at once and ends today's raise when it is not above it`() {
        val edited = (planSettingsEdit(raisedForToday(), defaultTo(60), today, now, null, asDefault = true) as SettingsEditPlan.Save).next
        assertEquals(60, edited.limit.dailyLimitMinutes)
        assertNull(edited.limitBoostDate)
        assertNull(edited.limitBase)
        val lowered = (planSettingsEdit(base, defaultTo(20), today, now, null, asDefault = true) as SettingsEditPlan.Save).next
        assertEquals(20, lowered.limit.dailyLimitMinutes)
    }

    @Test
    fun `the today field edits only the field for the mode`() {
        val weekly = LimitConfig(weeklyLimitMinutes = 840, frequency = LimitFrequency.WEEKLY)
        assertEquals(1200, weekly.withTodayMinutes(1200, 2).weeklyLimitMinutes)
        val byDay = LimitConfig(byDayMinutes = List(7) { 60 }, frequency = LimitFrequency.BY_DAY)
        assertEquals(listOf(60, 60, 90, 60, 60, 60, 60), byDay.withTodayMinutes(90, 2).byDayMinutes)
        assertEquals(90, byDay.withTodayMinutes(90, 2).todayMinutes(2))
    }

    @Test
    fun `turning hardcore on while waiting drops the raise`() {
        val queued = (planSettingsEdit(base, raiseTo(500), today, now, "이유") as SettingsEditPlan.Save).next
        val settled = settleSettings(queued.copy(hardcoreMode = true), today, now + LIMIT_RAISE_DELAY_MILLIS)
        assertEquals(30, settled.limit.dailyLimitMinutes)
        assertNull(settled.limitRaiseRequest)
    }

    @Test
    fun `cancelling is a plain edit and the request survives storage`() {
        val queued = (planSettingsEdit(base, raiseTo(500), today, now, "a, b; c") as SettingsEditPlan.Save).next
        val cancelled = planSettingsEdit(queued, { it.copy(limitRaiseRequest = null) }, today, now + 1_000L, null)
        assertNull((cancelled as SettingsEditPlan.Save).next.limitRaiseRequest)

        val request = queued.limitRaiseRequest!!
        assertEquals(request, decodeLimitRaiseRequest(encodeLimitRaiseRequest(request)))
        val kept = request.copy(keep = true)
        assertEquals(kept, decodeLimitRaiseRequest(encodeLimitRaiseRequest(kept)))
        // keep이 생기기 전에 저장된 3칸짜리는 오늘만 올리기로 읽힌다.
        val legacy = encodeLimitRaiseRequest(request).substringBeforeLast("")
        assertEquals(request, decodeLimitRaiseRequest(legacy))
        val log = listOf(LimitRaiseLogEntry(1L, "x, y"), LimitRaiseLogEntry(2L, ""))
        assertEquals(log, decodeLimitRaiseLog(encodeLimitRaiseLog(log)))
    }
}
