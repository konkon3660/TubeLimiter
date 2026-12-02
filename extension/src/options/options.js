import { getStorage, setStorage } from '../lib/storage.js';
import { supabase } from '../lib/supabaseClient.js';
import { HARDCORE_DISABLE_COOLDOWN_MS } from '../lib/hardcore.js';
import {
  ACCESS_STATE,
  PENDING_REJECTED_KEY,
  PENDING_SETTINGS_KEY,
  applyPendingSettings,
  isOfflineFailure,
  planPendingSettingsPush,
  planSettingsSave,
  readPendingFor,
  resolveAccessState,
  resolveSettingsSyncPlan
} from '../lib/offlineSettings.js';
import {
  clearPendingSettings,
  queuePendingSettings,
  readPendingSettings
} from '../lib/pendingSettingsStore.js';
import {
  buildDiagnosticsReport,
  diagnosticKindMessageKey,
  formatDiagnosticTime
} from '../lib/syncDiagnostics.js';
import { clearDiagnostics, readDiagnostics } from '../lib/diagnosticsStore.js';
import { setupUsageSyncPanel } from '../lib/usageSyncView.js';
import {
  SIGN_OUT_REMOVED_KEYS,
  ACCOUNT_DELETE_REMOVED_KEYS,
  resolveSettingsCacheAfterPull
} from '../lib/accountReset.js';
import {
  normalizeWhitelistEntry,
  whitelistEntryError,
  whitelistVideoId
} from '../lib/whitelist.js';
import { applyI18n, formatDuration, formatDurationInput, t, tCount } from '../lib/i18n.js';
import { parseDurationMinutes } from '../lib/duration.js';
import { addDaysToDate, getTodayDate } from '../lib/time.js';
import { scheduledMinutes, startTaper } from '../lib/taper.js';
import {
  defaultLimit,
  revertExpiredBoost,
  switchLimitMode,
  todayLimitMinutes,
  todayLimitPatch
} from '../lib/limitBoost.js';
import { DEFAULT_SESSION_WINDOW_MINUTES } from '../lib/sessionWindow.js';

applyI18n();

const signedOutView = document.getElementById('signedOutView');
const signedInView = document.getElementById('signedInView');
const accountDeletedView = document.getElementById('accountDeletedView');

// --- 오프라인 모드 ---
//
// Supabase 무료 프로젝트가 pause되면 인증부터 실패한다. 예전에는 그때 이 화면이 "로그인하세요"만
// 띄워서, 차단은 걸려 있는데 한도도 못 바꾸고 하드코어 해제 요청조차 못 하는 상태가 됐다
// (QA_REVIEW §3.3). 지금은 세션이 로컬에 남아 있으면 **오프라인**으로 보고 로컬 캐시로 화면을
// 띄운 뒤, 저장은 대기분으로 받아 온라인 복귀 시 올린다.
//
// 판정과 승자 규칙은 전부 lib/offlineSettings.js에 있다 — 서비스워커와 같은 규칙을 써야 하고,
// "오프라인 저장도 하드코어 관문을 탄다"는 화면 코드 안에 두면 검증할 방법이 없기 때문이다.

let accessState = ACCESS_STATE.signedOut;
let currentUserId = null;
let pendingSync = null;
/** 대기분 중 서버 기준 재검증에서 거부돼 버려진 항목(PENDING_REJECTED_KEY). 없으면 null. */
let pendingRejected = null;

/** 서버에 행이 없거나(가입 직후) 로컬 캐시조차 없을 때 폼을 채울 값. */
const DEFAULT_FORM_SETTINGS = Object.freeze({
  daily_limit_ms: 30 * 60000,
  daily_limit_by_day: {},
  daily_limit_reset_frequency: 'daily',
  weekly_limit_ms: 210 * 60000,
  limit_boost_date: null,
  limit_base: null,
  limit_raise_request: null,
  limit_raise_log: [],
  taper_goal: null,
  session_window_minutes: DEFAULT_SESSION_WINDOW_MINUTES,
  session_limit_minutes: 0,
  shorts_limit_ms: 0,
  always_block_shorts: false,
  whitelist: [],
  emergency_config: { dailyUses: 3, resetFrequency: 'daily' },
  alarm_interval_minutes: 0,
  alarm_milestones_enabled: true,
  hardcore_mode: false,
  hardcore_disable_requested_at: null,
  scheduled_blocks: []
});

document.getElementById('openAuthButton').addEventListener('click', () => {
  chrome.tabs.create({ url: chrome.runtime.getURL('auth/auth.html') });
});

document.getElementById('signOutButton').addEventListener('click', async () => {
  await supabase.auth.signOut();
  // 지우는 건 진단 기록뿐이다. 특히 긴급 시청 버킷 캐시(emergencyUsesBucket*)는 **남긴다** —
  // 지우면 잔여 횟수 판정이 로컬 값으로 폴백해서 다른 기기가 이미 쓴 횟수가 되살아나고,
  // 로그아웃 버튼이 곧 횟수 리필 버튼이 된다. 안드로이드와 맞춰야 하는 계약이라 목록과 근거는
  // lib/accountReset.js에 모아두고 테스트로 고정한다.
  await chrome.storage.local.remove([...SIGN_OUT_REMOVED_KEYS]);
  window.location.reload();
});

const LIMIT_MODES = ['daily', 'by_day', 'weekly'];
const limitModeSelect = document.getElementById('limitModeSelect');
const simpleLimitBlock = document.getElementById('simpleLimitBlock');
const byDayLimitBlock = document.getElementById('byDayLimitBlock');
const weeklyLimitBlock = document.getElementById('weeklyLimitBlock');
let shownLimitMode = 'daily';
function showLimitMode(mode) {
  shownLimitMode = mode;
  simpleLimitBlock.style.display = mode === 'daily' ? '' : 'none';
  byDayLimitBlock.style.display = mode === 'by_day' ? '' : 'none';
  weeklyLimitBlock.style.display = mode === 'weekly' ? '' : 'none';
}
// 방식을 바꾸면 새 방식 칸에 지금 총량을 옮겨 담는다(lib/limitBoost.js switchLimitMode) — 칸에 남아 있던
// 초기값이 그대로 한도가 되면 안 된다. 지금 칸에 못 읽는 값이 있으면 옮기지 않는다(저장할 때 알린다).
limitModeSelect.addEventListener('change', () => {
  try {
    const switched = switchLimitMode(readLimitFields(shownLimitMode), limitModeSelect.value);
    writeLimitFields(switched);
  } catch {
    // 잘못 적은 칸은 저장 버튼이 알려준다.
  }
  showLimitMode(limitModeSelect.value);
});

function readLimitFields(mode) {
  const byDay = {};
  document.querySelectorAll('.day-limit-row').forEach((row) => {
    byDay[row.dataset.day] = readDurationInput(row.querySelector('input'), -1);
  });
  return {
    daily_limit_reset_frequency: mode,
    daily_limit_ms: durationMinutes('dailyLimitInput') * 60000,
    weekly_limit_ms: durationMinutes('weeklyLimitInput') * 60000,
    daily_limit_by_day: byDay
  };
}

