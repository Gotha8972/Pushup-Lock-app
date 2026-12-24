package com.example.pushuplock.service

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.MutableLiveData
import com.example.pushuplock.R
import com.example.pushuplock.data.SharedPreferencesManager
import com.example.pushuplock.monitor.AndroidUsageEventSource
import com.example.pushuplock.monitor.AppExclusionPolicy
import com.example.pushuplock.monitor.BlockingDecisionEngine
import com.example.pushuplock.monitor.ForegroundAppTracker
import com.example.pushuplock.monitor.MonitoringInputs
import com.example.pushuplock.monitor.PermissionHelper
import com.example.pushuplock.overlay.LockOverlay
import com.example.pushuplock.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppMonitorService : Service() {

    private lateinit var prefsManager: SharedPreferencesManager
    private lateinit var lockOverlay: LockOverlay
    private lateinit var exclusionPolicy: AppExclusionPolicy
    private lateinit var foregroundAppTracker: ForegroundAppTracker
    private lateinit var powerManager: PowerManager
    private lateinit var keyguardManager: KeyguardManager

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val trackerLock = Any()
    private var monitorJob: Job? = null

    @Volatile
    private var lastDeductionElapsedMs: Long? = null

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    stopPollingLoop()
                    clearTrackerAndOverlay()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    if (intent.action == Intent.ACTION_USER_PRESENT) {
                        serviceScope.launch {
                            exclusionPolicy.refreshSystemExclusions()
                        }
                    }
                    if (powerManager.isInteractive) {
                        startPollingLoopIfNeeded()
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefsManager = SharedPreferencesManager(this)
        lockOverlay = LockOverlay(this)
        exclusionPolicy = AppExclusionPolicy(this)
        foregroundAppTracker = ForegroundAppTracker(AndroidUsageEventSource(this))
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(screenStateReceiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()

        prefsManager.setPausedForBanking(false)
        prefsManager.setBlockingEnabled(true)

        isServiceRunning.postValue(true)
        serviceScope.launch {
            exclusionPolicy.refreshSystemExclusions()
        }
        if (powerManager.isInteractive) {
            startPollingLoopIfNeeded()
        } else {
            clearTrackerAndOverlay()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopPollingLoop()
        try {
            unregisterReceiver(screenStateReceiver)
        } catch (_: IllegalArgumentException) {
            // Receiver was not registered
        }
        lastDeductionElapsedMs = null
        synchronized(trackerLock) {
            foregroundAppTracker.clear()
        }
        lockOverlay.remove()
        serviceScope.cancel()
        isServiceRunning.postValue(false)
        super.onDestroy()
    }

    private fun startForegroundNotification() {
        createNotificationChannel()
        val notification = buildNotification()
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_CODE_OPEN,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.monitor_notification_title))
            .setContentText(getString(R.string.monitor_notification_text))
            .setSmallIcon(R.drawable.ic_lock)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPendingIntent)
            .addAction(
                0,
                getString(R.string.monitor_action_open),
                openPendingIntent
            )
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "App Blocking Monitor",
            NotificationManager.IMPORTANCE_LOW
        )
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    private fun startPollingLoopIfNeeded() {
        if (monitorJob?.isActive == true) return
        monitorJob = serviceScope.launch {
            if (powerManager.isInteractive &&
                !keyguardManager.isKeyguardLocked &&
                PermissionHelper.hasUsageAccessPermission(this@AppMonitorService)
            ) {
                synchronized(trackerLock) {
                    foregroundAppTracker.initialize(System.currentTimeMillis())
                }
            }

            while (isActive) {
                if (!powerManager.isInteractive) {
                    clearTrackerAndOverlay()
                    break
                }

                runMonitoringCycle()
                delay(ForegroundAppTracker.POLL_INTERVAL_MS)
            }
        }
    }

    private fun stopPollingLoop() {
        monitorJob?.cancel()
        monitorJob = null
    }

    private fun clearTrackerAndOverlay() {
        lastDeductionElapsedMs = null
        synchronized(trackerLock) {
            foregroundAppTracker.clear()
        }
        lockOverlay.remove()
    }

    private suspend fun runMonitoringCycle() {
        val hasUsageAccess = PermissionHelper.hasUsageAccessPermission(this)
        val hasOverlayPermission = PermissionHelper.hasOverlayPermission(this)
        val isScreenInteractive = powerManager.isInteractive
        val isDeviceLocked = keyguardManager.isKeyguardLocked

        if (!hasUsageAccess ||
            !hasOverlayPermission ||
            !isScreenInteractive ||
            isDeviceLocked
        ) {
            lastDeductionElapsedMs = null
            synchronized(trackerLock) {
                foregroundAppTracker.clear()
            }
            withContext(Dispatchers.Main.immediate) {
                lockOverlay.remove()
            }
            return
        }

        val foregroundState = synchronized(trackerLock) {
            foregroundAppTracker.poll(System.currentTimeMillis())
        }

        val blockedApps = prefsManager.getBlockedApps()
        val alwaysAllowedApps = prefsManager.getAlwaysAllowedApps()
        val systemExcludedApps = exclusionPolicy.getSystemExcludedPackages()

        val initialDecision = BlockingDecisionEngine.evaluate(
            MonitoringInputs(
                blockingEnabled = true,
                hasUsageAccess = hasUsageAccess,
                hasOverlayPermission = hasOverlayPermission,
                isScreenInteractive = isScreenInteractive,
                isDeviceLocked = isDeviceLocked,
                foregroundState = foregroundState,
                blockedApps = blockedApps,
                alwaysAllowedApps = alwaysAllowedApps,
                systemExcludedApps = systemExcludedApps,
                remainingUnlockTimeMs = prefsManager.getRemainingTimeMs()
            )
        )

        var shouldShowOverlay = initialDecision.shouldShowOverlay

        if (initialDecision.shouldDeductTime) {
            val overlayAbsent = withContext(Dispatchers.Main.immediate) { !lockOverlay.isShowing() }
            if (overlayAbsent) {
                val nowElapsed = SystemClock.elapsedRealtime()
                val previousElapsed = lastDeductionElapsedMs
                if (previousElapsed != null) {
                    val deltaMs = (nowElapsed - previousElapsed).coerceAtLeast(0L)
                    val newRemaining = if (deltaMs > 0L) {
                        prefsManager.consumeTime(deltaMs)
                    } else {
                        prefsManager.getRemainingTimeMs()
                    }
                    lastDeductionElapsedMs = nowElapsed
                    if (newRemaining <= 0L) {
                        val postDecision = BlockingDecisionEngine.evaluate(
                            MonitoringInputs(
                                blockingEnabled = true,
                                hasUsageAccess = PermissionHelper.hasUsageAccessPermission(this),
                                hasOverlayPermission = PermissionHelper.hasOverlayPermission(this),
                                isScreenInteractive = powerManager.isInteractive,
                                isDeviceLocked = keyguardManager.isKeyguardLocked,
                                foregroundState = foregroundState,
                                blockedApps = prefsManager.getBlockedApps(),
                                alwaysAllowedApps = prefsManager.getAlwaysAllowedApps(),
                                systemExcludedApps = exclusionPolicy.getSystemExcludedPackages(),
                                remainingUnlockTimeMs = newRemaining
                            )
                        )
                        shouldShowOverlay = postDecision.shouldShowOverlay
                        if (shouldShowOverlay) {
                            lastDeductionElapsedMs = null
                        }
                    }
                } else {
                    lastDeductionElapsedMs = nowElapsed
                }
            } else {
                lastDeductionElapsedMs = null
            }
        } else {
            lastDeductionElapsedMs = null
        }

        withContext(Dispatchers.Main.immediate) {
            if (shouldShowOverlay) {
                lockOverlay.show()
            } else {
                lockOverlay.remove()
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "AppMonitorChannel"
        const val NOTIFICATION_ID = 2
        private const val REQUEST_CODE_OPEN = 101

        val isServiceRunning = MutableLiveData(false)
    }
}
