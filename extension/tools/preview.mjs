// 확장 화면 미리보기: dist를 로컬 서버로 띄우고, chrome.* API와 Supabase 응답을 가짜 데이터로 채운 뒤
// headless Chrome으로 스크린샷을 찍는다. UI를 바꾼 뒤에는 이걸로 **실제 화면을 보고** 끝낸다
// (CLAUDE.md "UI 변경 체크리스트").
//
//   node tools/preview.mjs popup                 → tools/out/popup-default.png
//   node tools/preview.mjs options --scenario=weekly
//   node tools/preview.mjs popup --height=900    (팝업 전체 길이를 보고 싶을 때)
//   node tools/preview.mjs popup --theme=light   (기본은 dark — 둘 다 볼 것)
//
// 시나리오: default(하드코어·연속 시청 30분 중 20분), weekly(주간 2000분 한도), raised(주간 기본 14시간에
// 오늘만 20시간), blocked(연속 시청 다 씀).
// Chrome 경로는 CHROME_PATH로 바꿀 수 있다. 먼저 dist를 새로 빌드한다.

import { createServer } from 'node:http';
import { execFileSync, spawn } from 'node:child_process';
import { setTimeout as sleep } from 'node:timers/promises';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { extname, join, resolve } from 'node:path';

const ROOT = resolve(import.meta.dirname, '..');
const DIST = join(ROOT, 'dist');
const OUT = join(ROOT, 'tools', 'out');

const args = Object.fromEntries(
  process.argv.slice(3).map((arg) => {
    const [key, value] = arg.replace(/^--/, '').split('=');
    return [key, value ?? true];
  })
);
const page = process.argv[2] || 'popup';
const scenario = args.scenario || 'default';
const width = Number(args.width || (page === 'popup' ? 320 : 900));
const height = Number(args.height || (page === 'popup' ? 600 : 1800));
const theme = args.theme === 'light' ? 'light' : 'dark';

const CHROME =
  process.env.CHROME_PATH ||
  [
    'C:/Program Files/Google/Chrome/Application/chrome.exe',
    'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
    '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
    '/usr/bin/google-chrome'
  ].find(existsSync);
if (!CHROME) throw new Error('Chrome을 찾을 수 없다 — CHROME_PATH를 지정할 것');

execFileSync(process.execPath, ['build.mjs'], { cwd: ROOT, stdio: 'ignore' });

const MIN = 60 * 1000;
const SCENARIOS = {
  default: {
    settings: { daily_limit_ms: 120 * MIN, session_limit_minutes: 30, session_window_minutes: 180 },
    todayMs: 85 * MIN,
    sessionUsedMs: 20 * MIN
  },
  weekly: {
    settings: {
      daily_limit_reset_frequency: 'weekly',
      weekly_limit_ms: 2000 * MIN,
      session_limit_minutes: 120,
      session_window_minutes: 300
    },
    todayMs: 95 * MIN,
    sessionUsedMs: 40 * MIN
  },
  // 주간 기본 14시간에 오늘만 20시간으로 올려둔 상태 — 기본 한도 칸과 오늘 한도 칸이 다른 값을 보여야 한다.
  raised: {
    settings: {
      daily_limit_reset_frequency: 'weekly',
      weekly_limit_ms: 1200 * MIN,
      limit_base: {
        daily_limit_ms: 120 * MIN,
        weekly_limit_ms: 840 * MIN,
        daily_limit_by_day: {},
        daily_limit_reset_frequency: 'weekly'
      },
      session_limit_minutes: 120,
      session_window_minutes: 300
    },
    boostToday: true,
    todayMs: 95 * MIN,
    sessionUsedMs: 40 * MIN
  },
  blocked: {
    settings: { daily_limit_ms: 120 * MIN, session_limit_minutes: 30, session_window_minutes: 180 },
    todayMs: 60 * MIN,
    sessionUsedMs: 31 * MIN
  }
};
const fixture = SCENARIOS[scenario];
if (!fixture) throw new Error(`시나리오 없음: ${scenario}`);

