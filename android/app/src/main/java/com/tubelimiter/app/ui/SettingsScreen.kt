package com.tubelimiter.app.ui

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tubelimiter.app.R
import com.tubelimiter.app.data.Settings
import com.tubelimiter.app.diagnostics.DiagnosticEvent
import com.tubelimiter.app.diagnostics.diagnosticKindLabelRes
import com.tubelimiter.app.diagnostics.formatDiagnosticTime
import com.tubelimiter.app.limit.EmergencyResetFrequency
import com.tubelimiter.app.limit.HardcoreViolation
import com.tubelimiter.app.limit.LIMIT_PRESETS_MINUTES
import com.tubelimiter.app.limit.LimitFrequency
import com.tubelimiter.app.limit.SESSION_LIMIT_PRESETS_MINUTES
import com.tubelimiter.app.limit.SESSION_WINDOW_PRESETS_MINUTES
import com.tubelimiter.app.limit.ScheduleWindow
import com.tubelimiter.app.limit.TAPER_WEEK_PRESETS
import com.tubelimiter.app.limit.UNLIMITED_MINUTES
import com.tubelimiter.app.limit.WEEKLY_LIMIT_PRESETS_MINUTES
import com.tubelimiter.app.limit.minutesToMillis
import com.tubelimiter.app.locale.AppLanguage
import com.tubelimiter.app.ui.components.ChipGroup
import com.tubelimiter.app.ui.components.HelperText
import com.tubelimiter.app.ui.components.ScreenColumn
import com.tubelimiter.app.ui.components.SectionCard
import com.tubelimiter.app.ui.components.SegmentedChoice
import com.tubelimiter.app.ui.components.SwitchRow
import com.tubelimiter.app.ui.components.TwoUp
import com.tubelimiter.app.ui.components.dangerCardColors
import com.tubelimiter.app.ui.preview.PreviewShell
import com.tubelimiter.app.ui.preview.S24Previews
import com.tubelimiter.app.ui.theme.Sizes
import com.tubelimiter.app.ui.theme.Spacing
import com.tubelimiter.app.usage.formatDuration
import com.tubelimiter.app.usage.isPickableApp
import com.tubelimiter.app.usage.parseDurationMinutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ALARM_INTERVAL_PRESETS = listOf(0, 10, 30, 60)
private val EMERGENCY_ALLOWANCE_PRESETS = listOf(0, 1, 3, 5)

/**
 * The extension lets any number be typed, so a synced account can arrive holding a value
 * no preset covers (20 minutes, say). Fold it in rather than showing nothing selected.
 */
private fun withCurrent(presets: List<Int>, current: Int): List<Int> =
    (presets + current).distinct().sorted()

/** Full-width, 52dp-tall buttons: card actions sit low on the screen, within thumb reach. */
private val cardButtonModifier = Modifier
    .fillMaxWidth()
    .heightIn(min = Sizes.buttonHeight)

