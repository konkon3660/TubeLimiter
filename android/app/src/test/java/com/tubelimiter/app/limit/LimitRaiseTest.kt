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
        val log = listOf(LimitRaiseLogEntry(1L, "x, y"), LimitRaiseLogEntry(2L, ""))
        assertEquals(log, decodeLimitRaiseLog(encodeLimitRaiseLog(log)))
    }
}
