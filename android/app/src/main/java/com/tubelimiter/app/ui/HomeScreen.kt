package com.tubelimiter.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tubelimiter.app.R
import com.tubelimiter.app.diagnostics.MonitorWarning
import com.tubelimiter.app.diagnostics.SyncWarning
import com.tubelimiter.app.diagnostics.formatDiagnosticTime
import com.tubelimiter.app.gamification.StreakRecord
import com.tubelimiter.app.gamification.levelProgress
import com.tubelimiter.app.gamification.levelTier
import com.tubelimiter.app.limit.BlockReason
import com.tubelimiter.app.limit.ScheduleWindow
import com.tubelimiter.app.limit.isUnlimited
import com.tubelimiter.app.limit.messageRes
import com.tubelimiter.app.limit.minutesToMillis
import com.tubelimiter.app.limit.resolveFocusStopTime
import com.tubelimiter.app.sync.UsageSyncStatus
import com.tubelimiter.app.ui.components.HelperText
import com.tubelimiter.app.ui.components.InlineBanner
import com.tubelimiter.app.ui.components.ScreenColumn
import com.tubelimiter.app.ui.components.SectionCard
import com.tubelimiter.app.ui.components.StatusPill
import com.tubelimiter.app.ui.components.StatusTone
import com.tubelimiter.app.ui.components.SwitchRow
import com.tubelimiter.app.ui.components.TwoUp
import com.tubelimiter.app.ui.preview.PreviewShell
import com.tubelimiter.app.ui.preview.S24Previews
import com.tubelimiter.app.ui.theme.AppTheme
import com.tubelimiter.app.ui.theme.Sizes
import com.tubelimiter.app.ui.theme.Spacing
import com.tubelimiter.app.usage.formatClockTime
import com.tubelimiter.app.usage.formatCountdown
import com.tubelimiter.app.usage.formatDuration
import com.tubelimiter.app.usage.parseDurationMinutes

/** From this share of the limit on, the ring turns amber: the last stretch before a block. */
private const val RING_WARNING_FRACTION = 0.8f
private const val RING_ANIMATION_MILLIS = 600

/**
 * Laid out for one-handed use: what you look at (time left, today's status) at the top, what
 * you press (focus mode, switches) at the bottom within thumb reach.
 */
