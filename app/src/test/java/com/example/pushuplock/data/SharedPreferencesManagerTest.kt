package com.example.pushuplock.data

import android.content.SharedPreferences
import com.example.pushuplock.monitor.AppExclusionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class SharedPreferencesManagerTest {

    private class InMemorySharedPreferences : SharedPreferences {
        private val map = HashMap<String, Any?>()
        private val lock = Any()

        override fun getAll(): MutableMap<String, *> = synchronized(lock) { HashMap(map) }
        override fun getString(key: String?, defValue: String?): String? =
            synchronized(lock) { map[key] as? String ?: defValue }

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            synchronized(lock) { (map[key] as? Set<String>)?.toMutableSet() ?: defValues }

        override fun getInt(key: String?, defValue: Int): Int =
            synchronized(lock) { map[key] as? Int ?: defValue }

        override fun getLong(key: String?, defValue: Long): Long =
            synchronized(lock) { map[key] as? Long ?: defValue }

        override fun getFloat(key: String?, defValue: Float): Float =
            synchronized(lock) { map[key] as? Float ?: defValue }

        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            synchronized(lock) { map[key] as? Boolean ?: defValue }

        override fun contains(key: String?): Boolean = synchronized(lock) { map.containsKey(key) }
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        private inner class EditorImpl : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
                if (key != null) pending[key] = values?.toSet()
            }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = REMOVED }
            override fun clear() = apply { clearAll = true }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                synchronized(lock) {
                    if (clearAll) map.clear()
                    for ((k, v) in pending) {
                        if (v === REMOVED) map.remove(k) else map[k] = v
                    }
                }
            }
        }

        private object REMOVED
    }

    @Test
    fun defaultAlwaysAllowedIncludesGooglePayIndiaAndPrecedenceIsEnforcedOnSave() {
        val prefs = InMemorySharedPreferences()
        val manager = SharedPreferencesManager(prefs)

        assertTrue(manager.getAlwaysAllowedApps().contains(SharedPreferencesManager.GOOGLE_PAY_INDIA_PACKAGE))

        // Attempt to save GPay India into blocked apps; it must be excluded
        manager.saveBlockedApps(setOf(SharedPreferencesManager.GOOGLE_PAY_INDIA_PACKAGE, "com.example.insta"))
        assertEquals(setOf("com.example.insta"), manager.getBlockedApps())

        // Adding a blocked app to always-allowed removes it from blocked
        manager.saveAlwaysAllowedApps(
            setOf(SharedPreferencesManager.GOOGLE_PAY_INDIA_PACKAGE, "com.example.insta")
        )
        assertTrue(manager.getBlockedApps().isEmpty())
    }

    @Test
    fun concurrentAddUnlockTimeAndConsumeTime_areSerializedWithoutLostUpdates() {
        val prefs = InMemorySharedPreferences()
        val manager1 = SharedPreferencesManager(prefs)
        val manager2 = SharedPreferencesManager(prefs)
        manager1.setDifficulty(1) // 1 pushup = 60,000 ms

        // Start with 100,000 ms
        manager1.addUnlockTime(10) // 600,000 ms

        val threads = 2
        val iterations = 500
        val latch = CountDownLatch(threads)
        val executor = Executors.newFixedThreadPool(threads)

        executor.submit {
            try {
                repeat(iterations) {
                    manager1.addUnlockTime(1) // +60,000 ms each
                }
            } finally {
                latch.countDown()
            }
        }
        executor.submit {
            try {
                repeat(iterations) {
                    manager2.consumeTime(500L) // -500 ms each
                }
            } finally {
                latch.countDown()
            }
        }

        latch.await()
        executor.shutdown()

        val expected = 600_000L + (iterations * 60_000L) - (iterations * 500L)
        assertEquals(expected, manager1.getRemainingTimeMs())
    }

    @Test
    fun exclusionPolicyAlwaysExcludesSystemAndUserAllowed() {
        val policy = AppExclusionPolicy {
            setOf("com.example.pushuplock", "com.android.systemui", "com.android.settings")
        }
        val userAllowed = setOf("com.google.android.apps.nbu.paisa.user", "com.my.bank")
        val blocked = setOf("com.my.bank", "com.android.settings", "com.example.game")

        assertFalse(policy.isBlocked("com.my.bank", blocked, userAllowed))
        assertFalse(policy.isBlocked("com.android.settings", blocked, userAllowed))
        assertTrue(policy.isBlocked("com.example.game", blocked, userAllowed))
    }

    @Test
    fun appSelectionPin_isStoredHashedWithSaltAndVerifiesCorrectly() {
        val prefs = InMemorySharedPreferences()
        val manager = SharedPreferencesManager(prefs)

        assertFalse(manager.hasAppSelectionPin())
        assertFalse(manager.verifyAppSelectionPin("1234"))

        manager.setAppSelectionPin("1234")
        assertTrue(manager.hasAppSelectionPin())
        assertTrue(manager.verifyAppSelectionPin("1234"))
        assertFalse(manager.verifyAppSelectionPin("4321"))
        assertFalse(manager.verifyAppSelectionPin("123"))
        assertFalse(manager.verifyAppSelectionPin("abcd"))

        // Plaintext PIN must never be persisted
        val storedValues = prefs.all.values.mapNotNull { it as? String }
        assertFalse(storedValues.contains("1234"))

        val firstSalt = prefs.getString("app_selection_pin_salt", null)
        val firstHash = prefs.getString("app_selection_pin_hash", null)

        // Setting the same PIN again uses a fresh random salt
        manager.setAppSelectionPin("1234")
        val secondSalt = prefs.getString("app_selection_pin_salt", null)
        val secondHash = prefs.getString("app_selection_pin_hash", null)
        assertTrue(firstSalt != secondSalt || firstHash != secondHash)
        assertTrue(manager.verifyAppSelectionPin("1234"))

        // Updating PIN invalidates the old PIN
        manager.setAppSelectionPin("9876")
        assertFalse(manager.verifyAppSelectionPin("1234"))
        assertTrue(manager.verifyAppSelectionPin("9876"))

        // Clearing removes both hash and salt
        manager.clearAppSelectionPin()
        assertFalse(manager.hasAppSelectionPin())
        assertFalse(manager.verifyAppSelectionPin("9876"))
        assertEquals(null, prefs.getString("app_selection_pin_salt", null))
        assertEquals(null, prefs.getString("app_selection_pin_hash", null))
    }

    @Test(expected = IllegalArgumentException::class)
    fun setAppSelectionPin_rejectsTooShortPin() {
        val manager = SharedPreferencesManager(InMemorySharedPreferences())
        manager.setAppSelectionPin("123")
    }

    @Test(expected = IllegalArgumentException::class)
    fun setAppSelectionPin_rejectsNonNumericPin() {
        val manager = SharedPreferencesManager(InMemorySharedPreferences())
        manager.setAppSelectionPin("12ab")
    }

    @Test
    fun securityQuestion_hashesNormalizedAnswerAndClearsWithPin() {
        val prefs = InMemorySharedPreferences()
        val manager = SharedPreferencesManager(prefs)

        assertFalse(manager.hasSecurityQuestion())
        assertEquals(null, manager.getSecurityQuestion())
        assertFalse(manager.verifySecurityAnswer("fluffy"))

        manager.setAppSelectionPin("1234")
        manager.setSecurityQuestion("  What was your first pet?  ", "  Fluffy ")

        assertTrue(manager.hasSecurityQuestion())
        assertEquals("What was your first pet?", manager.getSecurityQuestion())
        assertTrue(manager.verifySecurityAnswer("fluffy"))
        assertTrue(manager.verifySecurityAnswer("  FLUFFY  "))
        assertFalse(manager.verifySecurityAnswer("max"))

        // Plaintext answer must never be persisted
        val storedValues = prefs.all.values.mapNotNull { it as? String }
        assertFalse(storedValues.any { it.equals("fluffy", ignoreCase = true) })

        // Updating question invalidates old answer
        manager.setSecurityQuestion("What city were you born in?", "Mumbai")
        assertEquals("What city were you born in?", manager.getSecurityQuestion())
        assertFalse(manager.verifySecurityAnswer("fluffy"))
        assertTrue(manager.verifySecurityAnswer("mumbai"))

        // Clearing PIN also clears security question and answer hash/salt
        manager.clearAppSelectionPin()
        assertFalse(manager.hasAppSelectionPin())
        assertFalse(manager.hasSecurityQuestion())
        assertEquals(null, manager.getSecurityQuestion())
        assertFalse(manager.verifySecurityAnswer("mumbai"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun setSecurityQuestion_rejectsBlankQuestion() {
        val manager = SharedPreferencesManager(InMemorySharedPreferences())
        manager.setSecurityQuestion("   ", "answer")
    }

    @Test(expected = IllegalArgumentException::class)
    fun setSecurityQuestion_rejectsShortAnswer() {
        val manager = SharedPreferencesManager(InMemorySharedPreferences())
        manager.setSecurityQuestion("Favorite color?", "a")
    }
}