function writeLimitFields(limit) {
  const mode = limit.daily_limit_reset_frequency;
  if (mode === 'weekly') {
    document.getElementById('weeklyLimitInput').value = formatDurationInput(
      limit.weekly_limit_ms / 60000
    );
  } else if (mode === 'daily') {
    document.getElementById('dailyLimitInput').value = formatDurationInput(
      limit.daily_limit_ms / 60000
    );
  } else {
    document.querySelectorAll('.day-limit-row').forEach((row) => {
      row.querySelector('input').value = formatDurationInput(
        limit.daily_limit_by_day[row.dataset.day],
        -1
      );
    });
  }
}

// 하드코어 모드: 켜져 있으면 한도를 못 건드리게 잠근다.
// 끄는 것도 즉시 반영되면 충동적으로 껐다 켰다 할 수 있으므로, "해제 예약"만 남겨두고
// 실제로는 1시간 뒤(백그라운드에서) 꺼진다 — lib/hardcore.js의 HARDCORE_DISABLE_COOLDOWN_MS,
// 반영은 checkHardcoreDisableCooldown 참고.
const limitLockHint = document.getElementById('limitLockHint');
const hardcoreOffBlock = document.getElementById('hardcoreOffBlock');
const hardcoreOnBlock = document.getElementById('hardcoreOnBlock');
const hardcorePendingBlock = document.getElementById('hardcorePendingBlock');
const hardcorePendingText = document.getElementById('hardcorePendingText');

let currentSettings = null;
let hardcorePendingInterval = null;

function applyLimitLockState(locked) {
  limitModeSelect.disabled = locked;
  document.getElementById('dailyLimitInput').disabled = locked;
  document.getElementById('weeklyLimitInput').disabled = locked;
  document.getElementById('todayLimitInput').disabled = locked;
  document.getElementById('todayLimitButton').disabled = locked;
  document.getElementById('sessionLimitInput').disabled = locked;
  document.getElementById('sessionWindowInput').disabled = locked;
  // Shorts 한도도 같은 잠금에 걸린다. 여기서 빠뜨리면 하드코어 모드 중에 Shorts 한도만
  // 늘려서 커밋먼트를 우회할 수 있는 구멍이 된다 (전체 한도만 잠그는 건 반쪽짜리 잠금).
  document.getElementById('shortsLimitInput').disabled = locked;
  document.querySelectorAll('.day-limit-row input').forEach((input) => {
    input.disabled = locked;
  });
  limitLockHint.style.display = locked ? '' : 'none';
}

function renderHardcoreState() {
  const isOn = !!currentSettings?.hardcore_mode;
  const requestedAt = currentSettings?.hardcore_disable_requested_at
    ? new Date(currentSettings.hardcore_disable_requested_at).getTime()
    : null;
  const pending =
    isOn && requestedAt !== null && Date.now() < requestedAt + HARDCORE_DISABLE_COOLDOWN_MS;

  hardcoreOffBlock.style.display = isOn ? 'none' : '';
  hardcoreOnBlock.style.display = isOn && !pending ? '' : 'none';
  hardcorePendingBlock.style.display = pending ? '' : 'none';
  applyLimitLockState(isOn);

  clearInterval(hardcorePendingInterval);
  if (pending) {
    const updateCountdown = () => {
      const remaining = requestedAt + HARDCORE_DISABLE_COOLDOWN_MS - Date.now();
      if (remaining <= 0) {
        hardcorePendingText.textContent = t('options_hardcore_unlocking_soon');
        return;
      }
      const totalSeconds = Math.floor(remaining / 1000);
      const m = Math.floor(totalSeconds / 60);
      const s = totalSeconds % 60;
      // 분·초를 따로 넘겨 문구 쪽에서 어순을 정한다 (카운트다운이라 단복수는 나누지 않는다).
      hardcorePendingText.textContent = t('options_hardcore_pending_countdown', [
        String(m),
        String(s).padStart(2, '0')
      ]);
    };
    updateCountdown();
    hardcorePendingInterval = setInterval(updateCountdown, 1000);
  }
}

/** 설정이 바뀌었다고 백그라운드에 알린다. 서비스워커가 자고 있으면 실패할 수 있는데,
 * settingsCache 자체는 이미 썼고 storage.onChanged가 깨워서 다시 읽으므로 무시해도 된다. */
async function notifyBackground() {
  await chrome.runtime.sendMessage({ action: 'settingsUpdated' }).catch(() => {});
}

/**
 * 설정 저장의 **유일한 경로**. 온라인이면 서버 upsert, 오프라인이면 로컬 대기분에 쌓는다.
 *
 * 하드코어 관문(isHardcoreChangeAllowed)은 두 경로가 갈라지기 **전에** 탄다 — planSettingsSave가
 * 그 순서를 강제한다. 여기서 오프라인만 빼주면 "인터넷을 끊고 한도를 늘린다"는 새 우회로를
 * 우리 손으로 만드는 셈이다.
 *
 * @returns {Promise<{ok: boolean, offline?: boolean, violations?: Array, error?: object}>}
 */
async function persistSettings(patch, raiseReason = null, asDefault = false) {
  const plan = planSettingsSave({
    accessState,
    current: currentSettings,
    patch,
    raiseReason,
    asDefault
  });
  if (plan.action === 'needsReason') return { ok: false, needsReason: true };
  if (plan.action === 'blocked') return { ok: false, violations: plan.violations };

  // 올리는 저장이면 plan.patch에 원래 한도와 날짜(limit_boost_date/limit_base)가 붙어 있다.
  if (plan.action === 'local') {
    await saveLocally(plan.patch, plan.settings);
    return { ok: true, offline: true, raiseQueued: plan.raiseQueued };
  }

  const { error } = await supabase
    .from('settings')
    .upsert({ user_id: currentUserId, ...plan.patch, updated_at: new Date().toISOString() });
  if (error) {
    // 화면을 연 뒤에 서버가 죽는 경우 — 무료 프로젝트 pause가 정확히 이렇게 온다. 사용자는 방금
    // 명시적으로 값을 바꿨으므로 버리지 않고 대기분으로 받아둔다. 서버가 답을 한 오류(RLS 거부 등)는
    // 진짜 실패라 그대로 보여준다.
    if (isOfflineFailure(error)) {
      accessState = ACCESS_STATE.offline;
      await saveLocally(plan.patch, plan.settings);
      return { ok: true, offline: true, raiseQueued: plan.raiseQueued };
    }
    return { ok: false, error };
  }

  currentSettings = plan.settings;
  await setStorage({ settingsCache: currentSettings });
  await notifyBackground();
  return { ok: true, offline: false, raiseQueued: plan.raiseQueued };
}

/** persistSettings 실패 결과를 화면 문구로. */
function saveFailureText(result) {
  return result.violations
    ? `${t('options_hardcore_blocked')} ${result.violations
        .map((violation) => t(violation.messageKey))
        .join(', ')}`
    : t('options_save_failed', [result.error.message]);
}

/**
 * 오프라인 저장: 대기분에 쌓고, 로컬 캐시도 같이 갱신한다.
 * 캐시를 함께 쓰는 이유는 차단 판정이 그 값을 보기 때문이다 — 서버에 못 올렸다고 방금 줄인 한도가
 * 안 먹으면 사용자 입장에서는 저장이 안 된 것과 같다(storage.onChanged로 백그라운드가 바로 읽는다).
 */
async function saveLocally(patch, nextSettings) {
  pendingSync = await queuePendingSettings(patch, { userId: currentUserId });
  currentSettings = nextSettings;
  await setStorage({ settingsCache: currentSettings });
  await notifyBackground();
  renderSyncState();
}

