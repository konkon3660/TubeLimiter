package com.tubelimiter.app.limit

/**
 * 연속 시청 제한 — Claude의 "5시간 창"과 같은 방식이다. 처음 보기 시작한 순간 창이 열리고,
 * 창이 열려 있는 동안 본 시간이 [SessionLimit.limitMinutes]에 닿으면 창이 닫힐 때까지 막는다.
 * 창이 끝나면 다음에 보기 시작할 때 새 창이 열린다.
 *
 * 일일·주간 한도와는 따로 걸리고, 먼저 닿는 쪽이 막는다. 하루 한도를 500분으로 올려 둬도
 * 몰아 보기는 여기서 끊긴다. **기기별로** 센다(폰과 PC가 각자의 창을 가진다) — 서버 왕복 없이
 * 정확하게 세려는 선택이다. 확장 `lib/sessionWindow.js`와 같은 규칙.
 */

const val DEFAULT_SESSION_WINDOW_MINUTES = 300
val SESSION_WINDOW_PRESETS_MINUTES = listOf(120, 180, 300)
val SESSION_LIMIT_PRESETS_MINUTES = listOf(60, 90, 120, 180)

/** 열려 있는 창 하나. [usedMillis]는 창이 열린 뒤 본 시간이다. */
data class SessionWindow(val startMillis: Long, val usedMillis: Long)

fun SessionWindow.endMillis(windowMinutes: Int): Long = startMillis + minutesToMillis(windowMinutes)

/**
 * 틱 하나만큼 창을 진행한다. 끝난 창은 버리고, 열린 창이 없을 때 본 시간이 있으면 그 시간이
 * 시작된 시점([nowMillis] − [watchedMillis])에 새 창을 연다.
 */
fun advanceSessionWindow(
    previous: SessionWindow?,
    nowMillis: Long,
    watchedMillis: Long,
    windowMinutes: Int,
): SessionWindow? {
    val open = previous?.takeIf { nowMillis < it.endMillis(windowMinutes) }
    if (watchedMillis <= 0L) return open
    return open?.copy(usedMillis = open.usedMillis + watchedMillis)
        ?: SessionWindow(startMillis = nowMillis - watchedMillis, usedMillis = watchedMillis)
}

/** 창 안에서 본 시간이 한도에 닿았는가. [limitMinutes]가 0 이하면 이 제한은 꺼져 있다. */
fun SessionWindow?.limitReached(nowMillis: Long, windowMinutes: Int, limitMinutes: Int): Boolean =
    this != null &&
        limitMinutes > 0 &&
        nowMillis < endMillis(windowMinutes) &&
        usedMillis >= minutesToMillis(limitMinutes)
