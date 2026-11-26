package com.tubelimiter.app.limit

import com.tubelimiter.app.usage.effectiveDate
import com.tubelimiter.app.usage.weekStartDate
import java.time.LocalDate
import java.time.ZoneId

/**
 * 주간 리포트: 새 주의 첫 확인 때 지난주(월~일, 4시 컷오프)를 한 번 돌아보게 한다 — 총 시청 시간과
 * 전주 대비, 가장 많이 본 날, 그 주에 한도를 올린 횟수와 이유. 대시보드를 열지 않아도 무너진 지점이
 * 보이게 하려는 것이다. 확장 `lib/weeklyReport.js`와 같은 규칙.
 */
data class WeeklyReport(
    /** 지난주 월요일. */
    val weekStart: LocalDate,
    val totalMillis: Long,
    val previousTotalMillis: Long,
    /** 가장 많이 본 날. 한 번도 안 봤으면 null. */
    val peakDate: LocalDate?,
    val peakMillis: Long,
    /** 그 주에 적용된 한도 올리기의 이유, 오래된 순. */
    val raiseReasons: List<String>,
)

/**
 * [today]가 속한 주의 **앞 주**를 정리한다. [usageByDate]는 날짜별 사용량(다른 기기 몫까지 합친 값),
 * [raiseLog]의 시각은 [zone] 기준 4시 컷오프 날짜로 주를 가른다. 두 주 모두 기록이 없으면 null —
 * 갓 설치했거나 쉬던 주에 빈 리포트를 띄우지 않는다.
 */
fun buildWeeklyReport(
    usageByDate: Map<String, Long>,
    raiseLog: List<LimitRaiseLogEntry>,
    today: LocalDate,
    zone: ZoneId = ZoneId.systemDefault(),
): WeeklyReport? {
    val weekStart = weekStartDate(today).minusWeeks(1)
    fun weekDays(start: LocalDate) = (0L until 7L).map { start.plusDays(it) }
    fun usage(date: LocalDate) = usageByDate[date.toString()] ?: 0L

    val days = weekDays(weekStart)
    val total = days.sumOf(::usage)
    val previous = weekDays(weekStart.minusWeeks(1)).sumOf(::usage)
    if (total == 0L && previous == 0L) return null

    val peak = days.maxByOrNull(::usage)?.takeIf { usage(it) > 0L }
    val weekEnd = weekStart.plusWeeks(1)
    val reasons = raiseLog.filter { entry ->
        // 4시 컷오프: 새벽 4시 전에 올린 건 전날 몫이다.
        val date = effectiveDate(entry.atMillis, zone)
        !date.isBefore(weekStart) && date.isBefore(weekEnd)
    }.map { it.reason }

    return WeeklyReport(weekStart, total, previous, peak, peak?.let(::usage) ?: 0L, reasons)
}
