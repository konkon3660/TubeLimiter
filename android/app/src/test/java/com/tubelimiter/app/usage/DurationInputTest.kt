package com.tubelimiter.app.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// 같은 입력을 extension/test/duration.test.js가 덮는다.
class DurationInputTest {

    @Test
    fun `reads times the way people write them`() {
        assertEquals(150, parseDurationMinutes("150"))
        assertEquals(150, parseDurationMinutes("2:30"))
        assertEquals(150, parseDurationMinutes("2시간 30분"))
        assertEquals(120, parseDurationMinutes("2시간"))
        assertEquals(30, parseDurationMinutes("30분"))
        assertEquals(150, parseDurationMinutes("2h 30m"))
        assertEquals(150, parseDurationMinutes("2.5시간"))
        assertEquals(2000, parseDurationMinutes(" 33시간 20분 "))
        assertEquals(0, parseDurationMinutes("0"))
    }

    @Test
    fun `unlimited is -1 and gibberish is null`() {
        assertEquals(-1, parseDurationMinutes("무제한"))
        assertEquals(-1, parseDurationMinutes("-1"))
        assertNull(parseDurationMinutes(""))
        assertNull(parseDurationMinutes("두시간"))
        assertNull(parseDurationMinutes("2:75"))
    }
}
