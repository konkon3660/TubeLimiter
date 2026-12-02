// 안드로이드 LimitRaiseTest.kt와 같은 상황을 덮는다.
import test from 'node:test';
import assert from 'node:assert/strict';

import { LIMIT_RAISE_DELAY_MS, settleSettings } from '../src/lib/limitRaise.js';
import { ACCESS_STATE, planSettingsSave } from '../src/lib/offlineSettings.js';
import { defaultLimit, todayLimitMinutes, todayLimitPatch } from '../src/lib/limitBoost.js';

const MIN = 60 * 1000;
const TODAY = '2026-11-27';
const NOW = 1_000_000_000;
const BASE = Object.freeze({
  daily_limit_ms: 30 * MIN,
  daily_limit_by_day: {},
  daily_limit_reset_frequency: 'daily',
  weekly_limit_ms: 210 * MIN,
  hardcore_mode: false,
  limit_raise_log: []
});

const save = (current, patch, raiseReason = null, nowMs = NOW) =>
  planSettingsSave({
    accessState: ACCESS_STATE.online,
    current,
    patch,
    today: TODAY,
    nowMs,
    raiseReason
  });

test('올리기는 이유가 있어야 하고, 한도는 그대로 둔 채 요청만 남는다', () => {
  assert.equal(save(BASE, { daily_limit_ms: 500 * MIN }).action, 'needsReason');
  assert.equal(save(BASE, { daily_limit_ms: 500 * MIN }, '  ').action, 'needsReason');

  const plan = save(BASE, { daily_limit_ms: 500 * MIN }, '친구랑 같이 봄');
  assert.equal(plan.raiseQueued, true);
  assert.equal(plan.settings.daily_limit_ms, 30 * MIN);
  assert.equal(plan.patch.daily_limit_ms, 30 * MIN);
  assert.equal(plan.patch.limit_raise_request.limit.daily_limit_ms, 500 * MIN);
  assert.equal(plan.patch.limit_raise_request.requested_at, NOW);
});

test('내리기는 바로 되고, 하드코어는 이유를 묻기 전에 막는다', () => {
  const lowered = save(BASE, { daily_limit_ms: 20 * MIN });
  assert.equal(lowered.action, 'server');
  assert.equal(lowered.settings.daily_limit_ms, 20 * MIN);
  assert.equal(
    save({ ...BASE, hardcore_mode: true }, { daily_limit_ms: 500 * MIN }).action,
    'blocked'
  );
});

test('10분이 지나면 오늘만 적용되고 이유가 한 줄 남는다', () => {
  const queued = save(BASE, { daily_limit_ms: 500 * MIN }, '피곤함').settings;
  assert.equal(settleSettings(queued, TODAY, NOW + LIMIT_RAISE_DELAY_MS - 1), queued);

  const applied = settleSettings(queued, TODAY, NOW + LIMIT_RAISE_DELAY_MS);
  assert.equal(applied.daily_limit_ms, 500 * MIN);
  assert.equal(applied.limit_raise_request, null);
  assert.equal(applied.limit_boost_date, TODAY);
  assert.deepEqual(applied.limit_raise_log, [{ at: NOW, reason: '피곤함' }]);
  // 다른 기기가 같은 요청을 또 적용해도 한 줄이다.
  const again = settleSettings(
    { ...queued, limit_raise_log: applied.limit_raise_log },
    TODAY,
    NOW + LIMIT_RAISE_DELAY_MS
  );
  assert.equal(again.limit_raise_log.length, 1);
});

test('기다리는 사이 하드코어를 켜면 올리기는 버린다', () => {
  const queued = save(BASE, { daily_limit_ms: 500 * MIN }, '이유').settings;
  const settled = settleSettings(
    { ...queued, hardcore_mode: true },
    TODAY,
    NOW + LIMIT_RAISE_DELAY_MS
  );
  assert.equal(settled.daily_limit_ms, 30 * MIN);
  assert.equal(settled.limit_raise_request, null);
});