async function updateHardcoreFields(fields) {
  const result = await persistSettings(fields);
  if (!result.ok) {
    const reason = result.violations
      ? result.violations.map((violation) => t(violation.messageKey)).join(', ')
      : result.error.message;
    alert(t('options_action_failed', [reason]));
    return;
  }
  renderHardcoreState();
}

// --- 점진적 감량 (lib/taper.js) ---
// 목표가 있으면 이번 주·다음 주 한도와 목표를, 없으면 목표·기간 입력을 보여준다.
function renderTaper() {
  const goal = currentSettings?.taper_goal;
  document.getElementById('taperActive').style.display = goal ? '' : 'none';
  document.getElementById('taperSetup').style.display = goal ? 'none' : '';
  if (!goal) return;
  const today = getTodayDate();
  document.getElementById('taperStatus').textContent = t('options_taper_status', [
    formatDuration(scheduledMinutes(goal, today) * 60000),
    formatDuration(scheduledMinutes(goal, addDaysToDate(today, 7)) * 60000),
    formatDuration(goal.target_minutes * 60000)
  ]);
}

document.getElementById('startTaperButton').addEventListener('click', async () => {
  const notice = document.getElementById('taperNotice');
  const goal = startTaper(
    currentSettings,
    parseDurationMinutes(document.getElementById('taperTargetInput').value) ?? 0,
    Number(document.getElementById('taperWeeksInput').value),
    getTodayDate()
  );
  if (!goal) {
    notice.textContent = t('options_taper_cannot_start');
    return;
  }
  const result = await persistSettings({ taper_goal: goal });
  notice.textContent = result.ok ? '' : saveFailureText(result);
  renderTaper();
});

document.getElementById('stopTaperButton').addEventListener('click', async () => {
  const result = await persistSettings({ taper_goal: null });
  if (!result.ok) alert(saveFailureText(result));
  renderTaper();
});

document.getElementById('enableHardcoreButton').addEventListener('click', () => {
  updateHardcoreFields({ hardcore_mode: true, hardcore_disable_requested_at: null });
});
document.getElementById('requestHardcoreOffButton').addEventListener('click', async () => {
  // 스트릭 조회는 경고 문구를 꾸미기 위한 것뿐이다. 서버가 죽어 있으면 조용히 생략한다 —
  // 여기서 막으면 오프라인에서는 해제 요청 자체를 못 하게 되고, 그게 §3.3의 핵심 증상이다.
  let currentStreak = 0;
  if (accessState === ACCESS_STATE.online) {
    const { data: streak } = await supabase
      .from('streaks')
      .select('current_streak')
      .eq('user_id', currentUserId)
      .maybeSingle();
    currentStreak = streak?.current_streak || 0;
  }

  // 영어에서도 "your 1-day streak / your 5-day streak"로 형태가 같아 단복수를 나누지 않는다.
  const streakWarning =
    currentStreak > 0 ? t('options_hardcore_off_streak_warning', [String(currentStreak)]) : '';
  if (!confirm(t('options_hardcore_off_confirm', [streakWarning]))) return;

  updateHardcoreFields({ hardcore_disable_requested_at: new Date().toISOString() });
});
document.getElementById('cancelHardcoreOffButton').addEventListener('click', () => {
  updateHardcoreFields({ hardcore_disable_requested_at: null });
});

// --- 화이트리스트 영상 미리보기 ---
// 영상 ID만 봐서는 무슨 영상인지 알 수 없어서 썸네일과 제목을 붙인다. 썸네일은 i.ytimg.com의
// 고정 주소라 바로 띄우고, 제목·채널은 YouTube oEmbed에서 받는다 (host_permissions에 youtube.com이
// 있어 CORS 없이 된다). 받은 값은 화면에만 쓰고 저장하지 않는다 — 동기화되는 whitelist는 계속
// 문자열 목록이다.
const videoInfoCache = new Map();

/** `{ title, author }`, 없는 영상이면 `{ missing: true }`, 그 밖의 실패는 `{}`. */
function fetchVideoInfo(videoId) {
  if (!videoInfoCache.has(videoId)) {
    const watchUrl = `https://www.youtube.com/watch?v=${videoId}`;
    const request = fetch(
      `https://www.youtube.com/oembed?format=json&url=${encodeURIComponent(watchUrl)}`,
      { credentials: 'omit' }
    )
      .then(async (res) => {
        // 400/404는 없는 영상(삭제·비공개, 또는 영상 ID가 아닌 낱말)이다. 401은 퍼가기가 막힌
        // 영상이라 제목만 못 받을 뿐 영상은 있다.
        if (res.status === 400 || res.status === 404) return { missing: true };
        if (!res.ok) return {};
        const data = await res.json();
        return { title: data.title || '', author: data.author_name || '' };
      })
      .catch(() => {
        // 네트워크 실패는 캐시에 남기지 않는다 — 다음 렌더에서 다시 시도한다.
        videoInfoCache.delete(videoId);
        return {};
      });
    videoInfoCache.set(videoId, request);
  }
  return videoInfoCache.get(videoId);
}

function buildVideoPreview(videoId) {
  const watchUrl = `https://www.youtube.com/watch?v=${videoId}`;
  const link = (className) => {
    const a = document.createElement('a');
    a.className = className;
    a.href = watchUrl;
    a.target = '_blank';
    a.rel = 'noopener noreferrer';
    return a;
  };

  const thumb = link('whitelist-thumb');
  const img = document.createElement('img');
  img.src = `https://i.ytimg.com/vi/${videoId}/mqdefault.jpg`;
  img.alt = '';
  img.loading = 'lazy';
  img.addEventListener('error', () => img.remove());
  thumb.appendChild(img);

  const meta = document.createElement('div');
  meta.className = 'whitelist-meta';
  const title = link('whitelist-title');
  title.textContent = t('options_whitelist_title_loading');
  const channel = document.createElement('span');
  channel.className = 'whitelist-channel';
  meta.append(title, channel);

  fetchVideoInfo(videoId).then((info) => {
    if (info.title) {
      title.textContent = info.title;
      channel.textContent = info.author;
      return;
    }
    title.textContent = t(
      info.missing ? 'options_whitelist_video_missing' : 'options_whitelist_title_unavailable'
    );
    // 없는 영상이면 i.ytimg.com이 회색 대체 이미지를 주므로 썸네일도 걷는다.
    if (info.missing) img.remove();
  });

  return { thumb, meta };
}

let whitelist = [];
const whitelistListEl = document.getElementById('whitelistList');
const whitelistErrorEl = document.getElementById('whitelistError');

function showWhitelistError(text) {
  whitelistErrorEl.textContent = text;
  whitelistErrorEl.style.display = text ? '' : 'none';
}

// 화이트리스트는 추가·수정·삭제하는 즉시 저장한다. 예전엔 "추가"가 화면 목록에만 넣고 실제
// 저장은 맨 아래 "저장" 버튼이 했다. 추가 버튼을 누르면 등록된 줄 알고 넘어가기 쉬운데, 그러면
// 서버와 백그라운드는 그 항목을 모른다 — 영상은 판정 전이라 잠깐 재생되다가 다음 판정(1분
// 알람, 팝업을 열 때 생기는 창 포커스 이벤트)에서 꺼져서 "팝업을 열면 화이트리스트 영상이
// 꺼진다"로 보였다. 하드코어 관문은 persistSettings가 그대로 태운다(추가는 거부, 삭제는 허용).
let whitelistSaveQueue = Promise.resolve(true);

