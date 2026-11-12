package com.tubelimiter.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import com.tubelimiter.app.R
import com.tubelimiter.app.data.CHART_RANGE_PRESETS_DAYS
import com.tubelimiter.app.gamification.PERFECT_MILESTONES
import com.tubelimiter.app.gamification.STREAK_MILESTONES
import com.tubelimiter.app.gamification.StreakRecord
import com.tubelimiter.app.gamification.isDaySuccess
import com.tubelimiter.app.gamification.isPerfectDay
import com.tubelimiter.app.gamification.levelProgress
import com.tubelimiter.app.gamification.levelTier
import com.tubelimiter.app.gamification.milestoneAchievementKey
import com.tubelimiter.app.gamification.perfectAchievementKey
import com.tubelimiter.app.limit.LimitConfig
import com.tubelimiter.app.limit.isUnlimited
import com.tubelimiter.app.limit.resolveLimitForDate
import com.tubelimiter.app.sync.MergedEmergencyDay
import com.tubelimiter.app.ui.components.CardTitle
import com.tubelimiter.app.ui.components.HelperText
import com.tubelimiter.app.ui.components.InlineBanner
import com.tubelimiter.app.ui.components.ScreenColumn
import com.tubelimiter.app.ui.components.SectionCard
import com.tubelimiter.app.ui.components.SegmentedChoice
import com.tubelimiter.app.ui.components.StatusTone
import com.tubelimiter.app.ui.components.TwoUp
import com.tubelimiter.app.ui.preview.PreviewShell
import com.tubelimiter.app.ui.preview.S24Previews
import com.tubelimiter.app.ui.theme.AppTheme
import com.tubelimiter.app.ui.theme.Sizes
import com.tubelimiter.app.ui.theme.Spacing
import com.tubelimiter.app.usage.formatDuration
import com.tubelimiter.app.usage.lastNDates
import java.time.LocalDate

private const val HEATMAP_DAYS = 28

/** A bar never drops below this share of the chart height, so a zero day still shows a stub. */
private const val MIN_BAR_FRACTION = 0.02f
private const val CHART_ANIMATION_MILLIS = 450

/**
 * 히트맵/차트가 어떤 기록으로 그려졌는지. 서버 조회가 조용히 실패해도 화면은 그대로 그려지므로
 * ([com.tubelimiter.app.sync.SyncRepository.fetchDailyUsageSince]), 이 한 줄이 없으면 "다른
 * 기기 기록이 빠진 그래프"를 전부인 것처럼 보게 된다.
 */
enum class HistorySource { MERGED, LOCAL_ONLY, SIGNED_OUT }

@Composable
fun DashboardScreen(
    today: LocalDate,
    /** 로컬 기록과 서버 `daily_usage`를 날짜별 max로 합친 값 ([com.tubelimiter.app.sync.mergeHistories]). */
    usageHistory: Map<String, Long>,
    usageHistoryHourly: Map<String, Map<Int, Long>>,
    /** Per-day emergency-pass time and use count, for telling perfect days from merely successful ones. */
    emergencyHistory: Map<String, MergedEmergencyDay>,
    /** 그날 실제 적용됐던 한도의 스냅샷. 없는 날은 [limitConfig]로 추정하고 화면에 그렇게 표시한다. */
    limitHistory: Map<String, Long>,
    limitConfig: LimitConfig,
    historySource: HistorySource,
    streak: StreakRecord,
    achievements: Set<String>,
    hardcoreMode: Boolean,
    chartRangeDays: Int,
    onChartRangeChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenColumn(modifier) {
        if (hardcoreMode) {
            StreakCard(streak)
            BadgeCard(achievements)
        } else {
            InlineBanner(
                message = stringResource(R.string.dashboard_hardcore_hint),
                icon = R.drawable.ic_info,
                tone = StatusTone.NEUTRAL,
            )
        }
        HeatmapCard(today, usageHistory, emergencyHistory, limitHistory, limitConfig, historySource)
        ChartCard(today, usageHistory, limitHistory, limitConfig, chartRangeDays, onChartRangeChange)
        HourlyPatternCard(today, usageHistoryHourly, chartRangeDays)
    }
}

