// 안드로이드 DeviceStatusTest.kt와 같은 상황을 덮는다.
import test from 'node:test';
import assert from 'node:assert/strict';

import { DEVICE_SILENT_MS, FEATURE_LEVEL, deviceWarnings } from '../src/lib/deviceStatus.js';

const NOW = Date.parse('2026-11-27T12:00:00Z');
const HOUR = 60 * 60 * 1000;
const device = (patch = {}) => ({
  device_id: 'phone',
  kind: 'android',
  label: 'SM-S921N',
  feature_level: FEATURE_LEVEL,
  monitoring: true,
  last_seen_at: new Date(NOW - 60 * 1000).toISOString(),
  ...patch
});

test('멀쩡한 기기는 아무 경고도 없다', () => {
  assert.deepEqual(deviceWarnings([device()], FEATURE_LEVEL, NOW), []);
  assert.deepEqual(deviceWarnings(undefined, FEATURE_LEVEL, NOW), []);
});

test('기기마다 가장 급한 경고 하나만 낸다', () => {
  const silent = device({
    feature_level: FEATURE_LEVEL - 1,
    last_seen_at: new Date(NOW - DEVICE_SILENT_MS - HOUR).toISOString()
  });
  assert.deepEqual(deviceWarnings([silent], FEATURE_LEVEL, NOW), [
    { type: 'silent', device: silent, hours: 13 }
  ]);
  const outdated = device({ feature_level: FEATURE_LEVEL - 1, monitoring: false });
  assert.deepEqual(deviceWarnings([outdated], FEATURE_LEVEL, NOW), [
    { type: 'outdated', device: outdated }
  ]);
  const off = device({ monitoring: false });
  assert.deepEqual(deviceWarnings([off], FEATURE_LEVEL, NOW), [
    { type: 'notMonitoring', device: off }
  ]);
});

test('다른 기기가 더 새 버전이면 이 기기를 업데이트해야 한다', () => {
  assert.deepEqual(
    deviceWarnings([device({ feature_level: FEATURE_LEVEL + 1 })], FEATURE_LEVEL, NOW),
    [{ type: 'thisOutdated' }]
  );
});
