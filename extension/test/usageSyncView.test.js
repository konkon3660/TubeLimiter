import { test } from 'node:test';
import assert from 'node:assert/strict';
import { setupUsageSyncPanel } from '../src/lib/usageSyncView.js';
import { getTodayDate } from '../src/lib/time.js';

// Exercise the shared popup/options controller, including the actual click handler,
// storage callback and runtime message. No server or real account is touched.
test('panel waits for manual sync, renders new totals, and permits retry after failure', async (t) => {
  const stored = { usage_history: { [getTodayDate()]: 120000 } };
  const fields = new Map();
  const listeners = [];
  let clicks;
  let requests = 0;
  let finish;
  const root = {
    querySelector(selector) {
      if (!fields.has(selector))
        fields.set(selector, {
          textContent: '',
          disabled: false,
          addEventListener(_, callback) {
            clicks = callback;
          }
        });
      return fields.get(selector);
    }
  };
  const previous = globalThis.chrome;
  t.after(() => {
    globalThis.chrome = previous;
  });
  globalThis.chrome = {
    i18n: {
      getMessage(key, values) {
        return values ? `${key}:${values.join(',')}` : key;
      }
    },
    storage: {
      local: {
        get(_, callback) {
          callback(stored);
        }
      },
      onChanged: {
        addListener(callback) {
          listeners.push(callback);
        }
      }
    },
    runtime: {
      sendMessage(message) {
        assert.deepEqual(message, { action: 'syncUsageNow' });
        requests++;
        return new Promise((resolve) => {
          finish = resolve;
        });
      }
    }
  };
  setupUsageSyncPanel(root);
  await new Promise(setImmediate);
  assert.equal(fields.get('[data-usage-other]').textContent, 'usage_sync_unknown');
  assert.equal(fields.get('[data-usage-pending]').textContent, 'usage_sync_duration:2,0');

  const first = clicks();
  assert.equal(fields.get('[data-usage-sync-now]').disabled, true);
  await clicks();
  assert.equal(requests, 1);
  Object.assign(stored, {
    dailyUsageSyncDate: getTodayDate(),
    dailyUsageSyncedMillis: 120000,
    dailyUsageCombinedMillis: 420000,
    last_usage_sync_success_at: Date.now()
  });
  finish({ success: true });
  await first;
  assert.equal(fields.get('[data-usage-other]').textContent, 'usage_sync_duration:5,0');
  assert.equal(fields.get('[data-usage-pending]').textContent, 'usage_sync_duration:0,0');
  assert.equal(fields.get('[data-usage-sync-notice]').textContent, 'usage_sync_success');
  assert.equal(fields.get('[data-usage-sync-now]').disabled, false);

  const retry = clicks();
  finish({ success: false });
  await retry;
  assert.equal(requests, 2);
  assert.equal(fields.get('[data-usage-sync-notice]').textContent, 'usage_sync_failed');
  assert.equal(fields.get('[data-usage-sync-now]').disabled, false);

  stored.usage_history[getTodayDate()] = 130000;
  listeners[0]({ usage_history: { newValue: stored.usage_history } }, 'local');
  await new Promise(setImmediate);
  assert.equal(fields.get('[data-usage-pending]').textContent, 'usage_sync_duration:0,10');
});