@Composable
private fun StreakCard(streak: StreakRecord) {
    val progress = levelProgress(streak.xp)
    val tier = levelTier(progress.level)

    SectionCard {
        Text(
            text = stringResource(
                R.string.dashboard_level_line,
                tier.emoji,
                stringResource(tier.titleRes),
                progress.level,
            ),
            style = MaterialTheme.typography.titleLarge,
        )
        LinearProgressIndicator(
            progress = {
                if (progress.xpForNextLevel == 0) {
                    0f
                } else {
                    (progress.xpIntoLevel.toFloat() / progress.xpForNextLevel).coerceIn(0f, 1f)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(Sizes.progressTrack),
        )
        HelperText(
            stringResource(
                R.string.dashboard_xp_progress,
                progress.xpIntoLevel,
                progress.xpForNextLevel,
            ),
        )
        // Two by two rather than four in a row: "365 days" is a good deal wider than "365일",
        // and at large font sizes four columns left each value a sliver of the card.
        StatGridRow(
            stringResource(R.string.dashboard_stat_streak) to dayCount(streak.currentStreak),
            stringResource(R.string.dashboard_stat_best) to dayCount(streak.bestStreak),
        )
        StatGridRow(
            stringResource(R.string.dashboard_stat_success) to dayCount(streak.totalSuccessDays),
            stringResource(R.string.dashboard_stat_perfect) to dayCount(streak.perfectDays),
        )
    }
}

/** "N일" / "N days" — a plural, since English splits at one and Korean doesn't. */
@Composable
private fun dayCount(days: Int): String = pluralStringResource(R.plurals.count_days, days, days)

@Composable
private fun StatGridRow(first: Pair<String, String>, second: Pair<String, String>) {
    TwoUp(
        first = { StatGridTile(first.first, first.second, it) },
        second = { StatGridTile(second.first, second.second, it) },
        equalHeight = true,
    )
}

@Composable
private fun StatGridTile(label: String, value: String, modifier: Modifier) {
    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {},
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun BadgeCard(achievements: Set<String>) {
    SectionCard(title = stringResource(R.string.dashboard_badges)) {
        BadgeRow(STREAK_MILESTONES, unlockedGlyph = "🏅") { milestoneAchievementKey(it) in achievements }
        // 긴급 시청을 한 번도 안 쓴 날만 세는 별도 뱃지 줄.
        CardTitle(stringResource(R.string.dashboard_perfect_badges), modifier = Modifier.padding(top = Spacing.sm))
        BadgeRow(PERFECT_MILESTONES, unlockedGlyph = "💎") { perfectAchievementKey(it) in achievements }
    }
}

/**
 * One line of milestone badges. Each badge is a single TalkBack stop that says which milestone
 * it is and whether it is earned — the lock emoji alone would be read as "lock".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BadgeRow(milestones: List<Int>, unlockedGlyph: String, isUnlocked: (Int) -> Boolean) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        milestones.forEach { days ->
            val unlocked = isUnlocked(days)
            val description = stringResource(
                if (unlocked) R.string.dashboard_badge_unlocked else R.string.dashboard_badge_locked,
                days,
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clearAndSetSemantics { contentDescription = description },
            ) {
                Text(
                    text = if (unlocked) unlockedGlyph else "🔒",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    // 일곱 개가 한 줄에 들어가야 하므로 짧은 쪽을 쓴다.
                    text = stringResource(R.string.count_days_compact, days),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (unlocked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private enum class DayGrade { EMPTY, PERFECT, SUCCESS, OVER }

private data class HeatCell(val grade: DayGrade, val estimated: Boolean)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeatmapCard(
    today: LocalDate,
    usageHistory: Map<String, Long>,
    emergencyHistory: Map<String, MergedEmergencyDay>,
    limitHistory: Map<String, Long>,
    limitConfig: LimitConfig,
    historySource: HistorySource,
) {
    // Same three grades the extension dashboard uses: perfect (deep), success (light), over.
    val status = AppTheme.statusColors
    val emptyColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val estimatedOutline = MaterialTheme.colorScheme.onSurfaceVariant
    fun colorOf(grade: DayGrade): Color = when (grade) {
        DayGrade.EMPTY -> emptyColor
        DayGrade.PERFECT -> status.heatmapPerfect
        DayGrade.SUCCESS -> status.heatmapSuccess
        DayGrade.OVER -> status.heatmapOver
    }

    val cells = lastNDates(today, HEATMAP_DAYS).map { date ->
        val key = date.toString()
        val used = usageHistory[key]
        // 그날 실제로 적용됐던 한도로 판정한다. 판정 규칙 자체
        // (isPerfectDay/isDaySuccess)는 스트릭과 같은 것을 그대로 쓰고, 바뀐 건
        // 넘기는 한도값뿐이다.
        val resolved = resolveLimitForDate(limitHistory, limitConfig, date, usageHistory)
        val emergency = emergencyHistory[key]
        val emergencyMillis = emergency?.millis ?: 0L
        val emergencyUses = emergency?.uses ?: 0
        val grade = when {
            used == null -> DayGrade.EMPTY
            isPerfectDay(used, resolved.limitMillis, emergencyMillis, emergencyUses) -> DayGrade.PERFECT
            isDaySuccess(used, resolved.limitMillis, emergencyMillis) -> DayGrade.SUCCESS
            else -> DayGrade.OVER
        }
        HeatCell(grade, estimated = used != null && resolved.estimated)
    }
    // 한도 스냅샷이 없어 현재 설정으로 근사 판정한 칸이 하나라도 있으면 범례를 붙인다. 확장은
    // 툴팁 한 줄로 밝히지만 안드로이드 히트맵 칸에는 붙일 툴팁이 없어서, 테두리 + 아래 한 줄로
    // 같은 사실을 전한다 — 근사치를 사실처럼 보여주면 "설정을 바꾸면 과거 판정이 바뀐다"는
    // 문제를 그대로 두면서 티만 안 나게 하는 셈이 된다.
    val hasEstimatedDay = cells.any { it.estimated }
    val summary = stringResource(
        R.string.dashboard_heatmap_summary,
        cells.count { it.grade == DayGrade.PERFECT },
        cells.count { it.grade == DayGrade.SUCCESS },
        cells.count { it.grade == DayGrade.OVER },
    )
    val cellShape = MaterialTheme.shapes.extraSmall

    SectionCard(title = stringResource(R.string.dashboard_heatmap_title)) {
        HelperText(
            stringResource(
                when (historySource) {
                    HistorySource.MERGED -> R.string.dashboard_history_note_merged
                    HistorySource.LOCAL_ONLY -> R.string.dashboard_history_note_local_only
                    HistorySource.SIGNED_OUT -> R.string.dashboard_history_note_signed_out
                },
            ),
        )
        Column(
            modifier = Modifier.clearAndSetSemantics { contentDescription = summary },
            verticalArrangement = Arrangement.spacedBy(Sizes.heatmapCellGap),
        ) {
            cells.chunked(7).forEach { week ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Sizes.heatmapCellGap),
                ) {
                    week.forEach { cell ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(cellShape)
                                .background(colorOf(cell.grade))
                                .then(
                                    if (cell.estimated) {
                                        Modifier.border(Sizes.heatmapEstimatedBorder, estimatedOutline, cellShape)
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                    }
                }
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            LegendItem(colorOf(DayGrade.PERFECT), stringResource(R.string.dashboard_legend_perfect))
            LegendItem(colorOf(DayGrade.SUCCESS), stringResource(R.string.dashboard_legend_success))
            LegendItem(colorOf(DayGrade.OVER), stringResource(R.string.dashboard_legend_over))
            LegendItem(colorOf(DayGrade.EMPTY), stringResource(R.string.dashboard_legend_empty))
        }
        if (hasEstimatedDay) {
            HelperText(stringResource(R.string.dashboard_heatmap_estimated_note))
        }
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(Sizes.legendSwatch)
                .clip(MaterialTheme.shapes.extraSmall)
                .background(color),
        )
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ChartCard(
    today: LocalDate,
    usageHistory: Map<String, Long>,
    limitHistory: Map<String, Long>,
    limitConfig: LimitConfig,
    rangeDays: Int,
    onRangeChange: (Int) -> Unit,
) {
    var showPercent by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val dates = lastNDates(today, rangeDays)
    val barColor = MaterialTheme.colorScheme.primary
    val overLimitColor = MaterialTheme.colorScheme.error
    val title = stringResource(R.string.dashboard_chart_title)

    SectionCard(title = title) {
        SegmentedChoice(
            options = CHART_RANGE_PRESETS_DAYS,
            selected = rangeDays,
            label = { stringResource(R.string.count_days_compact, it) },
            onSelect = onRangeChange,
        )
        SegmentedChoice(
            options = listOf(false, true),
            selected = showPercent,
            label = {
                stringResource(if (it) R.string.dashboard_chart_mode_percent else R.string.dashboard_chart_mode_time)
            },
            onSelect = { showPercent = it },
        )

        val peakLabel: String
        if (showPercent) {
            // Days with no limit (isUnlimited) can't sensibly be expressed as a percentage,
            // so they render as an empty bar rather than dividing by a near-infinite limit.
            val percentValues = dates.map { date ->
                val used = usageHistory[date.toString()] ?: 0L
                // 히트맵과 같은 값으로 나눈다. 여기만 현재 설정을 쓰면 같은 날이 히트맵에선
                // 초과, 막대에선 한도 이내로 보인다.
                val limit = resolveLimitForDate(limitHistory, limitConfig, date, usageHistory).limitMillis
                if (isUnlimited(limit) || limit <= 0L) 0f else (used.toFloat() / limit) * 100f
            }
            // A day can blow past 100%; that's meaningful, so the scale grows to fit it
            // instead of clamping every bar to a shared 100% ceiling.
            val peak = percentValues.maxOrNull()?.coerceAtLeast(1f) ?: 1f
            val displayMax = maxOf(peak, 100f)
            peakLabel = stringResource(R.string.dashboard_chart_peak_percent, peak.toInt())

            BarChart(
                fractions = percentValues.map { it / displayMax },
                colors = percentValues.map { if (it > 100f) overLimitColor else barColor },
                // The 100% line: everything above it is a day over the limit.
                referenceFraction = 100f / displayMax,
                height = Sizes.chartHeight,
                barGap = Sizes.chartBarGap,
                animationKey = rangeDays to showPercent,
                description = "$title, $peakLabel",
            )
        } else {
            val values = dates.map { usageHistory[it.toString()] ?: 0L }
            val peak = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
            peakLabel = stringResource(R.string.dashboard_chart_peak_duration, formatDuration(context, peak))

            BarChart(
                fractions = values.map { it.toFloat() / peak },
                colors = values.map { barColor },
                referenceFraction = null,
                height = Sizes.chartHeight,
                barGap = Sizes.chartBarGap,
                animationKey = rangeDays to showPercent,
                description = "$title, $peakLabel",
            )
        }
        AxisLabels(start = dates.first().toString().substring(5), end = peakLabel)
    }
}

/**
 * 24 hourly bars aggregated (summed) over the currently selected [rangeDays] window. Sum rather
 * than average: this feature ships with no back-fill, so older days simply have no entry in
 * [usageHistoryHourly] and averaging by rangeDays would silently dilute the pattern for anyone
 * without a full window of hourly history yet. A sum also reads naturally as "total time spent
 * at this hour across the selected days," which is the more direct answer to "when do I watch."
 *
 * 히트맵/차트와 달리 **서버 기록과 합치지 않는다** — `daily_usage`에 시간대별 대응 데이터가
 * 없어서 합칠 것이 없다(확장도 같다). 그래서 카드에 "이 기기 기록만"이라고 밝힌다. 밝히지
 * 않으면 바로 위 두 카드가 계정 전체를 보여주는 상황에서 이 카드만 조용히 다른 범위가 된다.
 */
@Composable
private fun HourlyPatternCard(
    today: LocalDate,
    usageHistoryHourly: Map<String, Map<Int, Long>>,
    rangeDays: Int,
) {
    val dates = lastNDates(today, rangeDays)
    val hourTotals = LongArray(24)
    dates.forEach { date ->
        val dayHours = usageHistoryHourly[date.toString()] ?: emptyMap()
        dayHours.forEach { (hour, millis) ->
            if (hour in 0..23) hourTotals[hour] += millis
        }
    }
    val peak = hourTotals.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val barColor = MaterialTheme.colorScheme.tertiary
    val context = LocalContext.current
    val title = stringResource(R.string.dashboard_hourly_title)
    val peakLabel = stringResource(R.string.dashboard_chart_peak_duration, formatDuration(context, peak))

    SectionCard(title = title) {
        HelperText(stringResource(R.string.dashboard_hourly_note))
        BarChart(
            fractions = hourTotals.map { it.toFloat() / peak },
            colors = hourTotals.map { barColor },
            referenceFraction = null,
            height = Sizes.hourlyChartHeight,
            barGap = Sizes.hourlyBarGap,
            animationKey = rangeDays,
            description = "$title, $peakLabel",
        )
        AxisLabels(
            start = stringResource(R.string.dashboard_hour_start),
            middle = peakLabel,
            end = stringResource(R.string.dashboard_hour_end),
        )
    }
}

/**
 * Bars drawn on one Canvas instead of one layout node each (up to 30 here), and grown in from
 * the baseline when the range or mode changes. The growth is read only in the draw phase, so
 * the animation runs at the panel's refresh rate without recomposing the card.
 */
@Composable
private fun BarChart(
    fractions: List<Float>,
    colors: List<Color>,
    referenceFraction: Float?,
    height: Dp,
    barGap: Dp,
    animationKey: Any,
    description: String,
) {
    val grow = remember(animationKey) { Animatable(0f) }
    LaunchedEffect(animationKey) {
        grow.animateTo(1f, tween(CHART_ANIMATION_MILLIS, easing = FastOutSlowInEasing))
    }
    val referenceColor = MaterialTheme.colorScheme.onSurfaceVariant

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clearAndSetSemantics { contentDescription = description },
    ) {
        val count = fractions.size
        if (count == 0) return@Canvas
        val gap = barGap.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(1f)
        val radius = CornerRadius(Sizes.chartBarRadius.toPx())
        fractions.forEachIndexed { index, fraction ->
            val barHeight = size.height * fraction.coerceIn(MIN_BAR_FRACTION, 1f) * grow.value
            drawRoundRect(
                color = colors[index],
                topLeft = Offset(index * (barWidth + gap), size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = radius,
            )
        }
        if (referenceFraction != null) {
            val y = size.height * (1f - referenceFraction.coerceIn(0f, 1f))
            val dash = Sizes.chartReferenceDash.toPx()
            drawLine(
                color = referenceColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = Sizes.chartReferenceStroke.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)),
            )
        }
    }
}

@Composable
private fun AxisLabels(start: String, end: String, middle: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        AxisLabel(start, TextAlign.Start, Modifier.weight(1f))
        if (middle != null) AxisLabel(middle, TextAlign.Center, Modifier.weight(1f))
        AxisLabel(end, TextAlign.End, Modifier.weight(1f))
    }
}

