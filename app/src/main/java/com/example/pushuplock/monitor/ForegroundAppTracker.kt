package com.example.pushuplock.monitor

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build

data class TrackedUsageEvent(
    val packageName: String,
    val className: String,
    val eventType: Int,
    val timeStamp: Long
)

sealed interface ForegroundAppState {
    data class Confident(val packageName: String) : ForegroundAppState
    data object None : ForegroundAppState
    data object Ambiguous : ForegroundAppState
}

fun interface UsageEventSource {
    fun queryEvents(beginTimeMs: Long, endTimeMs: Long): List<TrackedUsageEvent>?
}

class AndroidUsageEventSource(context: Context) : UsageEventSource {

    private val usageStatsManager =
        context.applicationContext.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    override fun queryEvents(beginTimeMs: Long, endTimeMs: Long): List<TrackedUsageEvent>? {
        val manager = usageStatsManager ?: return null
        return try {
            val usageEvents = manager.queryEvents(beginTimeMs, endTimeMs) ?: return null
            val result = ArrayList<TrackedUsageEvent>()
            val event = UsageEvents.Event()
            while (usageEvents.hasNextEvent()) {
                if (usageEvents.getNextEvent(event)) {
                    val pkg = event.packageName
                    if (!pkg.isNullOrBlank()) {
                        result.add(
                            TrackedUsageEvent(
                                packageName = pkg,
                                className = event.className ?: "",
                                eventType = event.eventType,
                                timeStamp = event.timeStamp
                            )
                        )
                    }
                }
            }
            result
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }
}

class ForegroundAppTracker(
    private val eventSource: UsageEventSource,
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    private val overlapWindowMs: Long = DEFAULT_OVERLAP_WINDOW_MS,
    private val startupLookbackMs: Long = DEFAULT_STARTUP_LOOKBACK_MS
) {

    private data class ActivityKey(
        val packageName: String,
        val className: String
    )

    private data class EventKey(
        val timeStamp: Long,
        val eventType: Int,
        val packageName: String,
        val className: String
    )

    private val activeActivities = LinkedHashMap<ActivityKey, Long>()
    private val seenEventCounts = HashMap<EventKey, Int>()
    private var lastQueryTimeMs: Long? = null
    private var lastEventTimestampMs: Long? = null

    fun initialize(nowMs: Long): ForegroundAppState {
        clear()
        val beginTime = (nowMs - startupLookbackMs).coerceAtLeast(0L)
        val events = eventSource.queryEvents(beginTime, nowMs)
        if (events == null) {
            clear()
            return ForegroundAppState.None
        }
        processBatch(events, beginTime, nowMs)
        return currentState()
    }

    fun poll(nowMs: Long): ForegroundAppState {
        val previousQueryTime = lastQueryTimeMs ?: return initialize(nowMs)
        if (nowMs < previousQueryTime) {
            // Clock moved backwards; reset and reinitialize safely
            return initialize(nowMs)
        }
        val anchor = maxOf(previousQueryTime, lastEventTimestampMs ?: previousQueryTime)
        val beginTime = (anchor - overlapWindowMs).coerceAtLeast(0L)
        val events = eventSource.queryEvents(beginTime, nowMs)
        if (events == null) {
            clear()
            return ForegroundAppState.None
        }
        processBatch(events, beginTime, nowMs)
        return currentState()
    }

    fun clear() {
        activeActivities.clear()
        seenEventCounts.clear()
        lastQueryTimeMs = null
        lastEventTimestampMs = null
    }

    fun currentState(): ForegroundAppState {
        val distinctPackages = activeActivities.keys
            .map { it.packageName }
            .filter { it.isNotBlank() }
            .toSet()

        return when (distinctPackages.size) {
            0 -> ForegroundAppState.None
            1 -> ForegroundAppState.Confident(distinctPackages.first())
            else -> ForegroundAppState.Ambiguous
        }
    }

    private fun processBatch(
        rawEvents: List<TrackedUsageEvent>,
        beginTime: Long,
        nowMs: Long
    ) {
        val chronological = rawEvents.sortedBy { it.timeStamp }
        val batchCounts = HashMap<EventKey, Int>()

        for (event in chronological) {
            val key = EventKey(
                timeStamp = event.timeStamp,
                eventType = event.eventType,
                packageName = event.packageName,
                className = event.className
            )
            val occurrenceInBatch = (batchCounts[key] ?: 0) + 1
            batchCounts[key] = occurrenceInBatch

            val alreadySeenCount = seenEventCounts[key] ?: 0
            if (occurrenceInBatch <= alreadySeenCount) {
                continue
            }

            applyEvent(event)

            val prevMaxTs = lastEventTimestampMs
            if (prevMaxTs == null || event.timeStamp > prevMaxTs) {
                lastEventTimestampMs = event.timeStamp
            }
        }

        // Prune old deduplication entries outside the upcoming overlap window and merge new counts
        val pruneCutoff = beginTime
        val iterator = seenEventCounts.entries.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().key.timeStamp < pruneCutoff) {
                iterator.remove()
            }
        }
        for ((key, count) in batchCounts) {
            if (key.timeStamp >= pruneCutoff) {
                val existing = seenEventCounts[key] ?: 0
                if (count > existing) {
                    seenEventCounts[key] = count
                }
            }
        }

