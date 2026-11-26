package com.tubelimiter.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.tubelimiter.app.MainActivity
import com.tubelimiter.app.R
import com.tubelimiter.app.auth.AuthRepository
import com.tubelimiter.app.block.BlockContent
import com.tubelimiter.app.block.BlockOverlay
import com.tubelimiter.app.data.AppSettings
import com.tubelimiter.app.data.AppState
import com.tubelimiter.app.data.HISTORY_RETENTION_DAYS
import com.tubelimiter.app.data.RuntimeState
import com.tubelimiter.app.data.Settings
import com.tubelimiter.app.diagnostics.DiagnosticKind
import com.tubelimiter.app.diagnostics.monitorGapCode
import com.tubelimiter.app.diagnostics.monitorGapMillis
import com.tubelimiter.app.diagnostics.permissionLossCode
import com.tubelimiter.app.diagnostics.summarizeFailure
import com.tubelimiter.app.gamification.applyDayRollover
import com.tubelimiter.app.limit.AlarmMessage
import com.tubelimiter.app.limit.BlockInputs
import com.tubelimiter.app.limit.EMERGENCY_DURATION_MILLIS
import com.tubelimiter.app.limit.EmergencyResetAction
import com.tubelimiter.app.limit.LimitFrequency
import com.tubelimiter.app.limit.LimitHistoryEntry
import com.tubelimiter.app.limit.LimitProgress
import com.tubelimiter.app.limit.ScheduleWindow
import com.tubelimiter.app.limit.WeeklyReport
import com.tubelimiter.app.limit.advanceSessionWindow
import com.tubelimiter.app.limit.blockReason
import com.tubelimiter.app.limit.buildWeeklyReport
import com.tubelimiter.app.limit.computeLimitMillis
import com.tubelimiter.app.limit.effectiveEmergencyRemaining
import com.tubelimiter.app.limit.emergencyBucketDateKeys
import com.tubelimiter.app.limit.emergencyGrantCooldownRemainingMillis
import com.tubelimiter.app.limit.emergencyOverlapMillis
import com.tubelimiter.app.limit.emergencyResetKey
import com.tubelimiter.app.limit.endMillis
import com.tubelimiter.app.limit.evaluateAlarms
import com.tubelimiter.app.limit.isScheduleActive
import com.tubelimiter.app.limit.isUnlimited
import com.tubelimiter.app.limit.limitProgress
import com.tubelimiter.app.limit.limitReached
import com.tubelimiter.app.limit.minutesToMillis
import com.tubelimiter.app.limit.minutesUntilNextScheduleStart
import com.tubelimiter.app.limit.planEmergencyReset
import com.tubelimiter.app.limit.planRolloverLimits
import com.tubelimiter.app.limit.resolveFocusStopTime
import com.tubelimiter.app.limit.settleSettings
import com.tubelimiter.app.limit.shouldDisableHardcore
import com.tubelimiter.app.locale.AppLocales
import com.tubelimiter.app.permission.AppPermission
import com.tubelimiter.app.permission.PermissionChecker
import com.tubelimiter.app.permission.requiredPermissions
import com.tubelimiter.app.sync.DEVICE_REPORT_INTERVAL_MILLIS
import com.tubelimiter.app.sync.SyncRepository
import com.tubelimiter.app.sync.combinedUsedMillis
import com.tubelimiter.app.sync.mergeMillisByDate
import com.tubelimiter.app.sync.otherDeviceEmergencyUses
import com.tubelimiter.app.usage.UsageStatsReader
import com.tubelimiter.app.usage.UsageTransition
import com.tubelimiter.app.usage.allLeftForeground
import com.tubelimiter.app.usage.anyCameToForeground
import com.tubelimiter.app.usage.dayIndex
import com.tubelimiter.app.usage.effectiveDate
import com.tubelimiter.app.usage.formatDuration
import com.tubelimiter.app.usage.hourOfDay
import com.tubelimiter.app.usage.lastNDates
import com.tubelimiter.app.usage.startOfEffectiveDayMillis
import com.tubelimiter.app.usage.watchedPackages
import com.tubelimiter.app.usage.weekStartDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private const val TAG = "UsageMonitorService"
private const val CHANNEL_ONGOING = "usage_monitor"
private const val CHANNEL_NUDGE = "usage_alert"

/**
 * 알림이 화면 위로 뜨지 않고(IMPORTANCE_DEFAULT) 알림바에만 쌓이던 시절의 채널. 이미 만든 채널의
 * 중요도는 앱이 올릴 수 없어서 새 id로 옮기고 이건 지운다 — 남겨두면 설정에 빈 채널이 보인다.
 */
private const val LEGACY_CHANNEL_NUDGE = "usage_nudge"
private const val NOTIFICATION_ID = 1

// Tight polling only matters while YouTube is on screen; otherwise back off to save battery.
private const val POLL_ACTIVE_MILLIS = 5_000L
private const val POLL_IDLE_MILLIS = 30_000L

/**
 * 틱 사이 대기 중 "감시 대상 앱이 막 화면에 올라왔나/내려갔나"만 확인하는 간격. 이게 없을 때는
 * 유튜브를 켜고 다음 유휴 틱까지 평균 15초, 길면 30초를 넘겨서야 차단 화면이 떴고, 홈으로 나가도
 * 다음 틱까지 차단 화면이 남았다.
 */
private const val FOREGROUND_PROBE_MILLIS = 1_000L

/** 전환 이벤트가 타임스탬프보다 살짝 늦게 조회되는 경우를 덮으려고 확인 구간을 이만큼 겹친다. */
private const val FOREGROUND_PROBE_OVERLAP_MILLIS = 2_000L

/** Guards against a corrupt stored date walking the rollover loop forever. */
private const val MAX_ROLLOVER_DAYS = 400

