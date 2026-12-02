# TubeLimiter

`android/` (Kotlin, Compose) · `extension/` (Chrome MV3) · Supabase. 같은 기능이 폰과 확장 양쪽에 있다 — 한쪽을 고치면 다른 쪽도 본다.

## UI 변경 체크리스트 (필수)

UI를 건드린 변경은 **스크린샷을 직접 열어 보기 전에는 끝난 게 아니다.** 테스트·린트 통과는 화면이 멀쩡하다는 뜻이 아니다. "다 됐다"고 한 뒤 UI가 깨져 있던 일이 여러 번 있었다.

1. 찍는다
   - 확장: `cd extension && node tools/preview.mjs popup|options [--scenario=default|weekly|raised|blocked] [--theme=light]` → `extension/tools/out/*.png` (기본 dark — light도 따로 찍는다)
   - 앱: `cd android && ./gradlew :app:testDebugUnitTest --tests "*ScreenshotTest"` → `android/app/build/screenshots/*.png` (라이트·다크 둘 다 나온다)
   - 바꾼 화면·상태가 시나리오에 없으면 `tools/preview.mjs`의 `SCENARIOS`나 `ui/ScreenshotTest.kt`에 먼저 추가한다.
2. Read로 PNG를 **열어 본다**. 라이트·다크 둘 다, 바꾼 화면 전부.
3. 이것들을 확인한다 (전부 실제로 났던 버그):
   - 긴 값이 넘치는가 — "31시간 45분", "33시간 20분"을 링·칩·한 줄 칸에 넣어 본다.
   - 안 보이는 색 — 트랙·배경이 카드색과 같지 않은가(확장 라이트에서 `--light-gray` == 카드 배경). `white`/`#fff` 하드코딩 금지, 토큰(`--bg-color` 등)을 쓴다.
   - 스타일 빠진 입력칸 — `input[type=number]` 같은 type 셀렉터에 스타일을 걸지 않는다. type을 바꾸면 스타일이 통째로 빠진다. 클래스(`.duration-input`)로 건다.
   - 화면 안에서 말이 엇갈리는가 — 예: 연속 시청으로 막혔는데 링은 "차단까지 1시간".
   - 쓸모없는 0 — "2시간 0분"이 아니라 "2시간".
4. 폰·확장 둘 다 고쳤으면 둘 다 찍어 본다.

## 시간 표시·입력

분 숫자만 쓰지 않는다("2000분"은 못 읽는다).

- 표시: `formatDuration` — 확장 `src/lib/i18n.js`, 앱 `usage/DayWindow.kt`. "2시간 30분" / "2시간" / "30분".
- 입력: `parseDurationMinutes`(확장 `src/lib/duration.js`, 앱 `usage/DurationInput.kt`)로 "2시간 30분", "2:30", "150"을 다 받는다. 칸은 앱 `DurationEntryField`, 확장 `.duration-input`.

## 기본값·프리셋을 지어내지 않는다

사용자가 고르지 않은 값이 사용자의 설정처럼 동작하면 안 된다. 주간 한도 칸의 초기값(30분×7 = 3시간 30분)이 방식을 바꾸는 순간 진짜 한도가 됐고, 그 뒤로는 올릴 때마다 "오늘만 올리기"라 매일 새벽 3시간 30분으로 되돌아갔다.

- 프리셋 칩(2시간·3시간 30분… 같은 버튼)을 만들지 않는다. 값은 입력칸으로 받는다.
- 비어 있던 칸을 쓰게 되면 사용자의 지금 값에서 옮겨 온다(방식 전환은 `switchLimitMode` / `LimitConfig.switchedTo` — 주 총량 유지).
- 새 설정에 초기값이 꼭 필요하면 먼저 사용자에게 묻는다.

## 검사 명령

- 확장: `cd extension && npm test && npm run lint && npm run format:check`
- 앱: `cd android && ./gradlew ktlintCheck :app:testDebugUnitTest`
- 한도·연속 시청 같은 순수 규칙은 Kotlin과 JS에 같은 계약으로 있고 테스트도 양쪽에 있다 — 한쪽만 바꾸지 않는다.
