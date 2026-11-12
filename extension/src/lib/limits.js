import { addDaysToDate, weekStartOf } from './time.js';

/**
 * dateStr 하루에 적용되는 한도(ms, 무제한은 Infinity).
 *
 * 주간 모드('weekly')는 "주간 한도 − 이번 주(월요일 시작) 앞 날짜들 사용량"을 그날 한도로
 * 돌려준다. 그러면 차단(오늘 사용 ≥ 오늘 한도 ⇔ 이번 주 누적 ≥ 주간 한도), 스트릭·히트맵 판정,
 * limit_history가 하루 단위 로직을 그대로 탄다. 한도를 넘긴 뒤 안 본 날은 0 ≤ 0이라 성공이다.
 * 안드로이드 limit/LimitRules.kt computeLimitMillis와 같은 규칙.
 *
 * usageByDate: { 'YYYY-MM-DD': ms } 날짜별 사용량(다른 기기 몫까지 합친 값이면 더 정확하다).
 * 주간 모드에서만 읽고, dateStr 당일 값은 쓰지 않는다.
 */
export function computeLimitForDate(settings, dateStr, usageByDate) {
  if (!settings) return 30 * 60 * 1000;
  if (settings.daily_limit_reset_frequency === 'weekly') {
    const weekly = settings.weekly_limit_ms;
    // daily_limit_ms와 같은 컨벤션: 0 · null · 미설정은 한도 없음.
    if (!weekly || weekly <= 0) return Infinity;
    return Math.max(0, weekly - usedEarlierThisWeek(dateStr, usageByDate));
  }
  if (settings.daily_limit_reset_frequency === 'by_day') {
    const dayOfWeek = new Date(dateStr + 'T00:00:00').getDay();
    const limit = settings.daily_limit_by_day?.[dayOfWeek];
    if (limit === undefined || limit === -1) return Infinity;
    return limit * 60 * 1000;
  }
  const ms = settings.daily_limit_ms;
  if (ms === undefined || ms === null || ms === 0) return Infinity;
  return ms;
}

/** dateStr이 속한 주(월요일 시작)에서 dateStr 앞 날짜들의 사용량 합. */
export function usedEarlierThisWeek(dateStr, usageByDate) {
  let total = 0;
  // 많아야 6일이다. 날짜 형식이 깨져도 문자열 비교가 끝나지 않는 일이 없게 횟수로도 묶는다.
  let date = weekStartOf(dateStr);
  for (let i = 0; i < 7 && date < dateStr; i++, date = addDaysToDate(date, 1)) {
    total += Number(usageByDate?.[date]) || 0;
  }
  return total;
}

/**
 * 화면에 보여줄 사용량과 한도. 주간 모드면 이번 주 누적과 주간 한도다 — 앞 날짜 사용량만큼 깎인
 * computeLimitForDate 값은 판정용이라 그대로 보여주면 "오늘 20분 / 한도 20분"처럼 읽힌다.
 * 남은 시간(한도 − 사용)은 어느 쪽으로 계산해도 같다. 안드로이드 limitProgress와 같은 규칙.
 */
export function limitProgress(settings, dateStr, todayUsedMs, usageByDate) {
  const weekly = settings?.weekly_limit_ms;
  if (settings?.daily_limit_reset_frequency === 'weekly' && weekly > 0) {
    return {
      usedMs: usedEarlierThisWeek(dateStr, usageByDate) + todayUsedMs,
      limitMs: weekly,
      weekly: true
    };
  }
  return {
    usedMs: todayUsedMs,
    limitMs: computeLimitForDate(settings, dateStr, usageByDate),
    weekly: false
  };
}

/**
 * Shorts 전용 일일 한도. 전체 한도(computeLimitForDate)와 완전히 독립이라, 전체 한도가 넉넉해도
 * Shorts만 따로 막을 수 있다 (서버 컬럼: settings.shorts_limit_ms — 브라우저 전용).
 *
 * 0 · null · 미설정은 전부 "한도 없음"(Infinity)이다. daily_limit_ms의 0 컨벤션과 같게 맞춰서
 * 스키마 기본값(0)으로 새로 붙은 컬럼이 기존 사용자를 갑자기 차단하지 않게 한다.
 * 음수는 저장될 일이 없지만(옵션 입력 min=0) 들어와도 "한도 없음"으로 접는다 — 음수 한도는
 * "즉시 항상 차단"이 되어버려 설정 실수 하나로 Shorts가 영구히 막힌다.
 *
 * 날짜를 받지 않는 이유: 요일별 오버라이드가 없다. 요일별로 다르게 하고 싶어지면 그때
 * daily_limit_by_day와 같은 모양의 컬럼을 따로 추가해야 한다.
 */
export function computeShortsLimit(settings) {
  const ms = settings?.shorts_limit_ms;
  if (ms === undefined || ms === null || ms <= 0) return Infinity;
  return ms;
}
