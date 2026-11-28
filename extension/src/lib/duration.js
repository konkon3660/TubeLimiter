// 시간 입력 해석. 분 단위 숫자만 받으면 "2000분"처럼 읽기도 쓰기도 어렵다 — 사람이 쓰는 모양을 그대로
// 받는다. 안드로이드 usage/DurationInput.kt와 같은 규칙.
//
//   "150"          → 150분
//   "2:30"         → 150분
//   "2시간 30분"   → 150분   ("2h 30m", "2h30m", "2시간", "30분", "2.5시간"도)
//   "무제한"·"-1"  → -1 (그 칸에서 "한도 없음"이 무엇인지는 호출자가 정한다)
//
// 못 알아보면 null — 호출자가 저장을 막고 알린다(조용히 0으로 바꾸면 한도가 사라진다).

const UNLIMITED_WORDS = new Set(['무제한', '제한없음', 'unlimited', 'none', 'off', '끔']);

export function parseDurationMinutes(text) {
  const raw = String(text ?? '')
    .trim()
    .toLowerCase()
    .replace(/\s+/g, '');
  if (raw === '') return null;
  if (UNLIMITED_WORDS.has(raw) || raw === '-1') return -1;
  if (/^\d+$/.test(raw)) return Number(raw);

  const clock = raw.match(/^(\d+):([0-5]?\d)$/);
  if (clock) return Number(clock[1]) * 60 + Number(clock[2]);

  const units = raw.match(
    /^(?:(\d+(?:\.\d+)?)(?:시간|h|hr|hrs|hour|hours))?(?:(\d+)(?:분|m|min|mins|minute|minutes))?$/
  );
  if (units && (units[1] || units[2])) {
    return Math.round(Number(units[1] || 0) * 60) + Number(units[2] || 0);
  }
  return null;
}
