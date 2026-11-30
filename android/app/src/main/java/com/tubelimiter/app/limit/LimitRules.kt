package com.tubelimiter.app.limit

import com.tubelimiter.app.usage.dayIndex
import com.tubelimiter.app.usage.weekStartDate
import java.time.LocalDate

const val DEFAULT_LIMIT_MINUTES = 30
val LIMIT_PRESETS_MINUTES = listOf(15, 30, 60, 90, 120)

/** 일일 기본값 7일치. 서버 `weekly_limit_ms` 기본값(12600000)과 같아야 한다. */
const val DEFAULT_WEEKLY_LIMIT_MINUTES = DEFAULT_LIMIT_MINUTES * 7
val WEEKLY_LIMIT_PRESETS_MINUTES = listOf(120, 210, 300, 420, 600)

/** Stand-in for the extension's `Infinity`. */
const val UNLIMITED_MILLIS = Long.MAX_VALUE

/** Sentinel used inside [LimitConfig.byDayMinutes], matching the extension's `-1`. */
const val UNLIMITED_MINUTES = -1

enum class LimitFrequency { DAILY, BY_DAY, WEEKLY }

data class LimitConfig(
    val dailyLimitMinutes: Int = DEFAULT_LIMIT_MINUTES,
    /** Indexed Sunday=0 … Saturday=6. */
    val byDayMinutes: List<Int> = List(7) { DEFAULT_LIMIT_MINUTES },
    /** 한 주(월요일 시작, 4시 컷오프) 총량. 0 이하 = 한도 없음 — [dailyLimitMinutes]와 같은 컨벤션. */
    val weeklyLimitMinutes: Int = DEFAULT_WEEKLY_LIMIT_MINUTES,
    val frequency: LimitFrequency = LimitFrequency.DAILY,
)

fun minutesToMillis(minutes: Int): Long = minutes * 60_000L

/**
 * 한도 방식을 바꾼다. 새 방식 칸에는 **지금 한 주에 볼 수 있는 총량**을 그대로 옮겨 담는다 — 그 칸에 있던
 * 초기값(주간 3시간 30분 등)이 그대로 진짜 한도가 되면 안 된다(하루 2시간이던 사람이 주간으로 바꾸자마자
 * 주 3시간 30분으로 깎였고, 그걸 되올리면 "오늘만 올리기"라 매일 새벽 되돌아갔다). 총량이 같으니 올리기도
 * 내리기도 아니다. 7로 나누어 떨어지지 않으면 내림 — 올리기로 잡히지 않게. 확장 `switchLimitMode`와 같은 규칙.
 */
fun LimitConfig.switchedTo(target: LimitFrequency): LimitConfig {
    if (target == frequency) return this
    val week = weeklyCapacity(this)
    val unlimited = week == Long.MAX_VALUE
    // 일일 0은 "무제한"이라 0으로 떨어지면 안 된다.
    val perDay = if (unlimited) 0 else (week / 7).toInt().coerceAtLeast(1)
    return when (target) {
        LimitFrequency.WEEKLY -> copy(frequency = target, weeklyLimitMinutes = if (unlimited) 0 else week.toInt())
        LimitFrequency.DAILY -> copy(frequency = target, dailyLimitMinutes = perDay)
        LimitFrequency.BY_DAY -> {
            val day = when {
                unlimited -> UNLIMITED_MINUTES
                frequency == LimitFrequency.DAILY -> dailyLimitMinutes
                else -> perDay
            }
            copy(frequency = target, byDayMinutes = List(7) { day })
        }
    }
}

fun isUnlimited(limitMillis: Long): Boolean = limitMillis == UNLIMITED_MILLIS

/**
 * [date] 하루에 적용되는 한도.
 *
 * 주간 모드는 "주간 한도 − 이번 주 앞 날짜들 사용량"을 그날 한도로 돌려준다. 그러면 차단(오늘
 * 사용 ≥ 오늘 한도 ⇔ 이번 주 누적 ≥ 주간 한도), 스트릭·히트맵 판정, 한도 기록이 하루 단위 로직을
 * 그대로 탄다. 한도를 넘긴 뒤 아무것도 안 본 날은 0 ≤ 0이라 성공이다 — 안 쓴 날은 성공이라는
 * 롤오버 규칙과 같다. 확장 `lib/limits.js` `computeLimitForDate`와 같은 규칙.
 *
 * [usageByDate]는 날짜별 사용량(다른 기기 몫까지 합친 값이면 더 정확하다)이고 주간 모드에서만
 * 읽는다. [date] 당일 값은 안 쓴다.
 */
fun computeLimitMillis(config: LimitConfig, date: LocalDate, usageByDate: Map<String, Long>): Long = when (config.frequency) {
    LimitFrequency.BY_DAY -> {
        val minutes = config.byDayMinutes.getOrNull(dayIndex(date))
        if (minutes == null || minutes == UNLIMITED_MINUTES) UNLIMITED_MILLIS else minutesToMillis(minutes)
    }

    // The extension treats a zero daily limit as "no limit" rather than "block everything".
    LimitFrequency.DAILY ->
        if (config.dailyLimitMinutes <= 0) UNLIMITED_MILLIS else minutesToMillis(config.dailyLimitMinutes)

    LimitFrequency.WEEKLY ->
        if (config.weeklyLimitMinutes <= 0) {
            UNLIMITED_MILLIS
        } else {
            (minutesToMillis(config.weeklyLimitMinutes) - usedEarlierThisWeek(date, usageByDate)).coerceAtLeast(0L)
        }
}

/** [date]가 속한 주(월요일 시작)에서 [date] 앞 날짜들의 사용량 합. */
fun usedEarlierThisWeek(date: LocalDate, usageByDate: Map<String, Long>): Long =
    generateSequence(weekStartDate(date)) { it.plusDays(1) }
        .takeWhile { it.isBefore(date) }
        .sumOf { usageByDate[it.toString()] ?: 0L }

/**
 * 화면·알림·차단 화면에 보여줄 사용량과 한도. 주간 모드면 이번 주 누적과 주간 한도다 — 앞 날짜
 * 사용량만큼 깎인 [computeLimitMillis]는 판정용이라 그대로 보여주면 "오늘 20분 / 한도 20분"처럼
 * 읽힌다. 남은 시간(한도 − 사용)은 어느 쪽으로 계산해도 같다.
 */
data class LimitProgress(val usedMillis: Long, val limitMillis: Long, val weekly: Boolean)

fun limitProgress(
    config: LimitConfig,
    date: LocalDate,
    todayUsedMillis: Long,
    usageByDate: Map<String, Long>,
): LimitProgress =
    if (config.frequency == LimitFrequency.WEEKLY && config.weeklyLimitMinutes > 0) {
        LimitProgress(
            usedMillis = usedEarlierThisWeek(date, usageByDate) + todayUsedMillis,
            limitMillis = minutesToMillis(config.weeklyLimitMinutes),
            weekly = true,
        )
    } else {
        LimitProgress(todayUsedMillis, computeLimitMillis(config, date, usageByDate), weekly = false)
    }

data class LimitState(
    val usedMillis: Long,
    val limitMillis: Long,
    val inForeground: Boolean,
)

fun LimitState.isOverLimit(): Boolean = !isUnlimited(limitMillis) && usedMillis >= limitMillis

fun LimitState.remainingMillis(): Long =
    if (isUnlimited(limitMillis)) UNLIMITED_MILLIS else (limitMillis - usedMillis).coerceAtLeast(0L)