@Composable
fun HomeScreen(
    usedMillis: Long,
    limitMillis: Long,
    /** 주간 한도 모드면 [usedMillis]/[limitMillis]가 이번 주 누적과 주간 한도다. */
    weekly: Boolean = false,
    /** 한도 카드 아래 덧붙일 줄(오늘만 올린 한도). */
    limitNotes: List<String> = emptyList(),
    /** 연속 시청 제한이 켜져 있으면 막대로 보여줄 값. */
    session: SessionDisplay? = null,
    /** 기다리는 중인 한도 올리기가 적용되는 시각. 없으면 null. */
    raiseReadyAtMillis: Long? = null,
    onCancelRaise: () -> Unit = {},
    blockReason: BlockReason?,
    focusEndMillis: Long?,
    focusDelayEndMillis: Long?,
    focusDelayDurationMinutes: Int,
    focusStopRequestedAtMillis: Long?,
    manuallyBlocked: Boolean,
    emergencyRemaining: Int,
    monitoringEnabled: Boolean,
    hardcoreMode: Boolean,
    streak: StreakRecord,
    /** Currently-active scheduled-block window, if any (read-only here - only the settings
     * screen can add/edit/remove windows, by design, so this stays a real commitment device). */
    scheduleWindow: ScheduleWindow?,
    /** 동기화가 오래 실패했을 때 띄울 경고, 아니면 null
     * ([com.tubelimiter.app.diagnostics.staleSyncWarning]가 판정하고, 문구는 여기서 붙인다). */
    syncWarning: SyncWarning?,
    /** 감시가 멈췄거나 권한이 빠졌을 때 띄울 경고, 아니면 null
     * ([com.tubelimiter.app.diagnostics.monitorWarning]가 판정한다). */
    monitorWarning: MonitorWarning?,
    /** 경고 줄에서 온보딩(권한) 화면으로 돌려보내는 복구 경로. */
    onFixPermissions: () -> Unit,
    nowMillis: Long,
    onStartFocus: (delayMinutes: Int, durationMinutes: Int) -> Unit,
    onStopFocus: () -> Unit,
    onCancelFocusStop: () -> Unit,
    onManualBlockChange: (Boolean) -> Unit,
    onMonitoringChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    usageSync: UsageSyncStatus? = null,
    syncBusy: Boolean = false,
    onSyncUsage: () -> Unit = {},
    /** 다른 기기 상태 경고(옛 버전·응답 없음·감시 꺼짐), 이미 문장으로 만든 것. */
    deviceWarnings: List<String> = emptyList(),
) {
    val context = LocalContext.current
    val active = focusEndMillis != null && nowMillis < focusEndMillis
    val scheduled = !active && focusDelayEndMillis != null && nowMillis < focusDelayEndMillis
    val stopPending = active && focusStopRequestedAtMillis != null

    ScreenColumn(modifier) {
        // 감시 경고가 동기화 경고보다 위다 — "기록이 안 올라간다"보다 "지금 안 막힌다"가 급하다.
        if (monitorWarning != null) MonitorWarningBanner(monitorWarning, onFixPermissions)
        if (syncWarning != null) SyncWarningBanner(syncWarning)
        deviceWarnings.forEach { InlineBanner(message = it, icon = R.drawable.ic_warning, tone = StatusTone.WARNING) }
        UsageHeroCard(
            usedMillis = usedMillis,
            limitMillis = limitMillis,
            weekly = weekly,
            limitNotes = limitNotes,
            session = session,
            raiseReadyAtMillis = raiseReadyAtMillis,
            onCancelRaise = onCancelRaise,
            emergencyRemaining = emergencyRemaining,
            monitoringEnabled = monitoringEnabled,
            blockReason = blockReason,
            active = active,
            scheduled = scheduled,
            stopPending = stopPending,
            focusEndMillis = focusEndMillis,
            focusDelayEndMillis = focusDelayEndMillis,
            focusStopRequestedAtMillis = focusStopRequestedAtMillis,
            scheduleWindow = scheduleWindow,
            nowMillis = nowMillis,
        )
        if (hardcoreMode) StreakSummaryCard(streak)
        if (usageSync != null) {
            SectionCard {
                Text(stringResource(R.string.usage_sync_title), style = MaterialTheme.typography.titleMedium)
                HelperText(stringResource(R.string.usage_sync_local, formatDuration(context, usageSync.localMillis)))
                HelperText(
                    stringResource(
                        R.string.usage_sync_other,
                        usageSync.otherDevicesMillis?.let { formatDuration(context, it) }
                            ?: stringResource(R.string.usage_sync_unknown),
                    ),
                )
                HelperText(stringResource(R.string.usage_sync_pending, formatDuration(context, usageSync.pendingMillis)))
                HelperText(
                    stringResource(
                        R.string.usage_sync_last_success,
                        usageSync.lastSuccessAtMillis?.let { formatDiagnosticTime(it) }
                            ?: stringResource(R.string.usage_sync_unknown),
                    ),
                )
                HelperText(stringResource(R.string.usage_sync_note))
                OutlinedButton(onClick = onSyncUsage, enabled = !syncBusy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (syncBusy) R.string.usage_sync_busy else R.string.usage_sync_now))
                }
            }
        }
        FocusCard(
            active = active,
            scheduled = scheduled,
            stopPending = stopPending,
            focusEndMillis = focusEndMillis,
            focusDelayEndMillis = focusDelayEndMillis,
            focusDelayDurationMinutes = focusDelayDurationMinutes,
            focusStopRequestedAtMillis = focusStopRequestedAtMillis,
            nowMillis = nowMillis,
            onStartFocus = onStartFocus,
            onStopFocus = onStopFocus,
            onCancelFocusStop = onCancelFocusStop,
        )
        SectionCard {
            SwitchRow(
                title = stringResource(R.string.home_manual_block_title),
                subtitle = stringResource(
                    if (manuallyBlocked) R.string.home_manual_block_on else R.string.home_badge_off,
                ),
                checked = manuallyBlocked,
                onCheckedChange = onManualBlockChange,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow(
                title = stringResource(R.string.home_monitoring_title),
                subtitle = stringResource(
                    if (monitoringEnabled) R.string.home_monitoring_on else R.string.home_monitoring_off,
                ),
                checked = monitoringEnabled,
                onCheckedChange = onMonitoringChange,
            )
        }
    }
}