/**
 * `change(현재 목록 사본)`이 돌려준 새 목록을 저장한다. null이면 바꿀 게 없다는 뜻이다.
 * 저장이 실패하면 목록은 그대로 두고 사유를 띄운다. 연달아 눌러도 순서대로 저장되게 줄을 세운다.
 * @returns {Promise<boolean>} 저장됐거나 바꿀 게 없었으면 true
 */
function updateWhitelist(change) {
  const run = whitelistSaveQueue.then(async () => {
    const next = change([...whitelist]);
    if (!next) return true;
    let ok = false;
    try {
      const result = await persistSettings({ whitelist: next });
      ok = result.ok;
      if (ok) whitelist = next;
      showWhitelistError(ok ? '' : saveFailureText(result));
    } catch (e) {
      showWhitelistError(t('options_save_failed', [e?.message ?? String(e)]));
    }
    renderWhitelist();
    return ok;
  });
  whitelistSaveQueue = run.catch(() => false);
  return run;
}

function buildWhitelistRow(entry, idx) {
  const row = document.createElement('div');
  row.className = 'whitelist-item';

  const input = document.createElement('input');
  input.type = 'text';
  input.value = entry;
  input.addEventListener('change', () => {
    const value = input.value.trim();
    const errorKey = whitelistEntryError(value);
    if (errorKey) {
      showWhitelistError(t(errorKey));
      input.value = entry;
      return;
    }
    // 추가할 때와 같은 정규화(영상 주소 → 영상 ID). 저장 중에 목록이 바뀌었으면 손대지 않는다.
    const normalized = normalizeWhitelistEntry(value);
    updateWhitelist((list) => {
      if (list[idx] !== entry) return null;
      list[idx] = normalized;
      return [...new Set(list)];
    });
  });

  const removeButton = document.createElement('button');
  removeButton.className = 'btn-secondary';
  removeButton.dataset.remove = idx;
  removeButton.textContent = t('action_delete');
  removeButton.addEventListener('click', () => {
    updateWhitelist((list) => (list[idx] === entry ? list.filter((_, i) => i !== idx) : null));
  });

  const videoId = whitelistVideoId(entry);
  if (videoId) {
    const { thumb, meta } = buildVideoPreview(videoId);
    row.classList.add('whitelist-video');
    meta.appendChild(input);
    row.append(thumb, meta);
  } else {
    row.appendChild(input);
  }
  row.appendChild(removeButton);

  // 검증이 없던 시절에 저장됐거나 다른 기기에서 동기화돼 들어온 항목은 지금 규칙으로 해석이
  // 안 될 수 있다. 그런 항목은 판정에서 무시되므로(blockDecision.js), 왜 안 먹는지를 여기서
  // 밝힌다 — 안 그러면 "화이트리스트에 있는데 차단된다"로 보인다.
  const invalidKey = whitelistEntryError(entry);
  if (invalidKey) {
    const warning = document.createElement('p');
    warning.className = 'whitelist-invalid';
    warning.textContent = `${t('options_whitelist_ignored')} ${t(invalidKey)}`;
    row.appendChild(warning);
  }

  return row;
}

function renderWhitelist() {
  whitelistListEl.replaceChildren(...whitelist.map(buildWhitelistRow));
}
document.getElementById('addWhitelistButton').addEventListener('click', async () => {
  if (accessState === ACCESS_STATE.signedOut) return;
  const input = document.getElementById('whitelistInput');
  const value = input.value.trim();
  if (!value) return;

  // 검증은 lib/whitelist.js가 소유한다 — 판정(isWhitelistedUrl)이 쓰는 것과 같은 함수라야
  // "저장은 되는데 안 먹는" 항목이 안 생긴다. 거부 사유는 화면에 그대로 보여준다: 조용히
  // 안 먹는 항목을 남겨두면 사용자는 화이트리스트가 동작한다고 믿는다.
  const errorKey = whitelistEntryError(value);
  if (errorKey) {
    showWhitelistError(t(errorKey));
    return;
  }

  // 영상 주소를 여러 번 붙여넣어도 같은 영상 ID라 한 줄만 남는다.
  const normalized = normalizeWhitelistEntry(value);
  // 입력값은 저장에 성공했을 때만 비운다 — 하드코어 거부 등으로 실패하면 고쳐 쓸 수 있게 남긴다.
  const saved = await updateWhitelist((list) =>
    list.includes(normalized) ? null : [...list, normalized]
  );
  if (saved) input.value = '';
});

// --- 예약 차단(요일별 반복 시간대 자동 차단) ---
// 판정 로직(wrap 규칙 등)은 lib/schedule.js, 여기선 편집 UI만 담당한다.
const DAY_LABEL_KEYS = [
  'weekday_short_sun',
  'weekday_short_mon',
  'weekday_short_tue',
  'weekday_short_wed',
  'weekday_short_thu',
  'weekday_short_fri',
  'weekday_short_sat'
];

