package com.tubelimiter.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.tubelimiter.app.auth.AccountState
import com.tubelimiter.app.auth.AuthError
import com.tubelimiter.app.auth.AuthMode
import com.tubelimiter.app.auth.AuthRepository
import com.tubelimiter.app.auth.AuthResult
import com.tubelimiter.app.auth.text
import com.tubelimiter.app.data.AppSettings
import com.tubelimiter.app.data.AppState
import com.tubelimiter.app.data.RuntimeState
import com.tubelimiter.app.data.Settings
import com.tubelimiter.app.diagnostics.buildDiagnosticsReport
import com.tubelimiter.app.diagnostics.monitorWarning
import com.tubelimiter.app.diagnostics.shouldClearDiagnosticsAfterSignOut
import com.tubelimiter.app.diagnostics.staleSyncWarning
import com.tubelimiter.app.limit.BlockInputs
import com.tubelimiter.app.limit.HardcoreViolation
import com.tubelimiter.app.limit.blockReason
import com.tubelimiter.app.limit.computeLimitMillis
import com.tubelimiter.app.limit.effectiveEmergencyRemaining
import com.tubelimiter.app.limit.endMillis
import com.tubelimiter.app.limit.hardcoreCooldownRemainingMillis
import com.tubelimiter.app.limit.isScheduleActive
import com.tubelimiter.app.limit.limitProgress
import com.tubelimiter.app.limit.limitReached
import com.tubelimiter.app.limit.minutesToMillis
import com.tubelimiter.app.limit.scheduledMinutes
import com.tubelimiter.app.limit.startTaper
import com.tubelimiter.app.limit.switchedTo
import com.tubelimiter.app.locale.AppLocales
import com.tubelimiter.app.permission.AppPermission
import com.tubelimiter.app.permission.PermissionChecker
import com.tubelimiter.app.permission.allGranted
import com.tubelimiter.app.permission.requiredPermissions
import com.tubelimiter.app.service.UsageMonitorService
import com.tubelimiter.app.sync.DEVICE_KIND_EXTENSION
import com.tubelimiter.app.sync.DeviceStatus
import com.tubelimiter.app.sync.DeviceWarning
import com.tubelimiter.app.sync.FEATURE_LEVEL
import com.tubelimiter.app.sync.RemoteDailyUsageRow
import com.tubelimiter.app.sync.SettingsSaveResult
import com.tubelimiter.app.sync.SyncRepository
import com.tubelimiter.app.sync.combinedUsedMillis
import com.tubelimiter.app.sync.deviceWarnings
import com.tubelimiter.app.sync.mergeHistories
import com.tubelimiter.app.sync.usageSyncStatus
import com.tubelimiter.app.ui.AuthScreen
import com.tubelimiter.app.ui.DashboardScreen
import com.tubelimiter.app.ui.HistorySource
import com.tubelimiter.app.ui.HomeScreen
import com.tubelimiter.app.ui.OnboardingScreen
import com.tubelimiter.app.ui.SessionDisplay
import com.tubelimiter.app.ui.SettingsScreen
import com.tubelimiter.app.ui.components.CollapsingTopBar
import com.tubelimiter.app.ui.theme.Spacing
import com.tubelimiter.app.ui.theme.TubeLimiterTheme
import com.tubelimiter.app.usage.UsageStatsReader
import com.tubelimiter.app.usage.effectiveDate
import com.tubelimiter.app.usage.startOfEffectiveDayMillis
import com.tubelimiter.app.usage.watchedPackages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocales.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TubeLimiterTheme {
                AppRoot()
            }
        }
    }
}

/**
 * 대시보드가 서버에서 읽어올 기간. 히트맵 28일 + 막대그래프 최대 30일을 다 채우면 충분하고, 더
 * 길게 읽어봐야 그릴 곳이 없이 응답만 커진다 (확장 대시보드의 `HISTORY_LOOKBACK_DAYS`와 같은 값).
 */
private const val DASHBOARD_HISTORY_LOOKBACK_DAYS = 30

/**
 * [titleRes] is the large collapsing title over each tab. Home carries the app's name rather
 * than "Home", the way One UI's first screen names the app.
 */