const messages = JSON.parse(readFileSync(join(DIST, '_locales/ko/messages.json'), 'utf8'));
const supabaseRef = 'gigudjceurfcxcnuhlph';

// 페이지보다 먼저 실행되는 가짜 chrome.* / fetch. 날짜·시각은 페이지 안에서 지금 기준으로 만든다.
const stub = `
(() => {
  const MESSAGES = ${JSON.stringify(messages)};
  const FIXTURE = ${JSON.stringify(fixture)};
  const now = Date.now();
  const eff = new Date(now - 4 * 3600 * 1000);
  const today = eff.getFullYear() + '-' + String(eff.getMonth() + 1).padStart(2, '0') + '-' + String(eff.getDate()).padStart(2, '0');
  const user = { id: 'preview-user', email: 'preview@example.com', aud: 'authenticated', role: 'authenticated' };
  const settings = Object.assign({
    user_id: user.id, daily_limit_ms: 7200000, daily_limit_by_day: {}, daily_limit_reset_frequency: 'daily',
    weekly_limit_ms: 12600000, limit_boost_date: null, limit_base: null, limit_raise_request: null,
    limit_raise_log: [], taper_goal: null, session_window_minutes: 300, session_limit_minutes: 0,
    shorts_limit_ms: 0, always_block_shorts: false, whitelist: [],
    emergency_config: { dailyUses: 3, resetFrequency: 'daily' }, alarm_interval_minutes: 0,
    alarm_milestones_enabled: true, hardcore_mode: true, hardcore_disable_requested_at: null, scheduled_blocks: []
  }, FIXTURE.settings);
  if (FIXTURE.boostToday) settings.limit_boost_date = today;
  const store = {
    ['sb-${supabaseRef}-auth-token']: JSON.stringify({
      access_token: 'preview', token_type: 'bearer', expires_in: 3600,
      expires_at: Math.floor(now / 1000) + 3600, refresh_token: 'preview', user
    }),
    accountUserId: user.id,
    settingsCache: settings,
    usage_history: { [today]: FIXTURE.todayMs },
    usage_history_shorts: { [today]: 12 * 60000 },
    emergency_uses_today: 2,
    sessionWindow: { startMs: now - 25 * 60000, usedMs: FIXTURE.sessionUsedMs },
    otherDevices: []
  };
  const pick = (keys) => {
    const list = keys == null ? Object.keys(store) : typeof keys === 'string' ? [keys]
      : Array.isArray(keys) ? keys : Object.keys(keys);
    const out = {};
    for (const k of list) if (k in store) out[k] = structuredClone(store[k]);
    return out;
  };
  const asyncOrCb = (value, cb) => { if (cb) { cb(value); return undefined; } return Promise.resolve(value); };
  window.chrome = {
    i18n: {
      getMessage(key, subs) {
        const entry = MESSAGES[key];
        if (!entry) return '';
        const list = subs == null ? [] : Array.isArray(subs) ? subs : [subs];
        return list.reduce((s, v, i) => s.split('$' + (i + 1)).join(String(v)), entry.message);
      },
      getUILanguage: () => 'ko'
    },
    storage: {
      local: {
        get: (keys, cb) => asyncOrCb(pick(keys), cb),
        set: (obj, cb) => { Object.assign(store, obj); return asyncOrCb(undefined, cb); },
        remove: (keys, cb) => { [].concat(keys).forEach((k) => delete store[k]); return asyncOrCb(undefined, cb); }
      },
      onChanged: { addListener() {} }
    },
    runtime: {
      id: 'preview', lastError: null,
      sendMessage: (msg, cb) => asyncOrCb({ success: true, isTracking: true }, cb),
      onMessage: { addListener() {} },
      getURL: (p) => '/' + p,
      openOptionsPage() {}
    },
    tabs: { create() {}, query: async () => [] },
    notifications: { create() {} }
  };
  const json = (body) => new Response(JSON.stringify(body), { status: 200, headers: { 'content-type': 'application/json' } });
  window.fetch = async (input, init) => {
    const url = String(input?.url || input);
    const headers = new Headers(init?.headers || input?.headers || {});
    const single = (headers.get('accept') || '').includes('vnd.pgrst.object');
    if (url.includes('/auth/v1/user')) return json(user);
    if (url.includes('/rest/v1/settings')) return json(single ? settings : [settings]);
    if (url.includes('/rest/v1/streaks')) {
      const streak = { user_id: user.id, current_streak: 4, best_streak: 9, xp: 120, total_success_days: 20 };
      return json(single ? streak : [streak]);
    }
    if (url.includes('/rest/v1/')) return json(single ? null : []);
    return json({});
  };
})();
`;

