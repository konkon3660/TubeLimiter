// 한도를 **올리는 건 그날만** 적용된다. 내리는 건 계속 유지된다.
//
// 힘든 날 한도를 500분으로 올리면 그 값이 다음 날에도 기본값으로 남아 하루 일탈이 계속 이어졌다.
// 그래서 올리는 저장은 원래 한도(limit_base)와 그날 날짜(limit_boost_date)를 같이 남기고, 날짜가
// 지나면 원래 한도로 되돌린다. 하드코어와는 별개다 — 하드코어는 올리는 것 자체를 막고, 이건
// 하드코어가 꺼져 있을 때 올린 한도가 하루를 넘기지 않게 한다. 안드로이드 limit/LimitBoost.kt와
// 같은 규칙.

import { raisesLimit } from './hardcoreLock.js';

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
