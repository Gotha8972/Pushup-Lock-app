package com.example.pushuplock.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.example.pushuplock.R
import com.example.pushuplock.camera.CameraManager
import com.example.pushuplock.data.SharedPreferencesManager
import com.example.pushuplock.logic.PushUpCounter
import com.example.pushuplock.pose.PoseAnalyzer
import com.example.pushuplock.service.PushUpService
import com.google.android.material.card.MaterialCardView
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var unlockStatus: TextView
    private lateinit var layoutSetup: LinearLayout
    private lateinit var btnPermissions: View
    private lateinit var btnAccessibility: View
    private lateinit var btnSelectApps: View
    private lateinit var btnStartChallenge: View
    private lateinit var btnStopChallenge: View
    private lateinit var textCount: TextView
    private lateinit var cameraPreview: PreviewView
    private lateinit var cameraCard: MaterialCardView
    private lateinit var radioGroupDifficulty: RadioGroup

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
        if (permissions[Manifest.permission.CAMERA] == true) {
            checkOverlayPermission()
        } else {
            Toast.makeText(this, "Camera permission required", Toast.LENGTH_SHORT).show()
        }
    }
    
    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        checkAllPermissions()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefsManager = SharedPreferencesManager(this)

        statusText = findViewById(R.id.status_text)
        unlockStatus = findViewById(R.id.unlock_status)
        layoutSetup = findViewById(R.id.layout_setup)
        btnPermissions = findViewById(R.id.btn_permissions)
        btnAccessibility = findViewById(R.id.btn_accessibility)
        btnSelectApps = findViewById(R.id.btn_select_apps)
        btnStartChallenge = findViewById(R.id.btn_start_challenge)
        btnStopChallenge = findViewById(R.id.btn_stop_challenge)
        textCount = findViewById(R.id.text_count)
        cameraPreview = findViewById(R.id.camera_preview)
        cameraCard = findViewById(R.id.camera_card)
        radioGroupDifficulty = findViewById(R.id.radio_group_difficulty)

        setupDifficultyRadio()

        btnPermissions.setOnClickListener {
            checkAndRequestPermissions()
        }
        
        btnSelectApps.setOnClickListener {
            startActivity(Intent(this, AppSelectionActivity::class.java))
        }

        btnAccessibility.setOnClickListener {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            startActivity(intent)
        }

        btnStartChallenge.setOnClickListener {
            startChallenge()
        }

        btnStopChallenge.setOnClickListener {
            stopChallenge()
        }
        
        // Observe the count from the service. 
        PushUpService.pushUpCount.observe(this) { count ->
            textCount.text = "Session: $count"
        }

        handler.post(updateTimeRunnable)
    }

    private fun setupDifficultyRadio() {
        val currentDifficulty = prefsManager.getDifficulty()
        when (currentDifficulty) {
            1 -> findViewById<RadioButton>(R.id.radio_easy).isChecked = true
            2 -> findViewById<RadioButton>(R.id.radio_medium).isChecked = true
            3 -> findViewById<RadioButton>(R.id.radio_hard).isChecked = true
        }

        radioGroupDifficulty.setOnCheckedChangeListener { _, checkedId ->
            when (checkedId) {
                R.id.radio_easy -> prefsManager.setDifficulty(1)
                R.id.radio_medium -> prefsManager.setDifficulty(2)
                R.id.radio_hard -> prefsManager.setDifficulty(3)
            }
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
            unlockStatus.setTextColor(ContextCompat.getColor(this, R.color.purple_500))
        } else {
            unlockStatus.text = "Locked"
            unlockStatus.setTextColor(ContextCompat.getColor(this, android.R.color.holo_red_dark))
        }
    }

    private fun startChallenge() {
        // Start the service
        val serviceIntent = Intent(this, PushUpService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }

        btnStartChallenge.visibility = View.GONE
        btnStopChallenge.visibility = View.VISIBLE
        textCount.visibility = View.VISIBLE
        cameraCard.visibility = View.VISIBLE
        radioGroupDifficulty.isEnabled = false
        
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
        
        // Stop the service
        stopService(Intent(this, PushUpService::class.java))

        btnStartChallenge.visibility = View.VISIBLE
        btnStopChallenge.visibility = View.GONE
        textCount.visibility = View.GONE
        cameraCard.visibility = View.GONE
        radioGroupDifficulty.isEnabled = true
        
        Toast.makeText(this, "Workout saved!", Toast.LENGTH_SHORT).show()
    }

    override fun onResume() {
        super.onResume()
        checkAllPermissions()
        updateUnlockStatus()
        
        // Restore UI state if service is running
        if (PushUpService.isServiceRunning.value == true) {
            btnStartChallenge.visibility = View.GONE
            btnStopChallenge.visibility = View.VISIBLE
            textCount.visibility = View.VISIBLE
            cameraCard.visibility = View.VISIBLE
            radioGroupDifficulty.isEnabled = false
            
            // Re-initialize camera if needed
            if (cameraManager == null) {
                // This is a simplified restoration. In a real app, 
                // you might want to keep the camera session alive in the service.
                startChallenge() 
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(updateTimeRunnable)
    }

    private fun checkAndRequestPermissions() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            multiplePermissionsLauncher.launch(arrayOf(Manifest.permission.CAMERA))
        } else {
            checkOverlayPermission()
        }
    }

    private fun checkOverlayPermission() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            overlayPermissionLauncher.launch(intent)
        } else {
            checkAllPermissions()
        }
    }

    private fun checkAllPermissions() {
        val cameraGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val overlayGranted = Settings.canDrawOverlays(this)
        val accessibilityGranted = isAccessibilityServiceEnabled()
        
        if (cameraGranted && overlayGranted && accessibilityGranted) {
            layoutSetup.visibility = View.GONE
        } else {
            layoutSetup.visibility = View.VISIBLE
            btnPermissions.visibility = if (cameraGranted && overlayGranted) View.GONE else View.VISIBLE
            btnAccessibility.visibility = if (cameraGranted && overlayGranted && !accessibilityGranted) View.VISIBLE else View.GONE
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val accessibilityEnabled = try {
            Settings.Secure.getInt(
                applicationContext.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED
            )
        } catch (e: Settings.SettingNotFoundException) {
            0
        }

        if (accessibilityEnabled == 1) {
            val settingValue = Settings.Secure.getString(
                applicationContext.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
            if (settingValue != null) {
                val splitter = android.text.TextUtils.SimpleStringSplitter(':')
                splitter.setString(settingValue)
                while (splitter.hasNext()) {
                    val accessibilityService = splitter.next()
                    if (accessibilityService.contains(packageName) && 
                        accessibilityService.contains("AppBlockService")) {
                        return true
                    }
                }
            }
        }
        return false
    }
}
