package com.tubelimiter.app.limit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 같은 상황을 extension/test/sessionWindow.test.js가 덮는다 — 한쪽만 바뀌면 폰과 PC의 창이 갈라진다.
class SessionWindowTest {

    private val minute = 60_000L
    private val window = 300 // 5시간

    @Test
    fun `watching opens a window at the moment watching started`() {
        val opened = advanceSessionWindow(null, nowMillis = 10 * minute, watchedMillis = minute, windowMinutes = window)
        assertEquals(SessionWindow(startMillis = 9 * minute, usedMillis = minute), opened)
        // 안 본 틱은 창을 열지 않는다.
        assertNull(advanceSessionWindow(null, 10 * minute, 0L, window))
    }

    @Test
    fun `an open window keeps adding and an ended one is replaced`() {
        val open = SessionWindow(startMillis = 0L, usedMillis = 30 * minute)
        assertEquals(open.copy(usedMillis = 31 * minute), advanceSessionWindow(open, 60 * minute, minute, window))
        // 5시간이 지나면 그 창은 끝나고, 다음에 본 시간부터 새 창이다.
        val after = advanceSessionWindow(open, 301 * minute, minute, window)
        assertEquals(SessionWindow(startMillis = 300 * minute, usedMillis = minute), after)
        // 끝난 창은 안 보고 있어도 버린다.
        assertNull(advanceSessionWindow(open, 301 * minute, 0L, window))
    }

    @Test
    fun `the limit is reached only inside the window and only when switched on`() {
        val used = SessionWindow(startMillis = 0L, usedMillis = 120 * minute)
        assertTrue(used.limitReached(nowMillis = 200 * minute, windowMinutes = window, limitMinutes = 120))
        assertFalse(used.limitReached(200 * minute, window, limitMinutes = 121))
        // 창이 끝나면 풀린다.
        assertFalse(used.limitReached(300 * minute, window, limitMinutes = 120))
        // 0 = 꺼짐.
        assertFalse(used.limitReached(200 * minute, window, limitMinutes = 0))
        assertFalse((null as SessionWindow?).limitReached(200 * minute, window, 120))
    }

    @Test
    fun `a session block is a limit block - an emergency pass gets through it`() {
        val inputs = BlockInputs(usedMillis = 0L, limitMillis = UNLIMITED_MILLIS, sessionLimitReached = true)
        assertEquals(BlockReason.SESSION_LIMIT, inputs.blockReason())
        assertNull(inputs.copy(emergencyActive = true).blockReason())
        // 일일 한도도 찼으면 더 오래 가는 쪽을 보여준다.
        assertEquals(BlockReason.USAGE_LIMIT, inputs.copy(usedMillis = 1L, limitMillis = 1L).blockReason())
    }
}
