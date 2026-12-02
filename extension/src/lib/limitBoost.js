// 한도를 **올리는 건 그날만** 적용된다. 내리는 건 계속 유지된다.
//
// 힘든 날 한도를 500분으로 올리면 그 값이 다음 날에도 기본값으로 남아 하루 일탈이 계속 이어졌다.
// 그래서 올리는 저장은 원래 한도(limit_base)와 그날 날짜(limit_boost_date)를 같이 남기고, 날짜가
// 지나면 원래 한도로 되돌린다. 하드코어와는 별개다 — 하드코어는 올리는 것 자체를 막고, 이건
// 하드코어가 꺼져 있을 때 올린 한도가 하루를 넘기지 않게 한다. 안드로이드 limit/LimitBoost.kt와
// 같은 규칙.

import { raisesLimit, weekCapacity } from './hardcoreLock.js';

/** 한도를 이루는 네 컬럼. limit_base에도 이 모양 그대로 들어간다(안드로이드 encodeLimitColumns). */
export const LIMIT_FIELDS = Object.freeze([
  'daily_limit_ms',
  'daily_limit_by_day',
  'daily_limit_reset_frequency',
  'weekly_limit_ms'
]);

export function pickLimit(settings) {
  const limit = {};
  for (const field of LIMIT_FIELDS) {
    if (settings?.[field] !== undefined) limit[field] = settings[field];
  }
  return limit;
}

/**
 * 한도 방식을 바꿀 때 새 방식 칸에 넣을 값. 지금 한 주에 볼 수 있는 총량을 그대로 옮긴다 — 그 칸에 있던
 * 초기값(주간 3시간 30분 등)이 그대로 진짜 한도가 되면 안 된다(하루 2시간이던 사람이 주간으로 바꾸자마자
 * 주 3시간 30분으로 깎였고, 그걸 되올리면 "오늘만 올리기"라 매일 새벽 되돌아갔다). 총량이 같으니 올리기도
 * 내리기도 아니다. 7로 나누어 떨어지지 않으면 내림 — 올리기로 잡히지 않게. 안드로이드 LimitRules.kt
 * switchedTo와 같은 규칙.
 */
export function switchLimitMode(settings, mode) {
  const from = settings?.daily_limit_reset_frequency || 'daily';
  if (from === mode) return { ...settings };
  const week = weekCapacity(settings || {});
  const unlimited = !Number.isFinite(week);
  // 일일 0은 "무제한"이라 0으로 떨어지면 안 된다.
  const perDay = unlimited ? 0 : Math.max(1, Math.floor(week / 7));
  const next = { ...settings, daily_limit_reset_frequency: mode };
  if (mode === 'weekly') {
    next.weekly_limit_ms = unlimited ? 0 : week * 60000;
  } else if (mode === 'daily') {
    next.daily_limit_ms = perDay * 60000;
  } else {
    const day = unlimited ? -1 : from === 'daily' ? settings.daily_limit_ms / 60000 : perDay;
    next.daily_limit_by_day = Object.fromEntries(
      [0, 1, 2, 3, 4, 5, 6].map((d) => [String(d), day])
    );
  }
  return next;
}

/**
 * 매일 새벽 4시에 돌아가는 기본 한도를 얹은 설정 — 오늘만 올려둔 게 있으면 그 원래 한도, 아니면 지금 한도.
 * 안드로이드 LimitBoost.kt defaultLimit.
 */
export function defaultLimit(settings) {
  return settings?.limit_boost_date && settings?.limit_base
    ? { ...settings, ...pickLimit(settings.limit_base) }
    : settings;
}

/** "오늘만 올리기" 칸이 보여주는 값(분): 방식에 맞는 칸 하나(요일별이면 dayIndex 요일). */
export function todayLimitMinutes(settings, dayIndex) {
  switch (settings?.daily_limit_reset_frequency) {
    case 'weekly':
      return (settings.weekly_limit_ms || 0) / 60000;
    case 'by_day':
      return (
        settings.daily_limit_by_day?.[String(dayIndex)] ?? (settings.daily_limit_ms || 0) / 60000
      );
    default:
      return (settings?.daily_limit_ms || 0) / 60000;
  }
}

/** "오늘만 올리기" 칸에 적은 값을 넣는 한도 패치. 안드로이드 withTodayMinutes. */
export function todayLimitPatch(settings, minutes, dayIndex) {
  switch (settings?.daily_limit_reset_frequency) {
    case 'weekly':
      return { weekly_limit_ms: minutes * 60000 };
    case 'by_day':
      return {
        daily_limit_by_day: { ...(settings.daily_limit_by_day || {}), [String(dayIndex)]: minutes }
      };
    default:
      return { daily_limit_ms: minutes * 60000 };
  }
}

/** 날짜가 지난 상향을 원래 한도로 되돌린 설정. 지나지 않았거나 상향이 없으면 그대로 돌려준다. */
export function revertExpiredBoost(settings, today) {
  const date = settings?.limit_boost_date;
  if (!date || date >= today) return settings;
  return {
    ...settings,
    ...pickLimit(settings.limit_base),
    limit_boost_date: null,
    limit_base: null
  };
}

/**
 * 저장하려는 next에 붙일 상향 표식 { limit_boost_date, limit_base }. 기준은 원래 한도다(이미 올린
 * 날이면 limit_base, 아니면 previous의 한도). 그보다 올라가면 오늘만, 아니면 영구 변경이라 지운다.
 *
 * previous는 revertExpiredBoost를 거친 값이어야 한다 — 안 그러면 어제 올린 한도를 둔 채 다른
 * 설정만 바꿔도 "오늘 올렸다"로 다시 잡혀 상향이 하루 더 연장된다.
 */
export function planLimitBoost(previous, next, today) {
  const base =
    previous?.limit_boost_date && previous?.limit_base
      ? { ...previous, ...pickLimit(previous.limit_base) }
      : previous || {};
  return raisesLimit(base, next)
    ? { limit_boost_date: today, limit_base: pickLimit(base) }
    : { limit_boost_date: null, limit_base: null };
}
