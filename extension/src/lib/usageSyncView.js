import { getStorage } from './storage.js';
import { getTodayDate } from './time.js';
import { t } from './i18n.js';
import { formatDiagnosticTime } from './syncDiagnostics.js';
import { LAST_USAGE_SYNC_SUCCESS_KEY, usageSyncStatus } from './usageSyncStatus.js';

const KEYS = [
  'usage_history',
  'dailyUsageSyncDate',
  'dailyUsageSyncedMillis',
  'dailyUsageCombinedMillis',
  LAST_USAGE_SYNC_SUCCESS_KEY
];

function duration(millis) {
  const seconds = Math.floor(Math.max(0, millis) / 1000);
  return t('usage_sync_duration', [String(Math.floor(seconds / 60)), String(seconds % 60)]);
}

export function setupUsageSyncPanel(root, onSynced = () => {}) {
  const button = root.querySelector('[data-usage-sync-now]');
  const notice = root.querySelector('[data-usage-sync-notice]');
  let busy = false;
  async function render() {
    const stored = await getStorage(KEYS);
    const today = getTodayDate();
    const status = usageSyncStatus(
      today,
      stored.usage_history?.[today] || 0,
      stored,
      stored[LAST_USAGE_SYNC_SUCCESS_KEY] ?? null
    );
    root.querySelector('[data-usage-local]').textContent = duration(status.localMillis);
    root.querySelector('[data-usage-other]').textContent =
      status.otherDevicesMillis === null
        ? t('usage_sync_unknown')
        : duration(status.otherDevicesMillis);
    root.querySelector('[data-usage-pending]').textContent = duration(status.pendingMillis);
    root.querySelector('[data-usage-last]').textContent =
      status.lastSuccessAtMillis === null
        ? t('usage_sync_unknown')
        : formatDiagnosticTime(status.lastSuccessAtMillis);
  }
  button.addEventListener('click', async () => {
    if (busy) return;
    busy = true;
    button.disabled = true;
    button.textContent = t('usage_sync_busy');
    notice.textContent = '';
    try {
      const result = await chrome.runtime.sendMessage({ action: 'syncUsageNow' });
      notice.textContent = result?.success ? t('usage_sync_success') : t('usage_sync_failed');
      await render();
      await onSynced();
    } catch {
      notice.textContent = t('usage_sync_failed');
    } finally {
      busy = false;
      button.disabled = false;
      button.textContent = t('usage_sync_now');
    }
  });
  chrome.storage.onChanged.addListener((changes, area) => {
    if (area === 'local' && KEYS.some((key) => key in changes)) render().catch(() => {});
  });
  render().catch(() => {});
}
