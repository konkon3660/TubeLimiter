package com.tubelimiter.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.tubelimiter.app.RaiseReasonFields
import com.tubelimiter.app.data.Settings
import com.tubelimiter.app.gamification.StreakRecord
import com.tubelimiter.app.limit.BlockReason
import com.tubelimiter.app.limit.LimitConfig
import com.tubelimiter.app.limit.LimitFrequency
import com.tubelimiter.app.locale.AppLanguage
import com.tubelimiter.app.ui.theme.TubeLimiterTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 화면을 PNG로 그려 `app/build/screenshots/`에 남긴다. 판정은 하지 않는다 — **이미지를 열어 본다**.
 * UI를 바꾸면 돌리고, 라이트·다크 둘 다, 긴 글자("31시간 45분")가 넘치지 않는지 본다
 * (CLAUDE.md "UI 변경 체크리스트").
 *
 *   ./gradlew :app:testDebugUnitTest --tests "*ScreenshotTest"
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ko-w360dp-h1700dp-xxhdpi")
class ScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val min = 60_000L
    private val now = 1_760_000_000_000L

    @Test
    fun homeDaily() = shoot("home-daily") {
        Home(85 * min, 120 * min, session = SessionDisplay(20 * min, 30 * min, 180 * min, now + 95 * min))
    }

    @Test
    fun homeWeekly() = shoot("home-weekly") {
        Home(95 * min, 2000 * min, weekly = true, session = SessionDisplay(40 * min, 120 * min, 300 * min, now + 200 * min))
    }

    @Test
    fun homeSessionBlocked() = shoot("home-session-blocked") {
        Home(
            60 * min,
            120 * min,
            session = SessionDisplay(31 * min, 30 * min, 180 * min, now + 40 * min),
            blockReason = BlockReason.SESSION_LIMIT,
        )
    }

    @Test
    @Config(qualifiers = "ko-w360dp-h4200dp-xxhdpi")
    fun settingsWeekly() = shoot("settings-weekly") {
        SettingsPage(
            Settings(
                // 기본 14시간에 오늘만 20시간으로 올려둔 상태 — 두 칸이 다른 값을 보여야 한다.
                limit = LimitConfig(weeklyLimitMinutes = 1200, frequency = LimitFrequency.WEEKLY),
                limitBase = LimitConfig(weeklyLimitMinutes = 840, frequency = LimitFrequency.WEEKLY),
                limitBoostDate = "2026-12-01",
                sessionLimitMinutes = 90,
                sessionWindowMinutes = 300,
                hardcoreMode = true,
            ),
        )
    }

    @Test
    @Config(qualifiers = "ko-w360dp-h4200dp-xxhdpi")
    fun settingsByDay() = shoot("settings-by-day") {
        SettingsPage(
            Settings(limit = LimitConfig(byDayMinutes = listOf(-1, 120, 90, 90, 90, 150, 0), frequency = LimitFrequency.BY_DAY)),
        )
    }

    @Test
    fun raiseDialog() = shoot("raise-dialog") {
        // 대화상자 창은 Robolectric에서 idle이 안 돼서 본문만 그린다. 기본 한도·오늘만 둘 다.
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(32.dp)) {
            RaiseReasonFields("주간으로 관리", {}, asDefault = true)
            RaiseReasonFields("", {}, asDefault = false)
        }
    }

    /** 같은 화면을 라이트·다크로 한 장씩. */
    private fun shoot(name: String, content: @Composable () -> Unit) {
        val dark = mutableStateOf(false)
        compose.setContent {
            TubeLimiterTheme(darkTheme = dark.value) {
                Surface(color = MaterialTheme.colorScheme.surface) { content() }
            }
        }
        for (isDark in listOf(false, true)) {
            dark.value = isDark
            compose.waitForIdle()
            val dir = File("build/screenshots").apply { mkdirs() }
            File(dir, "$name-${if (isDark) "dark" else "light"}.png").outputStream().use {
                compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    @Composable
    private fun Home(
        usedMillis: Long,
        limitMillis: Long,
        weekly: Boolean = false,
        session: SessionDisplay?,
        blockReason: BlockReason? = null,
    ) {
        HomeScreen(
            usedMillis = usedMillis,
            limitMillis = limitMillis,
            weekly = weekly,
            session = session,
            blockReason = blockReason,
            focusEndMillis = null,
            focusDelayEndMillis = null,
            focusDelayDurationMinutes = 30,
            focusStopRequestedAtMillis = null,
            manuallyBlocked = false,
            emergencyRemaining = 2,
            monitoringEnabled = true,
            hardcoreMode = true,
            streak = StreakRecord(currentStreak = 4, bestStreak = 9, xp = 120),
            scheduleWindow = null,
            syncWarning = null,
            monitorWarning = null,
            onFixPermissions = {},
            nowMillis = now,
            onStartFocus = { _, _ -> },
            onStopFocus = {},
            onCancelFocusStop = {},
            onManualBlockChange = {},
            onMonitoringChange = {},
        )
    }

    @Composable
    private fun SettingsPage(settings: Settings) {
        SettingsScreen(
            settings = settings,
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
            todayDayIndex = 1,
            onTodayLimitChange = {},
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
            scheduleWindows = emptyList(),
            onScheduleWindowsChange = {},
            hardcoreViolations = emptyList(),
            onDismissHardcoreViolations = {},
            lastSyncSuccessAtMillis = null,
            diagnosticEvents = emptyList(),
            onClearDiagnostics = {},
            onCopyDiagnostics = {},
            language = AppLanguage.SYSTEM,
            onLanguageChange = {},
        )
    }
}
