package com.example.pushuplock.ui

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.pushuplock.R
import com.example.pushuplock.data.AppInfo
import com.example.pushuplock.data.SharedPreferencesManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppSelectionActivity : AppCompatActivity() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var btnSave: Button
    private lateinit var adapter: AppAdapter
    private val appList = mutableListOf<AppInfo>()
    private lateinit var prefsManager: SharedPreferencesManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_app_selection)

        recyclerView = findViewById(R.id.recycler_view_apps)
        btnSave = findViewById(R.id.btn_save)
        prefsManager = SharedPreferencesManager(this)

        recyclerView.layoutManager = LinearLayoutManager(this)
        
        loadApps()

        btnSave.setOnClickListener {
            saveSelection()
        }
    }

    private fun loadApps() {
        CoroutineScope(Dispatchers.IO).launch {
            val pm = packageManager
            val installedApps = pm.getInstalledPackages(PackageManager.GET_META_DATA)
            val blockedApps = prefsManager.getBlockedApps()

            val apps = installedApps.filter { packageInfo ->
                val appInfo = packageInfo.applicationInfo
                appInfo != null && (
                    (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) == 0 || 
                    (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                )
            }.map { packageInfo ->
                val appInfo = packageInfo.applicationInfo!!
                val name = appInfo.loadLabel(pm).toString()
                val icon = appInfo.loadIcon(pm)
                val isSelected = blockedApps.contains(packageInfo.packageName)
                AppInfo(name, packageInfo.packageName, icon, isSelected)
            }.sortedBy { it.name }

            withContext(Dispatchers.Main) {
                appList.clear()
                appList.addAll(apps)
                adapter = AppAdapter(appList)
                recyclerView.adapter = adapter
            }
        }
    }

    private fun saveSelection() {
        val selectedPackages = appList.filter { it.isSelected }.map { it.packageName }.toSet()
        prefsManager.saveBlockedApps(selectedPackages)
        Toast.makeText(this, "Selection Saved", Toast.LENGTH_SHORT).show()
        finish()
    }
}
