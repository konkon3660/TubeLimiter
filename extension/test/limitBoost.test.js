// 안드로이드 LimitBoostTest.kt와 같은 상황을 덮는다.
import test from 'node:test';
import assert from 'node:assert/strict';

import { planLimitBoost, revertExpiredBoost, switchLimitMode } from '../src/lib/limitBoost.js';
import { raisesLimit } from '../src/lib/hardcoreLock.js';
import { ACCESS_STATE, planSettingsSave } from '../src/lib/offlineSettings.js';
import { LIMIT_RAISE_DELAY_MS, settleSettings } from '../src/lib/limitRaise.js';

const MIN = 60 * 1000;
const TODAY = '2026-11-19';
const BASE = Object.freeze({
  daily_limit_ms: 30 * MIN,
  daily_limit_by_day: {},
  daily_limit_reset_frequency: 'daily',
  weekly_limit_ms: 210 * MIN,
  hardcore_mode: false
});

test('한도를 올리면 오늘만이고 원래 한도를 같이 남긴다', () => {
  const boost = planLimitBoost(BASE, { ...BASE, daily_limit_ms: 500 * MIN }, TODAY);
  assert.equal(boost.limit_boost_date, TODAY);
  assert.equal(boost.limit_base.daily_limit_ms, 30 * MIN);
});

test('내리는 건 영구다 — 올린 날 원래보다 낮게 내려도 마찬가지', () => {
  assert.equal(
    planLimitBoost(BASE, { ...BASE, daily_limit_ms: 20 * MIN }, TODAY).limit_boost_date,
    null
  );

  const raised = {
    ...BASE,
    daily_limit_ms: 500 * MIN,
    ...planLimitBoost(BASE, { ...BASE, daily_limit_ms: 500 * MIN }, TODAY)
  };
  const stillHigh = planLimitBoost(raised, { ...raised, daily_limit_ms: 200 * MIN }, TODAY);
  assert.equal(stillHigh.limit_base.daily_limit_ms, 30 * MIN);
  const below = planLimitBoost(raised, { ...raised, daily_limit_ms: 20 * MIN }, TODAY);
  assert.deepEqual(below, { limit_boost_date: null, limit_base: null });
});

test('다음 날엔 원래 한도로 돌아가고, 다른 설정을 저장해도 상향이 다시 잡히지 않는다', () => {
  const raised = {
    ...BASE,
    daily_limit_ms: 500 * MIN,
    limit_boost_date: '2026-11-18',
    limit_base: { daily_limit_ms: 30 * MIN }
  };
  assert.equal(revertExpiredBoost(raised, '2026-11-18'), raised);
  const reverted = revertExpiredBoost(raised, TODAY);
  assert.equal(reverted.daily_limit_ms, 30 * MIN);
  assert.equal(reverted.limit_boost_date, null);

  // 저장 관문: 화이트리스트만 바꿔도 되돌린 한도가 패치에 실리고, 상향 표식은 지워진다.
  const plan = planSettingsSave({
    accessState: ACCESS_STATE.online,
    current: raised,
    patch: { whitelist: [] },
    today: TODAY
  });
  assert.equal(plan.action, 'server');
  assert.equal(plan.patch.daily_limit_ms, 30 * MIN);
  assert.equal(plan.patch.limit_boost_date, null);
  assert.equal(plan.settings.daily_limit_ms, 30 * MIN);
});

test('올리기가 10분 뒤 적용되면 원래 한도와 날짜가 같이 남는다', () => {
  const plan = planSettingsSave({
    accessState: ACCESS_STATE.online,
    current: BASE,
    patch: { daily_limit_ms: 500 * MIN },
    today: TODAY,
    nowMs: 0,
    raiseReason: '이유'
  });
  const applied = settleSettings(plan.settings, TODAY, LIMIT_RAISE_DELAY_MS);
  assert.equal(applied.daily_limit_ms, 500 * MIN);
  assert.equal(applied.limit_boost_date, TODAY);
  assert.equal(applied.limit_base.daily_limit_ms, 30 * MIN);
});

test('방식만 바꾸고 주 총량이 같으면 영구 변경이다', () => {
  const weekly210 = { ...BASE, daily_limit_reset_frequency: 'weekly' };
  assert.equal(raisesLimit(BASE, weekly210), false);
  assert.equal(raisesLimit(BASE, { ...weekly210, weekly_limit_ms: 500 * MIN }), true);
  // 매일 모드에서 안 보이는 주간 칸만 바꾼 건 올린 게 아니다.
  assert.equal(raisesLimit(BASE, { ...BASE, weekly_limit_ms: 9999 * MIN }), false);
});

test('하드코어 판정은 되돌린 한도 기준이다 — 어제 올린 값보다 낮다고 통과하지 않는다', () => {
  const raisedYesterday = {
    ...BASE,
    hardcore_mode: true,
    daily_limit_ms: 500 * MIN,
    limit_boost_date: '2026-11-18',
    limit_base: { daily_limit_ms: 30 * MIN }
  };
  const plan = planSettingsSave({
    accessState: ACCESS_STATE.online,
    current: raisedYesterday,
    patch: { daily_limit_ms: 100 * MIN },
    today: TODAY
  });
  assert.equal(plan.action, 'blocked');
});

test('방식을 바꾸면 칸에 있던 초기값 대신 지금 총량을 옮긴다', () => {
  const daily = { ...BASE, daily_limit_ms: 120 * MIN };
  const weekly = switchLimitMode(daily, 'weekly');
  assert.equal(weekly.daily_limit_reset_frequency, 'weekly');
  assert.equal(weekly.weekly_limit_ms, 840 * MIN);
  assert.equal(raisesLimit(daily, weekly), false);
  assert.equal(raisesLimit(weekly, daily), false);
  assert.deepEqual(
    Object.values(switchLimitMode(daily, 'by_day').daily_limit_by_day),
    Array(7).fill(120)
  );
  // 7로 안 나누어 떨어지면 내림 — 올리기로 잡히지 않는다.
  const odd = { ...BASE, daily_limit_reset_frequency: 'weekly', weekly_limit_ms: 1000 * MIN };
  assert.equal(switchLimitMode(odd, 'daily').daily_limit_ms, 142 * MIN);
  assert.equal(raisesLimit(odd, switchLimitMode(odd, 'daily')), false);
  // 무제한은 무제한으로, 아주 작은 주간 한도도 일일 0(=무제한)으로 떨어지지 않는다.
  const unlimited = { ...BASE, daily_limit_ms: 0 };
  assert.equal(switchLimitMode(unlimited, 'weekly').weekly_limit_ms, 0);
  assert.deepEqual(
    Object.values(switchLimitMode(unlimited, 'by_day').daily_limit_by_day),
    Array(7).fill(-1)
  );
  const tiny = { ...BASE, daily_limit_reset_frequency: 'weekly', weekly_limit_ms: 5 * MIN };
  assert.equal(switchLimitMode(tiny, 'daily').daily_limit_ms, 1 * MIN);
});