/**
 * 동기화가 오래 실패했을 때만 뜨는 한 줄.
 *
 * 카드가 아니라 얇은 띠 하나인 건 의도적이다 — 차단이나 스트릭과 달리 이건 사용자가 지금
 * 당장 뭘 해야 하는 일이 아니고, 그냥 오프라인이었을 수도 있다. [StatusPill]의 경고 톤과
 * 같은 색을 써서 이 화면 안에서 새로운 시각 언어를 만들지 않는다.
 */
@Composable
private fun SyncWarningBanner(warning: SyncWarning) {
    val message = when (warning) {
        SyncWarning.NeverSucceeded -> stringResource(R.string.home_sync_warning_never)
        is SyncWarning.StaleFor -> pluralStringResource(
            R.plurals.home_sync_warning_stale,
            warning.hours.toInt(),
            warning.hours,
        )
    }
    InlineBanner(message = message, icon = R.drawable.ic_warning, tone = StatusTone.WARNING)
}

/**
 * 감시가 실제로는 안 돌고 있을 때 뜨는 한 줄 (documents/QA_REVIEW.md §1.7).
 *
 * 동기화 경고와 같은 급의 얇은 띠지만 **행동 버튼이 하나 붙는다** — 동기화 지연은 사용자가 할
 * 수 있는 게 없는 반면, 권한 회수는 설정 한 번으로 되돌릴 수 있고 그 사이 유튜브는 전혀 막히지
 * 않기 때문이다. 버튼은 새 화면을 만들지 않고 온보딩 흐름을 그대로 다시 쓴다.
 */
@Composable
private fun MonitorWarningBanner(warning: MonitorWarning, onFixPermissions: () -> Unit) {
    when (warning) {
        is MonitorWarning.PermissionsRevoked -> InlineBanner(
            message = stringResource(R.string.home_monitor_warning_permissions),
            icon = R.drawable.ic_warning,
            tone = StatusTone.WARNING,
            actionLabel = stringResource(R.string.home_monitor_warning_action),
            onAction = onFixPermissions,
        )

        is MonitorWarning.StaleFor -> InlineBanner(
            message = pluralStringResource(
                R.plurals.home_monitor_warning_stale,
                warning.hours.toInt(),
                warning.hours,
            ),
            icon = R.drawable.ic_warning,
            tone = StatusTone.WARNING,
        )
    }
}

/**
 * The one number this screen exists for — time left before the block — as the largest thing on
 * it, with today's usage, emergency passes and the current mode grouped underneath. The app's
 * take on the popup's `.progress-circle-small` + `.quick-stats-grid` + status badges.
 */
