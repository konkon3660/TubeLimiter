package com.tubelimiter.app.limit

import com.tubelimiter.app.data.Settings
import java.time.LocalDate

/**
 * 한도를 올리는 건 **10분 뒤에** 적용된다. 이유를 한 줄 적어야 요청할 수 있고, 기다리는 동안 언제든
 * 취소할 수 있다. 내리는 건 지금처럼 바로 적용된다.
 *
 * 충동은 보통 몇 분이면 꺼지는데, 예전에는 누르는 순간 한도가 풀렸다. 적용된 올리기는 그날만
 * 유지되거나([planLimitBoost]), 기본 한도 칸에서 올린 거면([LimitRaiseRequest.keep]) 새 기본 한도가 된다. 이유는 [Settings.limitRaiseLog]에 쌓여 주간 리포트에 나온다.
 * 확장 `lib/limitRaise.js`와 같은 규칙.
 */

const val LIMIT_RAISE_DELAY_MILLIS = 10 * 60 * 1000L
const val LIMIT_RAISE_LOG_CAPACITY = 30

/**
 * 기다리는 중인 올리기. [limit]은 적용될 한도 전체다. [keep]이면(기본 한도 칸에서 올림) 적용된 뒤 그대로
 * 기본 한도가 되고, 아니면(오늘만 올리기) 그날만 쓰고 기본 한도로 돌아간다.
 */
data class LimitRaiseRequest(
    val limit: LimitConfig,
    val reason: String,
    val requestedAtMillis: Long,
    val keep: Boolean = false,
) {
    val readyAtMillis: Long get() = requestedAtMillis + LIMIT_RAISE_DELAY_MILLIS
}

/** 적용된 올리기 하나. [atMillis]는 요청 시각이라 두 기기가 같은 요청을 적용해도 한 줄로 남는다. */
data class LimitRaiseLogEntry(val atMillis: Long, val reason: String)

/** 저장 관문의 결론. */
sealed interface SettingsEditPlan {
    /** 올리기인데 이유가 없다 — 화면이 이유를 물어보고 다시 부른다. */
    data object NeedsRaiseReason : SettingsEditPlan

    data class Rejected(val violations: List<HardcoreViolation>) : SettingsEditPlan

    /** [next]를 저장한다. [raiseQueued]면 한도는 그대로고 올리기 요청만 남았다. */
    data class Save(val next: Settings, val raiseQueued: Boolean) : SettingsEditPlan
}

/**
 * 설정 편집 하나를 판정한다 — [com.tubelimiter.app.sync.SyncRepository.saveSettings]가 그대로 따른다.
 *
 * 순서가 계약이다: (1) 지난 상향·끝난 대기를 먼저 정리하고, (2) 그 위에 편집을 얹은 뒤, (3) 하드코어를
 * **요청한 값 그대로** 판정한다 — 막힐 올리기에 이유를 적게 하거나 10분 기다리게 하지 않는다. (4)
 * 올리기면 이유를 요구하고, (5) 한도는 그대로 두고 요청만 남기고, (6) 오늘만 표식을 붙인다.
 *
 * [asDefault]면 [transform]이 만든 한도는 **기본 한도**다(매일 새벽 4시에 돌아갈 값). 지금 한도보다 올라가면
 * 똑같이 이유·10분을 거쳐 기본값이 되고, 아니면 바로 기본값이 된다. 오늘만 올려둔 한도가 새 기본값보다 아직
 * 느슨하면 오늘은 그대로 두고 돌아갈 값만 바꾼다 — 오늘 한도는 이미 이유·10분을 거친 값이라, 그 안쪽에서
 * 기본값을 바꿔도 지금 더 볼 수 있게 되는 건 없다.
 */
fun planSettingsEdit(
    stored: Settings,
    transform: (Settings) -> Settings,
    todayKey: String,
    nowMillis: Long,
    raiseReason: String?,
    asDefault: Boolean = false,
): SettingsEditPlan {
    val current = settleSettings(stored, todayKey, nowMillis)
    val edited = transform(current)
    val check = isHardcoreChangeAllowed(current, edited)
    if (!check.allowed) return SettingsEditPlan.Rejected(check.violations)
    // 기본 한도는 오늘 한도가 아니라 지금 기본값과도 견준다 — 하드코어 중에 내일부터 느슨해지는 것도 막는다.
    if (asDefault) {
        val againstDefault = isHardcoreChangeAllowed(current.copy(limit = current.defaultLimit), edited)
        if (!againstDefault.allowed) return SettingsEditPlan.Rejected(againstDefault.violations)
    }

    val raising = raisesLimit(current.limit, edited.limit)
    if (raising && raiseReason.isNullOrBlank()) return SettingsEditPlan.NeedsRaiseReason

    if (raising) {
        val queued = edited.copy(
            limit = current.limit,
            limitRaiseRequest = LimitRaiseRequest(edited.limit, raiseReason.orEmpty().trim(), nowMillis, keep = asDefault),
        )
        return SettingsEditPlan.Save(planLimitBoost(current, queued, todayKey), raiseQueued = true)
    }
    if (!asDefault) return SettingsEditPlan.Save(planLimitBoost(current, edited, todayKey), raiseQueued = false)

    val keepsToday = current.limitBoostDate != null &&
        current.limit.frequency == edited.limit.frequency &&
        raisesLimit(edited.limit, current.limit)
    val next = if (keepsToday) {
        edited.copy(limit = current.limit, limitBase = edited.limit, limitBoostDate = current.limitBoostDate)
    } else {
        edited.copy(limitBoostDate = null, limitBase = null)
    }
    return SettingsEditPlan.Save(next, raiseQueued = false)
}

/**
 * 시간이 지나서 바뀌어야 하는 것들을 정리한 설정: 어제 올린 한도는 되돌리고, 10분이 지난 올리기는
 * 적용하고(그날만), 감량 목표의 이번 주 예정치로 내린다([applyTaper]). 대기 중에 하드코어를 켰으면
 * 올리기는 버린다. 바뀔 게 없으면 [stored] 그대로다.
 * 감시 서비스가 매 틱 이걸로 판정하고, 달라졌으면 저장한다.
 */
fun settleSettings(stored: Settings, todayKey: String, nowMillis: Long): Settings {
    val settled = settleRaise(stored.withExpiredBoostReverted(todayKey), todayKey, nowMillis)
    // 감량 목표의 이번 주 예정치는 마지막에 — 되돌린 원래 한도·적용한 올리기 위에서 판정해야 한다.
    return runCatching { LocalDate.parse(todayKey) }.getOrNull()?.let { applyTaper(settled, it) } ?: settled
}

private fun settleRaise(current: Settings, todayKey: String, nowMillis: Long): Settings {
    val request = current.limitRaiseRequest ?: return current
    if (nowMillis < request.readyAtMillis) return current

    val entry = LimitRaiseLogEntry(request.requestedAtMillis, request.reason)
    val raised = current.copy(
        limit = request.limit,
        limitRaiseRequest = null,
        limitRaiseLog = (current.limitRaiseLog.filter { it.atMillis != entry.atMillis } + entry)
            .takeLast(LIMIT_RAISE_LOG_CAPACITY),
    )
    if (!isHardcoreChangeAllowed(current, raised).allowed) return current.copy(limitRaiseRequest = null)
    // 기본값으로 올린 거면 돌아갈 원래 한도가 없다 — 이미 오늘만 올려둔 게 있어도 같이 지운다.
    return if (request.keep) raised.copy(limitBoostDate = null, limitBase = null) else planLimitBoost(current, raised, todayKey)
}
