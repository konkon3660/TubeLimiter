// 주간 리포트: 새 주의 첫 확인 때 지난주(월~일, 4시 컷오프)를 한 번 돌아보게 한다 — 총 시청 시간과 전주
// 대비, 가장 많이 본 날, 그 주에 한도를 올린 횟수와 이유. 안드로이드 limit/WeeklyReport.kt와 같은 규칙.

import { addDaysToDate, formatDate, weekStartOf } from './time.js';

const DAY_CUTOFF_HOURS = 4;

/** 시각(ms)을 4시 컷오프 날짜로. lib/time.js getTodayDate와 같은 기준. */
function effectiveDateOf(ms) {
  return formatDate(new Date(ms - DAY_CUTOFF_HOURS * 60 * 60 * 1000));
}

/**
 * today가 속한 주의 앞 주를 정리한다. usageByDate는 날짜별 사용량(다른 기기 몫까지 합친 값). 두 주 모두
 * 기록이 없으면 null — 갓 설치했거나 쉬던 주에 빈 리포트를 띄우지 않는다.
 *
 * @returns {{weekStart: string, totalMs: number, previousTotalMs: number, peakDate: string|null,
 *   peakMs: number, raiseReasons: string[]}|null}
 */
export function buildWeeklyReport(usageByDate, raiseLog, today) {
  const weekStart = addDaysToDate(weekStartOf(today), -7);
  const days = (start) => Array.from({ length: 7 }, (_, i) => addDaysToDate(start, i));
  const usage = (date) => Number(usageByDate?.[date]) || 0;

  const lastWeek = days(weekStart);
  const totalMs = lastWeek.reduce((sum, date) => sum + usage(date), 0);
  const previousTotalMs = days(addDaysToDate(weekStart, -7)).reduce(
    (sum, date) => sum + usage(date),
    0
  );
  if (totalMs === 0 && previousTotalMs === 0) return null;

  const peakDate = lastWeek.reduce((best, date) => (usage(date) > usage(best) ? date : best));
  const weekEnd = addDaysToDate(weekStart, 7);
  const raiseReasons = (raiseLog || [])
    .filter((entry) => {
      const date = effectiveDateOf(entry.at);
      return date >= weekStart && date < weekEnd;
    })
    .map((entry) => entry.reason);

  return {
    weekStart,
    totalMs,
    previousTotalMs,
    peakDate: usage(peakDate) > 0 ? peakDate : null,
    peakMs: usage(peakDate),
    raiseReasons
  };
}
