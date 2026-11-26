// 안드로이드 TaperTest.kt와 같은 상황을 덮는다.
import test from 'node:test';
import assert from 'node:assert/strict';

import { applyTaper, scheduledMinutes, startTaper } from '../src/lib/taper.js';
import { findHardcoreViolations, HARDCORE_VIOLATION } from '../src/lib/hardcoreLock.js';

const MIN = 60 * 1000;
// 2026-11-23은 월요일.
const GOAL = Object.freeze({
  frequency: 'daily',
  start_minutes: 500,
  target_minutes: 120,
  weeks: 8,
  start_week: '2026-11-23'
});

test('매주 같은 양씩 내려가고 목표에서 멈춘다', () => {
  assert.equal(scheduledMinutes(GOAL, '2026-11-23'), 500);
  assert.equal(scheduledMinutes(GOAL, '2026-11-29'), 500);
  assert.equal(scheduledMinutes(GOAL, '2026-11-30'), 452);
  assert.equal(scheduledMinutes(GOAL, '2026-12-21'), 310);
  assert.equal(scheduledMinutes(GOAL, '2027-01-18'), 120);
  assert.equal(scheduledMinutes(GOAL, '2027-05-01'), 120);
});

test('지금 한도로 시작하고, 무제한에서는 첫 주부터 목표다', () => {
  assert.deepEqual(startTaper({ daily_limit_ms: 500 * MIN }, 120, 8, '2026-11-25'), GOAL);
  assert.equal(startTaper({ daily_limit_ms: 0 }, 120, 8, '2026-11-25').start_minutes, 120);
  assert.equal(startTaper({ daily_limit_ms: 100 * MIN }, 120, 8, '2026-11-25'), null);
  assert.equal(startTaper({ daily_limit_reset_frequency: 'by_day' }, 120, 8, '2026-11-25'), null);
});

test('이번 주 예정치보다 높을 때만 내린다', () => {
  const settings = { daily_limit_ms: 500 * MIN, taper_goal: GOAL };
  assert.equal(applyTaper(settings, '2026-11-23'), settings);
  assert.equal(applyTaper(settings, '2026-11-30').daily_limit_ms, 452 * MIN);
  const lower = { ...settings, daily_limit_ms: 200 * MIN };
  assert.equal(applyTaper(lower, '2026-11-30'), lower);
  const weekly = { ...settings, daily_limit_reset_frequency: 'weekly' };
  assert.equal(applyTaper(weekly, '2026-12-21'), weekly);
});

test('오늘만 올린 날에는 내일 돌아갈 원래 한도를 내린다', () => {
  const raised = {
    daily_limit_ms: 600 * MIN,
    limit_boost_date: '2026-11-30',
    limit_base: { daily_limit_ms: 500 * MIN, daily_limit_reset_frequency: 'daily' },
    taper_goal: GOAL
  };
  const tapered = applyTaper(raised, '2026-11-30');
  assert.equal(tapered.daily_limit_ms, 600 * MIN);
  assert.equal(tapered.limit_base.daily_limit_ms, 452 * MIN);
});

test('하드코어 중에는 걸린 목표를 지우거나 바꿀 수 없다', () => {
  const prev = { hardcore_mode: true, taper_goal: GOAL };
  const keys = (next) => findHardcoreViolations(prev, next).map((v) => v.messageKey);
  assert.deepEqual(keys({ ...prev, taper_goal: null }), [HARDCORE_VIOLATION.taper]);
  assert.deepEqual(keys({ ...prev, taper_goal: { ...GOAL, weeks: 12 } }), [
    HARDCORE_VIOLATION.taper
  ]);
  assert.deepEqual(findHardcoreViolations({ hardcore_mode: true }, { taper_goal: GOAL }), []);
});
