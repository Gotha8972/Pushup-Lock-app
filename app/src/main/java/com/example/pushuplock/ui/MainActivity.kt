package com.example.pushuplock.ui

import android.Manifest
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import com.example.pushuplock.R
import com.example.pushuplock.camera.CameraManager
import com.example.pushuplock.data.SharedPreferencesManager
import com.example.pushuplock.logic.PushUpCounter
import com.example.pushuplock.monitor.PermissionHelper
import com.example.pushuplock.overlay.LockOverlay
import com.example.pushuplock.pose.PoseAnalyzer
import com.example.pushuplock.service.AppMonitorService
import com.example.pushuplock.service.PushUpService
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var unlockStatus: TextView
    private lateinit var tvUnlockBadge: TextView
    private lateinit var tvUnlockHint: TextView
    private lateinit var tvSummaryBlocked: TextView
    private lateinit var tvSummaryAllowed: TextView

    private lateinit var layoutSetup: View
    private lateinit var btnPermissions: View
    private lateinit var btnUsageAccess: View
    private lateinit var btnSelectApps: View
    private lateinit var btnAllowedApps: View
    private lateinit var btnManagePin: View
    private lateinit var tvPinSubtitle: TextView
    private lateinit var tvPinStatus: TextView
    private lateinit var btnStartChallenge: View
    private lateinit var btnStopChallenge: View
    private lateinit var textCount: TextView
    private lateinit var cameraPreview: PreviewView
    private lateinit var cameraCard: MaterialCardView
    private lateinit var toggleDifficulty: MaterialButtonToggleGroup
    private lateinit var tvDifficultyHint: TextView

    private lateinit var tvBlockingStatus: TextView

    private lateinit var prefsManager: SharedPreferencesManager
    private var cameraManager: CameraManager? = null
    private var pushUpCounter: PushUpCounter? = null

    private val handler = Handler(Looper.getMainLooper())
    private val updateTimeRunnable = object : Runnable {
        override fun run() {
            updateUnlockStatus()
            handler.postDelayed(this, 1000)
        }
    }

    private val multiplePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val cameraGranted = permissions[Manifest.permission.CAMERA] == true ||
            PermissionHelper.hasCameraPermission(this)
        if (cameraGranted) {
            checkOverlayPermission()
        } else {
            Toast.makeText(this, "Camera permission required", Toast.LENGTH_SHORT).show()
        }
        checkAllPermissions()
    }

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        checkAllPermissions()
        ensureBlockingActive()
        updateBlockingUi()
    }

    private val usageAccessLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        checkAllPermissions()
        ensureBlockingActive()
        updateBlockingUi()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)
        configureSystemBars()
        applyEdgeToEdgeInsets()

        prefsManager = SharedPreferencesManager(this)

        unlockStatus = findViewById(R.id.unlock_status)
        tvUnlockBadge = findViewById(R.id.tv_unlock_badge)
        tvUnlockHint = findViewById(R.id.tv_unlock_hint)
        tvSummaryBlocked = findViewById(R.id.tv_summary_blocked)
        tvSummaryAllowed = findViewById(R.id.tv_summary_allowed)

        layoutSetup = findViewById(R.id.layout_setup)
        btnPermissions = findViewById(R.id.btn_permissions)
        btnUsageAccess = findViewById(R.id.btn_usage_access)
        btnSelectApps = findViewById(R.id.btn_select_apps)
        btnAllowedApps = findViewById(R.id.btn_allowed_apps)
        btnManagePin = findViewById(R.id.btn_manage_pin)
        tvPinSubtitle = findViewById(R.id.tv_pin_subtitle)
        tvPinStatus = findViewById(R.id.tv_pin_status)
        btnStartChallenge = findViewById(R.id.btn_start_challenge)
        btnStopChallenge = findViewById(R.id.btn_stop_challenge)
        textCount = findViewById(R.id.text_count)
        cameraPreview = findViewById(R.id.camera_preview)
        cameraCard = findViewById(R.id.camera_card)
        toggleDifficulty = findViewById(R.id.toggle_difficulty)
        tvDifficultyHint = findViewById(R.id.tv_difficulty_hint)

        tvBlockingStatus = findViewById(R.id.tv_blocking_status)

        setupDifficultyToggle()
        updateSummaryStats()
        updatePinUi()

        btnPermissions.setOnClickListener {
            checkAndRequestPermissions()
        }

        btnUsageAccess.setOnClickListener {
            usageAccessLauncher.launch(PermissionHelper.createUsageAccessSettingsIntent())
        }

        btnSelectApps.setOnClickListener {
            openAppSelection(AppSelectionActivity.MODE_BLOCKED)
        }

        btnAllowedApps.setOnClickListener {
            openAppSelection(AppSelectionActivity.MODE_ALWAYS_ALLOWED)
        }

        btnManagePin.setOnClickListener {
            PinDialogHelper.showManagePinDialog(this, prefsManager) {
                updatePinUi()
            }
        }

        btnStartChallenge.setOnClickListener {
            startChallenge()
        }

        btnStopChallenge.setOnClickListener {
            stopChallenge()
        }

        PushUpService.pushUpCount.observe(this) { count ->
            textCount.text = "Session: $count"
        }

        AppMonitorService.isServiceRunning.observe(this) {
            updateBlockingUi()
        }

        handleOverlayLaunchIntent(intent)
        handler.post(updateTimeRunnable)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOverlayLaunchIntent(intent)
    }

    private fun handleOverlayLaunchIntent(launchIntent: Intent?) {
        if (launchIntent?.getBooleanExtra(LockOverlay.EXTRA_START_WORKOUT, false) == true) {
            launchIntent.removeExtra(LockOverlay.EXTRA_START_WORKOUT)
            if (PushUpService.isServiceRunning.value != true &&
                cameraManager == null &&
                PermissionHelper.hasCameraPermission(this)
            ) {
                startChallenge()
            }
        }
    }

    private fun openAppSelection(mode: String) {
        val listLabel = if (mode == AppSelectionActivity.MODE_ALWAYS_ALLOWED) {
            "always-allowed apps"
        } else {
            "blocked apps"
        }

        val launch = {
            val intent = Intent(this, AppSelectionActivity::class.java).apply {
                putExtra(AppSelectionActivity.EXTRA_INITIAL_MODE, mode)
            }
            startActivity(intent)
        }

        if (prefsManager.hasAppSelectionPin()) {
            PinDialogHelper.showVerifyPinDialog(
                activity = this,
                prefsManager = prefsManager,
                title = "Enter PIN",
                subtitle = "Enter your 4-digit PIN to manage $listLabel.",
                confirmLabel = "Unlock",
                onSuccess = launch
            )
        } else {
            PinDialogHelper.showCreatePinDialog(
                activity = this,
                prefsManager = prefsManager,
                title = "Create App List PIN",
                subtitle = "Set a 4-digit PIN before editing your $listLabel.",
                confirmLabel = "Save & Open",
                includeSecurityQuestion = true,
                onPinSet = {
                    updatePinUi()
                    launch()
                }
            )
        }
    }

    private fun updatePinUi() {
        val hasPin = prefsManager.hasAppSelectionPin()
        val hasRecovery = prefsManager.hasSecurityQuestion()
        if (hasPin) {
            tvPinSubtitle.text = if (hasRecovery) {
                "PIN active • Recovery question set"
            } else {
                "PIN active • Tap to add recovery question"
            }
            tvPinStatus.text = "Active"
            tvPinStatus.setTextColor(ContextCompat.getColor(this, R.color.status_active_text))
            tvPinStatus.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.status_active_bg)
            )
        } else {
            tvPinSubtitle.text = "Set a 4-digit PIN to lock your lists"
            tvPinStatus.text = "Not Set"
            tvPinStatus.setTextColor(ContextCompat.getColor(this, R.color.status_neutral_text))
            tvPinStatus.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.status_neutral_bg)
            )
        }
    }

    private fun configureSystemBars() {
        val isNightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isNightMode
            isAppearanceLightNavigationBars = !isNightMode
        }
    }

    private fun applyEdgeToEdgeInsets() {
        val appBar = findViewById<View>(R.id.app_bar)
        val mainScroll = findViewById<View>(R.id.main_scroll)
        val initialAppBarTop = appBar.paddingTop
        val initialScrollBottom = mainScroll.paddingBottom
        val initialScrollLeft = mainScroll.paddingLeft
        val initialScrollRight = mainScroll.paddingRight

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_root)) { _, windowInsets ->
            val bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            appBar.updatePadding(top = initialAppBarTop + bars.top)
            mainScroll.updatePadding(
                left = initialScrollLeft + bars.left,
                right = initialScrollRight + bars.right,
                bottom = initialScrollBottom + bars.bottom
            )
            windowInsets
        }
    }

    private fun setupDifficultyToggle() {
        val currentDifficulty = prefsManager.getDifficulty()
        val initialButtonId = when (currentDifficulty) {
            2 -> R.id.btn_diff_medium
            3 -> R.id.btn_diff_hard
            else -> R.id.btn_diff_easy
        }
        toggleDifficulty.check(initialButtonId)

        toggleDifficulty.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val difficulty = when (checkedId) {
                R.id.btn_diff_medium -> 2
                R.id.btn_diff_hard -> 3
                else -> 1
            }
            prefsManager.setDifficulty(difficulty)
            updateSummaryStats()
        }
    }

    private fun setDifficultyEnabled(enabled: Boolean) {
        toggleDifficulty.isEnabled = enabled
        for (i in 0 until toggleDifficulty.childCount) {
            toggleDifficulty.getChildAt(i).isEnabled = enabled
        }
    }

    private fun updateSummaryStats() {
        val blockedCount = prefsManager.getBlockedApps().size
        val allowedCount = prefsManager.getAlwaysAllowedApps().size
        val difficulty = prefsManager.getDifficulty()

        tvSummaryBlocked.text = blockedCount.toString()
        tvSummaryAllowed.text = allowedCount.toString()

        tvDifficultyHint.text = when (difficulty) {
            2 -> "2 reps = 1 min"
            3 -> "3 reps = 1 min"
            else -> "1 rep = 1 min"
        }
    }

    private fun updateUnlockStatus() {
        val remainingMillis = prefsManager.getRemainingTimeMs()
        if (remainingMillis > 0) {
            val seconds = (remainingMillis / 1000) % 60
            val minutes = (remainingMillis / (1000 * 60)) % 60
            val hours = (remainingMillis / (1000 * 60 * 60))

            val timeStr = String.format(Locale.getDefault(), "%02d:%02d:%02d", hours, minutes, seconds)
            unlockStatus.text = timeStr
            unlockStatus.setTextColor(ContextCompat.getColor(this, R.color.status_active_hero))

            tvUnlockBadge.text = "Unlocked"
            tvUnlockBadge.setTextColor(ContextCompat.getColor(this, R.color.status_active_hero))
            tvUnlockBadge.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.hero_surface_elevated)
            )
            tvUnlockHint.text = "Selected apps are open while your earned time lasts."
        } else {
            unlockStatus.text = "Locked"
            unlockStatus.setTextColor(ContextCompat.getColor(this, R.color.status_locked_hero))

            tvUnlockBadge.text = "Locked"
            tvUnlockBadge.setTextColor(ContextCompat.getColor(this, R.color.status_locked_hero))
            tvUnlockBadge.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.hero_surface_elevated)
            )
            tvUnlockHint.text = "Knock out a set to unlock your blocked apps."
        }
    }

    private fun ensureBlockingActive() {
        prefsManager.setPausedForBanking(false)
        prefsManager.setBlockingEnabled(true)

        val hasRequiredPermissions = PermissionHelper.hasUsageAccessPermission(this) &&
            PermissionHelper.hasOverlayPermission(this)

        if (hasRequiredPermissions && AppMonitorService.isServiceRunning.value != true) {
            try {
                val intent = Intent(this, AppMonitorService::class.java)
                ContextCompat.startForegroundService(this, intent)
            } catch (_: IllegalStateException) {
                // Will retry on next resume while activity is visible
            }
        }
    }

    private fun updateBlockingUi() {
        val isMonitorRunning = AppMonitorService.isServiceRunning.value == true
        val hasRequiredPermissions = PermissionHelper.hasUsageAccessPermission(this) &&
            PermissionHelper.hasOverlayPermission(this)

        when {
            !hasRequiredPermissions -> {
                tvBlockingStatus.text = "Setup Needed"
                tvBlockingStatus.setTextColor(ContextCompat.getColor(this, R.color.status_warning_text))
                tvBlockingStatus.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.status_warning_bg)
                )
            }
            isMonitorRunning -> {
                tvBlockingStatus.text = "Blocking On"
                tvBlockingStatus.setTextColor(ContextCompat.getColor(this, R.color.status_active_text))
                tvBlockingStatus.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.status_active_bg)
                )
            }
            else -> {
                tvBlockingStatus.text = "Starting..."
                tvBlockingStatus.setTextColor(ContextCompat.getColor(this, R.color.status_neutral_text))
                tvBlockingStatus.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.status_neutral_bg)
                )
            }
        }
    }

    private fun startChallenge() {
        if (!PermissionHelper.hasCameraPermission(this)) {
            Toast.makeText(this, "Camera permission required", Toast.LENGTH_SHORT).show()
            checkAndRequestPermissions()
            return
        }

        val serviceIntent = Intent(this, PushUpService::class.java)
        ContextCompat.startForegroundService(this, serviceIntent)

        btnStartChallenge.visibility = View.GONE
        btnStopChallenge.visibility = View.VISIBLE
        textCount.visibility = View.VISIBLE
        cameraCard.visibility = View.VISIBLE
        setDifficultyEnabled(false)

        PushUpService.pushUpCount.value = 0
        textCount.text = "Session: 0"

        pushUpCounter = PushUpCounter { count ->
            val current = PushUpService.pushUpCount.value ?: 0
            PushUpService.pushUpCount.postValue(current + count)
            prefsManager.addUnlockTime(count)
        }

        val poseAnalyzer = PoseAnalyzer(this, pushUpCounter!!)
        cameraManager = CameraManager(this, cameraPreview, this, poseAnalyzer)
        cameraManager?.startCamera()
    }

    private fun stopChallenge() {
        cameraManager?.stopCamera()
        cameraManager = null

        stopService(Intent(this, PushUpService::class.java))

        btnStartChallenge.visibility = View.VISIBLE
        btnStopChallenge.visibility = View.GONE
        textCount.visibility = View.GONE
        cameraCard.visibility = View.GONE
        setDifficultyEnabled(true)

        Toast.makeText(this, "Workout saved!", Toast.LENGTH_SHORT).show()
    }

    override fun onResume() {
        super.onResume()
        checkAllPermissions()
        ensureBlockingActive()
        updateUnlockStatus()
        updateBlockingUi()
        updateSummaryStats()
        updatePinUi()

        if (PushUpService.isServiceRunning.value == true) {
            btnStartChallenge.visibility = View.GONE
            btnStopChallenge.visibility = View.VISIBLE
            textCount.visibility = View.VISIBLE
            cameraCard.visibility = View.VISIBLE
            setDifficultyEnabled(false)

            if (cameraManager == null) {
                startChallenge()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(updateTimeRunnable)
    }

    private fun checkAndRequestPermissions() {
        val permissionsToRequest = mutableListOf<String>()
        if (!PermissionHelper.hasCameraPermission(this)) {
            permissionsToRequest.add(Manifest.permission.CAMERA)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !PermissionHelper.hasNotificationPermission(this)
        ) {
            permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (permissionsToRequest.isNotEmpty()) {
            multiplePermissionsLauncher.launch(permissionsToRequest.toTypedArray())
        } else {
            checkOverlayPermission()
        }
    }

    private fun checkOverlayPermission() {
        if (!PermissionHelper.hasOverlayPermission(this)) {
            overlayPermissionLauncher.launch(PermissionHelper.createOverlaySettingsIntent(packageName))
        } else {
            checkAllPermissions()
        }
    }

    private fun checkAllPermissions() {
        val cameraGranted = PermissionHelper.hasCameraPermission(this)
        val overlayGranted = PermissionHelper.hasOverlayPermission(this)
        val usageAccessGranted = PermissionHelper.hasUsageAccessPermission(this)

        if (cameraGranted && overlayGranted && usageAccessGranted) {
            layoutSetup.visibility = View.GONE
        } else {
            layoutSetup.visibility = View.VISIBLE
            btnPermissions.visibility = if (cameraGranted && overlayGranted) View.GONE else View.VISIBLE
            btnUsageAccess.visibility = if (usageAccessGranted) View.GONE else View.VISIBLE
        }
    }
}
