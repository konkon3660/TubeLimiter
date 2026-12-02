package com.tubelimiter.app.limit

import com.tubelimiter.app.data.Settings

/**
 * 한도를 **올리는 건 그날만** 적용된다. 내리는 건 계속 유지된다.
 *
 * 힘든 날 한도를 500분으로 올리면 그 값이 다음 날에도, 그다음 날에도 기본값으로 남아서
 * 하루 일탈이 계속 이어졌다. 그래서 올리는 저장은 원래 한도([Settings.limitBase])와 그날
 * 날짜([Settings.limitBoostDate])를 같이 남기고, 날짜가 지나면 원래 한도로 되돌린다. 다음 날도
 * 많이 보고 싶으면 그날 또 직접 올려야 한다.
 *
 * 하드코어와는 별개다. 하드코어는 올리는 것 자체를 막고, 이건 하드코어가 꺼져 있을 때 올린
 * 한도가 하루를 넘기지 않게 한다. 확장 `lib/limitBoost.js`와 같은 규칙.
 */

/**
 * [next]가 [previous]보다 실제로 더 볼 수 있게 하는가. 같은 방식이면 어느 요일 하루치라도
 * 커지는 것, 방식을 바꾸면 주 총량이 커지는 것이다 — 매일 30분을 주 210분으로 바꾸는 건 총량이
 * 같으니 영구 변경이다. 화면에 안 보이는 값(매일 모드에서 주간 한도 칸)을 바꾼 건 올린 게 아니다.
 */
fun raisesLimit(previous: LimitConfig, next: LimitConfig): Boolean =
    if (previous.frequency == next.frequency) {
        (0 until 7).any { effectiveLimitValue(next, it) > effectiveLimitValue(previous, it) }
    } else {
        weeklyCapacity(next) > weeklyCapacity(previous)
    }

/** 매일 새벽 4시에 돌아가는 기본 한도 — 오늘만 올려둔 게 있으면 그 원래 한도, 아니면 지금 한도. */
val Settings.defaultLimit: LimitConfig
    get() = limitBase.takeIf { limitBoostDate != null } ?: limit

/** "오늘만 올리기" 칸이 보여주는 값: 방식에 맞는 칸 하나(요일별이면 [todayIndex] 요일). */
fun LimitConfig.todayMinutes(todayIndex: Int): Int = when (frequency) {
    LimitFrequency.DAILY -> dailyLimitMinutes
    LimitFrequency.WEEKLY -> weeklyLimitMinutes
    LimitFrequency.BY_DAY -> byDayMinutes.getOrElse(todayIndex) { dailyLimitMinutes }
}

/** "오늘만 올리기" 칸에 적은 값을 넣은 한도. */
fun LimitConfig.withTodayMinutes(minutes: Int, todayIndex: Int): LimitConfig = when (frequency) {
    LimitFrequency.DAILY -> copy(dailyLimitMinutes = minutes)
    LimitFrequency.WEEKLY -> copy(weeklyLimitMinutes = minutes)
    LimitFrequency.BY_DAY ->
        copy(byDayMinutes = byDayMinutes.mapIndexed { index, value -> if (index == todayIndex) minutes else value })
}

/** 날짜가 지난 상향을 원래 한도로 되돌린 설정. 지나지 않았거나 상향이 없으면 그대로. */
fun Settings.withExpiredBoostReverted(todayKey: String): Settings {
    val boostDate = limitBoostDate ?: return this
    if (boostDate >= todayKey) return this
    return copy(limit = limitBase ?: limit, limitBoostDate = null, limitBase = null)
}

/**
 * 저장하려는 [next]에 상향 표식을 붙이거나 뗀다. 기준은 원래 한도다(이미 올린 날이면
 * [Settings.limitBase], 아니면 [previous]의 한도). 그보다 올라가면 오늘만, 아니면 영구 변경이라
 * 표식을 지운다 — 올린 날 다시 원래보다 낮게 내리면 그 값이 그대로 남는다.
 *
 * [previous]는 [withExpiredBoostReverted]를 거친 값이어야 한다. 안 그러면 어제 올린 한도를 그대로
 * 둔 채 다른 설정만 바꿔도 "오늘 올렸다"로 다시 잡혀 상향이 하루 더 연장된다.
 */
fun planLimitBoost(previous: Settings, next: Settings, todayKey: String): Settings {
    val base = previous.limitBase.takeIf { previous.limitBoostDate != null } ?: previous.limit
    return if (raisesLimit(base, next.limit)) {
        next.copy(limitBoostDate = todayKey, limitBase = base)
    } else {
        next.copy(limitBoostDate = null, limitBase = null)
    }
}
