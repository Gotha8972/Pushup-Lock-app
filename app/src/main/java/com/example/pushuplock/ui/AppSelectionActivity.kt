package com.example.pushuplock.ui

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.pushuplock.R
import com.example.pushuplock.data.AppInfo
import com.example.pushuplock.data.SharedPreferencesManager
import com.example.pushuplock.monitor.AppExclusionPolicy
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppSelectionActivity : AppCompatActivity() {

    private lateinit var toolbar: MaterialToolbar
    private lateinit var recyclerView: RecyclerView
    private lateinit var progressLoading: CircularProgressIndicator
    private lateinit var tvEmptyState: TextView
    private lateinit var btnSave: Button
    private lateinit var toggleListMode: MaterialButtonToggleGroup
    private lateinit var btnTabBlocked: MaterialButton
    private lateinit var btnTabAlwaysAllowed: MaterialButton
    private lateinit var tvTabDescription: TextView
    private lateinit var etSearchApps: TextInputEditText
    private lateinit var adapter: AppAdapter

    private val allApps = mutableListOf<AppInfo>()
    private var currentMode = AppAdapter.Mode.BLOCKED
    private var currentQuery = ""
    private var isAppsLoaded = false

    private var initialBlockedApps: Set<String> = emptySet()
    private var initialAlwaysAllowedApps: Set<String> = emptySet()

    private lateinit var prefsManager: SharedPreferencesManager
    private lateinit var exclusionPolicy: AppExclusionPolicy

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_app_selection)
        configureSystemBars()
        applyEdgeToEdgeInsets()

        toolbar = findViewById(R.id.toolbar_app_selection)
        recyclerView = findViewById(R.id.recycler_view_apps)
        progressLoading = findViewById(R.id.progress_loading)
        tvEmptyState = findViewById(R.id.tv_empty_state)
        btnSave = findViewById(R.id.btn_save)
        toggleListMode = findViewById(R.id.toggle_list_mode)
        btnTabBlocked = findViewById(R.id.btn_tab_blocked)
        btnTabAlwaysAllowed = findViewById(R.id.btn_tab_always_allowed)
        tvTabDescription = findViewById(R.id.tv_tab_description)
        etSearchApps = findViewById(R.id.et_search_apps)

        toolbar.setNavigationOnClickListener { finish() }

        prefsManager = SharedPreferencesManager(this)
        exclusionPolicy = AppExclusionPolicy(this)

        adapter = AppAdapter {
            updateCounts()
        }
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        if (intent.getStringExtra(EXTRA_INITIAL_MODE) == MODE_ALWAYS_ALLOWED) {
            currentMode = AppAdapter.Mode.ALWAYS_ALLOWED
            toggleListMode.check(R.id.btn_tab_always_allowed)
        } else {
            currentMode = AppAdapter.Mode.BLOCKED
            toggleListMode.check(R.id.btn_tab_blocked)
        }

        toggleListMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            currentMode = if (checkedId == R.id.btn_tab_always_allowed) {
                AppAdapter.Mode.ALWAYS_ALLOWED
            } else {
                AppAdapter.Mode.BLOCKED
            }
            updateTabDescription()
            applyFilter()
        }

        etSearchApps.doAfterTextChanged { text ->
            currentQuery = text?.toString()?.trim().orEmpty()
            applyFilter()
        }

        updateTabDescription()
        loadApps()

        btnSave.setOnClickListener {
            saveSelection()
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
        val toolbarView = findViewById<View>(R.id.toolbar_app_selection)
        val bottomBar = findViewById<View>(R.id.bottom_bar)
        val initialToolbarTop = toolbarView.paddingTop
        val initialBottomBarBottom = bottomBar.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.app_selection_root)) { _, windowInsets ->
            val bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            toolbarView.updatePadding(top = initialToolbarTop + bars.top)
            bottomBar.updatePadding(bottom = initialBottomBarBottom + bars.bottom)
            windowInsets
        }
    }

    private fun updateTabDescription() {
        tvTabDescription.text = if (currentMode == AppAdapter.Mode.ALWAYS_ALLOWED) {
            "Add banking, payment, or essential apps to Always Allowed. They are never blocked."
        } else {
            "Select apps to block. Always Allowed and system apps take precedence over blocked."
        }
    }

    private fun loadApps() {
        isAppsLoaded = false
        progressLoading.visibility = View.VISIBLE
        tvEmptyState.visibility = View.GONE
        recyclerView.visibility = View.INVISIBLE

        lifecycleScope.launch(Dispatchers.IO) {
            val pm = packageManager
            val installedApps = pm.getInstalledPackages(PackageManager.GET_META_DATA)
            val systemExcluded = exclusionPolicy.refreshSystemExclusions()
            initialBlockedApps = prefsManager.getBlockedApps()
            initialAlwaysAllowedApps = prefsManager.getAlwaysAllowedApps()

            val apps = installedApps.filter { packageInfo ->
                val appInfo = packageInfo.applicationInfo
                val pkg = packageInfo.packageName
                appInfo != null &&
                    !systemExcluded.contains(pkg) &&
                    (
                        (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) == 0 ||
                            (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                        )
            }.map { packageInfo ->
                val appInfo = packageInfo.applicationInfo!!
                val pkg = packageInfo.packageName
                val name = appInfo.loadLabel(pm).toString()
                val icon = appInfo.loadIcon(pm)
                val isAlwaysAllowed = initialAlwaysAllowedApps.contains(pkg)
                val isBlocked = !isAlwaysAllowed && initialBlockedApps.contains(pkg)
                AppInfo(
                    name = name,
                    packageName = pkg,
                    icon = icon,
                    isBlocked = isBlocked,
                    isAlwaysAllowed = isAlwaysAllowed
                )
            }.sortedBy { it.name.lowercase() }

            withContext(Dispatchers.Main) {
                allApps.clear()
                allApps.addAll(apps)
                isAppsLoaded = true
                progressLoading.visibility = View.GONE
                recyclerView.visibility = View.VISIBLE
                updateCounts()
                applyFilter()
            }
        }
    }

    private fun updateCounts() {
        val (selectedBlocked, selectedAlwaysAllowed) = computeEffectiveLists()
        val blockedCount = selectedBlocked.size
        val allowedCount = selectedAlwaysAllowed.size
        btnTabBlocked.text = "Blocked ($blockedCount)"
        btnTabAlwaysAllowed.text = "Always Allowed ($allowedCount)"
        toolbar.subtitle = "$blockedCount blocked • $allowedCount always allowed"
    }

    private fun applyFilter() {
        val filtered = if (currentQuery.isEmpty()) {
            allApps.toList()
        } else {
            val queryLower = currentQuery.lowercase()
            allApps.filter {
                it.name.lowercase().contains(queryLower) ||
                    it.packageName.lowercase().contains(queryLower)
            }
        }
        adapter.update(filtered, currentMode)

        if (isAppsLoaded) {
            tvEmptyState.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
            recyclerView.visibility = if (filtered.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun computeEffectiveLists(): Pair<Set<String>, Set<String>> {
        val displayedPackages = allApps.map { it.packageName }.toSet()
        val preservedAlwaysAllowed = initialAlwaysAllowedApps - displayedPackages
        val preservedBlocked = initialBlockedApps - displayedPackages

        val selectedAlwaysAllowed = preservedAlwaysAllowed +
            allApps.filter { it.isAlwaysAllowed }.map { it.packageName }.toSet()
        val selectedBlocked = (
            preservedBlocked +
                allApps.filter { it.isBlocked }.map { it.packageName }.toSet()
            ) - selectedAlwaysAllowed

        return selectedBlocked to selectedAlwaysAllowed
    }

    private fun saveSelection() {
        val (selectedBlocked, selectedAlwaysAllowed) = computeEffectiveLists()
        prefsManager.saveAppLists(selectedBlocked, selectedAlwaysAllowed)
        Toast.makeText(this, "Selection Saved", Toast.LENGTH_SHORT).show()
        finish()
    }

    companion object {
        const val EXTRA_INITIAL_MODE = "extra_initial_mode"
        const val MODE_BLOCKED = "blocked"
        const val MODE_ALWAYS_ALLOWED = "always_allowed"
    }
}
