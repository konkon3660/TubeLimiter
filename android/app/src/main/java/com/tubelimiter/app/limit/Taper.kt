package com.tubelimiter.app.limit

import com.tubelimiter.app.data.Settings
import com.tubelimiter.app.usage.weekStartDate
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 점진적 감량 목표: "8주 안에 500분 → 120분"처럼 정해 두면 매주 월요일(4시 컷오프)마다 같은 양씩 한도가
 * 내려간다. 한 번에 확 줄였다가 사흘 만에 포기하는 걸 막으려는 기능이다. 내리기는 영구라("오늘만"
 * 규칙과 무관하게) 정한 날이 오면 그냥 내려간다 — 직접 더 낮춘 값은 건드리지 않는다.
 *
 * 매일 같음·주간 모드만 대상이다(요일별은 값이 일곱 개라 한 줄로 내릴 수 없다). 목표를 정할 때의
 * 모드가 아니면 아무것도 하지 않는다. 확장 `lib/taper.js`와 같은 규칙.
 */

val TAPER_WEEK_PRESETS = listOf(4, 8, 12)

/** [startWeek]는 시작한 주의 월요일 날짜 키. 분은 [frequency]의 단위(하루 분 또는 한 주 분)다. */
data class TaperGoal(
    val frequency: LimitFrequency,
    val startMinutes: Int,
    val targetMinutes: Int,
    val weeks: Int,
    val startWeek: String,
)

/** [today]가 속한 주에 적용될 한도(분). 시작 주는 시작값, [TaperGoal.weeks]주 뒤부터는 목표값. */
fun TaperGoal.scheduledMinutes(today: LocalDate): Int {
    val start = runCatching { LocalDate.parse(startWeek) }.getOrNull() ?: return startMinutes
    val elapsed = ChronoUnit.WEEKS.between(start, weekStartDate(today)).toInt().coerceIn(0, weeks.coerceAtLeast(1))
    val span = startMinutes - targetMinutes
    return startMinutes - Math.round(span.toDouble() * elapsed / weeks.coerceAtLeast(1)).toInt()
}

/** 지금 한도(분)로 목표를 시작한다. 지금 한도가 목표보다 낮거나 같으면 시작할 게 없어 null. */
fun startTaper(limit: LimitConfig, targetMinutes: Int, weeks: Int, today: LocalDate): TaperGoal? {
    val current = taperedValue(limit) ?: return null
    if (targetMinutes <= 0 || weeks <= 0) return null
    if (current in 1..targetMinutes) return null
    // 무제한(0 이하)에서 시작하면 첫 주부터 목표로 간다 — 줄여 갈 출발점이 없다.
    val startMinutes = if (current <= 0) targetMinutes else current
    return TaperGoal(limit.frequency, startMinutes, targetMinutes, weeks, weekStartDate(today).toString())
}

/** 감량 대상 값. 요일별 모드는 대상이 아니라 null. */
private fun taperedValue(limit: LimitConfig): Int? = when (limit.frequency) {
    LimitFrequency.DAILY -> limit.dailyLimitMinutes
    LimitFrequency.WEEKLY -> limit.weeklyLimitMinutes
    LimitFrequency.BY_DAY -> null
}

private fun LimitConfig.loweredTo(goal: TaperGoal, minutes: Int): LimitConfig {
    if (frequency != goal.frequency) return this
    val value = taperedValue(this) ?: return this
    // 0 이하는 무제한이라 어떤 값보다도 느슨하다.
    if (value in 1..minutes) return this
    return when (frequency) {
        LimitFrequency.DAILY -> copy(dailyLimitMinutes = minutes)
        LimitFrequency.WEEKLY -> copy(weeklyLimitMinutes = minutes)
        LimitFrequency.BY_DAY -> this
    }
}

/**
 * 이번 주 예정치보다 높으면 내린다. 오늘만 올려 둔 날이면 내일 돌아갈 원래 한도([Settings.limitBase])를
 * 내린다 — 오늘 올린 한도는 그날만이라 그대로 둔다. 바뀔 게 없으면 [settings] 그대로.
 */
fun applyTaper(settings: Settings, today: LocalDate): Settings {
    val goal = settings.taperGoal ?: return settings
    val minutes = goal.scheduledMinutes(today)
    val base = settings.limitBase
    return if (settings.limitBoostDate != null && base != null) {
        base.loweredTo(goal, minutes).let { if (it == base) settings else settings.copy(limitBase = it) }
    } else {
        settings.limit.loweredTo(goal, minutes).let { if (it == settings.limit) settings else settings.copy(limit = it) }
    }
}