const editDefault = (current, minutes, raiseReason = null) =>
  planSettingsSave({
    accessState: ACCESS_STATE.online,
    current,
    patch: { daily_limit_ms: minutes * MIN },
    today: TODAY,
    nowMs: NOW,
    raiseReason,
    asDefault: true
  });

/** 30분 기본에 오늘만 60분으로 올라가 있는 상태. */
const raisedForToday = () =>
  settleSettings(
    save(BASE, { daily_limit_ms: 60 * MIN }, '오늘만').settings,
    TODAY,
    NOW + LIMIT_RAISE_DELAY_MS
  );

test('오늘만 올린 안쪽에서 기본 한도를 바꾸면 오늘은 그대로고 돌아갈 값만 바뀐다', () => {
  const boosted = raisedForToday();
  assert.equal(defaultLimit(boosted).daily_limit_ms, 30 * MIN);
  const plan = editDefault(boosted, 45);
  assert.equal(plan.action, 'server');
  assert.equal(plan.settings.daily_limit_ms, 60 * MIN);
  assert.equal(defaultLimit(plan.settings).daily_limit_ms, 45 * MIN);
  assert.equal(plan.patch.daily_limit_ms, 60 * MIN);
  assert.equal(plan.patch.limit_base.daily_limit_ms, 45 * MIN);
  assert.equal(settleSettings(plan.settings, '2026-11-28', NOW).daily_limit_ms, 45 * MIN);
  // 하드코어 중에는 내일부터 느슨해지는 것도 막는다.
  assert.equal(editDefault({ ...boosted, hardcore_mode: true }, 45).action, 'blocked');
});

test('오늘 한도보다 높은 기본 한도는 10분 기다린 뒤 계속 남는다', () => {
  const boosted = raisedForToday();
  assert.equal(editDefault(boosted, 500).action, 'needsReason');
  const queued = editDefault(boosted, 500, '주간으로').settings;
  assert.equal(queued.limit_raise_request.keep, true);
  assert.equal(queued.daily_limit_ms, 60 * MIN);
  const applied = settleSettings(queued, TODAY, NOW + 2 * LIMIT_RAISE_DELAY_MS);
  assert.equal(applied.daily_limit_ms, 500 * MIN);
  assert.equal(applied.limit_boost_date, null);
  assert.equal(applied.limit_base, null);
  assert.equal(
    settleSettings(applied, '2026-11-28', NOW + 2 * LIMIT_RAISE_DELAY_MS).daily_limit_ms,
    500 * MIN
  );
});

test('기본 한도를 오늘 한도까지 내리면 바로 적용되고 오늘만 표시는 끝난다', () => {
  const plan = editDefault(raisedForToday(), 60);
  assert.equal(plan.settings.daily_limit_ms, 60 * MIN);
  assert.equal(plan.settings.limit_boost_date, null);
  assert.equal(plan.settings.limit_base, null);
  assert.equal(editDefault(BASE, 20).settings.daily_limit_ms, 20 * MIN);
});

test('오늘만 올리기 칸은 방식에 맞는 칸 하나만 바꾼다', () => {
  const weekly = { ...BASE, daily_limit_reset_frequency: 'weekly', weekly_limit_ms: 840 * MIN };
  assert.deepEqual(todayLimitPatch(weekly, 1200, 2), { weekly_limit_ms: 1200 * MIN });
  const byDay = {
    ...BASE,
    daily_limit_reset_frequency: 'by_day',
    daily_limit_by_day: { 0: 60, 1: 60, 2: 60 }
  };
  assert.deepEqual(todayLimitPatch(byDay, 90, 2).daily_limit_by_day, { 0: 60, 1: 60, 2: 90 });
  assert.equal(todayLimitMinutes({ ...byDay, ...todayLimitPatch(byDay, 90, 2) }, 2), 90);
  assert.equal(todayLimitMinutes(weekly, 2), 840);
});
