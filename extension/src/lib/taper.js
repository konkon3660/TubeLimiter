// 점진적 감량 목표: "8주 안에 500분 → 120분"처럼 정해 두면 매주 월요일(4시 컷오프)마다 같은 양씩 한도가
// 내려간다. 내리기는 영구라 정한 날이 오면 그냥 내려간다 — 직접 더 낮춘 값은 건드리지 않는다.
//
// 매일 같음('daily')·주간('weekly') 모드만 대상이고, 목표를 정할 때의 모드가 아니면 아무것도 안 한다.
// taper_goal = { frequency, start_minutes, target_minutes, weeks, start_week }. 분은 모드의 단위(하루 분
// 또는 한 주 분)다. 안드로이드 limit/Taper.kt와 같은 규칙.

import { weekStartOf } from './time.js';

const MINUTE_MS = 60 * 1000;
const DAY_MS = 24 * 60 * MINUTE_MS;

/** 모드별 감량 대상 컬럼. 요일별은 대상이 아니다. */
const FIELD_BY_MODE = { daily: 'daily_limit_ms', weekly: 'weekly_limit_ms' };

function parseDate(dateStr) {
  const [y, m, d] = dateStr.split('-').map(Number);
  return new Date(y, m - 1, d);
}

/** today가 속한 주에 적용될 한도(분). 시작 주는 시작값, weeks주 뒤부터는 목표값. */
export function scheduledMinutes(goal, today) {
  const weeks = Math.max(1, goal.weeks);
  const days = Math.round((parseDate(weekStartOf(today)) - parseDate(goal.start_week)) / DAY_MS);
  const elapsed = Math.min(weeks, Math.max(0, Math.floor(days / 7)));
  const span = goal.start_minutes - goal.target_minutes;
  return goal.start_minutes - Math.round((span * elapsed) / weeks);
}

/** 지금 한도로 목표를 시작한다. 이미 목표 이하이거나 요일별이면 시작할 게 없어 null. */
export function startTaper(settings, targetMinutes, weeks, today) {
  const mode = settings?.daily_limit_reset_frequency || 'daily';
  const field = FIELD_BY_MODE[mode];
  if (!field || !(targetMinutes > 0) || !(weeks > 0)) return null;
  const current = Math.round((settings[field] || 0) / MINUTE_MS);
  if (current > 0 && current <= targetMinutes) return null;
  return {
    frequency: mode,
    // 무제한(0)에서 시작하면 첫 주부터 목표로 간다 — 줄여 갈 출발점이 없다.
    start_minutes: current > 0 ? current : targetMinutes,
    target_minutes: targetMinutes,
    weeks,
    start_week: weekStartOf(today)
  };
}

/** limits를 이번 주 예정치로 내릴 때 바꿀 {field: ms}. 내릴 게 없으면 null. */
function loweredPatch(limits, mode, goal, minutes) {
  const field = FIELD_BY_MODE[goal.frequency];
  if (!limits || !field || (mode || 'daily') !== goal.frequency) return null;
  const value = limits[field] || 0;
  // 0은 무제한이라 어떤 값보다도 느슨하다.
  if (value > 0 && value <= minutes * MINUTE_MS) return null;
  return { [field]: minutes * MINUTE_MS };
}

/**
 * 이번 주 예정치보다 높으면 내린다. 오늘만 올려 둔 날이면 내일 돌아갈 원래 한도(limit_base)를 내린다.
 * 바뀔 게 없으면 settings를 그대로(같은 객체로) 돌려준다.
 */
export function applyTaper(settings, today) {
  const goal = settings?.taper_goal;
  if (!goal) return settings;
  const minutes = scheduledMinutes(goal, today);
  const base = settings.limit_boost_date && settings.limit_base;
  if (base) {
    const mode = base.daily_limit_reset_frequency ?? settings.daily_limit_reset_frequency;
    const patch = loweredPatch(base, mode, goal, minutes);
    return patch ? { ...settings, limit_base: { ...base, ...patch } } : settings;
  }
  const patch = loweredPatch(settings, settings.daily_limit_reset_frequency, goal, minutes);
  return patch ? { ...settings, ...patch } : settings;
}
