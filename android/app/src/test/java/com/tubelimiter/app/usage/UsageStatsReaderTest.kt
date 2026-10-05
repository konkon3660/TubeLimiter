package com.tubelimiter.app.usage

import android.app.usage.UsageEvents.Event
import android.app.usage.UsageStatsManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowUsageStatsManager.EventBuilder

private const val YOUTUBE = "com.google.android.youtube"
private const val URL_ACTIVITY = "com.google.android.apps.youtube.app.application.Shell_UrlActivity"
private const val MAIN_ACTIVITY = "com.google.android.apps.youtube.app.watchwhile.MainActivity"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UsageStatsReaderTest {

    /**
     * Real events from a Galaxy S24 (2026-10-05). Opening YouTube from a link goes through a
     * trampoline: the link activity resumes and pauses, the main activity resumes, and only then
     * is the link activity stopped. Screen Time counted the whole session.
     */
    @Test
    fun `a session opened from a link counts until the main activity leaves`() {
        val context = RuntimeEnvironment.getApplication()
        val usage = shadowOf(context.getSystemService(UsageStatsManager::class.java))
        listOf(
            Triple(1_791_199_076_491L, Event.ACTIVITY_RESUMED, URL_ACTIVITY),
            Triple(1_791_199_076_763L, Event.ACTIVITY_PAUSED, URL_ACTIVITY),
            Triple(1_791_199_076_772L, Event.ACTIVITY_RESUMED, MAIN_ACTIVITY),
            Triple(1_791_199_077_418L, Event.ACTIVITY_STOPPED, URL_ACTIVITY),
            Triple(1_791_200_050_249L, Event.ACTIVITY_PAUSED, MAIN_ACTIVITY),
            Triple(1_791_200_051_227L, Event.ACTIVITY_STOPPED, MAIN_ACTIVITY),
        ).forEach { (at, type, activity) ->
            usage.addEvent(
                EventBuilder.buildEvent()
                    .setPackage(YOUTUBE)
                    .setClass(activity)
                    .setTimeStamp(at)
                    .setEventType(type)
                    .build(),
            )
        }
        val reader = UsageStatsReader(context)
        val dayStart = 1_791_140_400_000L // 2026-10-05 04:00 KST

        val midSession = reader.snapshot(listOf(YOUTUBE), dayStart, 1_791_199_500_000L)
        assertTrue("main activity is still on screen", midSession.inForeground)

        val after = reader.snapshot(listOf(YOUTUBE), dayStart, 1_791_200_100_000L)
        // Link activity 272ms + main activity 973,477ms.
        assertEquals(973_749L, after.usedMillis)
    }
}