function minutesToTimeInputValue(minutes) {
  const normalized = ((minutes % 1440) + 1440) % 1440;
  const h = Math.floor(normalized / 60);
  const m = normalized % 60;
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`;
}

function timeInputValueToMinutes(value) {
  const [h, m] = (value || '0:0').split(':').map(Number);
  return (Number.isFinite(h) ? h : 0) * 60 + (Number.isFinite(m) ? m : 0);
}

let scheduledBlocks = [];
const scheduleListEl = document.getElementById('scheduleList');

function renderScheduledBlocks() {
  scheduleListEl.innerHTML = '';
  scheduledBlocks.forEach((block, idx) => {
    if (!Array.isArray(block.days) || block.days.length !== 7) block.days = [1, 1, 1, 1, 1, 1, 1];

    const row = document.createElement('div');
    row.className = 'schedule-item';

    const header = document.createElement('div');
    header.className = 'schedule-item-header';

    const labelInput = document.createElement('input');
    labelInput.type = 'text';
    labelInput.className = 'schedule-label';
    labelInput.placeholder = t('options_schedule_label_placeholder');
    labelInput.value = block.label || '';
    labelInput.addEventListener('change', () => {
      scheduledBlocks[idx].label = labelInput.value;
    });

    const enabledLabel = document.createElement('label');
    enabledLabel.className = 'checkbox-row schedule-enabled-toggle';
    const enabledInput = document.createElement('input');
    enabledInput.type = 'checkbox';
    enabledInput.checked = block.enabled !== false;
    enabledInput.addEventListener('change', () => {
      scheduledBlocks[idx].enabled = enabledInput.checked;
    });
    enabledLabel.appendChild(enabledInput);
    enabledLabel.appendChild(document.createTextNode(t('options_schedule_enabled')));

    const removeButton = document.createElement('button');
    removeButton.className = 'btn-secondary';
    removeButton.textContent = t('action_delete');
    removeButton.addEventListener('click', () => {
      scheduledBlocks.splice(idx, 1);
      renderScheduledBlocks();
    });

    header.appendChild(labelInput);
    header.appendChild(enabledLabel);
    header.appendChild(removeButton);

    const daysRow = document.createElement('div');
    daysRow.className = 'schedule-days';
    DAY_LABEL_KEYS.forEach((labelKey, dayIdx) => {
      const dayLabel = document.createElement('label');
      dayLabel.className = 'day-toggle-chip';
      const dayInput = document.createElement('input');
      dayInput.type = 'checkbox';
      dayInput.checked = !!block.days[dayIdx];
      dayInput.addEventListener('change', () => {
        scheduledBlocks[idx].days[dayIdx] = dayInput.checked ? 1 : 0;
      });
      dayLabel.appendChild(dayInput);
      dayLabel.appendChild(document.createTextNode(t(labelKey)));
      daysRow.appendChild(dayLabel);
    });

    const timesRow = document.createElement('div');
    timesRow.className = 'schedule-times';

    const startInput = document.createElement('input');
    startInput.type = 'time';
    startInput.value = minutesToTimeInputValue(block.startMinute ?? 22 * 60);
    startInput.addEventListener('change', () => {
      scheduledBlocks[idx].startMinute = timeInputValueToMinutes(startInput.value);
    });

    const tilde = document.createElement('span');
    tilde.textContent = '~';

    const endInput = document.createElement('input');
    endInput.type = 'time';
    endInput.value = minutesToTimeInputValue(block.endMinute ?? 7 * 60);
    endInput.addEventListener('change', () => {
      scheduledBlocks[idx].endMinute = timeInputValueToMinutes(endInput.value);
    });

    timesRow.appendChild(startInput);
    timesRow.appendChild(tilde);
    timesRow.appendChild(endInput);

    row.appendChild(header);
    row.appendChild(daysRow);
    row.appendChild(timesRow);
    scheduleListEl.appendChild(row);
  });
}

document.getElementById('addScheduleButton').addEventListener('click', () => {
  scheduledBlocks.push({
    id: `sb-${Date.now()}`,
    label: t('options_schedule_default_label'),
    days: [1, 1, 1, 1, 1, 1, 1],
    startMinute: 22 * 60,
    endMinute: 7 * 60,
    enabled: true
  });
  renderScheduledBlocks();
});

function fillForm(loaded) {
  // 어제 올린 한도는 되돌린 값으로 보여준다. 옛 값을 그대로 띄우면 저장 한 번에 상향이 다시 잡힌다.
  const current = revertExpiredBoost(loaded, getTodayDate());
  // 한도 칸은 기본 한도를, "오늘 한도" 칸은 지금(오늘만 올린 것 포함) 한도를 보여준다.
  const settings = defaultLimit(current);
  document.getElementById('todayLimitInput').value = formatDurationInput(
    todayLimitMinutes(current, todayDayIndex()),
    current.daily_limit_reset_frequency === 'by_day' ? -1 : null
  );
  const mode = LIMIT_MODES.includes(settings.daily_limit_reset_frequency)
    ? settings.daily_limit_reset_frequency
    : 'daily';
  limitModeSelect.value = mode;
  showLimitMode(mode);

  // 컬럼이 생기기 전 행이면 undefined로 내려온다 — 0(한도 없음)이 아니라 기본값을 보여준다.
  document.getElementById('weeklyLimitInput').value = formatDurationInput(
    settings.weekly_limit_ms == null ? 210 : settings.weekly_limit_ms / 60000
  );
  document.getElementById('sessionLimitInput').value = formatDurationInput(
    settings.session_limit_minutes ?? 0
  );
  document.getElementById('sessionWindowInput').value = formatDurationInput(
    settings.session_window_minutes ?? DEFAULT_SESSION_WINDOW_MINUTES
  );

  document.getElementById('dailyLimitInput').value = formatDurationInput(
    (settings.daily_limit_ms || 0) / 60000
  );

  document.querySelectorAll('.day-limit-row').forEach((row) => {
    const day = row.dataset.day;
    const val = settings.daily_limit_by_day?.[day];
    row.querySelector('input').value = formatDurationInput(val === undefined ? 30 : val, -1);
  });

  // 0 = 제한 없음 (schema.sql의 shorts_limit_ms 주석과 같은 컨벤션). 서버에 컬럼이 없던 시절의
  // 행이면 undefined로 내려오는데, 그것도 0(제한 없음)으로 보여주는 게 맞다.
  document.getElementById('shortsLimitInput').value = formatDurationInput(
    (settings.shorts_limit_ms || 0) / 60000
  );

  document.getElementById('alwaysBlockShortsToggle').checked = !!settings.always_block_shorts;

  whitelist = Array.isArray(settings.whitelist) ? [...settings.whitelist] : [];
  renderWhitelist();

  document.getElementById('emergencyUsesInput').value = settings.emergency_config?.dailyUses ?? 3;
  document.getElementById('emergencyResetSelect').value =
    settings.emergency_config?.resetFrequency || 'daily';

  document.getElementById('alarmIntervalInput').value = formatDurationInput(
    settings.alarm_interval_minutes ?? 0
  );
  document.getElementById('alarmMilestonesToggle').checked =
    settings.alarm_milestones_enabled !== false;

  scheduledBlocks = Array.isArray(settings.scheduled_blocks)
    ? settings.scheduled_blocks.map((b) => ({
        ...b,
        days: Array.isArray(b.days) ? [...b.days] : [1, 1, 1, 1, 1, 1, 1]
      }))
    : [];
  renderScheduledBlocks();

  currentSettings = settings;
  renderHardcoreState();
  renderTaper();
}

/**
 * 시간 칸 하나를 분으로 읽는다(lib/duration.js). "무제한"은 그 칸의 한도 없음 값(unlimitedValue)으로,
 * 못 알아보면 저장을 막는다 — 조용히 0으로 바꾸면 한도가 사라진다.
 */
function readDurationInput(input, unlimitedValue = 0) {
  const minutes = parseDurationMinutes(input.value);
  if (minutes === null) {
    input.focus();
    throw new Error(t('options_duration_invalid', [input.value]));
  }
  return minutes === -1 ? unlimitedValue : minutes;
}

const durationMinutes = (id, unlimitedValue = 0) =>
  readDurationInput(document.getElementById(id), unlimitedValue);

/** 연속 시청 시간 창 길이. 0·"무제한"은 창이 될 수 없어서 못 읽은 값처럼 알린다. */
function sessionWindowMinutes() {
  const input = document.getElementById('sessionWindowInput');
  const minutes = readDurationInput(input);
  if (minutes > 0) return minutes;
  input.focus();
  throw new Error(t('options_duration_invalid', [input.value]));
}

// 칸을 벗어나면 읽은 값을 "2시간 30분" 모양으로 다시 써서, 무엇으로 읽혔는지 바로 보이게 한다.
document.querySelectorAll('.duration-input').forEach((input) => {
  input.placeholder = t('options_duration_placeholder');
  input.addEventListener('blur', () => {
    const minutes = parseDurationMinutes(input.value);
    if (minutes === null) return;
    const byDay = input.closest('.day-limit-row');
    input.value = formatDurationInput(minutes, byDay ? -1 : null);
  });
});

function collectSettings() {
  const dailyLimitByDay = {};
  document.querySelectorAll('.day-limit-row').forEach((row) => {
    dailyLimitByDay[row.dataset.day] = readDurationInput(row.querySelector('input'), -1);
  });

  return {
    daily_limit_reset_frequency: limitModeSelect.value,
    weekly_limit_ms: durationMinutes('weeklyLimitInput') * 60000,
    session_limit_minutes: durationMinutes('sessionLimitInput'),
    session_window_minutes: sessionWindowMinutes(),
    daily_limit_ms: durationMinutes('dailyLimitInput') * 60000,
    daily_limit_by_day: dailyLimitByDay,
    // 입력이 비어 있으면 Number('')가 NaN이라 bigint 컬럼 upsert가 통째로 실패한다 — 0(제한 없음)으로 접는다.
    shorts_limit_ms: durationMinutes('shortsLimitInput') * 60000,
    always_block_shorts: document.getElementById('alwaysBlockShortsToggle').checked,
    whitelist,
    emergency_config: {
      dailyUses: Number(document.getElementById('emergencyUsesInput').value),
      resetFrequency: document.getElementById('emergencyResetSelect').value
    },
    alarm_interval_minutes: durationMinutes('alarmIntervalInput'),
    alarm_milestones_enabled: document.getElementById('alarmMilestonesToggle').checked,
    scheduled_blocks: scheduledBlocks
  };
}

document.getElementById('saveButton').addEventListener('click', async () => {
  if (accessState === ACCESS_STATE.signedOut) return;

  const statusEl = document.getElementById('saveStatus');
  let settings;
  try {
    settings = collectSettings();
  } catch (e) {
    statusEl.textContent = e.message;
    return;
  }
  statusEl.textContent = t('options_saving');

  // 하드코어 잠금은 입력 disabled가 아니라 **저장 직전 판정**이 최종 관문이다(온라인·오프라인
  // 공통). 화면에서 가리는 것만으로는 다른 탭에 열어둔 옛 옵션 페이지나 갱신 전 상태로 저장하는
  // 경로가 남는다 — 판정은 persistSettings 안의 planSettingsSave가 한다.
  // 한도 칸은 기본 한도다(매일 새벽 4시에 돌아갈 값). 오늘만 더 보는 건 아래 "오늘만 올리기".
  let result = await persistSettings(settings, null, true);
  // 한도를 올리는 저장은 이유를 받아야 한다(lib/limitRaise.js) — 10분 뒤에 적용된다.
  if (result.needsReason) {
    const reason = window.prompt(t('options_raise_reason_prompt'));
    if (!reason?.trim()) {
      statusEl.textContent = '';
      fillForm(currentSettings);
      return;
    }
    result = await persistSettings(settings, reason, true);
  }
  if (!result.ok) {
    statusEl.textContent = saveFailureText(result);
    return;
  }
  if (result.raiseQueued) {
    // 한도는 아직 그대로라 입력칸을 지금 값으로 되돌린다.
    fillForm(currentSettings);
    statusEl.textContent = t('options_raise_queued');
    return;
  }

  statusEl.textContent = result.offline ? t('options_saved_offline') : t('options_saved');
  setTimeout(() => (statusEl.textContent = ''), 2000);
});

/** 오늘(실효 날짜)의 요일 번호, 일요일 = 0. */
function todayDayIndex() {
  return new Date(`${getTodayDate()}T00:00:00`).getDay();
}

// 오늘만 올리기: 내일 새벽 4시에 기본 한도로 돌아간다(lib/limitBoost.js). 기본 한도 저장과 따로 둔다.
document.getElementById('todayLimitButton').addEventListener('click', async () => {
  if (accessState === ACCESS_STATE.signedOut) return;
  const statusEl = document.getElementById('todayLimitStatus');
  const current = revertExpiredBoost(currentSettings, getTodayDate());
  let minutes;
  try {
    minutes = readDurationInput(
      document.getElementById('todayLimitInput'),
      current.daily_limit_reset_frequency === 'by_day' ? -1 : 0
    );
  } catch (e) {
    statusEl.textContent = e.message;
    return;
  }
  const patch = todayLimitPatch(current, minutes, todayDayIndex());
  let result = await persistSettings(patch);
  if (result.needsReason) {
    const reason = window.prompt(t('options_today_raise_reason_prompt'));
    if (!reason?.trim()) {
      statusEl.textContent = '';
      fillForm(currentSettings);
      return;
    }
    result = await persistSettings(patch, reason);
  }
  if (!result.ok) {
    statusEl.textContent = saveFailureText(result);
    return;
  }
  fillForm(currentSettings);
  statusEl.textContent = result.raiseQueued
    ? t('options_raise_queued')
    : t(result.offline ? 'options_saved_offline' : 'options_saved');
});

// --- 동기화 상태 / 진단 ---
// 백그라운드가 남긴 실패 링버퍼(lib/diagnosticsStore.js)를 그대로 보여준다. 여기 뜨는 값은
// 시각·종류·짧은 코드·반복 횟수뿐이라 복사해서 남에게 보내도 계정이 특정되지 않는다
// (무엇을 걸러내는지는 lib/syncDiagnostics.js 맨 위 주석 참고).

const diagnosticsLastSuccessEl = document.getElementById('diagnosticsLastSuccess');
setupUsageSyncPanel(document.getElementById('usageSyncPanel'));
const diagnosticsListEl = document.getElementById('diagnosticsList');
const diagnosticsStatusEl = document.getElementById('diagnosticsStatus');

let diagnosticsSnapshot = { events: [], lastSuccessAtMillis: null };

// formatDiagnosticTime은 읽을 수 없는 값이면 null을 준다 — 어떤 말로 적을지는 화면이 정한다.
function formatTimeLabel(millis) {
  return formatDiagnosticTime(millis) ?? t('common_unknown');
}

function lastSuccessLabel(millis) {
  return millis === null ? t('common_none') : formatTimeLabel(millis);
}

function renderDiagnosticsRow(event) {
  const row = document.createElement('div');
  row.className = 'diagnostics-row';

  const time = document.createElement('span');
  time.className = 'diag-time';
  time.textContent = formatTimeLabel(event.atMillis);

  const kind = document.createElement('span');
  kind.className = 'diag-kind';
  // 모르는 종류(예전 버전이 남긴 값)는 번역할 이름이 없으니 저장된 값을 그대로 보여준다.
  const kindKey = diagnosticKindMessageKey(event.kind);
  kind.textContent = kindKey ? t(kindKey) : event.kind;

  // 코드는 오류 메시지에서 뽑아낸 값이라 innerHTML로 끼워 넣지 않는다(화이트리스트 렌더와 같은 원칙).
  const code = document.createElement('span');
  code.className = 'diag-code';
  code.textContent = event.code;

  row.append(time, kind, code);

  if (event.count > 1) {
    const count = document.createElement('span');
    count.className = 'diag-count';
    count.textContent = `x${event.count}`;
    row.appendChild(count);
  }
  return row;
}

async function renderDiagnostics() {
  diagnosticsSnapshot = await readDiagnostics();
  const { events, lastSuccessAtMillis } = diagnosticsSnapshot;

  diagnosticsLastSuccessEl.textContent = lastSuccessLabel(lastSuccessAtMillis);

  diagnosticsListEl.replaceChildren();
  if (events.length === 0) {
    const empty = document.createElement('div');
    empty.className = 'diagnostics-empty';
    empty.textContent = t('options_diagnostics_empty');
    diagnosticsListEl.appendChild(empty);
    return;
  }
  events.forEach((event) => diagnosticsListEl.appendChild(renderDiagnosticsRow(event)));
}

document.getElementById('refreshDiagnosticsButton').addEventListener('click', async () => {
  await renderDiagnostics();
  diagnosticsStatusEl.textContent = '';
});

document.getElementById('copyDiagnosticsButton').addEventListener('click', async () => {
  // 방금 실패가 더 쌓였을 수 있으니 화면에 그려둔 값이 아니라 저장소를 다시 읽고 복사한다.
  await renderDiagnostics();
  // 줄 순서와 "무엇을 내보내고 무엇을 버리는가"는 순수 함수가 정하고, 머리말 문구만 여기서 넣는다.
  const report = buildDiagnosticsReport(diagnosticsSnapshot.events, {
    title: t('diag_report_title'),
    lastSuccess: t('diag_report_last_success', [
      lastSuccessLabel(diagnosticsSnapshot.lastSuccessAtMillis)
    ]),
    noFailures: t('diag_report_no_failures'),
    failureCount: tCount('diag_report_failure_count', diagnosticsSnapshot.events.length),
    // 화면 쪽 formatTimeLabel과 같은 문구를 쓴다 — 같은 줄을 화면에서는 "알 수 없음",
    // 복사본에서는 "null"로 읽게 되면 안 된다.
    unknownTime: t('common_unknown')
  });
  try {
    await navigator.clipboard.writeText(report);
    diagnosticsStatusEl.textContent = t('options_diagnostics_copied');
  } catch {
    // 클립보드 권한이 막혀 있으면(포커스 없음 등) 조용히 실패한다 — 이 기능이 진단 도구인데
    // 여기서까지 소리 없이 넘어가면 곤란하다.
    diagnosticsStatusEl.textContent = t('options_diagnostics_copy_failed');
  }
  setTimeout(() => (diagnosticsStatusEl.textContent = ''), 3000);
});

document.getElementById('clearDiagnosticsButton').addEventListener('click', async () => {
  await clearDiagnostics();
  await renderDiagnostics();
  diagnosticsStatusEl.textContent = t('options_diagnostics_cleared');
  setTimeout(() => (diagnosticsStatusEl.textContent = ''), 3000);
});

// --- 계정 삭제(위험 구역) ---
// 되돌릴 수 없는 동작이라 두 단계로 막는다: confirm 한 번 + 본인 이메일 직접 입력.
// 순서도 중요하다 — 서버(Edge Function) 삭제가 성공했을 때만 로그아웃하고 로컬을 비운다.
// 반대로 하면 삭제가 실패했는데 내 기록만 날아가는 최악의 경우가 생긴다.
const deleteAccountButton = document.getElementById('deleteAccountButton');
const deleteAccountConfirmBlock = document.getElementById('deleteAccountConfirmBlock');
const deleteAccountPhraseEl = document.getElementById('deleteAccountPhrase');
const deleteAccountConfirmInput = document.getElementById('deleteAccountConfirmInput');
const confirmDeleteAccountButton = document.getElementById('confirmDeleteAccountButton');
const cancelDeleteAccountButton = document.getElementById('cancelDeleteAccountButton');
const deleteAccountStatus = document.getElementById('deleteAccountStatus');

// 이메일 없이 가입된 계정(소셜 등)이면 확인 문구로 짧은 낱말 하나를 쓴다(ko '삭제' / en 'delete').
const DELETE_FALLBACK_PHRASE = t('options_delete_fallback_phrase');
let deleteConfirmPhrase = '';
let deleteInFlight = false;

function normalizeDeletePhrase(value) {
  return (value || '').trim().toLowerCase();
}

function renderDeleteConfirmState() {
  const matched =
    !!deleteConfirmPhrase &&
    normalizeDeletePhrase(deleteAccountConfirmInput.value) ===
      normalizeDeletePhrase(deleteConfirmPhrase);
  confirmDeleteAccountButton.disabled = deleteInFlight || !matched;
}

function setDeleteControlsDisabled(disabled) {
  deleteAccountButton.disabled = disabled;
  cancelDeleteAccountButton.disabled = disabled;
  deleteAccountConfirmInput.disabled = disabled;
}

deleteAccountConfirmInput.addEventListener('input', renderDeleteConfirmState);

deleteAccountButton.addEventListener('click', () => {
  if (deleteInFlight) return;
  if (!confirm(t('options_delete_confirm_message'))) return;

  deleteAccountConfirmBlock.style.display = '';
  deleteAccountConfirmInput.value = '';
  deleteAccountStatus.textContent = '';
  renderDeleteConfirmState();
  deleteAccountConfirmInput.focus();
});

cancelDeleteAccountButton.addEventListener('click', () => {
  if (deleteInFlight) return;
  deleteAccountConfirmBlock.style.display = 'none';
  deleteAccountConfirmInput.value = '';
  deleteAccountStatus.textContent = '';
  renderDeleteConfirmState();
});

confirmDeleteAccountButton.addEventListener('click', async () => {
  // 버튼 disabled와 별개로 한 번 더 막는다 — 연타로 두 번 삭제가 나가면 안 된다.
  if (deleteInFlight) return;
  if (
    normalizeDeletePhrase(deleteAccountConfirmInput.value) !==
    normalizeDeletePhrase(deleteConfirmPhrase)
  )
    return;

  deleteInFlight = true;
  confirmDeleteAccountButton.disabled = true;
  setDeleteControlsDisabled(true);
  deleteAccountStatus.textContent = t('options_deleting_account');

  const { error } = await supabase.functions.invoke('delete-account');
  if (error) {
    // 서버가 거절했으면 로컬은 아무것도 건드리지 않는다. 로그인 상태 그대로 두고 다시 시도할 수 있게.
    deleteInFlight = false;
    setDeleteControlsDisabled(false);
    deleteAccountStatus.textContent = t('options_delete_failed', [error.message]);
    renderDeleteConfirmState();
    return;
  }

  // 서버 세션은 이미 죽었으니 네트워크를 타지 않는 로컬 로그아웃만 한다.
  // (세션 키는 이 호출이 스스로 지운다 — 아래 목록에 동적 이름을 적을 수 없는 이유.)
  await supabase.auth.signOut({ scope: 'local' });
  // clear()가 아니라 **명시 목록**으로 지운다. 저장소에는 계정에서 온 값과 "지금 이 기기를 막고
  // 있는 상태"가 섞여 있어서, 통째로 비우면 삭제가 잠금 해제 수단이 된다 — 특히 남은 긴급 시청
  // 횟수(emergency_uses_today)까지 날아가 탈퇴 후 재가입이 횟수를 full로 되돌린다.
  // 무엇을 지우고 무엇을 남기는지와 그 근거는 lib/accountReset.js에 있다(안드로이드
  // AppState.clearAccountData와 같은 정책).
  await chrome.storage.local.remove([...ACCOUNT_DELETE_REMOVED_KEYS]);
  // 다른 설정 변경과 같은 경로로 백그라운드에 알린다. 이미 지운 뒤라 실패해도 되돌릴 게 없다.
  await chrome.runtime.sendMessage({ action: 'settingsUpdated' }).catch(() => {});

  clearInterval(hardcorePendingInterval);
  signedOutView.style.display = 'none';
  signedInView.style.display = 'none';
  accountDeletedView.style.display = '';
});

document.getElementById('deletedSignUpButton').addEventListener('click', () => {
  chrome.tabs.create({ url: chrome.runtime.getURL('auth/auth.html') });
});

// --- 오프라인 · 동기화 대기 표시 ---

const offlineNotice = document.getElementById('offlineNotice');
const offlineNoticeText = document.getElementById('offlineNoticeText');
const pendingSyncText = document.getElementById('pendingSyncText');
const pendingRejectedText = document.getElementById('pendingRejectedText');
const pendingRejectedDismiss = document.getElementById('pendingRejectedDismiss');

// 확인을 눌러야 사라진다. 자동으로 걷으면 화면을 안 보고 있던 사이에 지나가버려, 결국
// "조용히 버린 것"과 같아진다.
pendingRejectedDismiss.addEventListener('click', async () => {
  pendingRejected = null;
  await chrome.storage.local.remove(PENDING_REJECTED_KEY);
  renderSyncState();
});

function renderSyncState() {
  const offline = accessState === ACCESS_STATE.offline;
  offlineNotice.style.display = offline || pendingSync || pendingRejected ? '' : 'none';
  offlineNoticeText.style.display = offline ? '' : 'none';
  pendingSyncText.style.display = pendingSync ? '' : 'none';
  if (pendingSync) {
    pendingSyncText.textContent = t('options_pending_sync_notice', [
      formatTimeLabel(pendingSync.updatedAtMillis)
    ]);
  }

  // 대기분이 서버 기준 재검증에서 거부된 경우. 조용히 버리면 사용자는 저장된 줄 알기 때문에,
  // 무엇이 왜 안 올라갔는지를 여기서 알린다(QA_REVIEW §10.4).
  pendingRejectedText.style.display = pendingRejected ? '' : 'none';
  pendingRejectedDismiss.style.display = pendingRejected ? '' : 'none';
  if (pendingRejected) {
    const reasons = (pendingRejected.messageKeys || []).map((key) => t(key)).join(', ');
    pendingRejectedText.textContent = t('options_pending_rejected_notice', [reasons]);
  }
}

// 백그라운드가 온라인 복귀 시 대기분을 올리면 이 키가 사라진다. 화면을 열어둔 채로 서버가
// 살아나는 경우가 흔하므로("잠깐 끊겼다가 돌아옴"), 그때 표시를 지우고 저장 경로도 서버로 되돌린다.
chrome.storage.onChanged.addListener((changes, areaName) => {
  if (areaName !== 'local') return;
  if (changes[PENDING_REJECTED_KEY]) {
    pendingRejected = changes[PENDING_REJECTED_KEY].newValue ?? null;
    renderSyncState();
  }
  if (!changes[PENDING_SETTINGS_KEY]) return;
  const next = readPendingFor(changes[PENDING_SETTINGS_KEY].newValue, currentUserId);
  if (pendingSync && !next && accessState === ACCESS_STATE.offline) {
    // 대기분을 올렸다는 건 서버에 닿았다는 뜻이다. 착각이었더라도 다음 저장이 실패하면
    // persistSettings가 다시 오프라인으로 접는다.
    accessState = ACCESS_STATE.online;
  }
  pendingSync = next;
  renderSyncState();
});

async function init() {
  const { data, error } = await supabase.auth.getUser();
  const { data: sessionData, error: sessionError } = await supabase.auth.getSession();
  const access = resolveAccessState({
    user: data?.user ?? null,
    userError: error,
    session: sessionData?.session ?? null,
    sessionError
  });
  accessState = access.state;
  currentUserId = access.userId;

  if (accessState === ACCESS_STATE.signedOut) {
    signedOutView.style.display = '';
    signedInView.style.display = 'none';
    return;
  }
  signedOutView.style.display = 'none';
  signedInView.style.display = '';

  // 오프라인이면 서버에서 이메일을 못 받는다. 세션에 실려 있는 값으로 대신한다.
  deleteConfirmPhrase =
    data?.user?.email || sessionData?.session?.user?.email || DELETE_FALLBACK_PHRASE;
  deleteAccountPhraseEl.textContent = deleteConfirmPhrase;
  renderDeleteConfirmState();

  await renderDiagnostics();

  const stored = await getStorage(['settingsCache', PENDING_REJECTED_KEY]);
  const settingsCache = stored.settingsCache;
  pendingRejected = stored[PENDING_REJECTED_KEY] ?? null;
  pendingSync = readPendingFor(await readPendingSettings(), currentUserId);

  if (accessState === ACCESS_STATE.offline) {
    // 서버를 못 읽으므로 pull은 없다. 로컬 캐시(+아직 못 올린 대기분)가 유일한 진실이다.
    // 캐시조차 없으면 기본값으로라도 띄운다 — "아무것도 못 바꾸는 화면"보다 낫다.
    //
    // 한계: 이 경우 하드코어 판정의 기준값도 기본값(잠금 없음)이 된다. 다만 캐시가 없으면
    // 백그라운드의 차단 판정도 같은 기본값을 쓰므로 애초에 잠겨 있지 않은 상태고, 캐시를 직접
    // 지울 수 있는 사람은 이미 §1.1(확장 비활성화)로 더 빨리 빠져나간다.
    fillForm(applyPendingSettings(settingsCache || DEFAULT_FORM_SETTINGS, pendingSync));
    renderSyncState();
    return;
  }

  const { data: row, error: pullError } = await supabase
    .from('settings')
    .select('*')
    .eq('user_id', currentUserId)
    .maybeSingle();
  if (pullError && isOfflineFailure(pullError)) {
    // 인증은 통했는데 데이터 조회에서 막힌 경우도 사용자에게는 같은 상황이다.
    accessState = ACCESS_STATE.offline;
    fillForm(applyPendingSettings(settingsCache || DEFAULT_FORM_SETTINGS, pendingSync));
    renderSyncState();
    return;
  }

  // 승자 규칙: 대기분이 있으면 그것을 서버에 올리고(사용자가 방금 한 명시적 변경이 이긴다),
  // 없으면 기존 계약대로 서버를 pull 한다. 백그라운드도 같은 일을 하지만 upsert라 겹쳐도 무해하고,
  // 화면을 여는 순간 표시가 바로 걷히는 편이 낫다.
  const plan = resolveSettingsSyncPlan({ pending: pendingSync, cached: settingsCache });
  if (plan.action === 'push') {
    // 여기도 서비스워커의 flushPendingSettings와 같은 재검증을 태운다(QA_REVIEW §10.4).
    // 이 경로만 빼두면 "옵션 화면을 먼저 여는 것"이 게이트를 건너뛰는 방법이 된다.
    // 서버 행(row)은 위에서 이미 읽었으므로 왕복이 더 늘지는 않는다.
    const push = planPendingSettingsPush({
      pending: pendingSync,
      remote: row,
      cached: settingsCache
    });
    if (push.dropped.length > 0) {
      pendingRejected = {
        messageKeys: push.dropped.map((violation) => violation.messageKey),
        atMillis: Date.now()
      };
      await setStorage({ [PENDING_REJECTED_KEY]: pendingRejected });
    }
    const { error: pushError } =
      Object.keys(push.patch).length === 0
        ? { error: null }
        : await supabase.from('settings').upsert({
            user_id: currentUserId,
            ...push.patch,
            updated_at: new Date().toISOString()
          });
    if (!pushError) {
      // 오프라인에서 하드코어가 실제로 풀렸다면 스트릭 리셋도 같이 밀려 있다. 백그라운드
      // flushPendingSettings와 같은 처리 — 여기서 빼먹으면 옵션 화면을 먼저 여는 것이
      // "연속 기록을 지키며 하드코어를 푸는" 방법이 된다.
      if (plan.resetStreak) {
        await supabase
          .from('streaks')
          .update({ current_streak: 0, current_perfect_streak: 0, missed_once: false })
          .eq('user_id', currentUserId);
      }
      await clearPendingSettings();
      pendingSync = null;
      await setStorage({ settingsCache: push.settings });
      await notifyBackground();
    }
    fillForm(push.settings);
  } else {
    fillForm(resolveSettingsCacheAfterPull(settingsCache || {}, row, DEFAULT_FORM_SETTINGS));
  }
  renderSyncState();
}

init();
