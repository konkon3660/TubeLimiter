// 기기 상태: 각 기기가 서버 devices에 "나는 이 버전이고 지금 감시 중이다"를 5분마다 적고, 다른 기기가
// 그걸 읽어 경고를 띄운다. 폰 앱이 6주 묵은 빌드였는데 아무도 몰랐던 일, 확장을 꺼서 우회하는 일이
// 이걸로 드러난다. 안드로이드 sync/DeviceStatus.kt와 같은 규칙.
//
// FEATURE_LEVEL은 두 클라이언트가 같은 숫자를 올려야 하는 계약이다 — 동작이 바뀌는 릴리스마다 양쪽을
// 같이 올린다. 다른 기기보다 낮으면 "옛 버전"이다.

export const FEATURE_LEVEL = 1;
export const DEVICE_REPORT_INTERVAL_MS = 5 * 60 * 1000;
// 이만큼 소식이 없으면 "응답 없음"이다. 폰을 하룻밤 꺼 두는 정도는 넘기도록 넉넉하게 잡는다.
export const DEVICE_SILENT_MS = 12 * 60 * 60 * 1000;

/**
 * others는 이 기기를 뺀 같은 계정의 기기들(devices 행 그대로). 기기마다 가장 급한 경고 하나만 낸다.
 *
 * @returns {Array<{type: 'thisOutdated'|'silent'|'outdated'|'notMonitoring', device?: object, hours?: number}>}
 */
export function deviceWarnings(others, myFeatureLevel, nowMs) {
  const list = Array.isArray(others) ? others : [];
  const warnings = [];
  if (list.some((device) => (device.feature_level ?? 0) > myFeatureLevel)) {
    warnings.push({ type: 'thisOutdated' });
  }
  for (const device of list) {
    const silentFor = nowMs - Date.parse(device.last_seen_at);
    if (silentFor > DEVICE_SILENT_MS) {
      warnings.push({ type: 'silent', device, hours: Math.floor(silentFor / (60 * 60 * 1000)) });
    } else if ((device.feature_level ?? 0) < myFeatureLevel) {
      warnings.push({ type: 'outdated', device });
    } else if (device.monitoring === false) {
      warnings.push({ type: 'notMonitoring', device });
    }
  }
  return warnings;
}
