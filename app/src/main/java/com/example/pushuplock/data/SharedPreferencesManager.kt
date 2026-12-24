package com.example.pushuplock.data

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import java.security.SecureRandom

class SharedPreferencesManager internal constructor(
    private val prefs: SharedPreferences
) {

    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    companion object {
        private const val PREFS_NAME = "pushuplock_prefs"
        private const val KEY_BLOCKED_APPS = "blocked_apps"
        private const val KEY_ALWAYS_ALLOWED_APPS = "always_allowed_apps"
        private const val KEY_REMAINING_TIME_MS = "remaining_time_ms"
        private const val KEY_DIFFICULTY = "difficulty" // Number of pushups for 1 minute
        private const val KEY_BLOCKING_ENABLED = "blocking_enabled"
        private const val KEY_PAUSED_FOR_BANKING = "paused_for_banking"
        private const val KEY_APP_SELECTION_PIN_HASH = "app_selection_pin_hash"
        private const val KEY_APP_SELECTION_PIN_SALT = "app_selection_pin_salt"
        private const val KEY_SECURITY_QUESTION = "app_selection_security_question"
        private const val KEY_SECURITY_ANSWER_HASH = "app_selection_security_answer_hash"
        private const val KEY_SECURITY_ANSWER_SALT = "app_selection_security_answer_salt"

        const val GOOGLE_PAY_INDIA_PACKAGE = "com.google.android.apps.nbu.paisa.user"
        val DEFAULT_ALWAYS_ALLOWED_APPS: Set<String> = setOf(GOOGLE_PAY_INDIA_PACKAGE)

        private const val SALT_LENGTH_BYTES = 16
        private const val MIN_SECURITY_ANSWER_LENGTH = 2
        private val PIN_REGEX = Regex("^\\d{4}$")

        private val balanceLock = Any()
        private val selectionLock = Any()
        private val pinLock = Any()
        private val secureRandom = SecureRandom()
    }

    fun saveBlockedApps(packageNames: Set<String>) {
        synchronized(selectionLock) {
            val alwaysAllowed = getAlwaysAllowedApps()
            val cleanedBlocked = packageNames - alwaysAllowed
            prefs.edit().putStringSet(KEY_BLOCKED_APPS, HashSet(cleanedBlocked)).apply()
        }
    }

    fun getBlockedApps(): Set<String> {
        synchronized(selectionLock) {
            return (prefs.getStringSet(KEY_BLOCKED_APPS, emptySet()) ?: emptySet()).toSet()
        }
    }

    fun saveAlwaysAllowedApps(packageNames: Set<String>) {
        synchronized(selectionLock) {
            val allowed = packageNames.toSet()
            val currentBlocked = (prefs.getStringSet(KEY_BLOCKED_APPS, emptySet()) ?: emptySet()).toSet()
            val cleanedBlocked = currentBlocked - allowed
            prefs.edit()
                .putStringSet(KEY_ALWAYS_ALLOWED_APPS, HashSet(allowed))
                .putStringSet(KEY_BLOCKED_APPS, HashSet(cleanedBlocked))
                .apply()
        }
    }

    fun getAlwaysAllowedApps(): Set<String> {
        synchronized(selectionLock) {
            if (!prefs.contains(KEY_ALWAYS_ALLOWED_APPS)) {
                prefs.edit()
                    .putStringSet(KEY_ALWAYS_ALLOWED_APPS, HashSet(DEFAULT_ALWAYS_ALLOWED_APPS))
                    .apply()
                return DEFAULT_ALWAYS_ALLOWED_APPS
            }
            return (prefs.getStringSet(KEY_ALWAYS_ALLOWED_APPS, emptySet()) ?: emptySet()).toSet()
        }
    }

    fun saveAppLists(blockedApps: Set<String>, alwaysAllowedApps: Set<String>) {
        synchronized(selectionLock) {
            val allowed = alwaysAllowedApps.toSet()
            val cleanedBlocked = blockedApps - allowed
            prefs.edit()
                .putStringSet(KEY_ALWAYS_ALLOWED_APPS, HashSet(allowed))
                .putStringSet(KEY_BLOCKED_APPS, HashSet(cleanedBlocked))
                .apply()
        }
    }

    fun addUnlockTime(pushups: Int) {
        if (pushups <= 0) return
        synchronized(balanceLock) {
            val difficulty = getDifficulty().coerceAtLeast(1)
            val currentRemaining = prefs.getLong(KEY_REMAINING_TIME_MS, 0L).coerceAtLeast(0L)
            val additionalMs = (pushups.toDouble() * (60000.0 / difficulty.toDouble())).toLong()
            prefs.edit().putLong(KEY_REMAINING_TIME_MS, currentRemaining + additionalMs).apply()
        }
    }

    fun consumeTime(millis: Long): Long {
        if (millis <= 0L) return getRemainingTimeMs()
        synchronized(balanceLock) {
            val currentRemaining = prefs.getLong(KEY_REMAINING_TIME_MS, 0L).coerceAtLeast(0L)
            val newRemaining = (currentRemaining - millis).coerceAtLeast(0L)
            prefs.edit().putLong(KEY_REMAINING_TIME_MS, newRemaining).apply()
            return newRemaining
        }
    }

    fun isUnlocked(): Boolean {
        return getRemainingTimeMs() > 0L
    }

    fun getRemainingTimeMs(): Long {
        synchronized(balanceLock) {
            return prefs.getLong(KEY_REMAINING_TIME_MS, 0L).coerceAtLeast(0L)
        }
    }

    fun setDifficulty(pushupsPerMinute: Int) {
        prefs.edit().putInt(KEY_DIFFICULTY, pushupsPerMinute.coerceAtLeast(1)).apply()
    }

    fun getDifficulty(): Int {
        return prefs.getInt(KEY_DIFFICULTY, 1).coerceAtLeast(1) // Default 1 pushup = 1 minute
    }

    fun isBlockingEnabled(): Boolean {
        return prefs.getBoolean(KEY_BLOCKING_ENABLED, false)
    }

    fun setBlockingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BLOCKING_ENABLED, enabled).apply()
    }

    fun isPausedForBanking(): Boolean {
        return prefs.getBoolean(KEY_PAUSED_FOR_BANKING, false)
    }

    fun setPausedForBanking(paused: Boolean) {
        prefs.edit().putBoolean(KEY_PAUSED_FOR_BANKING, paused).apply()
    }

    fun hasAppSelectionPin(): Boolean {
        synchronized(pinLock) {
            val hash = prefs.getString(KEY_APP_SELECTION_PIN_HASH, null)
            val salt = prefs.getString(KEY_APP_SELECTION_PIN_SALT, null)
            return !hash.isNullOrEmpty() && !salt.isNullOrEmpty()
        }
    }

    fun setAppSelectionPin(pin: String) {
        require(PIN_REGEX.matches(pin)) { "PIN must be exactly 4 digits" }
        val salt = ByteArray(SALT_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val hash = hashSecret(pin, salt)
        synchronized(pinLock) {
            prefs.edit()
                .putString(KEY_APP_SELECTION_PIN_SALT, salt.toHexString())
                .putString(KEY_APP_SELECTION_PIN_HASH, hash.toHexString())
                .apply()
        }
    }

    fun verifyAppSelectionPin(pin: String): Boolean {
        if (!PIN_REGEX.matches(pin)) return false
        val storedSaltHex: String
        val storedHashHex: String
        synchronized(pinLock) {
            storedSaltHex = prefs.getString(KEY_APP_SELECTION_PIN_SALT, null) ?: return false
            storedHashHex = prefs.getString(KEY_APP_SELECTION_PIN_HASH, null) ?: return false
        }
        val salt = storedSaltHex.hexToByteArrayOrNull() ?: return false
        val storedHash = storedHashHex.hexToByteArrayOrNull() ?: return false
        val computedHash = hashSecret(pin, salt)
        return MessageDigest.isEqual(storedHash, computedHash)
    }

    fun clearAppSelectionPin() {
        synchronized(pinLock) {
            prefs.edit()
                .remove(KEY_APP_SELECTION_PIN_SALT)
                .remove(KEY_APP_SELECTION_PIN_HASH)
                .remove(KEY_SECURITY_QUESTION)
                .remove(KEY_SECURITY_ANSWER_SALT)
                .remove(KEY_SECURITY_ANSWER_HASH)
                .apply()
        }
    }

    fun hasSecurityQuestion(): Boolean {
        synchronized(pinLock) {
            val question = prefs.getString(KEY_SECURITY_QUESTION, null)
            val hash = prefs.getString(KEY_SECURITY_ANSWER_HASH, null)
            val salt = prefs.getString(KEY_SECURITY_ANSWER_SALT, null)
            return !question.isNullOrBlank() && !hash.isNullOrEmpty() && !salt.isNullOrEmpty()
        }
    }

    fun getSecurityQuestion(): String? {
        synchronized(pinLock) {
            return prefs.getString(KEY_SECURITY_QUESTION, null)?.takeIf { it.isNotBlank() }
        }
    }

    fun setSecurityQuestion(question: String, answer: String) {
        val trimmedQuestion = question.trim()
        val normalizedAnswer = normalizeAnswer(answer)
        require(trimmedQuestion.isNotEmpty()) { "Security question cannot be empty" }
        require(normalizedAnswer.length >= MIN_SECURITY_ANSWER_LENGTH) {
            "Security answer must be at least $MIN_SECURITY_ANSWER_LENGTH characters"
        }

        val salt = ByteArray(SALT_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val hash = hashSecret(normalizedAnswer, salt)
        synchronized(pinLock) {
            prefs.edit()
                .putString(KEY_SECURITY_QUESTION, trimmedQuestion)
                .putString(KEY_SECURITY_ANSWER_SALT, salt.toHexString())
                .putString(KEY_SECURITY_ANSWER_HASH, hash.toHexString())
                .apply()
        }
    }

    fun verifySecurityAnswer(answer: String): Boolean {
        val normalizedAnswer = normalizeAnswer(answer)
        if (normalizedAnswer.isEmpty()) return false
        val storedSaltHex: String
        val storedHashHex: String
        synchronized(pinLock) {
            storedSaltHex = prefs.getString(KEY_SECURITY_ANSWER_SALT, null) ?: return false
            storedHashHex = prefs.getString(KEY_SECURITY_ANSWER_HASH, null) ?: return false
        }
        val salt = storedSaltHex.hexToByteArrayOrNull() ?: return false
        val storedHash = storedHashHex.hexToByteArrayOrNull() ?: return false
        val computedHash = hashSecret(normalizedAnswer, salt)
        return MessageDigest.isEqual(storedHash, computedHash)
    }

    private fun normalizeAnswer(answer: String): String {
        return answer.trim().lowercase(java.util.Locale.ROOT)
    }

    private fun hashSecret(value: String, salt: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        digest.update(value.toByteArray(Charsets.UTF_8))
        return digest.digest()
    }

    private fun ByteArray.toHexString(): String {
        val hexChars = "0123456789abcdef"
        val out = CharArray(size * 2)
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        return String(out)
    }

    private fun String.hexToByteArrayOrNull(): ByteArray? {
        if (length % 2 != 0 || isEmpty()) return null
        val out = ByteArray(length / 2)
        for (i in out.indices) {
            val high = Character.digit(this[i * 2], 16)
            val low = Character.digit(this[i * 2 + 1], 16)
            if (high == -1 || low == -1) return null
            out[i] = ((high shl 4) + low).toByte()
        }
        return out
    }
}
