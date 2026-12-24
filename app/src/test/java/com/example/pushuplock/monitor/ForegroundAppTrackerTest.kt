package com.example.pushuplock.monitor

import android.app.usage.UsageEvents
import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundAppTrackerTest {

    private class FakeUsageEventSource : UsageEventSource {
        var eventsToReturn: List<TrackedUsageEvent>? = emptyList()
        var lastBeginTime: Long = -1L
        var lastEndTime: Long = -1L

        override fun queryEvents(beginTimeMs: Long, endTimeMs: Long): List<TrackedUsageEvent>? {
            lastBeginTime = beginTimeMs
            lastEndTime = endTimeMs
            return eventsToReturn?.filter { it.timeStamp in beginTimeMs..endTimeMs }
        }
    }

    @Test
    fun android10Plus_tracksResumedAndClearedOnPauseStop() {
        val source = FakeUsageEventSource()
        val tracker = ForegroundAppTracker(source, sdkInt = Build.VERSION_CODES.Q)

        source.eventsToReturn = listOf(
            TrackedUsageEvent("com.example.insta", "MainActivity", UsageEvents.Event.ACTIVITY_RESUMED, 1_000L)
        )
        assertEquals(
            ForegroundAppState.Confident("com.example.insta"),
            tracker.initialize(1_500L)
        )

        source.eventsToReturn = listOf(
            TrackedUsageEvent("com.example.insta", "MainActivity", UsageEvents.Event.ACTIVITY_PAUSED, 1_800L),
            TrackedUsageEvent("com.example.insta", "MainActivity", UsageEvents.Event.ACTIVITY_STOPPED, 1_900L)
        )
        assertEquals(ForegroundAppState.None, tracker.poll(2_000L))
    }

    @Test
    @Suppress("DEPRECATION")
    fun android8And9_usesMoveToForegroundAndBackground() {
        val source = FakeUsageEventSource()
        val tracker = ForegroundAppTracker(source, sdkInt = Build.VERSION_CODES.O)

        source.eventsToReturn = listOf(
            TrackedUsageEvent("com.example.yt", "WatchActivity", UsageEvents.Event.MOVE_TO_FOREGROUND, 2_000L)
        )
        assertEquals(
            ForegroundAppState.Confident("com.example.yt"),
            tracker.initialize(2_200L)
        )

        source.eventsToReturn = listOf(
            TrackedUsageEvent("com.example.yt", "WatchActivity", UsageEvents.Event.MOVE_TO_BACKGROUND, 2_500L)
        )
        assertEquals(ForegroundAppState.None, tracker.poll(2_700L))
    }

    @Test
    fun delayedStoppedFromPreviousApp_doesNotClearNewForegroundApp() {
        val source = FakeUsageEventSource()
        val tracker = ForegroundAppTracker(source, sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)

        source.eventsToReturn = listOf(
            TrackedUsageEvent("com.example.blocked", "MainActivity", UsageEvents.Event.ACTIVITY_RESUMED, 1_000L)
        )
        assertEquals(
            ForegroundAppState.Confident("com.example.blocked"),
            tracker.initialize(1_100L)
        )

        // User switches to GPay: blocked app pauses, GPay resumes
        source.eventsToReturn = listOf(
            TrackedUsageEvent("com.example.blocked", "MainActivity", UsageEvents.Event.ACTIVITY_PAUSED, 1_300L),
            TrackedUsageEvent("com.google.android.apps.nbu.paisa.user", "HomeActivity", UsageEvents.Event.ACTIVITY_RESUMED, 1_350L)
        )
        assertEquals(
            ForegroundAppState.Confident("com.google.android.apps.nbu.paisa.user"),
            tracker.poll(1_600L)
        )

        // Delayed ACTIVITY_STOPPED arrives for blocked app; GPay must stay active
        source.eventsToReturn = listOf(
            TrackedUsageEvent("com.example.blocked", "MainActivity", UsageEvents.Event.ACTIVITY_STOPPED, 1_800L)
        )
        assertEquals(
            ForegroundAppState.Confident("com.google.android.apps.nbu.paisa.user"),
            tracker.poll(2_100L)
        )
    }

    @Test
    fun processesEventsChronologicallyAndDeduplicatesAcrossOverlapWindow() {
        val source = FakeUsageEventSource()
        val tracker = ForegroundAppTracker(
            source,
            sdkInt = Build.VERSION_CODES.Q,
            overlapWindowMs = 2_000L
        )

        // Out-of-order list in query result
        source.eventsToReturn = listOf(
            TrackedUsageEvent("com.app.b", "B", UsageEvents.Event.ACTIVITY_RESUMED, 5_200L),
            TrackedUsageEvent("com.app.a", "A", UsageEvents.Event.ACTIVITY_RESUMED, 5_000L),
            TrackedUsageEvent("com.app.a", "A", UsageEvents.Event.ACTIVITY_PAUSED, 5_100L)
        )
        assertEquals(
            ForegroundAppState.Confident("com.app.b"),
            tracker.initialize(5_500L)
        )

        // Next poll overlaps 5_500 - 2_000 = 3_500..6_000, returning old events plus new pause
        source.eventsToReturn = listOf(
            TrackedUsageEvent("com.app.a", "A", UsageEvents.Event.ACTIVITY_RESUMED, 5_000L),
            TrackedUsageEvent("com.app.a", "A", UsageEvents.Event.ACTIVITY_PAUSED, 5_100L),
            TrackedUsageEvent("com.app.b", "B", UsageEvents.Event.ACTIVITY_RESUMED, 5_200L),
            TrackedUsageEvent("com.app.b", "B", UsageEvents.Event.ACTIVITY_PAUSED, 5_700L),
            TrackedUsageEvent("com.app.c", "C", UsageEvents.Event.ACTIVITY_RESUMED, 5_800L)
        )
        assertEquals(3_500L, source.lastBeginTime.let { tracker.poll(6_000L); source.lastBeginTime })
        assertEquals(ForegroundAppState.Confident("com.app.c"), tracker.currentState())
    }

    @Test
    fun splitScreenMultipleResumedPackages_returnsAmbiguous() {
        val source = FakeUsageEventSource()
        val tracker = ForegroundAppTracker(source, sdkInt = Build.VERSION_CODES.Q)

        source.eventsToReturn = listOf(
            TrackedUsageEvent("com.app.left", "Left", UsageEvents.Event.ACTIVITY_RESUMED, 1_000L),
            TrackedUsageEvent("com.app.right", "Right", UsageEvents.Event.ACTIVITY_RESUMED, 1_050L)
        )
        assertEquals(ForegroundAppState.Ambiguous, tracker.initialize(1_500L))

        // Exiting one pane resolves back to confident single app
        source.eventsToReturn = listOf(
            TrackedUsageEvent("com.app.left", "Left", UsageEvents.Event.ACTIVITY_PAUSED, 1_800L)
        )
        assertEquals(ForegroundAppState.Confident("com.app.right"), tracker.poll(2_000L))
    }

    @Test
    fun screenOffOrKeyguardEvent_clearsForegroundState() {
        val source = FakeUsageEventSource()
        val tracker = ForegroundAppTracker(source, sdkInt = Build.VERSION_CODES.Q)

        source.eventsToReturn = listOf(
            TrackedUsageEvent("com.app.blocked", "Main", UsageEvents.Event.ACTIVITY_RESUMED, 1_000L),
            TrackedUsageEvent("android", "", UsageEvents.Event.KEYGUARD_SHOWN, 1_400L)
        )
        assertEquals(ForegroundAppState.None, tracker.initialize(1_500L))
    }

    @Test
    fun queryFailure_clearsStateAndReturnsNone() {
        val source = FakeUsageEventSource()
        val tracker = ForegroundAppTracker(source, sdkInt = Build.VERSION_CODES.Q)

        source.eventsToReturn = listOf(
            TrackedUsageEvent("com.app.blocked", "Main", UsageEvents.Event.ACTIVITY_RESUMED, 1_000L)
        )
        assertEquals(ForegroundAppState.Confident("com.app.blocked"), tracker.initialize(1_500L))

        source.eventsToReturn = null
        assertEquals(ForegroundAppState.None, tracker.poll(2_000L))
        assertTrue(tracker.currentState() == ForegroundAppState.None)
    }
}
