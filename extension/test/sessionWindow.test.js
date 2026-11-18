// 안드로이드 SessionWindowTest.kt와 같은 상황을 덮는다 — 한쪽만 바뀌면 폰과 PC의 창이 갈라진다.
import test from 'node:test';
import assert from 'node:assert/strict';

import { advanceSessionWindow, sessionLimitReached } from '../src/lib/sessionWindow.js';
import { BLOCK_REASON, resolveBlockDecision } from '../src/lib/blockDecision.js';

const MIN = 60 * 1000;
const WINDOW = 300;

test('보기 시작한 순간에 창이 열린다', () => {
  assert.deepEqual(advanceSessionWindow(null, 10 * MIN, MIN, WINDOW), {
    startMs: 9 * MIN,
    usedMs: MIN
  });
  // 안 본 구간은 창을 열지 않는다.
  assert.equal(advanceSessionWindow(null, 10 * MIN, 0, WINDOW), null);
});

test('열린 창은 계속 쌓이고, 끝난 창은 새 창으로 바뀐다', () => {
  const open = { startMs: 0, usedMs: 30 * MIN };
  assert.deepEqual(advanceSessionWindow(open, 60 * MIN, MIN, WINDOW), {
    startMs: 0,
    usedMs: 31 * MIN
  });
  assert.deepEqual(advanceSessionWindow(open, 301 * MIN, MIN, WINDOW), {
    startMs: 300 * MIN,
    usedMs: MIN
  });
  assert.equal(advanceSessionWindow(open, 301 * MIN, 0, WINDOW), null);
});

test('한도는 창 안에서만, 켜져 있을 때만 걸린다', () => {
  const used = { startMs: 0, usedMs: 120 * MIN };
  assert.equal(sessionLimitReached(used, 200 * MIN, WINDOW, 120), true);
  assert.equal(sessionLimitReached(used, 200 * MIN, WINDOW, 121), false);
  assert.equal(sessionLimitReached(used, 300 * MIN, WINDOW, 120), false);
  assert.equal(sessionLimitReached(used, 200 * MIN, WINDOW, 0), false);
  assert.equal(sessionLimitReached(null, 200 * MIN, WINDOW, 120), false);
});

test('연속 시청 차단은 한도 차단이라 긴급 시청으로 뚫린다', () => {
  const blocked = resolveBlockDecision({ sessionLimitReached: true });
  assert.equal(blocked.shouldBlock, true);
  assert.equal(blocked.reason, BLOCK_REASON.sessionLimit);
  assert.equal(blocked.displayBlocked, true);
  const emergency = resolveBlockDecision({ sessionLimitReached: true, emergencyModeActive: true });
  assert.equal(emergency.shouldBlock, false);
  // 일일 한도도 찼으면 더 오래 가는 쪽을 보여준다.
  assert.equal(
    resolveBlockDecision({ sessionLimitReached: true, usedMs: 1, limitMs: 1 }).reason,
    BLOCK_REASON.usageLimit
  );
});