@Composable
private fun AxisLabel(text: String, align: TextAlign, modifier: Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = align,
        modifier = modifier,
    )
}

@S24Previews
@Composable
private fun DashboardScreenPreview() {
    val today = LocalDate.of(2026, 10, 3)
    val usage = (0 until 30).associate { offset ->
        today.minusDays(offset.toLong()).toString() to ((offset * 37) % 90 + 10) * 60_000L
    }
    val hourly = (0 until 7).associate { offset ->
        today.minusDays(offset.toLong()).toString() to mapOf(8 to 600_000L, 13 to 1_200_000L, 22 to 2_400_000L)
    }
    PreviewShell(title = stringResource(R.string.nav_dashboard)) { modifier ->
        DashboardScreen(
            today = today,
            usageHistory = usage,
            usageHistoryHourly = hourly,
            emergencyHistory = emptyMap(),
            limitHistory = emptyMap(),
            limitConfig = LimitConfig(dailyLimitMinutes = 60),
            historySource = HistorySource.MERGED,
            streak = StreakRecord(currentStreak = 12, bestStreak = 21, totalSuccessDays = 40, xp = 340, perfectDays = 9),
            achievements = setOf(milestoneAchievementKey(3), milestoneAchievementKey(7), perfectAchievementKey(7)),
            hardcoreMode = true,
            chartRangeDays = 14,
            onChartRangeChange = {},
            modifier = modifier,
        )
    }
}
