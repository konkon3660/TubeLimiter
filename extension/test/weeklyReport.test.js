// 안드로이드 WeeklyReportTest.kt와 같은 상황을 덮는다. (시각은 테스트가 도는 기기의 시간대 기준이라
// 이유 기록은 정오 무렵 시각만 써서 컷오프 경계를 비켜 간다.)
import test from 'node:test';
import assert from 'node:assert/strict';

import { buildWeeklyReport } from '../src/lib/weeklyReport.js';

const MIN = 60 * 1000;
const localNoon = (date) => new Date(`${date}T12:00:00`).getTime();

test('지난주를 전주와 비교하고 가장 많이 본 날을 고른다', () => {
  const usage = {
    '2026-11-16': 100 * MIN,
    '2026-11-24': 180 * MIN,
    '2026-11-29': 60 * MIN,
    '2026-11-30': 999 * MIN // 이번 주는 안 들어간다
  };
  const report = buildWeeklyReport(usage, [], '2026-12-02');
  assert.equal(report.weekStart, '2026-11-23');
  assert.equal(report.totalMs, 240 * MIN);
  assert.equal(report.previousTotalMs, 100 * MIN);
  assert.equal(report.peakDate, '2026-11-24');
  assert.equal(report.peakMs, 180 * MIN);
});

test('한도를 올린 이유는 지난주 것만 모은다', () => {
  const log = [
    { at: localNoon('2026-11-22'), reason: '전주' },
    { at: localNoon('2026-11-25'), reason: '피곤함' },
    { at: localNoon('2026-11-30'), reason: '이번 주' }
  ];
  const report = buildWeeklyReport({ '2026-11-25': MIN }, log, '2026-11-30');
  assert.deepEqual(report.raiseReasons, ['피곤함']);
});

test('두 주 모두 비어 있으면 리포트가 없다', () => {
  assert.equal(buildWeeklyReport({}, [], '2026-11-30'), null);
});
