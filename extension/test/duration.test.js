// 안드로이드 DurationInputTest.kt와 같은 입력을 덮는다.
import test from 'node:test';
import assert from 'node:assert/strict';

import { parseDurationMinutes } from '../src/lib/duration.js';

test('사람이 쓰는 모양을 분으로 읽는다', () => {
  assert.equal(parseDurationMinutes('150'), 150);
  assert.equal(parseDurationMinutes('2:30'), 150);
  assert.equal(parseDurationMinutes('2시간 30분'), 150);
  assert.equal(parseDurationMinutes('2시간'), 120);
  assert.equal(parseDurationMinutes('30분'), 30);
  assert.equal(parseDurationMinutes('2h 30m'), 150);
  assert.equal(parseDurationMinutes('2.5시간'), 150);
  assert.equal(parseDurationMinutes(' 33시간 20분 '), 2000);
  assert.equal(parseDurationMinutes('0'), 0);
});

test('무제한은 -1, 못 알아보면 null', () => {
  assert.equal(parseDurationMinutes('무제한'), -1);
  assert.equal(parseDurationMinutes('-1'), -1);
  assert.equal(parseDurationMinutes(''), null);
  assert.equal(parseDurationMinutes('두시간'), null);
  assert.equal(parseDurationMinutes('2:75'), null);
});
