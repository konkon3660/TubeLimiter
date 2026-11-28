package com.tubelimiter.app.usage

/**
 * 시간 입력 해석. 분 단위 숫자만 받으면 "2000분"처럼 읽기도 쓰기도 어렵다 — 사람이 쓰는 모양을 그대로
 * 받는다. 확장 `lib/duration.js`와 같은 규칙.
 *
 * "150" → 150, "2:30" → 150, "2시간 30분" → 150("2h 30m", "2시간", "30분", "2.5시간"도),
 * "무제한"·"-1" → -1(그 칸의 "한도 없음"이 무엇인지는 호출자가 정한다). 못 알아보면 null.
 */
private val UNLIMITED_WORDS = setOf("무제한", "제한없음", "unlimited", "none", "off", "끔")
private val CLOCK = Regex("""^(\d+):([0-5]?\d)$""")
private val UNITS = Regex(
    """^(?:(\d+(?:\.\d+)?)(?:시간|h|hr|hrs|hour|hours))?(?:(\d+)(?:분|m|min|mins|minute|minutes))?$""",
)

fun parseDurationMinutes(text: String): Int? {
    val raw = text.trim().lowercase().replace(Regex("""\s+"""), "")
    if (raw.isEmpty()) return null
    if (raw in UNLIMITED_WORDS || raw == "-1") return -1
    raw.toIntOrNull()?.let { return it.takeIf { minutes -> minutes >= 0 } }

    CLOCK.matchEntire(raw)?.let { return it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }

    val units = UNITS.matchEntire(raw) ?: return null
    val (hours, minutes) = units.destructured
    if (hours.isEmpty() && minutes.isEmpty()) return null
    return Math.round((hours.toDoubleOrNull() ?: 0.0) * 60).toInt() + (minutes.toIntOrNull() ?: 0)
}