@Composable
fun SettingsScreen(
    settings: Settings,
    hardcoreCooldownRemaining: Long,
    accountEmail: String?,
    accountLoading: Boolean,
    onSignInClick: () -> Unit,
    onSignOut: () -> Unit,
    deleteAccountInFlight: Boolean,
    onDeleteAccount: () -> Unit,
    onDailyLimitChange: (Int) -> Unit,
    onByDayChange: (Int, Int) -> Unit,
    onWeeklyLimitChange: (Int) -> Unit,
    onSessionWindowChange: (Int) -> Unit,
    /** 감량 목표 시작(목표 분, 주 수) / 취소. 오늘 날짜 기준 계산은 화면이 아니라 호출자가 한다. */
    onStartTaper: (Int, Int) -> Unit,
    onCancelTaper: () -> Unit,
    /** 감량 목표가 있으면 (이번 주 분, 다음 주 분). */
    taperSchedule: Pair<Int, Int>?,
    onSessionLimitChange: (Int) -> Unit,
    onFrequencyChange: (LimitFrequency) -> Unit,
    onEmergencyAllowanceChange: (Int) -> Unit,
    onEmergencyResetChange: (EmergencyResetFrequency) -> Unit,
    onAlarmIntervalChange: (Int) -> Unit,
    onAlarmMilestonesChange: (Boolean) -> Unit,
    /** YouTube Music을 감시 대상에 넣을지 (기본 꺼짐 — [com.tubelimiter.app.usage.watchedPackages]). */
    onWatchMusicChange: (Boolean) -> Unit,
    /** 같은 한도로 감시할 다른 앱 목록을 통째로 바꾼다. */
    onExtraAppsChange: (Set<String>) -> Unit,
    onHardcoreEnable: () -> Unit,
    onHardcoreDisableRequest: () -> Unit,
    onHardcoreDisableCancel: () -> Unit,
    scheduleWindows: List<ScheduleWindow>,
    onScheduleWindowsChange: (List<ScheduleWindow>) -> Unit,
    /** 하드코어 잠금이 마지막 저장을 막았을 때의 사유. 비어 있으면 아무것도 안 뜬다. */
    hardcoreViolations: List<HardcoreViolation>,
    onDismissHardcoreViolations: () -> Unit,
    /** 마지막으로 서버 왕복이 성공한 시각, 한 번도 없으면 null. */
    lastSyncSuccessAtMillis: Long?,
    /** 최근 동기화·인증 실패, 최신순 (diagnostics/SyncDiagnostics.kt). */
    diagnosticEvents: List<DiagnosticEvent>,
    onClearDiagnostics: () -> Unit,
    onCopyDiagnostics: () -> Unit,
    /** 이 기기의 화면 언어. 계정에 묶이지 않는 로컬 표시 설정이다 ([AppLanguage]). */
    language: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmDeleteAccount by remember { mutableStateOf(false) }
    var diagnosticsExpanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val dayLabels = stringArrayResource(R.array.day_labels_short)

    ScreenColumn(modifier) {
        // 하드코어 잠금이 막은 저장의 사유. 입력을 비활성화하는 대신 저장 직전에 판정하므로
        // (documents/BACKEND.md "하드코어 잠금 범위"), 왜 안 바뀌었는지는 여기서만 알 수 있다.
        AnimatedVisibility(
            visible = hardcoreViolations.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            HardcoreBlockedCard(
                violations = hardcoreViolations,
                onDismiss = onDismissHardcoreViolations,
            )
        }

        SectionCard(title = stringResource(R.string.settings_account)) {
            when {
                accountLoading -> HelperText(stringResource(R.string.settings_account_loading))

                accountEmail != null -> {
                    Text(accountEmail, style = MaterialTheme.typography.bodyLarge)
                    HelperText(stringResource(R.string.settings_account_synced))
                    OutlinedButton(onClick = onSignOut, modifier = cardButtonModifier) {
                        Text(stringResource(R.string.settings_sign_out))
                    }
                }

                else -> {
                    HelperText(stringResource(R.string.settings_account_signed_out))
                    Button(onClick = onSignInClick, modifier = cardButtonModifier) {
                        Text(stringResource(R.string.settings_sign_in))
                    }
                }
            }
        }

        // The mode and the limit it governs share one card: the second half changes shape with
        // the first, and keeping them together shows that at a glance.
        SectionCard(title = stringResource(R.string.settings_limit_mode)) {
            SegmentedChoice(
                options = LimitFrequency.entries.toList(),
                selected = settings.limit.frequency,
                label = {
                    stringResource(
                        when (it) {
                            LimitFrequency.DAILY -> R.string.settings_limit_mode_daily
                            LimitFrequency.BY_DAY -> R.string.settings_limit_mode_by_day
                            LimitFrequency.WEEKLY -> R.string.settings_limit_mode_weekly
                        },
                    )
                },
                onSelect = onFrequencyChange,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (settings.limit.frequency == LimitFrequency.WEEKLY) {
                SubHeading(stringResource(R.string.settings_weekly_limit))
                HelperText(stringResource(R.string.settings_weekly_limit_hint))
                ChipGroup(
                    options = withCurrent(WEEKLY_LIMIT_PRESETS_MINUTES, settings.limit.weeklyLimitMinutes),
                    selected = settings.limit.weeklyLimitMinutes,
                    label = { formatDuration(context, minutesToMillis(it)) },
                    onSelect = onWeeklyLimitChange,
                )
                DurationEntryField(
                    label = stringResource(R.string.settings_minutes_entry_daily),
                    minutes = settings.limit.weeklyLimitMinutes,
                    unlimitedValue = 0,
                    onCommit = onWeeklyLimitChange,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (settings.limit.frequency == LimitFrequency.DAILY) {
                SubHeading(stringResource(R.string.settings_daily_limit))
                ChipGroup(
                    options = withCurrent(LIMIT_PRESETS_MINUTES, settings.limit.dailyLimitMinutes),
                    selected = settings.limit.dailyLimitMinutes,
                    label = { formatDuration(context, minutesToMillis(it)) },
                    onSelect = onDailyLimitChange,
                )
                DurationEntryField(
                    label = stringResource(R.string.settings_minutes_entry_daily),
                    minutes = settings.limit.dailyLimitMinutes,
                    unlimitedValue = 0,
                    onCommit = onDailyLimitChange,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                SubHeading(stringResource(R.string.settings_by_day_limit))
                dayLabels.forEachIndexed { index, label ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    DayLimitEditor(
                        dayLabel = label,
                        minutes = settings.limit.byDayMinutes.getOrElse(index) { 0 },
                        onChange = { onByDayChange(index, it) },
                    )
                }
            }
            HelperText(stringResource(R.string.settings_limit_boost_hint))
        }

        TaperCard(
            settings = settings,
            schedule = taperSchedule,
            onStart = onStartTaper,
            onCancel = onCancelTaper,
        )

        SectionCard(title = stringResource(R.string.settings_session)) {
            HelperText(stringResource(R.string.settings_session_intro))
            SubHeading(stringResource(R.string.settings_session_limit))
            ChipGroup(
                options = withCurrent(listOf(0) + SESSION_LIMIT_PRESETS_MINUTES, settings.sessionLimitMinutes),
                selected = settings.sessionLimitMinutes,
                label = {
                    if (it <= 0) stringResource(R.string.settings_session_off) else formatDuration(context, minutesToMillis(it))
                },
                onSelect = onSessionLimitChange,
            )
            DurationEntryField(
                label = stringResource(R.string.settings_minutes_entry_session),
                minutes = settings.sessionLimitMinutes,
                unlimitedValue = 0,
                onCommit = onSessionLimitChange,
                modifier = Modifier.fillMaxWidth(),
            )
            SubHeading(stringResource(R.string.settings_session_window))
            ChipGroup(
                options = withCurrent(SESSION_WINDOW_PRESETS_MINUTES, settings.sessionWindowMinutes),
                selected = settings.sessionWindowMinutes,
                label = { formatDuration(context, minutesToMillis(it)) },
                onSelect = onSessionWindowChange,
            )
        }

        SectionCard(title = stringResource(R.string.settings_emergency)) {
            HelperText(stringResource(R.string.settings_emergency_intro))
            ChipGroup(
                options = EMERGENCY_ALLOWANCE_PRESETS,
                selected = settings.emergencyAllowance,
                label = { pluralStringResource(R.plurals.settings_emergency_allowance, it, it) },
                onSelect = onEmergencyAllowanceChange,
            )
            NumberEntryField(
                label = stringResource(R.string.settings_emergency_entry),
                value = settings.emergencyAllowance,
                minValue = 0,
                onCommit = onEmergencyAllowanceChange,
                modifier = Modifier.fillMaxWidth(),
            )
            SegmentedChoice(
                options = EmergencyResetFrequency.entries.toList(),
                selected = settings.emergencyResetFrequency,
                label = {
                    stringResource(
                        when (it) {
                            EmergencyResetFrequency.DAILY -> R.string.settings_emergency_reset_daily
                            EmergencyResetFrequency.WEEKLY -> R.string.settings_emergency_reset_weekly
                            EmergencyResetFrequency.MONTHLY -> R.string.settings_emergency_reset_monthly
                        },
                    )
                },
                onSelect = onEmergencyResetChange,
            )
        }

        SectionCard(title = stringResource(R.string.settings_watch_targets)) {
            HelperText(stringResource(R.string.settings_watch_targets_intro))
            SwitchRow(
                title = stringResource(R.string.settings_watch_music),
                subtitle = stringResource(R.string.settings_watch_music_hint),
                checked = settings.watchYouTubeMusic,
                onCheckedChange = onWatchMusicChange,
            )
            WatchedAppsPicker(selected = settings.extraWatchedPackages, onChange = onExtraAppsChange)
            HelperText(stringResource(R.string.settings_watch_targets_browser))
        }

        SectionCard(title = stringResource(R.string.settings_alarms)) {
            SubHeading(stringResource(R.string.settings_alarm_interval_question))
            ChipGroup(
                options = ALARM_INTERVAL_PRESETS,
                selected = settings.alarmIntervalMinutes,
                label = {
                    if (it == 0) {
                        stringResource(R.string.settings_alarm_interval_off)
                    } else {
                        formatDuration(context, minutesToMillis(it))
                    }
                },
                onSelect = onAlarmIntervalChange,
            )
            DurationEntryField(
                label = stringResource(R.string.settings_alarm_interval_entry),
                minutes = settings.alarmIntervalMinutes,
                unlimitedValue = 0,
                onCommit = onAlarmIntervalChange,
                modifier = Modifier.fillMaxWidth(),
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow(
                title = stringResource(R.string.settings_alarm_milestones),
                checked = settings.alarmMilestonesEnabled,
                onCheckedChange = onAlarmMilestonesChange,
            )
        }

        SectionCard(title = stringResource(R.string.settings_hardcore)) {
            HelperText(stringResource(R.string.settings_hardcore_intro))
            when {
                !settings.hardcoreMode ->
                    OutlinedButton(onClick = onHardcoreEnable, modifier = cardButtonModifier) {
                        Text(stringResource(R.string.settings_hardcore_enable))
                    }

                settings.hardcoreDisableRequestedAt != null -> {
                    Text(
                        stringResource(
                            R.string.settings_hardcore_cooldown,
                            formatDuration(context, hardcoreCooldownRemaining),
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    OutlinedButton(onClick = onHardcoreDisableCancel, modifier = cardButtonModifier) {
                        Text(stringResource(R.string.settings_hardcore_cancel))
                    }
                }

                else -> OutlinedButton(onClick = onHardcoreDisableRequest, modifier = cardButtonModifier) {
                    Text(stringResource(R.string.settings_hardcore_disable))
                }
            }
        }

        SectionCard(title = stringResource(R.string.settings_schedule)) {
            HelperText(stringResource(R.string.settings_schedule_intro))
            scheduleWindows.forEachIndexed { index, window ->
                ScheduleWindowEditor(
                    window = window,
                    dayLabels = dayLabels,
                    onChange = { updated ->
                        onScheduleWindowsChange(scheduleWindows.toMutableList().apply { this[index] = updated })
                    },
                    onRemove = {
                        onScheduleWindowsChange(scheduleWindows.toMutableList().apply { removeAt(index) })
                    },
                )
            }
            val seededLabel = stringResource(R.string.settings_schedule_default_label)
            OutlinedButton(
                onClick = {
                    val seeded = ScheduleWindow(
                        id = System.currentTimeMillis().toString(),
                        label = seededLabel,
                        days = List(7) { true },
                        startMinute = 22 * 60,
                        endMinute = 7 * 60,
                        enabled = true,
                    )
                    onScheduleWindowsChange(scheduleWindows + seeded)
                },
                modifier = cardButtonModifier,
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            ) {
                Icon(
                    painterResource(R.drawable.ic_add),
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize),
                )
                Text(
                    stringResource(R.string.settings_schedule_add),
                    modifier = Modifier.padding(start = ButtonDefaults.IconSpacing),
                )
            }
        }

        SectionCard(title = stringResource(R.string.settings_language)) {
            Column(Modifier.selectableGroup()) {
                AppLanguage.entries.forEach { option ->
                    RadioRow(
                        text = stringResource(languageLabelRes(option)),
                        selected = option == language,
                        onClick = { onLanguageChange(option) },
                    )
                }
            }
        }

        // 접힌 채로 두는 건 평소엔 볼 일이 없어서고, 접힌 헤더에 요약 한 줄을 남기는 건
        // 펼치지 않아도 "마지막 성공이 언제였나"는 보이게 하려는 것.
        DiagnosticsCard(
            expanded = diagnosticsExpanded,
            onToggle = { diagnosticsExpanded = !diagnosticsExpanded },
            lastSyncSuccessAtMillis = lastSyncSuccessAtMillis,
            events = diagnosticEvents,
            onClear = onClearDiagnostics,
            onCopy = onCopyDiagnostics,
        )

        // Google Play requires an in-app way to delete the account, so this only shows once
        // there is one to delete. Sits last, and in error colours, so it can't be hit in passing.
        if (accountEmail != null) {
            SectionCard(title = stringResource(R.string.settings_delete_account), colors = dangerCardColors()) {
                Text(
                    stringResource(R.string.settings_delete_account_warning),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(
                    onClick = { confirmDeleteAccount = true },
                    enabled = !deleteAccountInFlight,
                    modifier = cardButtonModifier,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(
                        stringResource(
                            if (deleteAccountInFlight) {
                                R.string.settings_delete_account_in_flight
                            } else {
                                R.string.settings_delete_account
                            },
                        ),
                    )
                }
            }
        }

        if (confirmDeleteAccount) {
            DeleteAccountDialog(
                email = accountEmail.orEmpty(),
                inFlight = deleteAccountInFlight,
                onDismiss = { confirmDeleteAccount = false },
                onConfirm = {
                    confirmDeleteAccount = false
                    onDeleteAccount()
                },
            )
        }
    }
}

private data class LaunchableApp(val packageName: String, val label: String)

/** 런처에 보이는 앱(이 앱·유튜브 계열 제외), 이름순. 패키지 매니저 조회라 IO에서 부른다. */
private fun launchableApps(context: Context): List<LaunchableApp> {
    val pm = context.packageManager
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(launcher, 0)
        .map { LaunchableApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
        .filter { isPickableApp(it.packageName, context.packageName) }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

/**
 * 같은 한도로 감시할 다른 앱. 고른 앱은 이름으로 보여주고, "앱 고르기"를 누르면 설치된 앱 목록에서
 * 체크한다. 목록은 대화상자를 열 때 한 번 읽는다.
 */
@Composable
private fun WatchedAppsPicker(selected: Set<String>, onChange: (Set<String>) -> Unit) {
    val context = LocalContext.current
    var picking by remember { mutableStateOf(false) }
    val apps by produceState(initialValue = emptyList<LaunchableApp>(), picking, selected) {
        value = withContext(Dispatchers.IO) { launchableApps(context) }
    }
    val labels = apps.associate { it.packageName to it.label }

    SubHeading(stringResource(R.string.settings_watch_apps))
    HelperText(
        if (selected.isEmpty()) {
            stringResource(R.string.settings_watch_apps_none)
        } else {
            selected.map { labels[it] ?: it }.sorted().joinToString(", ")
        },
    )
    OutlinedButton(onClick = { picking = true }, modifier = cardButtonModifier) {
        Text(stringResource(R.string.settings_watch_apps_pick))
    }

    if (picking) {
        var draft by remember(selected) { mutableStateOf(selected) }
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text(stringResource(R.string.settings_watch_apps)) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(apps, key = { it.packageName }) { app ->
                        val checked = app.packageName in draft
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = checked,
                                    onValueChange = { on ->
                                        draft = if (on) draft + app.packageName else draft - app.packageName
                                    },
                                ),
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Text(app.label, modifier = Modifier.padding(start = Spacing.sm))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    picking = false
                    onChange(draft)
                }) { Text(stringResource(R.string.settings_watch_apps_done)) }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) { Text(stringResource(R.string.raise_reason_cancel)) }
            },
        )
    }
}

/**
 * 점진적 감량 목표. 목표가 없으면 목표 분과 기간을 받아 시작하고, 있으면 이번 주·다음 주 한도와 목표를
 * 보여준다. 단위는 모드를 따른다(매일 같음 = 하루, 주간 = 한 주). 요일별 모드는 대상이 아니다.
 */
@Composable
private fun TaperCard(
    settings: Settings,
    schedule: Pair<Int, Int>?,
    onStart: (Int, Int) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val goal = settings.taperGoal
    SectionCard(title = stringResource(R.string.settings_taper)) {
        if (goal != null && schedule != null) {
            HelperText(
                stringResource(
                    R.string.settings_taper_active,
                    formatDuration(context, minutesToMillis(schedule.first)),
                    formatDuration(context, minutesToMillis(schedule.second)),
                    formatDuration(context, minutesToMillis(goal.targetMinutes)),
                ),
            )
            OutlinedButton(onClick = onCancel, modifier = cardButtonModifier) {
                Text(stringResource(R.string.settings_taper_cancel))
            }
            return@SectionCard
        }
        if (settings.limit.frequency == LimitFrequency.BY_DAY) {
            HelperText(stringResource(R.string.settings_taper_by_day))
            return@SectionCard
        }
        HelperText(stringResource(R.string.settings_taper_intro))
        val current = if (settings.limit.frequency == LimitFrequency.WEEKLY) {
            settings.limit.weeklyLimitMinutes
        } else {
            settings.limit.dailyLimitMinutes
        }
        var target by remember(current) { mutableStateOf((current / 2).coerceAtLeast(1)) }
        var weeks by remember { mutableStateOf(TAPER_WEEK_PRESETS[1]) }
        DurationEntryField(
            label = stringResource(R.string.settings_taper_target),
            minutes = target,
            unlimitedValue = 0,
            onCommit = { target = it },
            modifier = Modifier.fillMaxWidth(),
        )
        SubHeading(stringResource(R.string.settings_taper_weeks))
        ChipGroup(
            options = TAPER_WEEK_PRESETS,
            selected = weeks,
            label = { pluralStringResource(R.plurals.settings_taper_weeks_value, it, it) },
            onSelect = { weeks = it },
        )
        Button(onClick = { onStart(target, weeks) }, modifier = cardButtonModifier) {
            Text(stringResource(R.string.settings_taper_start))
        }
    }
}

/**
 * 시간 입력칸. 분 숫자 대신 "2시간 30분", "2:30", "150" 어느 모양이든 받고(usage/DurationInput.kt), 받은
 * 값은 "2시간 30분" 모양으로 다시 보여줘서 무엇으로 읽혔는지 바로 보이게 한다. "무제한"은
 * [unlimitedValue]로 바꾼다(일일·주간·연속 시청은 0, 요일별은 -1). 못 알아보면 저장하지 않고 알린다.
 */
@Composable
private fun DurationEntryField(
    label: String,
    minutes: Int,
    unlimitedValue: Int,
    onCommit: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    fun display(value: Int): String = when {
        unlimitedValue < 0 && value == unlimitedValue -> context.getString(R.string.unlimited)
        value <= 0 -> "0"
        else -> formatDuration(context, minutesToMillis(value))
    }
    var text by remember(minutes) { mutableStateOf(display(minutes)) }
    var invalid by remember(minutes) { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current

    fun commit() {
        val parsed = parseDurationMinutes(text)
        if (parsed == null) {
            invalid = true
            return
        }
        val value = if (parsed == -1) unlimitedValue else parsed
        invalid = false
        text = display(value)
        onCommit(value)
        keyboardController?.hide()
    }

    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it.take(24)
            invalid = false
        },
        label = { Text(label) },
        placeholder = { Text(stringResource(R.string.duration_input_placeholder)) },
        isError = invalid,
        supportingText = if (invalid) {
            { Text(stringResource(R.string.duration_input_invalid)) }
        } else {
            null
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = modifier,
    )
}

@Composable
private fun SubHeading(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * One day of the by-day limit: the presets scroll sideways on the day's own line so seven days
 * stay a scannable list, with free entry underneath as in the daily mode.
 */
@Composable
private fun DayLimitEditor(dayLabel: String, minutes: Int, onChange: (Int) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(dayLabel, style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                (withCurrent(LIMIT_PRESETS_MINUTES, minutes) + UNLIMITED_MINUTES)
                    .distinct()
                    .forEach { option ->
                        FilterChip(
                            selected = minutes == option,
                            onClick = { onChange(option) },
                            label = {
                                Text(
                                    if (option == UNLIMITED_MINUTES) {
                                        stringResource(R.string.unlimited)
                                    } else {
                                        formatDuration(LocalContext.current, minutesToMillis(option))
                                    },
                                )
                            },
                        )
                    }
            }
        }
        DurationEntryField(
            label = stringResource(R.string.settings_minutes_entry_by_day),
            minutes = minutes,
            unlimitedValue = UNLIMITED_MINUTES,
            onCommit = onChange,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A radio option where the whole row, not just the 20dp circle, is the touch target. */
@Composable
private fun RadioRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Sizes.minTouch)
            .clip(MaterialTheme.shapes.small)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * The one deliberate, irreversible action in the app, so it spells out what goes and keeps the
 * destructive button visually separate from the cancel it sits next to. [inFlight] disables both
 * buttons and blocks dismissal, so a second tap can't fire a second delete while one is running.
 */
@Composable
private fun DeleteAccountDialog(
    email: String,
    inFlight: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!inFlight) onDismiss() },
        title = { Text(stringResource(R.string.settings_delete_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                if (email.isNotBlank()) {
                    Text(email, style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    stringResource(R.string.settings_delete_dialog_items),
                    style = MaterialTheme.typography.bodyMedium,
                )
                HelperText(stringResource(R.string.settings_delete_dialog_note))
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (!inFlight) onConfirm() },
                enabled = !inFlight,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) { Text(stringResource(R.string.settings_delete_dialog_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !inFlight) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/**
 * 접히는 "동기화 상태 / 진단" 섹션.
 *
 * 동기화 실패는 지금까지 `Log`로만 남아 사용자에겐 아무 흔적도 없었다 — 외부 크래시 리포팅을
 * 쓰지 않기로 한 이상, 실기기에서 며칠째 실패하는 걸 알아챌 곳은 여기뿐이다. 그래서 접혀
 * 있어도 헤더에 최근 성공 시각과 실패 건수는 그대로 보인다.
 */
@Composable
private fun DiagnosticsCard(
    expanded: Boolean,
    onToggle: () -> Unit,
    lastSyncSuccessAtMillis: Long?,
    events: List<DiagnosticEvent>,
    onClear: () -> Unit,
    onCopy: () -> Unit,
) {
    val lastSuccess = lastSyncSuccessAtMillis?.let { formatDiagnosticTime(it) }
        ?: stringResource(R.string.settings_diagnostics_never)
    val summary = if (events.isEmpty()) {
        stringResource(R.string.settings_diagnostics_summary_ok, lastSuccess)
    } else {
        pluralStringResource(
            R.plurals.settings_diagnostics_summary_failures,
            events.size,
            lastSuccess,
            events.size,
        )
    }
    val chevronRotation by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    val expandState = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    val hasAnything = events.isNotEmpty() || lastSyncSuccessAtMillis != null

    SectionCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Sizes.minTouch)
                .clip(MaterialTheme.shapes.small)
                .clickable(role = Role.Button, onClick = onToggle)
                .semantics { stateDescription = expandState },
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(
                    stringResource(R.string.settings_diagnostics_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                HelperText(summary)
            }
            // Decorative: the row's state description already says expanded/collapsed.
            Icon(
                painterResource(R.drawable.ic_expand_more),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.graphicsLayer { rotationZ = chevronRotation },
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                HelperText(stringResource(R.string.settings_diagnostics_privacy))
                if (events.isEmpty()) {
                    Text(
                        stringResource(R.string.settings_diagnostics_empty),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    events.forEach { DiagnosticRow(it) }
                }
                TwoUp(
                    first = {
                        OutlinedButton(onClick = onCopy, enabled = hasAnything, modifier = it) {
                            Text(stringResource(R.string.settings_diagnostics_copy))
                        }
                    },
                    second = {
                        OutlinedButton(
                            onClick = onClear,
                            enabled = hasAnything,
                            modifier = it,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text(stringResource(R.string.settings_diagnostics_clear)) }
                    },
                )
            }
        }
    }
}

/**
 * 실패 한 줄: 종류 + 짧은 코드, 오른쪽에 시각과 반복 횟수.
 *
 * 이름을 모르는 종류는 저장된 키를 그대로 보여준다 — 더 새 버전이 남긴 이벤트가 그렇다.
 */
@Composable
private fun DiagnosticRow(event: DiagnosticEvent) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            val kindLabel = diagnosticKindLabelRes(event.kind)?.let { stringResource(it) } ?: event.kind
            Text(kindLabel, style = MaterialTheme.typography.bodyMedium)
            Text(
                event.code,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(
                formatDiagnosticTime(event.atMillis),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (event.count > 1) {
                Text(
                    stringResource(R.string.count_times, event.count),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/**
 * 하드코어 잠금이 저장을 거부했을 때 뜨는 카드. 사유마다 한 줄이고, 마지막에 "1시간 기다리면
 * 바꿀 수 있다"는 출구를 알려준다 — 잠금이 영구적으로 보이면 사용자가 앱을 지우는 쪽으로 간다.
 */
@Composable
private fun HardcoreBlockedCard(violations: List<HardcoreViolation>, onDismiss: () -> Unit) {
    SectionCard(
        title = stringResource(R.string.settings_hardcore_blocked_title),
        colors = dangerCardColors(),
    ) {
        // distinct(): 한 번의 저장이 같은 사유를 두 번 낼 일은 없지만, 목록이 그걸 보장하지는
        // 않으므로 화면에서 한 번 더 접는다.
        violations.distinct().forEach { violation ->
            Text(
                stringResource(hardcoreViolationLabelRes(violation)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            stringResource(R.string.settings_hardcore_blocked_hint),
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(
            onClick = onDismiss,
            modifier = Modifier.align(Alignment.End),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
        ) { Text(stringResource(R.string.settings_hardcore_blocked_dismiss)) }
    }
}

/**
 * 거부 사유의 화면 문구. 확장이 `HARDCORE_VIOLATION`에 `_locales` 메시지 키를 담아두는 것과
 * 같은 자리다 — 판정([HardcoreViolation])은 리소스를 모르는 순수 코드로 남기고 문구만 여기서 붙인다.
 */
private fun hardcoreViolationLabelRes(violation: HardcoreViolation): Int = when (violation) {
    HardcoreViolation.DAILY_LIMIT -> R.string.settings_hardcore_violation_daily_limit
    HardcoreViolation.BY_DAY_LIMIT -> R.string.settings_hardcore_violation_by_day_limit
    HardcoreViolation.LIMIT_MODE -> R.string.settings_hardcore_violation_limit_mode
    HardcoreViolation.WEEKLY_LIMIT -> R.string.settings_hardcore_violation_weekly_limit
    HardcoreViolation.SESSION_LIMIT -> R.string.settings_hardcore_violation_session_limit
    HardcoreViolation.SESSION_WINDOW -> R.string.settings_hardcore_violation_session_window
    HardcoreViolation.TAPER -> R.string.settings_hardcore_violation_taper
    HardcoreViolation.EMERGENCY -> R.string.settings_hardcore_violation_emergency
    HardcoreViolation.SCHEDULE -> R.string.settings_hardcore_violation_schedule
}

/**
 * 언어 이름은 그 언어로 적는다(한국어 화면에서도 "English"). 지금 화면 언어를 못 읽는 사람이
 * 자기 언어를 찾아 돌아갈 수 있어야 해서다. 그래서 두 이름은 번역하지 않는 문자열이다.
 */
private fun languageLabelRes(language: AppLanguage): Int = when (language) {
    AppLanguage.SYSTEM -> R.string.settings_language_system
    AppLanguage.KOREAN -> R.string.language_name_korean
    AppLanguage.ENGLISH -> R.string.language_name_english
}

/**
 * One [ScheduleWindow] as its own panel inside the schedule card: label + on/off, day chips,
 * start/end time, remove.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleWindowEditor(
    window: ScheduleWindow,
    dayLabels: Array<String>,
    onChange: (ScheduleWindow) -> Unit,
    onRemove: () -> Unit,
) {
    val days = if (window.days.size >= 7) window.days else List(7) { window.days.getOrElse(it) { true } }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = window.label,
                    onValueChange = { onChange(window.copy(label = it)) },
                    label = { Text(stringResource(R.string.settings_schedule_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                // Named after the window, so TalkBack says "Night, switch, on" rather than
                // an anonymous switch.
                Switch(
                    checked = window.enabled,
                    onCheckedChange = { onChange(window.copy(enabled = it)) },
                    modifier = Modifier.semantics { contentDescription = window.label },
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                dayLabels.forEachIndexed { dayIndex, label ->
                    FilterChip(
                        selected = days[dayIndex],
                        onClick = {
                            val updatedDays = days.toMutableList().apply { this[dayIndex] = !this[dayIndex] }
                            onChange(window.copy(days = updatedDays))
                        },
                        label = { Text(label) },
                    )
                }
            }

            TwoUp(
                first = { slot ->
                    MinuteOfDayButton(
                        label = stringResource(R.string.settings_schedule_start),
                        minutes = window.startMinute,
                        onCommit = { onChange(window.copy(startMinute = it)) },
                        modifier = slot,
                    )
                },
                second = { slot ->
                    MinuteOfDayButton(
                        label = stringResource(R.string.settings_schedule_end),
                        minutes = window.endMinute,
                        onCommit = { onChange(window.copy(endMinute = it)) },
                        modifier = slot,
                    )
                },
            )

            TextButton(
                onClick = onRemove,
                modifier = Modifier.align(Alignment.End),
                contentPadding = ButtonDefaults.TextButtonWithIconContentPadding,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Icon(
                    painterResource(R.drawable.ic_delete),
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize),
                )
                Text(
                    stringResource(R.string.settings_schedule_remove),
                    modifier = Modifier.padding(start = ButtonDefaults.IconSpacing),
                )
            }
        }
    }
}

/** Wall-clock "HH:mm" for a minute-of-day value (0-1439). */
private fun formatTimeOfDay(minutes: Int): String = "%02d:%02d".format(minutes / 60, minutes % 60)

/**
 * A minute-of-day value (0-1439) shown as "22:00" on a button that opens Material's time
 * picker — one tap and a dial instead of two tiny hour/minute text fields. Commits only on
 * the dialog's confirm, as the old fields only committed on the keyboard's done key.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MinuteOfDayButton(
    label: String,
    minutes: Int,
    onCommit: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val normalized = ((minutes % 1440) + 1440) % 1440
    var picking by remember { mutableStateOf(false) }

    OutlinedButton(
        onClick = { picking = true },
        modifier = modifier.heightIn(min = Sizes.buttonHeight),
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
    ) {
        Icon(
            painterResource(R.drawable.ic_schedule),
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.IconSize),
        )
        Column(modifier = Modifier.padding(start = ButtonDefaults.IconSpacing)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(formatTimeOfDay(normalized), style = MaterialTheme.typography.titleMedium)
        }
    }

    if (picking) {
        val state = rememberTimePickerState(
            initialHour = normalized / 60,
            initialMinute = normalized % 60,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text(label) },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    picking = false
                    onCommit(state.hour * 60 + state.minute)
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/**
 * Free numeric entry alongside the preset [ChipGroup]s, matching the extension's options page
 * (`options.html`'s `<input type="number">` fields) where any positive integer can be typed
 * rather than being limited to a fixed preset list. Commits on IME "done" rather than on every
 * keystroke, same spirit as the extension only writing settings on its explicit Save action.
 */
@Composable
private fun NumberEntryField(
    label: String,
    value: Int,
    minValue: Int,
    onCommit: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    val keyboardController = LocalSoftwareKeyboardController.current

    fun commit() {
        val parsed = (text.toIntOrNull() ?: value).coerceAtLeast(minValue)
        text = parsed.toString()
        onCommit(parsed)
        keyboardController?.hide()
    }

    OutlinedTextField(
        value = text,
        onValueChange = { input ->
            val allowsMinus = minValue < 0
            val isValid = input.isEmpty() ||
                input == "-".takeIf { allowsMinus } ||
                (input.length <= 6 && input.all(Char::isDigit)) ||
                (allowsMinus && input.startsWith("-") && input.length <= 7 && input.drop(1).all(Char::isDigit))
            if (isValid) text = input
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = modifier,
    )
}

@S24Previews
@Composable
private fun SettingsScreenPreview() {
    PreviewShell(title = stringResource(R.string.nav_settings)) { modifier ->
        SettingsScreen(
            settings = Settings(hardcoreMode = true),
            hardcoreCooldownRemaining = 0L,
            accountEmail = "me@example.com",
            accountLoading = false,
            onSignInClick = {},
            onSignOut = {},
            deleteAccountInFlight = false,
            onDeleteAccount = {},
            onDailyLimitChange = {},
            onByDayChange = { _, _ -> },
            onWeeklyLimitChange = {},
            onSessionWindowChange = {},
            onStartTaper = { _, _ -> },
            onCancelTaper = {},
            taperSchedule = null,
            onSessionLimitChange = {},
            onFrequencyChange = {},
            onEmergencyAllowanceChange = {},
            onEmergencyResetChange = {},
            onAlarmIntervalChange = {},
            onAlarmMilestonesChange = {},
            onWatchMusicChange = {},
            onExtraAppsChange = {},
            onHardcoreEnable = {},
            onHardcoreDisableRequest = {},
            onHardcoreDisableCancel = {},
            scheduleWindows = listOf(
                ScheduleWindow(
                    id = "1",
                    label = "밤 시간",
                    days = List(7) { true },
                    startMinute = 22 * 60,
                    endMinute = 7 * 60,
                ),
            ),
            onScheduleWindowsChange = {},
            hardcoreViolations = listOf(HardcoreViolation.DAILY_LIMIT),
            onDismissHardcoreViolations = {},
            lastSyncSuccessAtMillis = null,
            diagnosticEvents = emptyList(),
            onClearDiagnostics = {},
            onCopyDiagnostics = {},
            language = AppLanguage.SYSTEM,
            onLanguageChange = {},
            modifier = modifier,
        )
    }
}
