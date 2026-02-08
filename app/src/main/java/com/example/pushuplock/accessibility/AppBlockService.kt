package com.example.pushuplock.accessibility

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.pushuplock.overlay.LockOverlay
import com.example.pushuplock.data.SharedPreferencesManager

class AppBlockService : AccessibilityService() {

    private lateinit var lockOverlay: LockOverlay
    private lateinit var prefsManager: SharedPreferencesManager
    
    private var currentForegroundPackage: String? = null
    private val handler = Handler(Looper.getMainLooper())
    
    private val checkStatusRunnable = object : Runnable {
        override fun run() {
            val root = rootInActiveWindow
            val activePackage = root?.packageName?.toString() ?: currentForegroundPackage
            
            if (activePackage != null) {
                if (activePackage == packageName) {
                    // Only remove the overlay if we are NOT currently looking at the overlay itself
                    // This prevents flashing when the overlay takes focus.
                    if (!isOverlayShowingOnScreen(root)) {
                        lockOverlay.remove()
                    }
                } else if (isPackageBlocked(activePackage)) {
                    if (prefsManager.isUnlocked()) {
                        prefsManager.consumeTime(1000)
                        
                        if (prefsManager.isUnlocked()) {
                            lockOverlay.remove()
                        } else {
                            lockOverlay.show()
                        }
                    } else {
                        lockOverlay.show()
                    }
                } else {
                    // Not a blocked app and not our app
                    lockOverlay.remove()
                }
            }
            handler.postDelayed(this, 1000)
        }
    }

    private fun isOverlayShowingOnScreen(root: AccessibilityNodeInfo?): Boolean {
        if (root == null) return false
        // Search for the button ID that only exists in our lock overlay
        val nodes = root.findAccessibilityNodeInfosByViewId("$packageName:id/btn_open_main")
        val isShowing = nodes?.isNotEmpty() == true
        nodes?.forEach { it.recycle() }
        return isShowing
    }

    override fun onCreate() {
        super.onCreate()
        prefsManager = SharedPreferencesManager(this)
        lockOverlay = LockOverlay(this)
        handler.post(checkStatusRunnable)
    }

    private fun isPackageBlocked(packageName: String): Boolean {
        val blockedPackages = prefsManager.getBlockedApps()
        return blockedPackages.contains(packageName)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString() ?: return
        
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> {
                
                if (packageName == "android" || packageName == "com.android.systemui") return

                currentForegroundPackage = packageName
                
                if (packageName == this.packageName) {
                    if (!isOverlayShowingOnScreen(rootInActiveWindow)) {
                        lockOverlay.remove()
                    }
                } else if (isPackageBlocked(packageName)) {
                    if (!prefsManager.isUnlocked()) {
                        lockOverlay.show()
                    }
                } else {
                    lockOverlay.remove()
                }
            }
        }
    }

    override fun onInterrupt() {
        lockOverlay.remove()
    }
    
    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(checkStatusRunnable)
        lockOverlay.remove()
    }
}
