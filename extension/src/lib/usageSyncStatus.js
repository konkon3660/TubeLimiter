import { usageDeltaSinceSync } from './usageMerge.js';

export const LAST_USAGE_SYNC_SUCCESS_KEY = 'last_usage_sync_success_at';

// 이전 날짜의 서버 합계를 오늘의 다른 기기 기록으로 보여주지 않는다.
export function usageSyncStatus(today, localMillis, synced, lastSuccessAtMillis = null) {
  const current = synced.dailyUsageSyncDate === today;
  return {
    localMillis,
    otherDevicesMillis: current
      ? Math.max(0, (synced.dailyUsageCombinedMillis || 0) - (synced.dailyUsageSyncedMillis || 0))
      : null,
    pendingMillis: usageDeltaSinceSync(
      localMillis,
      synced.dailyUsageSyncDate,
      synced.dailyUsageSyncedMillis,
      today
    ),
    lastSuccessAtMillis
  };
}

// 수동 요청도 완료를 기다려야 하므로 건너뛰지 않고 기준선 읽기부터 저장까지 순서대로 실행한다.
export function serializeUsageSync(task) {
  let tail = Promise.resolve();
  return (...args) => {
    const next = tail.then(() => task(...args));
    tail = next.catch(() => {});
    return next;
  };
}
