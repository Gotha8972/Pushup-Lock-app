package com.example.pushuplock.monitor

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.telecom.TelecomManager

fun interface SystemExclusionsProvider {
    fun getSystemExcludedPackages(): Set<String>
}

class AndroidSystemExclusionsProvider(private val context: Context) : SystemExclusionsProvider {

    private val appContext = context.applicationContext

    override fun getSystemExcludedPackages(): Set<String> {
        val excluded = HashSet<String>(BASE_EXCLUDED_PACKAGES)
        excluded.add(appContext.packageName)

        val pm = appContext.packageManager

        // Launchers
        addResolvedPackages(
            pm,
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            excluded
        )

        // Settings & permission screens
        addResolvedPackages(pm, Intent(Settings.ACTION_SETTINGS), excluded)
        addResolvedPackages(pm, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS), excluded)
        addResolvedPackages(
            pm,
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${appContext.packageName}")),
            excluded
        )
        addResolvedPackages(
            pm,
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${appContext.packageName}")),
            excluded
        )

        addResolvedPackages(
            pm,
            Intent("android.content.pm.action.REQUEST_PERMISSIONS"),
            excluded
        )

        // Default dialer
        try {
            val telecomManager = appContext.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            telecomManager?.defaultDialerPackage?.takeIf { it.isNotBlank() }?.let {
                excluded.add(it)
            }
        } catch (_: Exception) {
            // Ignore
        }
        addResolvedPackages(pm, Intent(Intent.ACTION_DIAL), excluded)

        return excluded
    }

    private fun addResolvedPackages(
        pm: PackageManager,
        intent: Intent,
        target: MutableSet<String>
    ) {
        try {
            val defaultResolved = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            defaultResolved?.activityInfo?.packageName?.takeIf { it.isNotBlank() }?.let {
                target.add(it)
            }
            val allResolved = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            for (info in allResolved) {
                info.activityInfo?.packageName?.takeIf { it.isNotBlank() }?.let {
                    target.add(it)
                }
            }
        } catch (_: Exception) {
            // Ignore PackageManager errors on restricted queries
        }
    }

    companion object {
        val BASE_EXCLUDED_PACKAGES: Set<String> = setOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.server.telecom",
            "com.android.incallui"
        )
    }
}

class AppExclusionPolicy(
    private val systemExclusionsProvider: SystemExclusionsProvider
) {
    constructor(context: Context) : this(AndroidSystemExclusionsProvider(context))

    @Volatile
    private var cachedSystemExclusions: Set<String> = systemExclusionsProvider.getSystemExcludedPackages()

    fun refreshSystemExclusions(): Set<String> {
        val updated = systemExclusionsProvider.getSystemExcludedPackages()
        cachedSystemExclusions = updated
        return updated
    }

    fun getSystemExcludedPackages(): Set<String> = cachedSystemExclusions

    fun isSystemExcluded(packageName: String): Boolean {
        return cachedSystemExclusions.contains(packageName)
    }

    fun isAlwaysAllowed(packageName: String, userAlwaysAllowed: Set<String>): Boolean {
        return isSystemExcluded(packageName) || userAlwaysAllowed.contains(packageName)
    }

    fun isBlocked(
        packageName: String,
        blockedApps: Set<String>,
        userAlwaysAllowed: Set<String>
    ): Boolean {
        if (isAlwaysAllowed(packageName, userAlwaysAllowed)) return false
        return blockedApps.contains(packageName)
    }
}
