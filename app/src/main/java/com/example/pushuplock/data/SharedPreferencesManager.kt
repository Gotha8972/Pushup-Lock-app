package com.example.pushuplock.data

import android.content.Context
import android.content.SharedPreferences

class SharedPreferencesManager(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS_NAME = "pushuplock_prefs"
        private const val KEY_BLOCKED_APPS = "blocked_apps"
        private const val KEY_REMAINING_TIME_MS = "remaining_time_ms"
        private const val KEY_DIFFICULTY = "difficulty" // Number of pushups for 1 minute
    }

    fun saveBlockedApps(packageNames: Set<String>) {
        prefs.edit().putStringSet(KEY_BLOCKED_APPS, packageNames).apply()
    }

    fun getBlockedApps(): Set<String> {
        return prefs.getStringSet(KEY_BLOCKED_APPS, emptySet()) ?: emptySet()
    }

    fun addUnlockTime(pushups: Int) {
        val difficulty = getDifficulty()
        val currentRemaining = getRemainingTimeMs()
        
        // Calculate minutes based on difficulty
        // 1 pushup = 1/difficulty minutes
        // So pushups * (60000 / difficulty) ms
        val additionalMs = (pushups.toDouble() * (60000.0 / difficulty.toDouble())).toLong()
        
        prefs.edit().putLong(KEY_REMAINING_TIME_MS, currentRemaining + additionalMs).apply()
    }

    fun consumeTime(millis: Long) {
        val currentRemaining = getRemainingTimeMs()
        val newRemaining = (currentRemaining - millis).coerceAtLeast(0)
        prefs.edit().putLong(KEY_REMAINING_TIME_MS, newRemaining).apply()
    }

    fun isUnlocked(): Boolean {
        return getRemainingTimeMs() > 0
    }

    fun getRemainingTimeMs(): Long {
        return prefs.getLong(KEY_REMAINING_TIME_MS, 0)
    }
    
    fun setDifficulty(pushupsPerMinute: Int) {
        prefs.edit().putInt(KEY_DIFFICULTY, pushupsPerMinute).apply()
    }
    
    fun getDifficulty(): Int {
        return prefs.getInt(KEY_DIFFICULTY, 1) // Default 1 pushup = 1 minute
    }
}