const TYPES = {
  '.html': 'text/html',
  '.js': 'text/javascript',
  '.css': 'text/css',
  '.json': 'application/json',
  '.png': 'image/png',
  '.svg': 'image/svg+xml'
};
const server = createServer((req, res) => {
  const path = decodeURIComponent(new URL(req.url, 'http://x').pathname);
  if (path === '/__preview/stub.js') {
    res.writeHead(200, { 'content-type': 'text/javascript' });
    res.end(stub);
    return;
  }
  const file = join(DIST, path);
  if (!file.startsWith(DIST) || !existsSync(file)) {
    res.writeHead(404);
    res.end();
    return;
  }
  let body = readFileSync(file);
  if (extname(file) === '.html') {
    body = body.toString().replace('<head>', '<head><script src="/__preview/stub.js"></script>');
  }
  res.writeHead(200, { 'content-type': TYPES[extname(file)] || 'application/octet-stream' });
  res.end(body);
});
await new Promise((ok) => server.listen(0, '127.0.0.1', ok));
const { port } = server.address();

mkdirSync(OUT, { recursive: true });
const out = resolve(args.out || join(OUT, `${page}-${scenario}-${theme}.png`));
rmSync(out, { force: true });
const profile = mkdtempSync(join(tmpdir(), 'tl-preview-'));
try {
  // 비동기로 띄워야 한다 — 동기 실행은 이벤트 루프를 막아 위 서버가 Chrome에 응답하지 못한다. Windows의
  // Chrome 런처는 실제 작업이 끝나기 전에 먼저 종료될 수 있어서, 프로세스 종료가 아니라 스크린샷
  // 파일이 생기는 것을 기다린다.
  const chrome = spawn(
    CHROME,
    [
      '--headless=new',
      '--disable-gpu',
      '--no-first-run',
      // 켜져 있는 Chrome(또는 앞서 남은 headless)에 명령이 넘어가면 스크린샷 없이 끝난다 —
      // 매번 새 프로필로 띄운다.
      `--user-data-dir=${profile}`,
      `--window-size=${width},${height}`,
      '--virtual-time-budget=5000',
      // 라이트·다크 둘 다 봐야 한다 — 한쪽에서만 깨지는 색이 흔하다(Blink: 0 = dark, 1 = light).
      `--blink-settings=preferredColorScheme=${theme === 'light' ? 1 : 0}`,
      `--screenshot=${out}`,
      `http://127.0.0.1:${port}/${page}/${page}.html`
    ],
    { stdio: 'ignore', windowsHide: true }
  );
  const deadline = Date.now() + 60000;
  while (!existsSync(out) && Date.now() < deadline) await sleep(250);
  await sleep(500);
  chrome.kill();
  if (!existsSync(out)) throw new Error('60초 안에 스크린샷이 안 나왔다');
} finally {
  server.close();
  rmSync(profile, { recursive: true, force: true, maxRetries: 3 });
}
console.log(out);
