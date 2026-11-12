import { test } from 'node:test';
import assert from 'node:assert/strict';
import { usageSyncStatus, serializeUsageSync } from '../src/lib/usageSyncStatus.js';

const TODAY = '2026-10-06';
test('split excludes already reported local time and exposes only unsent time', () => {
  assert.deepEqual(
    usageSyncStatus(
      TODAY,
      120000,
      {
        dailyUsageSyncDate: TODAY,
        dailyUsageSyncedMillis: 90000,
        dailyUsageCombinedMillis: 390000
      },
      1000
    ),
    {
      localMillis: 120000,
      otherDevicesMillis: 300000,
      pendingMillis: 30000,
      lastSuccessAtMillis: 1000
    }
  );
});
test('previous day or first sync cannot establish other device usage', () => {
  for (const date of [undefined, '2026-10-05']) {
    const status = usageSyncStatus(TODAY, 120000, {
      dailyUsageSyncDate: date,
      dailyUsageSyncedMillis: 90000,
      dailyUsageCombinedMillis: 390000
    });
    assert.equal(status.otherDevicesMillis, null);
    assert.equal(status.pendingMillis, 120000);
  }
});
test('a lower server total cannot show negative usage', () => {
  const status = usageSyncStatus(TODAY, 10000, {
    dailyUsageSyncDate: TODAY,
    dailyUsageSyncedMillis: 20000,
    dailyUsageCombinedMillis: 5000
  });
  assert.equal(status.otherDevicesMillis, 0);
  assert.equal(status.pendingMillis, 0);
});
test('manual and automatic uploads wait for marker persistence and never double count', async () => {
  let local = 500;
  let reported = 0;
  let server = 0;
  let release;
  const firstRequest = new Promise((resolve) => {
    release = resolve;
  });
  let calls = 0;
  const sync = serializeUsageSync(async () => {
    calls++;
    const snapshot = local;
    const delta = snapshot - reported;
    if (calls === 1) await firstRequest;
    server += delta;
    reported = snapshot;
    return server;
  });
  const automatic = sync();
  await Promise.resolve();
  local = 700;
  const manual = sync();
  assert.equal(calls, 1);
  release();
  assert.equal(await automatic, 500);
  assert.equal(await manual, 700);
  assert.equal(server, 700);
});
test('a failed request does not block retry', async () => {
  let calls = 0;
  const sync = serializeUsageSync(async () => {
    if (++calls === 1) throw new Error('offline');
    return true;
  });
  await assert.rejects(sync(), /offline/);
  assert.equal(await sync(), true);
});