private enum class Tab(@StringRes val labelRes: Int, @StringRes val titleRes: Int, @DrawableRes val iconRes: Int) {
    HOME(R.string.nav_home, R.string.app_name, R.drawable.ic_nav_home),
    DASHBOARD(R.string.nav_dashboard, R.string.nav_dashboard, R.drawable.ic_nav_stats),
    SETTINGS(R.string.nav_settings, R.string.nav_settings, R.drawable.ic_nav_settings),
}

/** Cross-fade between tabs: quick enough not to feel like a wait. */
private const val TAB_FADE_MILLIS = 180

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot() {
    val context = LocalContext.current
    val settingsStore = remember { AppSettings(context) }
    val stateStore = remember { AppState(context) }
    val checker = remember { PermissionChecker(context) }
    val reader = remember { UsageStatsReader(context) }
    val authRepository = remember { AuthRepository(context) }
    val sync = remember { SyncRepository(authRepository, settingsStore, stateStore) }

    val scope = rememberCoroutineScope()
    val required = remember { requiredPermissions(Build.VERSION.SDK_INT) }

    var granted by remember { mutableStateOf(checker.snapshot()) }
    var usedMillis by remember { mutableStateOf(0L) }
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    // 언어를 바꾸면 액티비티가 새로 만들어진다. 그때 홈으로 튕기지 않고 설정 탭에 그대로 있게 저장해 둔다.
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var language by remember { mutableStateOf(AppLocales.current(context)) }

    // 권한이 빠졌을 때 홈 경고에서 온보딩으로 돌아가기 위한 스위치. 권한이 실제로 빠져 있으면
    // 아래 `ready`가 이미 false라 온보딩이 뜨지만, 서비스만 알아챈 상태(액티비티 스냅샷이 아직
    // 낡은 경우)에서도 같은 화면으로 보내려면 별도의 문이 필요하다.
    var showPermissions by remember { mutableStateOf(false) }

    // 대시보드가 그릴 서버 기록. null은 "아직 못 얻었다"(로그아웃·오프라인·조회 실패)라는 뜻이고,
    // 그때는 로컬 기록만으로 그린다 — 대시보드가 통째로 비는 것보다 낫다.
    var serverHistory by remember { mutableStateOf<List<RemoteDailyUsageRow>?>(null) }

    // 하드코어 잠금이 마지막 저장을 막았을 때의 사유. 비어 있으면 설정 화면에 아무것도 안 뜬다.
    var hardcoreRejection by remember { mutableStateOf<List<HardcoreViolation>>(emptyList()) }

    var showAuth by remember { mutableStateOf(false) }
    var authBusy by remember { mutableStateOf(false) }
    var deleteAccountBusy by remember { mutableStateOf(false) }
    var usageSyncBusy by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<AuthError?>(null) }
    // String resource for the notice under the auth fields, resolved by the screen itself.
    var authNoticeRes by remember { mutableStateOf<Int?>(null) }

    val settings by settingsStore.settings.collectAsStateWithLifecycle(Settings())
    val state by stateStore.state.collectAsStateWithLifecycle(RuntimeState())
    val account by authRepository.account.collectAsStateWithLifecycle(AccountState())

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted = checker.snapshot() }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        granted = checker.snapshot()
    }

    val ready = allGranted(required, granted)

    // 설정 편집은 전부 이 한 곳을 지난다 — 하드코어 판정·로컬 반영·서버 반영(실패 시 대기분)의
    // 순서가 [SyncRepository.saveSettings] 안에 있고, 화면은 거부됐을 때 사유만 받아 보여준다.
    // 화면에서 입력을 비활성화하지 않는 이유는 잠금의 정의가 "약화시키는 저장을 거부한다"이지
    // "입력을 막는다"가 아니기 때문이다(documents/BACKEND.md "하드코어 잠금 범위") — 하드코어
    // 중에도 한도를 줄이거나 예약 차단을 늘리는 편집은 그대로 된다.
    //
    // 한도를 올리는 편집은 이유를 받아야 저장된다(10분 뒤 적용 — limit/LimitRaise.kt). 관문이
    // NeedsRaiseReason을 돌려주면 그 편집을 쥐고 있다가 이유 대화상자에서 다시 보낸다.
    var pendingRaise by remember { mutableStateOf<((Settings) -> Settings)?>(null) }
    fun editSettings(raiseReason: String? = null, keepRaise: Boolean = false, transform: (Settings) -> Settings) {
        scope.launch {
            when (val result = sync.saveSettings(transform, raiseReason, keepRaise)) {
                is SettingsSaveResult.Rejected -> hardcoreRejection = result.violations
                SettingsSaveResult.Applied -> hardcoreRejection = emptyList()
                SettingsSaveResult.NeedsRaiseReason -> pendingRaise = transform
                is SettingsSaveResult.RaiseQueued -> {
                    hardcoreRejection = emptyList()
                    Toast.makeText(context, R.string.raise_queued_toast, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // Signing in adopts whatever the account already has, including the extension's settings.
    LaunchedEffect(account.userId) {
        if (account.userId != null) {
            sync.pullSettings()
            sync.pullStreak()
        }
    }

    // 통계 탭을 열 때마다 서버 기록을 한 번 읽는다. 매 틱이 아니라 탭 진입에 묶은 건, 이 조회가
    // 화면에 그릴 때만 필요하고 차단 판정에는 쓰이지 않기 때문이다(차단은 오늘치 RPC 합계를 쓴다).
    // 로그아웃하면 즉시 비워서 이전 계정 기록이 화면에 남지 않게 한다.
    LaunchedEffect(account.userId, tab) {
        serverHistory = if (tab == Tab.DASHBOARD && account.userId != null) {
            val since = effectiveDate(System.currentTimeMillis())
                .minusDays((DASHBOARD_HISTORY_LOOKBACK_DAYS - 1).toLong())
            sync.fetchDailyUsageSince(since.toString())
        } else {
            null
        }
    }

    LaunchedEffect(ready, settings.monitoringEnabled) {
        if (ready && settings.monitoringEnabled) {
            UsageMonitorService.start(context)
        } else {
            UsageMonitorService.stop(context)
        }
    }

    // While the screen is up, refresh often enough to watch the numbers move. Only while the app
    // is visible: a bare LaunchedEffect keeps going after the user switches to YouTube, re-reading
    // a whole day of usage events every second for a screen nobody is looking at.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(ready, settings.watchYouTubeMusic, lifecycleOwner) {
        if (!ready) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = System.currentTimeMillis()
                nowMillis = now
                usedMillis = withContext(Dispatchers.IO) {
                    reader.snapshot(
                        // 서비스와 **같은 목록**을 봐야 화면 숫자와 차단 판정이 갈라지지 않는다.
                        packages = watchedPackages(settings.watchYouTubeMusic, settings.extraWatchedPackages),
                        windowStart = startOfEffectiveDayMillis(now),
                        windowEnd = now,
                    ).usedMillis
                }
                delay(1_000)
            }
        }
    }

    if (!ready || showPermissions) {
        OnboardingScreen(
            required = required,
            granted = granted,
            // 처음 설치했을 때는 되돌아갈 화면이 없다. 권한이 다 채워진 상태로 여기 온
            // 경우(홈 경고에서 눌러 들어온 경우)에만 나가는 문을 준다.
            onDone = if (ready) {
                { showPermissions = false }
            } else {
                null
            },
            onRequest = { permission ->
                if (permission == AppPermission.NOTIFICATIONS) {
                    notificationLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    val intent = checker.settingsIntentFor(permission)
                    try {
                        if (intent != null) context.startActivity(intent)
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.permission_settings_unavailable),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            },
        )
        return
    }

    if (showAuth) {
        AuthScreen(
            busy = authBusy,
            error = authError,
            noticeRes = authNoticeRes,
            onClearMessages = {
                authError = null
                authNoticeRes = null
            },
            onCancel = {
                showAuth = false
                authError = null
                authNoticeRes = null
            },
            onSubmit = { mode, email, password ->
                scope.launch {
                    authBusy = true
                    authError = null
                    authNoticeRes = null
                    val result = when (mode) {
                        AuthMode.SIGN_IN -> authRepository.signIn(email, password)
                        AuthMode.SIGN_UP -> authRepository.signUp(email, password)
                    }
                    authBusy = false
                    when (result) {
                        AuthResult.Success -> showAuth = false
                        AuthResult.ConfirmationRequired ->
                            authNoticeRes = R.string.auth_notice_confirmation_sent

                        is AuthResult.Failed -> authError = result.error
                    }
                }
            },
        )
        return
    }

    val today = effectiveDate(nowMillis)
    val todayKey = today.toString()
    val limitMillis = computeLimitMillis(settings.limit, today, state.usageByDate())

    // Same combined figure the background service blocks on (documents/BACKEND.md) — this device's
    // own reading plus whatever other devices on the account have reported for today.
    val effectiveUsedMillis = if (state.dailyUsageSyncDate == todayKey) {
        combinedUsedMillis(usedMillis, state.dailyUsageSyncedMillis, state.dailyUsageCombinedMillis)
    } else {
        usedMillis
    }

    val scheduleWindow = isScheduleActive(nowMillis, settings.scheduleWindows)

    // 로그인 상태에서 마지막 동기화 성공이 하루를 넘겼는지. nowMillis가 1초마다 갱신되므로
    // 임계값을 넘는 순간 별도 트리거 없이 홈 화면에 한 줄이 뜬다.
    val syncWarning = staleSyncWarning(
        signedIn = account.signedIn,
        lastSuccessAtMillis = state.lastSyncSuccessAtMillis,
        hasRecordedFailure = state.diagnosticEvents.isNotEmpty(),
        nowMillis = nowMillis,
    )

    // 감시가 실제로 돌고 있나. 권한 회수는 서비스가 먼저 알아채고 상태에 적어두므로 그 값을
    // 읽는다(RuntimeState.monitorMissingPermissions 주석 참고).
    val monitorWarning = monitorWarning(
        monitoringEnabled = settings.monitoringEnabled,
        missingPermissions = state.monitorMissingPermissions,
        lastHeartbeatAtMillis = state.monitorHeartbeatAtMillis,
        nowMillis = nowMillis,
    )

    val blockReason = BlockInputs(
        usedMillis = effectiveUsedMillis,
        limitMillis = limitMillis,
        emergencyActive = state.emergencyActiveAt(nowMillis),
        focusModeActive = state.focusActiveAt(nowMillis),
        scheduleBlockActive = scheduleWindow != null,
        manuallyBlocked = state.manuallyBlocked,
        sessionLimitReached = state.sessionWindow.limitReached(
            nowMillis,
            settings.sessionWindowMinutes,
            settings.sessionLimitMinutes,
        ),
    ).blockReason()
    val progress = limitProgress(settings.limit, today, effectiveUsedMillis, state.usageByDate())

    // 한도 카드 아래 덧붙이는 줄: 오늘만 올린 한도.
    val limitNotes = buildList {
        if (settings.limitBoostDate == todayKey) add(context.getString(R.string.home_limit_boosted))
    }
    // 연속 시청 막대. 켜져 있을 때만, 창이 닫혀 있으면 0으로.
    val session = if (settings.sessionLimitMinutes > 0) {
        val window = state.sessionWindow?.takeIf { nowMillis < it.endMillis(settings.sessionWindowMinutes) }
        SessionDisplay(
            usedMillis = window?.usedMillis ?: 0L,
            limitMillis = minutesToMillis(settings.sessionLimitMinutes),
            windowMillis = minutesToMillis(settings.sessionWindowMinutes),
            endsAtMillis = window?.endMillis(settings.sessionWindowMinutes),
        )
    } else {
        null
    }

    // One title bar shared by the three tabs. A tab switch re-expands it, so a new tab never
    // opens under a bar collapsed by the previous tab's scrolling.
    val topBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topBarState)
    LaunchedEffect(tab) {
        topBarState.heightOffset = 0f
        topBarState.contentOffset = 0f
    }

    pendingRaise?.let { transform ->
        RaiseReasonDialog(
            onConfirm = { reason, keep ->
                pendingRaise = null
                editSettings(reason, keep, transform)
            },
            onDismiss = { pendingRaise = null },
        )
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { CollapsingTopBar(stringResource(tab.titleRes), scrollBehavior) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Tab.entries.forEach { entry ->
                    NavigationBarItem(
                        selected = tab == entry,
                        onClick = { tab = entry },
                        // The label under the icon already names the tab for TalkBack.
                        icon = { Icon(painterResource(entry.iconRes), contentDescription = null) },
                        label = { Text(stringResource(entry.labelRes)) },
                    )
                }
            }
        },
    ) { padding ->
        // Insets the bars already pad for are marked consumed, so a screen's own imePadding()
        // only adds what the keyboard covers beyond the navigation bar.
        val contentModifier = Modifier
            .padding(padding)
            .consumeWindowInsets(padding)
        Crossfade(targetState = tab, animationSpec = tween(TAB_FADE_MILLIS), label = "tab") { shownTab ->
            when (shownTab) {
                Tab.HOME -> HomeScreen(
                    usedMillis = progress.usedMillis,
                    weekly = progress.weekly,
                    usageSync = if (account.signedIn) {
                        usageSyncStatus(
                            todayKey,
                            usedMillis,
                            state.dailyUsageSyncDate,
                            state.dailyUsageSyncedMillis,
                            state.dailyUsageCombinedMillis,
                            state.lastUsageSyncSuccessAtMillis,
                        )
                    } else {
                        null
                    },
                    syncBusy = usageSyncBusy,
                    onSyncUsage = {
                        if (!usageSyncBusy) {
                            usageSyncBusy = true
                            scope.launch {
                                try {
                                    val now = System.currentTimeMillis()
                                    val local = withContext(Dispatchers.IO) {
                                        reader.snapshot(
                                            packages = watchedPackages(settings.watchYouTubeMusic, settings.extraWatchedPackages),
                                            windowStart = startOfEffectiveDayMillis(now),
                                            windowEnd = now,
                                        ).usedMillis
                                    }
                                    val total = sync.syncCurrentUsage(effectiveDate(now).toString(), local)
                                    Toast.makeText(
                                        context,
                                        if (total != null) R.string.usage_sync_success else R.string.usage_sync_failed,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                } finally {
                                    usageSyncBusy = false
                                }
                            }
                        }
                    },
                    limitMillis = progress.limitMillis,
                    limitNotes = limitNotes,
                    session = session,
                    raiseReadyAtMillis = settings.limitRaiseRequest?.readyAtMillis,
                    deviceWarnings = deviceWarnings(state.otherDevices, FEATURE_LEVEL, nowMillis).map { warning ->
                        deviceWarningText(context, warning)
                    },
                    onCancelRaise = { editSettings { it.copy(limitRaiseRequest = null) } },
                    blockReason = blockReason,
                    focusEndMillis = state.focusEndMillis,
                    focusDelayEndMillis = state.focusDelayEndMillis,
                    focusDelayDurationMinutes = state.focusDelayDurationMinutes,
                    focusStopRequestedAtMillis = state.focusStopRequestedAtMillis,
                    manuallyBlocked = state.manuallyBlocked,
                    // 홈 화면의 "긴급 시청 남음"도 계정 합계 기준 — 다른 기기가 쓴 몫이 빠진다.
                    emergencyRemaining = effectiveEmergencyRemaining(
                        state.emergencyRemaining,
                        settings.emergencyAllowance,
                        state.cachedOtherDeviceEmergencyUses(),
                    ),
                    monitoringEnabled = settings.monitoringEnabled,
                    hardcoreMode = settings.hardcoreMode,
                    streak = state.streak,
                    scheduleWindow = scheduleWindow,
                    syncWarning = syncWarning,
                    monitorWarning = monitorWarning,
                    onFixPermissions = {
                        granted = checker.snapshot()
                        showPermissions = true
                    },
                    nowMillis = nowMillis,
                    onStartFocus = { delayMinutes, durationMinutes ->
                        scope.launch {
                            if (delayMinutes > 0) {
                                stateStore.scheduleFocus(
                                    delayEndMillis = System.currentTimeMillis() + minutesToMillis(delayMinutes),
                                    durationMinutes = durationMinutes,
                                )
                            } else {
                                stateStore.startFocus(System.currentTimeMillis() + minutesToMillis(durationMinutes))
                            }
                        }
                    },
                    // A session already active is asked to stop (10-minute cooldown, see
                    // FOCUS_STOP_COOLDOWN_MILLIS); a not-yet-started scheduled session is canceled
                    // outright, since it never started blocking. Re-read state fresh rather than
                    // trusting the composable's snapshot, in case it's a tick stale.
                    onStopFocus = {
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val current = stateStore.state.first()
                            if (current.focusActiveAt(now)) {
                                stateStore.requestFocusStop(now)
                            } else {
                                stateStore.clearFocus()
                            }
                        }
                    },
                    onCancelFocusStop = { scope.launch { stateStore.cancelFocusStop() } },
                    onManualBlockChange = { scope.launch { stateStore.setManuallyBlocked(it) } },
                    onMonitoringChange = { scope.launch { settingsStore.setMonitoringEnabled(it) } },
                    modifier = contentModifier,
                )

                Tab.DASHBOARD -> {
                    // 로컬 기록과 서버 기록을 날짜별 max로 합친다(합산 금지 — 서버 합계에 이 기기
                    // 몫이 이미 들어 있다). 규칙은 확장 `lib/historyMerge.js`와 같아야 한다.
                    val merged = mergeHistories(
                        localUsage = state.usageHistory,
                        localEmergencyMillis = state.emergencyMillisHistory,
                        localEmergencyUses = state.emergencyUsesByDate(),
                        serverRows = serverHistory.orEmpty(),
                    )
                    DashboardScreen(
                        today = today,
                        usageHistory = merged.usage,
                        usageHistoryHourly = state.usageHistoryHourly,
                        emergencyHistory = merged.emergency,
                        limitHistory = state.limitHistory,
                        limitConfig = settings.limit,
                        historySource = when {
                            serverHistory != null -> HistorySource.MERGED
                            account.signedIn -> HistorySource.LOCAL_ONLY
                            else -> HistorySource.SIGNED_OUT
                        },
                        streak = state.streak,
                        achievements = state.achievements,
                        hardcoreMode = settings.hardcoreMode,
                        chartRangeDays = settings.chartRangeDays,
                        // Local-only display preference: written directly rather than through
                        // editSettings, since it isn't part of the account-synced settings row.
                        onChartRangeChange = { scope.launch { settingsStore.setChartRangeDays(it) } },
                        modifier = contentModifier,
                    )
                }

                Tab.SETTINGS -> SettingsScreen(
                    settings = settings,
                    hardcoreCooldownRemaining = hardcoreCooldownRemainingMillis(
                        settings.hardcoreDisableRequestedAt,
                        nowMillis,
                    ),
                    accountEmail = account.email,
                    accountLoading = account.loading,
                    onSignInClick = { showAuth = true },
                    onSignOut = {
                        scope.launch {
                            val result = authRepository.signOut()
                            if (result is AuthResult.Failed) {
                                Toast.makeText(context, result.error.text(context), Toast.LENGTH_SHORT).show()
                            }
                            // 세션이 실제로 사라졌으면 진단 기록도 같이 지운다. 남겨두면 이전 계정의
                            // "마지막 성공" 시각이 다음 계정의 24시간 경고 판정에 그대로 끼어들어
                            // 정당한 경고가 죽는다(확장 options.js의 로그아웃과 같은 규칙,
                            // documents/BACKEND.md "로그아웃/계정 삭제 시 양쪽 다 지운다").
                            // 판정 근거는 shouldClearDiagnosticsAfterSignOut의 주석 참고 — 실패해도
                            // 세션이 사라지는 경우가 있어 결과 코드가 아니라 세션 유무로 가른다.
                            // 긴급 시청 버킷 캐시는 일부러 남긴다(로그아웃이 우회로가 되면 안 된다).
                            if (shouldClearDiagnosticsAfterSignOut(authRepository.currentUserIdOrNull() != null)) {
                                stateStore.clearDiagnostics()
                            }
                        }
                    },
                    deleteAccountInFlight = deleteAccountBusy,
                    // Unlike a sign-out, which leaves this device's data in place for the next
                    // sign-in, deletion has to take the local copy with it: the account it was
                    // synced from no longer exists. Local wipe only on success, and written
                    // straight to the stores rather than through editSettings, which would try
                    // to push the reset back up to the row that was just deleted.
                    onDeleteAccount = {
                        if (!deleteAccountBusy) {
                            scope.launch {
                                deleteAccountBusy = true
                                val result = authRepository.deleteAccount()
                                if (result is AuthResult.Success) {
                                    stateStore.clearAccountData()
                                    settingsStore.resetToDefaults()
                                }
                                deleteAccountBusy = false
                                val notice = when (result) {
                                    is AuthResult.Failed -> result.error.text(context)
                                    else -> context.getString(R.string.settings_account_deleted)
                                }
                                Toast.makeText(context, notice, Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    // 변경은 전부 "지금 저장돼 있는 값 -> 저장하려는 값" 변환으로 넘긴다. 화면
                    // 스냅샷이 아니라 관문이 읽은 최신 값을 기준으로 판정·저장해야 낡은 값으로
                    // 덮어쓰는 일이 없다.
                    onDailyLimitChange = { minutes ->
                        editSettings { it.copy(limit = it.limit.copy(dailyLimitMinutes = minutes)) }
                    },
                    onByDayChange = { index, minutes ->
                        editSettings { current ->
                            val updated = current.limit.byDayMinutes.toMutableList()
                            if (index in updated.indices) updated[index] = minutes
                            current.copy(limit = current.limit.copy(byDayMinutes = updated))
                        }
                    },
                    onSessionWindowChange = { minutes -> editSettings { it.copy(sessionWindowMinutes = minutes) } },
                    onStartTaper = { target, weeks ->
                        editSettings { current ->
                            startTaper(current.limit, target, weeks, today)?.let { current.copy(taperGoal = it) } ?: current
                        }
                    },
                    onCancelTaper = { editSettings { it.copy(taperGoal = null) } },
                    taperSchedule = settings.taperGoal?.let {
                        it.scheduledMinutes(today) to it.scheduledMinutes(today.plusWeeks(1))
                    },
                    onSessionLimitChange = { minutes -> editSettings { it.copy(sessionLimitMinutes = minutes) } },
                    onWeeklyLimitChange = { minutes ->
                        editSettings { it.copy(limit = it.limit.copy(weeklyLimitMinutes = minutes)) }
                    },
                    onFrequencyChange = { frequency ->
                        editSettings { it.copy(limit = it.limit.switchedTo(frequency)) }
                    },
                    onEmergencyAllowanceChange = { count -> editSettings { it.copy(emergencyAllowance = count) } },
                    onEmergencyResetChange = { frequency ->
                        editSettings { it.copy(emergencyResetFrequency = frequency) }
                    },
                    onAlarmIntervalChange = { minutes -> editSettings { it.copy(alarmIntervalMinutes = minutes) } },
                    onAlarmMilestonesChange = { enabled -> editSettings { it.copy(alarmMilestonesEnabled = enabled) } },
                    // 감시 대상 목록은 이 기기만의 값이라 서버로 밀지 않는다(Settings.watchYouTubeMusic 주석).
                    onWatchMusicChange = { scope.launch { settingsStore.setWatchYouTubeMusic(it) } },
                    // 하드코어 중에는 넣기만 된다 — 빼는 건 그 앱의 시간을 한도에서 풀어 주는 약화다.
                    onExtraAppsChange = { picked ->
                        val next = if (settings.hardcoreMode) picked + settings.extraWatchedPackages else picked
                        if (next != picked) Toast.makeText(context, R.string.settings_watch_apps_locked, Toast.LENGTH_LONG).show()
                        scope.launch { settingsStore.setExtraWatchedPackages(next) }
                    },
                    // 하드코어 켜기와 해제 **요청**은 관문이 막지 않는다 — 해제는 1시간 쿨다운이라는
                    // 별개 관문이 담당하고, 여기서 또 막으면 요청 자체를 저장할 수 없다.
                    onHardcoreEnable = {
                        editSettings { it.copy(hardcoreMode = true, hardcoreDisableRequestedAt = null) }
                    },
                    onHardcoreDisableRequest = {
                        val requestedAt = System.currentTimeMillis()
                        editSettings { it.copy(hardcoreDisableRequestedAt = requestedAt) }
                    },
                    onHardcoreDisableCancel = { editSettings { it.copy(hardcoreDisableRequestedAt = null) } },
                    scheduleWindows = settings.scheduleWindows,
                    onScheduleWindowsChange = { windows -> editSettings { it.copy(scheduleWindows = windows) } },
                    // 방금 이 화면에서 막힌 것과, 오프라인 대기분이 서버 기준 재검증에서 막혀 버려진
                    // 것을 한 카드에 같이 띄운다. 후자는 사용자가 그 자리에 없을 때(백그라운드 동기화)
                    // 일어나므로 저장해뒀다가 보여주지 않으면 "저장한 값이 조용히 사라진" 것이 된다
                    // (QA_REVIEW §10.4).
                    hardcoreViolations = hardcoreRejection + state.pendingSettingsRejected.mapNotNull {
                        runCatching { HardcoreViolation.valueOf(it) }.getOrNull()
                    },
                    onDismissHardcoreViolations = {
                        hardcoreRejection = emptyList()
                        scope.launch { stateStore.savePendingSettingsRejected(emptySet()) }
                    },
                    lastSyncSuccessAtMillis = state.lastSyncSuccessAtMillis,
                    diagnosticEvents = state.diagnosticEvents,
                    onClearDiagnostics = { scope.launch { stateStore.clearDiagnostics() } },
                    // 클립보드에 나가는 건 시각·종류·코드뿐이다 — buildDiagnosticsReport가 그것만
                    // 조립하고, 코드 자체도 저장 시점에 이미 걸러진 값이다
                    // (diagnostics/SyncDiagnostics.kt의 "민감정보 금지" 주석 참고).
                    onCopyDiagnostics = {
                        val report = buildDiagnosticsReport(state.lastSyncSuccessAtMillis, state.diagnosticEvents)
                        val clipLabel = context.getString(R.string.settings_diagnostics_clip_label)
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText(clipLabel, report))
                        Toast.makeText(
                            context,
                            context.getString(R.string.settings_diagnostics_copied),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    language = language,
                    onLanguageChange = { selected ->
                        val activity = context as? Activity
                        if (activity != null && AppLocales.set(activity, selected)) {
                            language = selected
                            // API 33 미만에서는 떠 있는 감시 서비스가 붙을 때 입은 언어로 알림·차단 화면을
                            // 계속 그린다. 내렸다 올려야 새 언어로 다시 붙는다(33+는 시스템이 알아서 넘겨준다).
                            if (!AppLocales.systemHandlesLanguage && ready && settings.monitoringEnabled) {
                                UsageMonitorService.stop(context)
                                UsageMonitorService.start(context)
                            }
                        }
                    },
                    modifier = contentModifier,
                )
            }
        }
    }
}

/**
 * 한도를 올리기 전에 이유를 한 줄 받는다. 비워 두면 올릴 수 없다. 오늘만 쓸지, 기본값으로 계속 쓸지도
 * 여기서 고른다 — 기본 한도를 올릴 방법이 없으면 사용자가 정한 값이 매일 새벽 되돌아간다.
 */
@Composable
internal fun RaiseReasonDialog(onConfirm: (reason: String, keep: Boolean) -> Unit, onDismiss: () -> Unit) {
    var reason by remember { mutableStateOf("") }
    var keep by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.raise_reason_title)) },
        text = { RaiseReasonFields(reason, { reason = it.take(120) }, keep, { keep = it }) },
        confirmButton = {
            TextButton(onClick = { onConfirm(reason, keep) }, enabled = reason.isNotBlank()) {
                Text(stringResource(R.string.raise_reason_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.raise_reason_cancel)) }
        },
    )
}

/** [RaiseReasonDialog]의 본문. 대화상자 창 없이 그릴 수 있게 떼어 둔다(ui/ScreenshotTest). */
@Composable
internal fun RaiseReasonFields(reason: String, onReasonChange: (String) -> Unit, keep: Boolean, onKeepChange: (Boolean) -> Unit) {
    Column {
        Text(stringResource(R.string.raise_reason_hint))
        OutlinedTextField(
            value = reason,
            onValueChange = onReasonChange,
            label = { Text(stringResource(R.string.raise_reason_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Spacing.sm)
                .toggleable(value = keep, role = Role.Checkbox, onValueChange = onKeepChange),
        ) {
            Checkbox(checked = keep, onCheckedChange = null)
            Column(modifier = Modifier.padding(start = Spacing.sm)) {
                Text(stringResource(R.string.raise_reason_keep), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(if (keep) R.string.raise_reason_keep_on else R.string.raise_reason_keep_off),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun deviceName(context: Context, device: DeviceStatus): String =
    if (device.kind == DEVICE_KIND_EXTENSION) {
        context.getString(R.string.device_kind_extension, device.label)
    } else {
        context.getString(R.string.device_kind_android, device.label)
    }

private fun deviceWarningText(context: Context, warning: DeviceWarning): String = when (warning) {
    DeviceWarning.ThisDeviceOutdated -> context.getString(R.string.device_warning_this_outdated)
    is DeviceWarning.Outdated -> context.getString(R.string.device_warning_outdated, deviceName(context, warning.device))
    is DeviceWarning.Silent ->
        context.getString(R.string.device_warning_silent, deviceName(context, warning.device), warning.hours)
    is DeviceWarning.NotMonitoring ->
        context.getString(R.string.device_warning_not_monitoring, deviceName(context, warning.device))
}
