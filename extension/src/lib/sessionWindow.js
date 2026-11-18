// 연속 시청 제한 — Claude의 "5시간 창"과 같은 방식이다. 처음 보기 시작한 순간 창이 열리고, 창이
// 열려 있는 동안 본 시간이 session_limit_minutes에 닿으면 창이 닫힐 때까지 막는다. 창이 끝나면
// 다음에 보기 시작할 때 새 창이 열린다.
//
// 일일·주간 한도와는 따로 걸리고, 먼저 닿는 쪽이 막는다. **기기별로** 센다(이 브라우저의 창은
// chrome.storage의 sessionWindow에만 있다). 안드로이드 limit/SessionWindow.kt와 같은 규칙.

export const DEFAULT_SESSION_WINDOW_MINUTES = 300;

const MINUTE_MS = 60 * 1000;

/** @returns {number} 창이 닫히는 시각(ms). */
export function sessionWindowEnd(window, windowMinutes) {
  return window.startMs + windowMinutes * MINUTE_MS;
}

/**
 * 추적 구간 하나만큼 창을 진행한다. 끝난 창은 버리고, 열린 창이 없을 때 본 시간이 있으면 그 시간이
 * 시작된 시점(now − watchedMs)에 새 창을 연다.
 *
 * @param {{startMs: number, usedMs: number}|null|undefined} previous
 * @returns {{startMs: number, usedMs: number}|null}
 */
export function advanceSessionWindow(previous, nowMs, watchedMs, windowMinutes) {
  const open = previous && nowMs < sessionWindowEnd(previous, windowMinutes) ? previous : null;
  if (!(watchedMs > 0)) return open;
  return open
    ? { startMs: open.startMs, usedMs: open.usedMs + watchedMs }
    : { startMs: nowMs - watchedMs, usedMs: watchedMs };
}

/** 창 안에서 본 시간이 한도에 닿았는가. limitMinutes가 0 이하면 이 제한은 꺼져 있다. */
export function sessionLimitReached(window, nowMs, windowMinutes, limitMinutes) {
  return (
    !!window &&
    limitMinutes > 0 &&
    nowMs < sessionWindowEnd(window, windowMinutes) &&
    window.usedMs >= limitMinutes * MINUTE_MS
  );
}
