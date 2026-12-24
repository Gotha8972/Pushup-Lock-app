package com.example.pushuplock.overlay

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import com.example.pushuplock.R
import com.example.pushuplock.ui.MainActivity

class LockOverlay(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var overlayView: View? = null

    fun show(): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { showInternal() }
            return overlayView != null
        }
        return showInternal()
    }

    private fun showInternal(): Boolean {
        if (overlayView != null) return true // Safe repeated show()
        if (!Settings.canDrawOverlays(context)) {
            return false
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        // Wrap the context with the app theme so Material components can be inflated
        val themedContext = ContextThemeWrapper(context, R.style.Theme_PushUpLock)
        val view = LayoutInflater.from(themedContext).inflate(R.layout.overlay_lock, null)

        val btnOpenMain = view.findViewById<Button>(R.id.btn_open_main)
        btnOpenMain.setOnClickListener {
            launchMainForWorkout()
        }

        return try {
            windowManager.addView(view, params)
            overlayView = view
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to attach lock overlay", e)
            overlayView = null
            false
        }
    }

    private fun launchMainForWorkout() {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
            putExtra(EXTRA_START_WORKOUT, true)
        }

        var launched = false
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val options = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                    .toBundle()
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    REQUEST_CODE_OPEN_WORKOUT,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                pendingIntent.send(context, 0, null, null, null, null, options)
                launched = true
            } else {
                context.startActivity(intent)
                launched = true
            }
        } catch (e: Exception) {
            Log.e(TAG, "PendingIntent launch failed, trying direct startActivity", e)
            try {
                context.startActivity(intent)
                launched = true
            } catch (e2: Exception) {
                Log.e(TAG, "Failed to launch main activity from overlay", e2)
            }
        }

        if (launched) {
            mainHandler.post { removeInternal() }
        }
    }

    fun remove() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { removeInternal() }
            return
        }
        removeInternal()
    }

    private fun removeInternal() {
        val view = overlayView ?: return
        overlayView = null
        try {
            windowManager.removeViewImmediate(view)
        } catch (e: IllegalArgumentException) {
            // View was not attached to window manager
        } catch (e: Exception) {
            try {
                windowManager.removeView(view)
            } catch (ignored: Exception) {
                Log.e(TAG, "Failed to remove lock overlay", e)
            }
        }
    }

    fun isShowing(): Boolean {
        return overlayView != null
    }

    companion object {
        private const val TAG = "LockOverlay"
        private const val REQUEST_CODE_OPEN_WORKOUT = 201
        const val EXTRA_START_WORKOUT = "extra_start_workout"
    }
}