@Composable
private fun UsageHeroCard(
    usedMillis: Long,
    limitMillis: Long,
    weekly: Boolean,
    limitNotes: List<String>,
    session: SessionDisplay?,
    raiseReadyAtMillis: Long?,
    onCancelRaise: () -> Unit,
    emergencyRemaining: Int,
    monitoringEnabled: Boolean,
    blockReason: BlockReason?,
    active: Boolean,
    scheduled: Boolean,
    stopPending: Boolean,
    focusEndMillis: Long?,
    focusDelayEndMillis: Long?,
    focusStopRequestedAtMillis: Long?,
    scheduleWindow: ScheduleWindow?,
    nowMillis: Long,
) {
    val context = LocalContext.current
    val unlimited = isUnlimited(limitMillis)
    // 차단까지 남은 시간은 일·주 한도와 연속 시청 중 **먼저 닿는 쪽**이다 — 한도만 보면 연속 시청으로
    // 10분 뒤 막히는데 "35:00"이라고 말하게 된다.
    val sessionLeft = session?.let { (it.limitMillis - it.usedMillis).coerceAtLeast(0L) }
    val limitLeft = if (unlimited) null else (limitMillis - usedMillis).coerceAtLeast(0L)
    val remaining = listOfNotNull(limitLeft, sessionLeft).minOrNull()
    val fraction = if (unlimited || limitMillis <= 0L) 0f else (usedMillis.toFloat() / limitMillis).coerceIn(0f, 1f)
    val ringColor = when {
        unlimited -> MaterialTheme.colorScheme.primary
        fraction >= 1f -> MaterialTheme.colorScheme.error
        fraction >= RING_WARNING_FRACTION -> AppTheme.statusColors.warning
        else -> MaterialTheme.colorScheme.primary
    }

    SectionCard(horizontalAlignment = Alignment.CenterHorizontally) {
        UsageRing(
            fraction = fraction,
            ringColor = ringColor,
            centerValue = when {
                // 이미 막혀 있으면(한도·연속 시청·집중·예약·직접) 카운트다운 대신 그렇다고 말한다. 이유는 바로 아래 모드 줄에.
                blockReason != null -> stringResource(R.string.home_ring_blocked)
                remaining == null -> stringResource(R.string.unlimited)
                // 1시간이 넘게 남았으면 "500:00" 대신 "8시간 20분".
                remaining >= 60 * 60_000L -> formatDuration(context, remaining)
                else -> formatCountdown(remaining)
            },
            centerLabel = if (blockReason != null) null else stringResource(R.string.home_ring_label),
            modifier = Modifier.padding(vertical = Spacing.sm),
        )

        TwoUp(
            first = {
                StatTile(
                    label = stringResource(if (weekly) R.string.home_stat_used_week else R.string.home_stat_used_today),
                    value = formatDuration(context, usedMillis),
                    modifier = it,
                )
            },
            second = {
                StatTile(
                    label = stringResource(R.string.home_stat_emergency_left),
                    value = stringResource(R.string.count_times, emergencyRemaining),
                    modifier = it,
                )
            },
            equalHeight = true,
        )
        session?.let { SessionMeter(it) }
        limitNotes.forEach { HelperText(it) }
        if (raiseReadyAtMillis != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HelperText(
                    stringResource(
                        R.string.home_raise_pending,
                        formatCountdown((raiseReadyAtMillis - nowMillis).coerceAtLeast(0L)),
                    ),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCancelRaise) { Text(stringResource(R.string.home_raise_cancel)) }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        ModeStatusRows(
            monitoringEnabled = monitoringEnabled,
            blockReason = blockReason,
            active = active,
            scheduled = scheduled,
            stopPending = stopPending,
            focusEndMillis = focusEndMillis,
            focusDelayEndMillis = focusDelayEndMillis,
            focusStopRequestedAtMillis = focusStopRequestedAtMillis,
            scheduleWindow = scheduleWindow,
            nowMillis = nowMillis,
        )
    }
}

/**
 * The arc and its color are animated, and both are read only inside the Canvas draw lambda, so
 * the once-a-second usage tick and the 120Hz animation frames redraw the ring without
 * recomposing anything around it.
 */
@Composable
private fun UsageRing(
    fraction: Float,
    ringColor: Color,
    centerValue: String,
    centerLabel: String?,
    modifier: Modifier = Modifier,
) {
    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(RING_ANIMATION_MILLIS, easing = FastOutSlowInEasing),
        label = "ringFraction",
    )
    val animatedColor by animateColorAsState(
        targetValue = ringColor,
        animationSpec = tween(RING_ANIMATION_MILLIS),
        label = "ringColor",
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val valueStyle = MaterialTheme.typography.displayMedium.copy(
        color = animatedColor,
        textAlign = TextAlign.Center,
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(Sizes.usageRing)
            // One TalkBack stop that reads "time left, label, NN percent".
            .semantics(mergeDescendants = true) {}
            .progressSemantics(fraction),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = Sizes.usageRingStroke.toPx()
            val inset = strokeWidth / 2
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokeWidth),
                topLeft = Offset(inset, inset),
                size = arcSize,
            )
            val sweep = 360f * animatedFraction
            if (sweep > 0f) {
                drawArc(
                    color = animatedColor,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = Sizes.usageRingStroke + Spacing.lg),
        ) {
            // Shrinks to fit instead of overflowing the ring at large system font sizes.
            BasicText(
                text = centerValue,
                style = valueStyle,
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = MaterialTheme.typography.titleLarge.fontSize,
                    maxFontSize = MaterialTheme.typography.displayMedium.fontSize,
                ),
            )
            if (centerLabel != null) {
                Text(
                    text = centerLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {},
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(text = value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** The app's take on the popup's status badges (`지금 소모 중` / `모드`). */
@Composable
private fun ModeStatusRows(
    monitoringEnabled: Boolean,
    blockReason: BlockReason?,
    active: Boolean,
    scheduled: Boolean,
    stopPending: Boolean,
    focusEndMillis: Long?,
    focusDelayEndMillis: Long?,
    focusStopRequestedAtMillis: Long?,
    scheduleWindow: ScheduleWindow?,
    nowMillis: Long,
) {
    val context = LocalContext.current
    val modeLabel = when {
        // Focus mode keeps message priority over a scheduled block when both happen to be true
        // (same tier by design - see BlockDecision.kt's blockReason()).
        stopPending -> {
            val stopAt = resolveFocusStopTime(focusEndMillis, focusStopRequestedAtMillis) ?: nowMillis
            stringResource(
                R.string.home_mode_focus_stop_pending,
                formatDuration(context, (stopAt - nowMillis).coerceAtLeast(0L)),
            )
        }

        active -> stringResource(
            R.string.home_mode_focus_active,
            formatDuration(context, ((focusEndMillis ?: nowMillis) - nowMillis).coerceAtLeast(0L)),
        )

        scheduled -> stringResource(
            R.string.home_mode_focus_scheduled,
            formatDuration(context, ((focusDelayEndMillis ?: nowMillis) - nowMillis).coerceAtLeast(0L)),
        )

        scheduleWindow != null -> stringResource(
            R.string.home_mode_schedule_window,
            scheduleWindow.label,
            formatMinuteOfDay(scheduleWindow.endMinute),
        )

        blockReason != null -> stringResource(blockReason.messageRes())
        else -> stringResource(R.string.home_mode_inactive)
    }
    val modeTone = when {
        stopPending -> StatusTone.WARNING
        active -> StatusTone.POSITIVE
        scheduled -> StatusTone.WARNING
        scheduleWindow != null -> StatusTone.POSITIVE
        blockReason != null -> StatusTone.WARNING
        else -> StatusTone.NEUTRAL
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        StatusRow(
            label = stringResource(R.string.home_badge_monitoring),
            value = stringResource(
                if (monitoringEnabled) R.string.home_badge_monitoring_on else R.string.home_badge_off,
            ),
            // Monitoring off means nothing gets blocked at all, so it gets the loud tone.
            tone = if (monitoringEnabled) StatusTone.POSITIVE else StatusTone.CRITICAL,
        )
        StatusRow(stringResource(R.string.home_badge_mode), modeLabel, modeTone)
    }
}

/** Wall-clock "HH:mm" for a minute-of-day value, matching the extension popup's own formatter. */
private fun formatMinuteOfDay(minutes: Int): String {
    val normalized = ((minutes % 1440) + 1440) % 1440
    val hour = normalized / 60
    val minute = normalized % 60
    return "%02d:%02d".format(hour, minute)
}

@Composable
private fun StatusRow(label: String, value: String, tone: StatusTone) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // The mode badge carries a whole sentence ("Focus mode queued · starts in 25m"), which
        // runs longer in some languages than in others; bound it to what's left of the row so it
        // wraps rather than running off the card. fill = false keeps short badges hugging.
        StatusPill(
            value,
            tone,
            Modifier
                .padding(start = Spacing.md)
                .weight(1f, fill = false),
        )
    }
}

/** Compact streak/XP summary — the app's take on the popup's `.streak-hero` + `.xp-bar-track`. */
@Composable
private fun StreakSummaryCard(streak: StreakRecord) {
    val progress = levelProgress(streak.xp)
    val tier = levelTier(progress.level)

    SectionCard {
        Row(
            modifier = Modifier.semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${streak.currentStreak}",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Text(
                    // 큰 숫자는 왼쪽에 따로 서 있고, 이 줄은 그 뒤를 잇는 꼬리다. 영어는 하루/여러 날에서
                    // 갈리므로 plurals의 quantity는 현재 연속 일수, 인자는 최고 기록.
                    text = pluralStringResource(
                        R.plurals.home_streak_subtitle,
                        streak.currentStreak,
                        streak.bestStreak,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (streak.missedOnce) HelperText(stringResource(R.string.home_streak_missed_once))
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
                Text(
                    text = stringResource(
                        R.string.home_level_line,
                        tier.emoji,
                        progress.level,
                        progress.xpIntoLevel,
                        progress.xpForNextLevel,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private enum class FocusPhase { IDLE, SCHEDULED, ACTIVE, STOP_PENDING }

/** Mirrors the popup's 집중 모드 control: a delay + duration pair in minutes, not just presets. */
@Composable
private fun FocusCard(
    active: Boolean,
    scheduled: Boolean,
    stopPending: Boolean,
    focusEndMillis: Long?,
    focusDelayEndMillis: Long?,
    focusDelayDurationMinutes: Int,
    focusStopRequestedAtMillis: Long?,
    nowMillis: Long,
    onStartFocus: (delayMinutes: Int, durationMinutes: Int) -> Unit,
    onStopFocus: () -> Unit,
    onCancelFocusStop: () -> Unit,
) {
    var delayText by rememberSaveable { mutableStateOf("0") }
    var durationText by rememberSaveable { mutableStateOf("30") }
    val context = LocalContext.current
    val phase = when {
        // Checked before the plain `active` branch since a pending stop is also active.
        stopPending -> FocusPhase.STOP_PENDING
        active -> FocusPhase.ACTIVE
        scheduled -> FocusPhase.SCHEDULED
        else -> FocusPhase.IDLE
    }
    val buttonModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = Sizes.buttonHeight)

    SectionCard(title = stringResource(R.string.home_focus_title)) {
        // The outgoing phase keeps drawing for a moment during the cross-fade, after the state
        // behind it may already be gone — hence `?: nowMillis` instead of `!!` below.
        AnimatedContent(
            targetState = phase,
            transitionSpec = {
                fadeIn(tween(durationMillis = 220, delayMillis = 90)) togetherWith
                    fadeOut(tween(durationMillis = 90)) using SizeTransform(clip = false)
            },
            label = "focusPhase",
        ) { target ->
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                when (target) {
                    // Mirrors the extension popup's "종료 대기 중" state: the request already fired
                    // and only a cancel is offered, not another stop (re-clicking must not push the
                    // cooldown back out further).
                    FocusPhase.STOP_PENDING -> {
                        val stopAt = resolveFocusStopTime(focusEndMillis, focusStopRequestedAtMillis) ?: nowMillis
                        Text(
                            text = stringResource(
                                R.string.home_focus_stops_in,
                                formatDuration(context, (stopAt - nowMillis).coerceAtLeast(0L)),
                            ),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        HelperText(stringResource(R.string.home_focus_stop_pending_note))
                        OutlinedButton(onClick = onCancelFocusStop, modifier = buttonModifier) {
                            Text(stringResource(R.string.home_focus_cancel_stop))
                        }
                    }

                    FocusPhase.ACTIVE -> {
                        Text(
                            text = stringResource(
                                R.string.home_focus_remaining,
                                formatDuration(context, ((focusEndMillis ?: nowMillis) - nowMillis).coerceAtLeast(0L)),
                            ),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedButton(
                            onClick = onStopFocus,
                            modifier = buttonModifier,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text(stringResource(R.string.home_focus_stop)) }
                    }

                    FocusPhase.SCHEDULED -> {
                        Text(
                            text = stringResource(
                                R.string.home_focus_scheduled_note,
                                formatDuration(context, ((focusDelayEndMillis ?: nowMillis) - nowMillis).coerceAtLeast(0L)),
                                formatDuration(context, minutesToMillis(focusDelayDurationMinutes)),
                            ),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        OutlinedButton(onClick = onStopFocus, modifier = buttonModifier) {
                            Text(stringResource(R.string.home_focus_cancel_schedule))
                        }
                    }

                    FocusPhase.IDLE -> {
                        HelperText(stringResource(R.string.home_focus_intro))
                        TwoUp(
                            first = { slot ->
                                OutlinedTextField(
                                    value = delayText,
                                    onValueChange = { delayText = it.take(24) },
                                    label = { Text(stringResource(R.string.home_focus_delay_label)) },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Text,
                                        imeAction = ImeAction.Next,
                                    ),
                                    singleLine = true,
                                    modifier = slot,
                                )
                            },
                            second = { slot ->
                                OutlinedTextField(
                                    value = durationText,
                                    onValueChange = { durationText = it.take(24) },
                                    label = { Text(stringResource(R.string.home_focus_duration_label)) },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Text,
                                        imeAction = ImeAction.Done,
                                    ),
                                    singleLine = true,
                                    modifier = slot,
                                )
                            },
                        )
                        Button(
                            onClick = {
                                val delay = parseDurationMinutes(delayText)?.coerceAtLeast(0) ?: 0
                                val duration = parseDurationMinutes(durationText)?.takeIf { it > 0 } ?: 30
                                onStartFocus(delay, duration)
                            },
                            modifier = buttonModifier,
                        ) { Text(stringResource(R.string.home_focus_start)) }
                    }
                }
            }
        }
    }
}

@S24Previews
@Composable
private fun HomeScreenPreview() {
    val now = 1_760_000_000_000L
    PreviewShell(title = stringResource(R.string.app_name)) { modifier ->
        HomeScreen(
            usedMillis = 41 * 60_000L,
            limitMillis = 60 * 60_000L,
            blockReason = null,
            focusEndMillis = null,
            focusDelayEndMillis = null,
            focusDelayDurationMinutes = 30,
            focusStopRequestedAtMillis = null,
            manuallyBlocked = false,
            emergencyRemaining = 2,
            monitoringEnabled = true,
            hardcoreMode = true,
            streak = StreakRecord(currentStreak = 12, bestStreak = 21, xp = 340),
            scheduleWindow = null,
            syncWarning = SyncWarning.StaleFor(hours = 26),
            monitorWarning = null,
            onFixPermissions = {},
            nowMillis = now,
            onStartFocus = { _, _ -> },
            onStopFocus = {},
            onCancelFocusStop = {},
            onManualBlockChange = {},
            onMonitoringChange = {},
            modifier = modifier,
        )
    }
}

/** 연속 시청 막대에 그릴 값. [endsAtMillis]는 창이 열려 있을 때만. */
data class SessionDisplay(
    val usedMillis: Long,
    val limitMillis: Long,
    val windowMillis: Long,
    val endsAtMillis: Long?,
)

/**
 * 연속 시청 제한: 창 안에서 본 시간 / 창 한도를 막대로, 아래에 언제 리셋되는지. 일일 한도 링 바로
 * 아래에 둬서 "지금 이 자리에서 얼마나 더 볼 수 있나"가 한눈에 보이게 한다.
 */
@Composable
private fun SessionMeter(session: SessionDisplay) {
    val context = LocalContext.current
    val full = session.usedMillis >= session.limitMillis
    val fraction = (session.usedMillis.toFloat() / session.limitMillis).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.home_session_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(
                    R.string.home_session_value,
                    formatDuration(context, session.usedMillis),
                    formatDuration(context, session.limitMillis),
                ),
                style = MaterialTheme.typography.titleSmall,
            )
        }
        LinearProgressIndicator(
            progress = { fraction },
            color = if (full) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp),
        )
        val endsAt = session.endsAtMillis
        HelperText(
            when {
                endsAt == null -> stringResource(
                    R.string.home_session_idle_foot,
                    formatDuration(context, session.windowMillis),
                )
                full -> stringResource(R.string.home_session_blocked_foot, formatClockTime(endsAt))
                else -> stringResource(
                    R.string.home_session_open_foot,
                    formatClockTime(endsAt),
                    formatDuration(context, session.limitMillis - session.usedMillis),
                )
            },
        )
    }
}
