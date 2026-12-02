// 한도를 올리는 건 **10분 뒤에** 적용된다. 이유를 한 줄 적어야 요청할 수 있고, 기다리는 동안 언제든
// 취소할 수 있다. 내리는 건 지금처럼 바로 적용된다.
//
// 충동은 보통 몇 분이면 꺼지는데, 예전에는 누르는 순간 한도가 풀렸다. 적용된 올리기는 그날만 유지되거나
// (lib/limitBoost.js), 기본 한도 칸에서 올린 거면(keep) 새 기본 한도가 된다. 이유는 limit_raise_log에 쌓여 주간 리포트에 나온다. 안드로이드
// limit/LimitRaise.kt와 같은 규칙.

import { isHardcoreChangeAllowed } from './hardcoreLock.js';
import { pickLimit, planLimitBoost, revertExpiredBoost } from './limitBoost.js';
import { applyTaper } from './taper.js';

export const LIMIT_RAISE_DELAY_MS = 10 * 60 * 1000;
export const LIMIT_RAISE_LOG_CAPACITY = 30;

/** @param {{requested_at: number}} request */
export function raiseReadyAt(request) {
  return request.requested_at + LIMIT_RAISE_DELAY_MS;
}

/**
 * 시간이 지나서 바뀌어야 하는 것들을 정리한 설정: 어제 올린 한도는 되돌리고, 10분이 지난 올리기는
 * 적용하고(그날만), 감량 목표의 이번 주 예정치로 내린다(lib/taper.js). 대기 중에 하드코어를 켰으면
 * 올리기는 버린다. 바뀔 게 없으면 settings를 그대로(같은 객체로) 돌려준다 — 호출자가 ===로
 * "바뀌었나"를 본다.
 */
export function settleSettings(settings, today, nowMs) {
  // 감량 목표는 마지막에 — 되돌린 원래 한도·적용한 올리기 위에서 판정해야 한다.
  return applyTaper(settleRaise(revertExpiredBoost(settings, today), today, nowMs), today);
}

function settleRaise(current, today, nowMs) {
  const request = current?.limit_raise_request;
  if (!request || nowMs < raiseReadyAt(request)) return current;

  const log = (current.limit_raise_log || []).filter((entry) => entry.at !== request.requested_at);
  const raised = {
    ...current,
    ...pickLimit(request.limit),
    limit_raise_request: null,
    // at은 요청 시각이라 두 기기가 같은 요청을 적용해도 한 줄로 남는다.
    limit_raise_log: [...log, { at: request.requested_at, reason: request.reason }].slice(
      -LIMIT_RAISE_LOG_CAPACITY
    )
  };
  if (!isHardcoreChangeAllowed(current, raised).allowed) {
    return { ...current, limit_raise_request: null };
  }
  // 기본값으로 올린 거면 돌아갈 원래 한도가 없다 — 이미 오늘만 올려둔 게 있어도 같이 지운다.
  if (request.keep) return { ...raised, limit_boost_date: null, limit_base: null };
  return { ...raised, ...planLimitBoost(current, raised, today) };
}