        lastQueryTimeMs = nowMs
    }

    private fun applyEvent(event: TrackedUsageEvent) {
        if (isClearStateEvent(event.eventType, sdkInt)) {
            activeActivities.clear()
            return
        }

        if (isResumedEvent(event.eventType, sdkInt)) {
            activeActivities[ActivityKey(event.packageName, event.className)] = event.timeStamp
            return
        }

        if (isPausedOrStoppedEvent(event.eventType, sdkInt)) {
            if (event.className.isNotEmpty()) {
                activeActivities.remove(ActivityKey(event.packageName, event.className))
            } else {
                val iter = activeActivities.keys.iterator()
                while (iter.hasNext()) {
                    if (iter.next().packageName == event.packageName) {
                        iter.remove()
                    }
                }
            }
        }
    }

    companion object {
        const val POLL_INTERVAL_MS = 500L
        const val DEFAULT_OVERLAP_WINDOW_MS = 2_000L
        const val DEFAULT_STARTUP_LOOKBACK_MS = 5 * 60 * 1000L

        @android.annotation.SuppressLint("InlinedApi")
        @Suppress("DEPRECATION")
        fun isResumedEvent(eventType: Int, sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
            return if (sdkInt >= Build.VERSION_CODES.Q) {
                eventType == UsageEvents.Event.ACTIVITY_RESUMED
            } else {
                eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            }
        }

        @android.annotation.SuppressLint("InlinedApi")
        @Suppress("DEPRECATION")
        fun isPausedOrStoppedEvent(eventType: Int, sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
            return if (sdkInt >= Build.VERSION_CODES.Q) {
                eventType == UsageEvents.Event.ACTIVITY_PAUSED ||
                    eventType == UsageEvents.Event.ACTIVITY_STOPPED
            } else {
                eventType == UsageEvents.Event.MOVE_TO_BACKGROUND
            }
        }

        @android.annotation.SuppressLint("InlinedApi")
        fun isClearStateEvent(eventType: Int, sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
            val screenOrKeyguard = sdkInt >= Build.VERSION_CODES.P && (
                eventType == UsageEvents.Event.SCREEN_NON_INTERACTIVE ||
                    eventType == UsageEvents.Event.KEYGUARD_SHOWN
                )
            val shutdown = sdkInt >= Build.VERSION_CODES.Q &&
                eventType == UsageEvents.Event.DEVICE_SHUTDOWN
            return screenOrKeyguard || shutdown
        }
    }
}