private const val SETTINGS_REFRESH_INTERVAL_MILLIS = 30_000L
private const val DAILY_USAGE_SYNC_INTERVAL_MILLIS = 30_000L

/**
 * 심박("서비스가 살아 있다")을 DataStore에 적는 간격. 매 틱(최소 5초)마다 적지 않는 이유는
 * DataStore 쓰기가 파일을 통째로 다시 쓰기 때문이다. 홈 화면 임계값이 두 시간
 * ([com.tubelimiter.app.diagnostics.MONITOR_STALE_THRESHOLD_MILLIS])이라 1분 해상도면 충분하다.
 * 단, 빠진 권한 목록이 바뀌면 간격과 무관하게 즉시 적는다 — 그건 지금 안 막히고 있다는 뜻이다.
 */
private const val MONITOR_HEARTBEAT_INTERVAL_MILLIS = 60_000L

class UsageMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var reader: UsageStatsReader
    private lateinit var overlay: BlockOverlay
    private lateinit var settingsStore: AppSettings
    private lateinit var stateStore: AppState
    private lateinit var sync: SyncRepository
    private lateinit var permissionChecker: PermissionChecker
    private var powerManager: PowerManager? = null

    private var nudgeId = 100
    private var lastSettingsPullAt = 0L
    private var lastDailyUsageSyncAt = 0L
    private var lastDeviceReportAt = 0L

    /** When the previous tick settled usage, so a tick can tell which slice of its own window an
     * emergency pass covered. Null after a restart - that tick simply attributes nothing. */
    private var lastUsageTickAt: Long? = null

    /** 심박을 마지막으로 저장한 시각과 그때 빠져 있던 권한. 둘 다 메모리에만 두는 건 저장된
     * 값을 매 틱 다시 읽지 않기 위해서다 — 프로세스가 죽으면 어차피 첫 틱이 다시 채운다. */
    private var lastHeartbeatWriteAt = 0L
    private var lastMissingPermissions: List<AppPermission>? = null

    /** 서비스가 죽어 있던 구간을 진단에 남기는 일은 재기동당 한 번이면 된다. */
    private var checkedRestartGap = false

    /** 틱과 따로 도는 서버 동기화. 앞의 것이 아직 돌면 새로 띄우지 않는다. */
    private var syncJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    /** 알림·차단 화면도 앱에서 고른 언어로 (API 33 미만 경로, [AppLocales.wrap]). */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocales.wrap(newBase))
    }

    /**
     * API 33+에서 앱 언어를 바꾸면 떠 있는 서비스에도 새 설정이 온다. 알림 문구는 다음 틱에
     * 저절로 새 언어로 나가지만, 채널 이름은 [onCreate]에서 한 번 등록한 그대로라 같은 id로
     * 다시 등록해 고친다(같은 id 재등록은 이름·설명만 갱신한다).
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        createChannels()
    }

    override fun onCreate() {
        super.onCreate()
        reader = UsageStatsReader(this)
        overlay = BlockOverlay(this)
        permissionChecker = PermissionChecker(this)
        powerManager = getSystemService(PowerManager::class.java)
        settingsStore = AppSettings(this)
        stateStore = AppState(this)
        sync = SyncRepository(AuthRepository(this), settingsStore, stateStore)

        createChannels()
        startForegroundCompat(
            ongoingNotification(
                getString(R.string.notification_ongoing_starting),
                progressPercent = null,
            ),
        )
        scope.launch { monitorLoop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        overlay.hide()
        super.onDestroy()
    }

    private suspend fun monitorLoop() {
        while (scope.isActive) {
            // 틱 안의 스냅샷은 이 시각 이후에 찍힌다. 대기 중 확인을 여기서부터 시작해야 스냅샷과
            // 대기 사이에 켜지거나 꺼진 앱을 놓치지 않는다.
            val tickStartedAt = System.currentTimeMillis()
            val result = runCatching { tick() }
            result.exceptionOrNull()?.let { error ->
                Log.e(TAG, "Monitor tick failed", error)
                // 틱이 통째로 넘어지면 사용량도 안 쌓이고 차단도 안 걸리는데, 화면에는 여전히
                // "감시 중" 알림만 떠 있다. logcat을 볼 수 없는 실기기에서 이걸 알아챌 유일한
                // 흔적이라 진단 기록에 남긴다. 기록 자체가 또 실패해도 루프는 계속 돌아야 한다.
                runCatching {
                    stateStore.recordDiagnosticFailure(
                        atMillis = System.currentTimeMillis(),
                        kind = DiagnosticKind.MONITOR,
                        code = "tick/${summarizeFailure(error)}",
                    )
                }
            }
            if (result.getOrDefault(false)) {
                // 홈으로 나가면 다음 정기 틱(5초)까지 기다리지 않고 차단 화면부터 걷는다. 예전에는
                // 걷는 것도 틱이 해서, 나간 뒤에도 차단 화면이 몇 초씩 남았다. 이어지는 틱이 같은
                // 판정을 다시 내리고 유휴 확인으로 넘어가, 곧바로 돌아와도 1초 안에 다시 막힌다.
                val left = awaitTransitionOrTimeout(tickStartedAt, POLL_ACTIVE_MILLIS, ::allLeftForeground)
                if (left) withContext(Dispatchers.Main) { overlay.hide() }
            } else {
                awaitTransitionOrTimeout(tickStartedAt, POLL_IDLE_MILLIS, ::anyCameToForeground)
            }
        }
    }

    /**
     * 다음 정기 틱까지 기다리되, 그 사이 감시 대상 앱이 화면에 올라오거나([anyCameToForeground])
     * 내려가면([allLeftForeground]) 곧바로 true로 돌아간다.
     *
     * 틱 전체(하루치 이벤트 접기, DataStore 쓰기)를 1초마다 돌리는 대신 마지막으로 본 시점
     * 이후의 전환만 읽는다. 판정 규칙은 틱과 같아서
     * ([com.tubelimiter.app.usage.anyCameToForeground] 주석) 여기서 바뀌었다고 하면 이어지는
     * 틱도 같은 결론을 낸다.
     *
     * 화면이 꺼져 있으면 유튜브가 새로 올라올 수 없으니 조회를 건너뛴다. 마감은
     * [SystemClock.elapsedRealtime] 기준이라 기기가 잠들었다 깨면 곧바로 정기 틱이 돈다.
     */
    private suspend fun awaitTransitionOrTimeout(
        since: Long,
        timeoutMillis: Long,
        changed: (Map<String, List<UsageTransition>>) -> Boolean,
    ): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        var checkedUntil = since
        while (true) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0L) return false
            delay(minOf(remaining, FOREGROUND_PROBE_MILLIS))
            if (powerManager?.isInteractive == false) continue

            val now = System.currentTimeMillis()
            // 확인이 넘어져도 정기 틱은 돌아야 한다 — 여기서 던지면 감시 루프가 통째로 끝난다.
            val hit = runCatching {
                changed(
                    reader.readTransitions(
                        packages = settingsStore.settings.first().let { watchedPackages(it.watchYouTubeMusic, it.extraWatchedPackages) },
                        windowStart = checkedUntil - FOREGROUND_PROBE_OVERLAP_MILLIS,
                        windowEnd = now,
                    ),
                )
            }.getOrDefault(false)
            if (hit) return true
            checkedUntil = now
        }
    }

    /**
     * Mirrors the extension's `handleTick` ordering, except that the server sync runs last (see
     * the end of this function). Returns whether a watched app is on screen.
     */
    private suspend fun tick(): Boolean {
        val now = System.currentTimeMillis()
        val today = effectiveDate(now)
        val todayKey = today.toString()
        // 어제 "오늘만" 올린 한도는 되돌리고, 10분이 지난 올리기는 적용한다. 이번 판정은 정리한 값으로
        // 하고, 저장과 서버 반영은 별도 작업으로 — 네트워크가 판정을 붙잡지 않게.
        val settings = settingsStore.settings.first().let { stored ->
            settleSettings(stored, todayKey, now).also { settled ->
                if (settled != stored) {
                    scope.launch { runCatching { sync.settleDueSettings(now) }.onFailure { Log.e(TAG, "Settle failed", it) } }
                }
            }
        }

        recordMonitorHealth(now)

        val snapshot = reader.snapshot(
            // 유튜브 하나가 아니라 목록이다 — YouTube Music은 설정으로 켤 때만 들어온다
            // (com.tubelimiter.app.usage.watchedPackages 주석 참고).
            packages = watchedPackages(settings.watchYouTubeMusic, settings.extraWatchedPackages),
            windowStart = startOfEffectiveDayMillis(now),
            windowEnd = now,
        )

        // usage_history stores an absolute per-day total each tick, not a delta, so the hourly
        // breakdown has to diff against what was there before this write to find out how much
        // time passed since the last tick.
        val stateBefore = stateStore.state.first()
        val previousTodayMillis = stateBefore.usageHistory[todayKey] ?: 0L

        val retained = lastNDates(today, HISTORY_RETENTION_DAYS).map { it.toString() }.toSet()
        stateStore.recordUsage(todayKey, snapshot.usedMillis, retained)

        // 오늘 기록이 생겼으니 그 시간에 적용되던 한도도 같이 남긴다 — 롤오버를 거치기 전이라도
        // 대시보드가 오늘 칸을 추정치로 그리지 않게 한다. 확장의 `recordTodayLimit`이 사용시간을
        // 저장하는 자리에서 불리는 것과 같은 시점이다. 값이 그대로면 아무것도 쓰지 않는다.
        stateStore.recordLimitHistory(
            updates = listOf(LimitHistoryEntry(todayKey, computeLimitMillis(settings.limit, today, stateBefore.usageByDate()))),
            keepKeys = retained,
        )

        val hourlyDelta = (snapshot.usedMillis - previousTodayMillis).coerceAtLeast(0L)
        if (hourlyDelta > 0L) {
            stateStore.recordHourlyUsage(todayKey, hourOfDay(now), hourlyDelta, retained)

            // Whatever share of this tick fell inside an emergency pass is also booked as
            // emergency time. It stays part of the day's total usage; the rollover subtracts it
            // for the streak and bars the day from the perfect-day count.
            val tickStart = lastUsageTickAt ?: (now - hourlyDelta)
            val emergencyDelta = minOf(
                hourlyDelta,
                emergencyOverlapMillis(tickStart, now, stateBefore.lastEmergencyGrantedAtMillis),
            )
            if (emergencyDelta > 0L) {
                stateStore.recordEmergencyUsage(todayKey, emergencyDelta, retained)
            }
        }
        lastUsageTickAt = now

        // 연속 시청 창은 이 기기에서 본 시간만 센다(다른 기기 몫은 일일·주간 한도가 맡는다).
        val session = advanceSessionWindow(stateBefore.sessionWindow, now, hourlyDelta, settings.sessionWindowMinutes)
        if (session != stateBefore.sessionWindow) stateStore.saveSessionWindow(session)

        settleFinishedDays(settings, today, retained)
        releaseHardcoreIfCooledDown(settings, now)
        resetEmergencyAllowanceIfDue(settings, today)
        advanceFocusMode(now)
        expireEmergency(now)
        val scheduleWindow = checkScheduleTransition(settings, now)

        // Re-read after the edits above so the block decision sees current state.
        val state = stateStore.state.first()
        val limitMillis = computeLimitMillis(settings.limit, today, state.usageByDate())

        // Fold in what other devices on the same account have reported today (documents/BACKEND.md).
        // usage_history above stays local-only on purpose — it feeds the streak/dashboard, which
        // already have their own device-local behaviour matching the extension.
        val effectiveUsedMillis = if (state.dailyUsageSyncDate == todayKey) {
            combinedUsedMillis(snapshot.usedMillis, state.dailyUsageSyncedMillis, state.dailyUsageCombinedMillis)
        } else {
            snapshot.usedMillis
        }

        runAlarms(
            state = state,
            settings = settings,
            todayKey = todayKey,
            usedMillis = effectiveUsedMillis,
            limitMillis = limitMillis,
            minutesUntilScheduleStart = minutesUntilNextScheduleStart(now, settings.scheduleWindows),
        )

        val inputs = BlockInputs(
            usedMillis = effectiveUsedMillis,
            limitMillis = limitMillis,
            emergencyActive = state.emergencyActiveAt(now),
            focusModeActive = state.focusActiveAt(now),
            scheduleBlockActive = scheduleWindow != null,
            manuallyBlocked = state.manuallyBlocked,
            sessionLimitReached = session.limitReached(now, settings.sessionWindowMinutes, settings.sessionLimitMinutes),
        )
        val reason = inputs.blockReason()
        val progress = limitProgress(settings.limit, today, effectiveUsedMillis, state.usageByDate())

        withContext(Dispatchers.Main) {
            if (reason != null && snapshot.inForeground) {
                overlay.show(
                    BlockContent(
                        reason = reason,
                        usedMillis = progress.usedMillis,
                        limitMillis = progress.limitMillis,
                        // 다른 기기가 쓴 몫까지 반영된 잔여 횟수 — 오버레이 문구와 실제 승인
                        // 판정(consumeEmergency)이 갈라지지 않게 같은 규칙을 쓴다.
                        emergencyRemaining = effectiveEmergencyRemaining(
                            state.emergencyRemaining,
                            settings.emergencyAllowance,
                            state.cachedOtherDeviceEmergencyUses(),
                        ),
                        sessionEndsAtMillis = session?.endMillis(settings.sessionWindowMinutes),
                    ),
                ) { grantEmergency() }
            } else {
                overlay.hide()
            }
        }

        updateOngoingNotification(effectiveUsedMillis, progress, reason != null)

        // 서버 동기화는 차단 판정이 끝난 **뒤에**, 그것도 틱 밖에서 따로 돈다. 틱 안에 있을 때는
        // 설정 pull과 사용량 RPC가 끝나야(느리면 요청마다 타임아웃까지) 차단 화면이 뜨거나 걷혔고,
        // 판정 뒤로 옮긴 다음에도 다음 틱과 대기 중 확인이 그만큼 밀렸다. 이번 판정은 직전 동기화
        // 결과로 하고, 새로 받은 값은 동기화가 끝난 뒤의 틱부터 쓴다. pull이 먼저인 이유: 계정 전환
        // 가드가 pull 안에 있어서, 사용량을 올리기 전에 직전 계정의 동기화 표식이 지워져 있어야
        // 한다. 사용량 동기화가 쓰는 설정도 pull 뒤의 값이다.
        if (syncJob?.isActive != true) {
            val localUsedMillis = snapshot.usedMillis
            syncJob = scope.launch {
                // 여기서 던지면 SupervisorJob이라도 프로세스가 죽는다. 실패 기록은 SyncRepository가 한다.
                runCatching {
                    refreshSettingsFromServer(now)
                    refreshDailyUsageSync(now, today, todayKey, localUsedMillis, settingsStore.settings.first())
                    reportDeviceIfDue(now, settingsStore.settings.first())
                    sendWeeklyReportIfDue(today)
                }.onFailure { Log.e(TAG, "Server sync failed", it) }
            }
        }

        return snapshot.inForeground
    }

    /**
     * 감시가 실제로 돌고 있다는 흔적을 남기고, 끊긴 구간과 빠진 권한을 진단 기록에 적는다
     * (documents/QA_REVIEW.md §1.7).
     *
     * 권한 회수는 서비스를 죽이지 않는다 — 사용현황 접근이 꺼지면 `queryEvents`가 빈 목록을
     * 돌려주고, 오버레이 권한이 꺼지면 차단 화면만 안 뜬다. 즉 **틱은 멀쩡히 돌면서 아무것도
     * 막지 않는 상태**가 되는데, 예전에는 그게 화면에도 기록에도 남지 않았다. 그래서 판정이
     * 아니라 관측을 여기서 한다.
     *
     * 실패해도 삼키는 이유: 심박을 못 적는 것 때문에 사용량 집계와 차단이 멈추면 본말이 전도된다.
     */
    private suspend fun recordMonitorHealth(now: Long) {
        val granted = runCatching { permissionChecker.snapshot() }.getOrNull() ?: return
        val missing = requiredPermissions(Build.VERSION.SDK_INT).filter { granted[it] != true }

        // 재기동 직후 한 번만: 저장된 심박과 지금 사이가 임계값을 넘으면 그동안 감시가 없었다.
        // 사용자가 앱을 열면 액티비티가 서비스를 곧바로 되살려 홈 화면 경고는 몇 초 만에
        // 사라지므로, 남는 흔적은 이 진단 기록뿐이다.
        if (!checkedRestartGap) {
            checkedRestartGap = true
            val previous = runCatching { stateStore.state.first().monitorHeartbeatAtMillis }.getOrNull()
            monitorGapMillis(previous, now)?.let { gap ->
                runCatching {
                    stateStore.recordDiagnosticFailure(
                        atMillis = now,
                        kind = DiagnosticKind.MONITOR,
                        code = monitorGapCode(gap),
                    )
                }
            }
        }

        // 권한 목록이 **바뀐 순간**에만 기록한다. 매 틱 남기면 링버퍼가 같은 줄로 차서 다른
        // 실패를 밀어낸다(횟수 합치기가 있긴 하지만, 시각이 계속 갱신돼 언제 빠졌는지 흐려진다).
        val changed = lastMissingPermissions != missing
        if (changed && missing.isNotEmpty()) {
            runCatching {
                stateStore.recordDiagnosticFailure(
                    atMillis = now,
                    kind = DiagnosticKind.MONITOR,
                    code = permissionLossCode(missing),
                )
            }
        }
        lastMissingPermissions = missing

        if (!changed && now - lastHeartbeatWriteAt < MONITOR_HEARTBEAT_INTERVAL_MILLIS) return
        lastHeartbeatWriteAt = now
        runCatching { stateStore.recordMonitorHeartbeat(now, missing) }
    }

    /**
     * Same 30s throttle as the settings pull. Reports usage this device hasn't told the
     * server about yet and stores back the combined total so [tick] can fold other devices'
     * usage into the block decision.
     *
     * 긴급 시청 횟수도 같은 델타 패턴으로 실어 보낸다. 버킷 합계 조회까지 여기 얹은 건
     * 배터리와 요청 수 때문 — 유튜브가 떠 있으면 tick은 5초마다 돌지만 이 경로는 30초에 한 번뿐이다.
     */
    private suspend fun refreshDailyUsageSync(
        now: Long,
        today: LocalDate,
        todayKey: String,
        localUsedMillis: Long,
        settings: Settings,
    ) {
        if (now - lastDailyUsageSyncAt < DAILY_USAGE_SYNC_INTERVAL_MILLIS) return
        lastDailyUsageSyncAt = now

        val state = stateStore.state.first()
        val localUsesToday = state.emergencyUsesOn(todayKey)
        val total = sync.syncCurrentUsage(todayKey, localUsedMillis) ?: return
        refreshEmergencyUsesBucket(settings, today, todayKey, state, localUsesToday, total.emergencyUses)
        refreshWeekUsageRemote(settings, today)
    }

    /**
     * 주간 한도용으로 이번 주 앞 날짜들의 서버 사용량(모든 기기 합)을 캐시한다. 오늘 몫은 위
     * RPC 합계가 이미 담당한다. 월요일엔 앞 날짜가 없어 빈 맵이다. 실패하면 마지막 값을 둔다 —
     * 0으로 덮으면 다른 기기에서 본 시간이 주간 한도에서 빠진다.
     */
    private suspend fun refreshWeekUsageRemote(settings: Settings, today: LocalDate) {
        if (settings.limit.frequency != LimitFrequency.WEEKLY) return
        val weekStart = weekStartDate(today)
        val rows = if (weekStart == today) emptyList() else sync.fetchDailyUsageSince(weekStart.toString()) ?: return
        stateStore.recordWeekUsageRemote(
            rows.filter { it.date < today.toString() }.associate { it.date to it.usageMs },
        )
    }

    /**
     * 이번 리셋 버킷에서 **다른 기기가** 쓴 긴급 시청 횟수를 갱신한다.
     *
     * 리셋 주기가 daily면 방금 RPC가 돌려준 오늘 행 합계로 충분하다. weekly/monthly는 버킷이
     * 여러 날에 걸쳐 있어 오늘 행만 보면 틀리므로, 버킷 시작일 이후 행들을 한 번 더 읽어 합산한다.
     * 조회가 실패하면 아무것도 쓰지 않고 빠진다 — 마지막으로 성공했던 값이 남고, 그마저 없으면
     * 로컬 횟수만으로 판정한다.
     */
    private suspend fun refreshEmergencyUsesBucket(
        settings: Settings,
        today: LocalDate,
        todayKey: String,
        state: RuntimeState,
        localUsesToday: Int,
        remoteUsesToday: Int,
    ) {
        val frequency = settings.emergencyResetFrequency
        val bucketKeys = emergencyBucketDateKeys(frequency, today)
        val remoteByDate = if (bucketKeys.size <= 1) {
            mapOf(todayKey to remoteUsesToday)
        } else {
            sync.fetchEmergencyUsesSince(bucketKeys.first()) ?: return
        }

        val otherDevices = otherDeviceEmergencyUses(
            bucketDateKeys = bucketKeys,
            localUsesByDate = state.emergencyUsesByDate(),
            remoteUsesByDate = remoteByDate,
            todayKey = todayKey,
            // 방금 보고를 마쳤으므로 이 기기가 서버에 올린 오늘치는 곧 로컬 값과 같다.
            syncedTodayUses = localUsesToday,
        )
        stateStore.recordEmergencyUsesFromOtherDevices(emergencyResetKey(frequency, today), otherDevices)
    }

    /**
     * 새 주의 첫 확인 때 지난주 리포트를 띄운다(limit/WeeklyReport.kt). 다른 기기 몫까지 보려고 서버
     * 기록을 합치고, 못 읽으면 이 기기 기록만으로 낸다 — 주에 한 번뿐이라 기다릴 이유가 없다.
     */
    private suspend fun sendWeeklyReportIfDue(today: LocalDate) {
        val thisWeek = weekStartDate(today)
        val state = stateStore.state.first()
        if (state.weeklyReportWeek == thisWeek.toString()) return
        val rows = sync.fetchDailyUsageSince(thisWeek.minusWeeks(2).toString()).orEmpty()
        val usage = mergeMillisByDate(state.usageHistory, rows) { it.usageMs }
        val report = buildWeeklyReport(usage, settingsStore.settings.first().limitRaiseLog, today)
        stateStore.setWeeklyReportWeek(thisWeek.toString())
        if (report != null) nudge(weeklyReportText(report))
    }

    private fun weeklyReportText(report: WeeklyReport): String {
        val diff = report.totalMillis - report.previousTotalMillis
        val change = when {
            report.previousTotalMillis == 0L -> getString(R.string.weekly_report_first)
            diff < 0 -> getString(R.string.weekly_report_down, formatDuration(this, -diff))
            diff > 0 -> getString(R.string.weekly_report_up, formatDuration(this, diff))
            else -> getString(R.string.weekly_report_same)
        }
        val parts = mutableListOf(getString(R.string.weekly_report_total, formatDuration(this, report.totalMillis), change))
        report.peakDate?.let { date ->
            val day = resources.getStringArray(R.array.day_labels_short)[dayIndex(date)]
            parts += getString(R.string.weekly_report_peak, day, formatDuration(this, report.peakMillis))
        }
        val raises = report.raiseReasons.size
        if (raises > 0) {
            parts += resources.getQuantityString(
                R.plurals.weekly_report_raises,
                raises,
                raises,
                report.raiseReasons.takeLast(2).joinToString(", "),
            )
        }
        return parts.joinToString(" · ")
    }

    /** 5분마다 이 기기 상태를 올리고 다른 기기 상태를 받아 온다(sync/DeviceStatus.kt). */
    private suspend fun reportDeviceIfDue(now: Long, settings: Settings) {
        if (now - lastDeviceReportAt < DEVICE_REPORT_INTERVAL_MILLIS) return
        lastDeviceReportAt = now
        val monitoring = settings.monitoringEnabled && lastMissingPermissions.isNullOrEmpty()
        sync.reportDevice(stateStore.ensureDeviceId(), Build.MODEL.orEmpty(), monitoring)
    }

    /**
     * Settles every day between the last rollover and today. Days the phone was never
     * used still count as successes — zero usage is inside any limit — so a break does
     * not unfairly end a streak.
     */
    private suspend fun settleFinishedDays(settings: Settings, today: LocalDate, retained: Set<String>) {
        val state = stateStore.state.first()
        val lastKey = state.lastRolloverDate
        if (lastKey == null) {
            stateStore.setLastRolloverDate(today.toString())
            return
        }

        val last = runCatching { LocalDate.parse(lastKey) }.getOrNull()
        // A stored date in the future means the clock moved backwards; resync instead of looping.
        if (last == null || !last.isBefore(today)) {
            if (last == null || last.isAfter(today)) stateStore.setLastRolloverDate(today.toString())
            return
        }

        // 정산할 날짜들. 오늘은 아직 안 끝났으므로 빠진다.
        val settledDates = generateSequence(last) { it.plusDays(1) }
            .takeWhile { it.isBefore(today) }
            .take(MAX_ROLLOVER_DAYS)
            .toList()

        // 기록과 판정을 한 곳에서 계산한다. 지난 날짜는 이미 기록이 있으면 건드리지 않고
        // (keepExisting), 판정도 그 기록값을 그대로 쓴다 — 며칠 앱을 안 켠 사이 한도를 바꿔도
        // 히트맵과 스트릭이 같은 날을 반대로 판정하지 않게 하려는 것이다. 자세한 근거와
        // 확장(`checkDateRolloverInner`)과 규칙을 맞춘 이유는 planRolloverLimits 주석 참고.
        val limitPlan = planRolloverLimits(
            limitHistory = state.limitHistory,
            config = settings.limit,
            settledDates = settledDates,
            today = today,
            retained = retained,
            usageByDate = state.usageByDate(),
        )
        stateStore.recordLimitHistory(updates = limitPlan.historyUpdates, keepKeys = retained)

        var record = state.streak
        for (cursor in settledDates) {
            val key = cursor.toString()
            val used = state.usageHistory[key] ?: 0L
            // 그날 기록된 한도(없으면 현재 설정 추정치). 대시보드 히트맵이 쓰는
            // resolveLimitForDate와 **같은 함수**를 거친 값이다.
            val limit = limitPlan.limitsByDate.getValue(key)

            // Matching the extension: streaks are only earned while hardcore mode is on.
            if (settings.hardcoreMode) {
                val result = applyDayRollover(
                    previous = record,
                    dateKey = key,
                    usedMillis = used,
                    limitMillis = limit,
                    emergencyMillis = state.emergencyMillisOn(key),
                    emergencyUses = state.emergencyUsesOn(key),
                )
                record = result.record
                val unlockedKeys = result.unlockedKeys
                stateStore.saveRollover(
                    record = record,
                    unlockedKeys = unlockedKeys,
                    lastRolloverDate = key,
                )
                sync.pushStreak(record, unlockedKeys)
                result.unlockedMilestones.forEach {
                    nudge(resources.getQuantityString(R.plurals.nudge_streak_milestone, it, it))
                }
                result.unlockedPerfectMilestones.forEach {
                    nudge(resources.getQuantityString(R.plurals.nudge_perfect_milestone, it, it))
                }
            }
        }
        stateStore.setLastRolloverDate(today.toString())
    }

    /** Same 30s throttle the extension's service worker uses. No-op while signed out. */
    private suspend fun refreshSettingsFromServer(now: Long) {
        if (now - lastSettingsPullAt < SETTINGS_REFRESH_INTERVAL_MILLIS) return
        lastSettingsPullAt = now
        sync.pullSettings()
    }

    private suspend fun releaseHardcoreIfCooledDown(settings: Settings, now: Long) {
        if (!settings.hardcoreMode) return
        if (!shouldDisableHardcore(settings.hardcoreDisableRequestedAt, now)) return

        settingsStore.setHardcoreMode(false)
        // 서버에도 올려야 한다. 안 올리면 다음 `refreshSettingsFromServer`가 아직 true인 서버
        // 행을 그대로 내려받아 하드코어를 되살리고, 쿨다운이 다시 만료 상태이므로 이 함수가
        // 매 주기마다 해제 알림을 띄운다. 하드코어 해제는 사용자가 1시간을 기다려 얻은
        // 결과라, 여기서만 로컬에 남으면 폰과 PC가 서로 다른 잠금 상태로 갈린다.
        sync.pushSettings()
        // The settings screen warns that dropping hardcore resets the streak; honour it.
        stateStore.resetCurrentStreak()
        nudge(getString(R.string.nudge_hardcore_released))
    }

    /**
     * 판정은 순수 함수([planEmergencyReset])가 하고 여기서는 결론대로 쓰기만 한다. 주기가
     * 바뀐 것뿐이면 표식만 옮기고 남은 횟수는 그대로 둔다 — 그러지 않으면 하드코어를 켠 채
     * 주기를 조이는 것만으로 그 자리에서 횟수가 리필된다(QA_REVIEW §10.2).
     */
    private suspend fun resetEmergencyAllowanceIfDue(settings: Settings, today: LocalDate) {
        val state = stateStore.state.first()
        val plan = planEmergencyReset(
            lastKey = state.emergencyResetKey,
            lastFrequency = state.emergencyResetFrequency,
            frequency = settings.emergencyResetFrequency,
            allowance = settings.emergencyAllowance,
            date = today,
        )
        when (plan.action) {
            EmergencyResetAction.NONE -> return
            EmergencyResetAction.CARRY_OVER -> stateStore.adoptEmergencyBucket(plan.resetKey, plan.frequency)
            EmergencyResetAction.RESET ->
                stateStore.resetEmergencyAllowance(plan.resetKey, plan.frequency, plan.allowance)
        }
    }

    /** Promotes a scheduled focus session and retires a finished (or cooled-down-to-stop) one. */
    private suspend fun advanceFocusMode(now: Long) {
        val state = stateStore.state.first()

        val delayEnd = state.focusDelayEndMillis
        if (!state.focusActiveAt(now) && delayEnd != null && now >= delayEnd) {
            stateStore.startFocus(now + minutesToMillis(state.focusDelayDurationMinutes))
            nudge(getString(R.string.nudge_focus_started))
            return
        }

        // Actual stop time is whichever comes first: the session's own natural end, or the
        // cooldown after an early-stop request (resolveFocusStopTime) - a pending stop request
        // never extends a session past when it was going to end anyway.
        val stopAt = resolveFocusStopTime(state.focusEndMillis, state.focusStopRequestedAtMillis)
        if (stopAt != null && now >= stopAt) {
            stateStore.clearFocus()
            nudge(getString(R.string.nudge_focus_ended))
        }
    }

    private suspend fun expireEmergency(now: Long) {
        val state = stateStore.state.first()
        val end = state.emergencyEndMillis ?: return
        if (now >= end) stateStore.clearEmergency()
    }

    /**
     * Scheduled blocks are automatic - the clock decides, not a user action - so unlike focus
     * mode's explicit start/stop, this has to detect the transition itself each tick by
     * comparing against the persisted last-known state (so a process restart mid-window does
     * not fire a spurious "started" nudge). Mirrors the extension's `checkUsageAndBlock`.
     */
    private suspend fun checkScheduleTransition(settings: Settings, now: Long): ScheduleWindow? {
        val activeWindow = isScheduleActive(now, settings.scheduleWindows)
        val active = activeWindow != null
        val state = stateStore.state.first()
        if (active != state.scheduleBlockWasActive) {
            stateStore.setScheduleBlockWasActive(active)
            nudge(
                getString(
                    if (active) R.string.nudge_schedule_started else R.string.nudge_schedule_ended,
                ),
            )
        }
        return activeWindow
    }

    /**
     * 예약 차단 예고까지 [evaluateAlarms] 한 곳에서 판정한다 — 임계값
     * ([SCHEDULE_SOON_LEAD_MINUTES])도 판정도 확장 `lib/alarmRules.js`와 같은 자리에 있어야
     * 한쪽만 바뀌는 일이 없다. 오늘 이미 예고했는지는 안드로이드 쪽 저장 형태(날짜 키)라
     * 읽고 쓰는 것만 여기서 한다.
     */
    private suspend fun runAlarms(
        state: RuntimeState,
        settings: Settings,
        todayKey: String,
        usedMillis: Long,
        limitMillis: Long,
        minutesUntilScheduleStart: Long?,
    ) {
        val outcome = evaluateAlarms(
            previous = state.alarm,
            todayKey = todayKey,
            usedMillis = usedMillis,
            limitMillis = limitMillis,
            intervalMinutes = settings.alarmIntervalMinutes,
            milestonesEnabled = settings.alarmMilestonesEnabled,
            minutesUntilScheduleStart = minutesUntilScheduleStart,
            scheduleStartNotified = state.scheduleStartNotifiedDate == todayKey,
        )
        if (!outcome.changed) return
        if (outcome.messages.any { it is AlarmMessage.ScheduleSoon }) {
            stateStore.setScheduleStartNotifiedDate(todayKey)
        }
        stateStore.saveAlarmState(outcome.state)
        outcome.messages.forEach { nudge(nudgeText(it)) }
    }

    /** [AlarmMessage] carries the numbers; the wording (and its plural) lives in the resources. */
    private fun nudgeText(message: AlarmMessage): String = when (message) {
        is AlarmMessage.WatchedMinutes -> resources.getQuantityString(
            R.plurals.alarm_watching_minutes,
            message.minutes.toInt(),
            message.minutes,
        )

        is AlarmMessage.RemainingMinutes -> resources.getQuantityString(
            R.plurals.alarm_remaining_minutes,
            message.minutes,
            message.minutes,
        )

        // 문구에 들어가는 분은 판정이 정한 예고 기준값이다 — 문자열에 숫자를 박아두면 상수를
        // 고쳐도 문구가 따라오지 않는다(확장 `notify_alarm_schedule_soon`의 `$1`과 같은 이유).
        is AlarmMessage.ScheduleSoon -> resources.getQuantityString(
            R.plurals.nudge_schedule_upcoming,
            message.minutes,
            message.minutes,
        )
    }

    private fun grantEmergency() {
        scope.launch {
            val now = System.currentTimeMillis()
            val state = stateStore.state.first()

            // Focus mode blocks "regardless of the daily limit" - emergency (meant as a safety
            // valve for usage-limit blocks) must not be able to cut that short. Usage-limit and
            // manual blocks are unaffected: this check only fires while focus mode is active.
            if (state.focusActiveAt(now)) {
                nudge(getString(R.string.nudge_emergency_blocked_focus))
                return@launch
            }

            // Same principle for a scheduled block window - it is also a commitment device
            // that blocks regardless of the limit, so it gets the same emergency-grant gate.
            val settings = settingsStore.settings.first()
            if (isScheduleActive(now, settings.scheduleWindows) != null) {
                nudge(getString(R.string.nudge_emergency_blocked_schedule))
                return@launch
            }

            // Additive anti-mash gate, independent of the daily/weekly/monthly use-count check
            // consumeEmergency performs below.
            val cooldownRemaining = emergencyGrantCooldownRemainingMillis(state.lastEmergencyGrantedAtMillis, now)
            if (cooldownRemaining > 0) {
                val seconds = ((cooldownRemaining / 1000L) + 1).toInt()
                nudge(resources.getQuantityString(R.plurals.nudge_emergency_cooldown, seconds, seconds))
                return@launch
            }

            val granted = stateStore.consumeEmergency(now, now + EMERGENCY_DURATION_MILLIS)
            if (granted) {
                // Spending a pass is itself what costs the day its perfect-day standing, even if
                // nothing ends up being watched on it.
                val today = effectiveDate(now)
                val retained = lastNDates(today, HISTORY_RETENTION_DAYS).map { it.toString() }.toSet()
                stateStore.recordEmergencyUse(today.toString(), retained)
                withContext(Dispatchers.Main) { overlay.hide() }
            } else {
                // 로컬 카운트다운은 남아 있는데 막혔다면, 이번 버킷 몫을 다른 기기가 이미 썼다는 뜻.
                val spentElsewhere = (state.emergencyRemaining ?: settings.emergencyAllowance) > 0
                nudge(
                    getString(
                        if (spentElsewhere) {
                            R.string.nudge_emergency_none_left_elsewhere
                        } else {
                            R.string.nudge_emergency_none_left
                        },
                    ),
                )
            }
        }
    }

    // --- notifications ---

    /** 문구는 오늘 사용량, 남은 시간과 진행 막대는 [progress](주간 모드면 이번 주 누적) 기준. */
    private fun updateOngoingNotification(usedMillis: Long, progress: LimitProgress, blocked: Boolean) {
        val limitMillis = progress.limitMillis
        val text: String
        val progressPercent: Int?
        when {
            blocked -> {
                text = getString(
                    R.string.notification_ongoing_blocked,
                    formatDuration(this, usedMillis),
                )
                progressPercent = 100
            }
            isUnlimited(limitMillis) -> {
                text = getString(
                    R.string.notification_ongoing_unlimited,
                    formatDuration(this, usedMillis),
                )
                progressPercent = null
            }
            else -> {
                val remaining = (limitMillis - progress.usedMillis).coerceAtLeast(0L)
                text = getString(
                    R.string.notification_ongoing_with_limit,
                    formatDuration(this, usedMillis),
                    formatDuration(this, remaining),
                )
                progressPercent = ((progress.usedMillis.toFloat() / limitMillis) * 100).toInt().coerceIn(0, 100)
            }
        }
        notificationManager()?.notify(NOTIFICATION_ID, ongoingNotification(text, progressPercent))
    }

    private fun nudge(message: String) {
        // 제목은 일부러 비운다. 앱 이름은 알림 머리에 이미 나오고, 한 줄짜리 팝업(전체 화면 영상
        // 위, 삼성 "간단히" 스타일)에서는 제목에 자리를 먹혀 문구 끝의 남은 분이 잘렸다.
        val notification = NotificationCompat.Builder(this, CHANNEL_NUDGE)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(this, R.color.brand_primary))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .build()
        // A fresh id each time, otherwise Android silently updates the existing
        // notification instead of showing a new banner.
        notificationManager()?.notify(nudgeId++, notification)
    }

    /**
     * Colorized + a progress bar so the persistent notification reads like the app's own
     * usage ring, not a generic "service running" banner. `setColorized` only takes effect
     * on a foreground-service notification, which this always is.
     */
    private fun ongoingNotification(text: String, progressPercent: Int?): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ONGOING)
            .setContentTitle("TubeLimiter")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(this, R.color.brand_primary))
            .setColorized(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .setSilent(true)
            .apply {
                if (progressPercent != null) setProgress(100, progressPercent, false)
            }
            .build()
    }

    private fun createChannels() {
        val manager = notificationManager() ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ONGOING,
                getString(R.string.notification_channel_ongoing_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = getString(R.string.notification_channel_ongoing_description) },
        )
        manager.deleteNotificationChannel(LEGACY_CHANNEL_NUDGE)
        // HIGH = 헤드업. 유튜브를 전체 화면으로 보는 중이라 알림바를 내려볼 일이 없으니, 화면 위에
        // 잠깐 떠야 남은 시간 알림이 의미가 있다. 무음 모드에서도 알아채게 진동도 켠다.
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_NUDGE,
                getString(R.string.notification_channel_nudge_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = getString(R.string.notification_channel_nudge_description)
                enableVibration(true)
            },
        )
    }

    private fun notificationManager(): NotificationManager? =
        getSystemService(NotificationManager::class.java)

    private fun startForegroundCompat(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, UsageMonitorService::class.java)
            runCatching { context.startForegroundService(intent) }
                .onFailure { Log.e(TAG, "Failed to start service", it) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, UsageMonitorService::class.java))
        }
    }
}
