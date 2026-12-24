package com.example.pushuplock.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockingDecisionEngineTest {

    private fun baseInputs(
        blockingEnabled: Boolean = true,
        hasUsageAccess: Boolean = true,
        hasOverlayPermission: Boolean = true,
        isScreenInteractive: Boolean = true,
        isDeviceLocked: Boolean = false,
        foregroundState: ForegroundAppState = ForegroundAppState.Confident("com.example.social"),
        blockedApps: Set<String> = setOf("com.example.social"),
        alwaysAllowedApps: Set<String> = setOf("com.google.android.apps.nbu.paisa.user"),
        systemExcludedApps: Set<String> = setOf("com.example.pushuplock", "com.android.systemui"),
        remainingUnlockTimeMs: Long = 0L
    ) = MonitoringInputs(
        blockingEnabled = blockingEnabled,
        hasUsageAccess = hasUsageAccess,
        hasOverlayPermission = hasOverlayPermission,
        isScreenInteractive = isScreenInteractive,
        isDeviceLocked = isDeviceLocked,
        foregroundState = foregroundState,
        blockedApps = blockedApps,
        alwaysAllowedApps = alwaysAllowedApps,
        systemExcludedApps = systemExcludedApps,
        remainingUnlockTimeMs = remainingUnlockTimeMs
    )

    @Test
    fun allConditionsSatisfiedAndZeroBalance_showsOverlayAndDoesNotDeduct() {
        val decision = BlockingDecisionEngine.evaluate(baseInputs(remainingUnlockTimeMs = 0L))
        assertTrue(decision.shouldShowOverlay)
        assertFalse(decision.shouldDeductTime)
        assertEquals("com.example.social", decision.activeBlockedPackage)
    }

    @Test
    fun allConditionsSatisfiedAndPositiveBalance_hidesOverlayAndDeducts() {
        val decision = BlockingDecisionEngine.evaluate(baseInputs(remainingUnlockTimeMs = 30_000L))
        assertFalse(decision.shouldShowOverlay)
        assertTrue(decision.shouldDeductTime)
        assertEquals("com.example.social", decision.activeBlockedPackage)
    }

    @Test
    fun blockingDisabled_hidesOverlayNoDeductionClearsTracker() {
        val decision = BlockingDecisionEngine.evaluate(baseInputs(blockingEnabled = false))
        assertFalse(decision.shouldShowOverlay)
        assertFalse(decision.shouldDeductTime)
        assertTrue(decision.shouldClearTrackerState)
    }

    @Test
    fun missingPermissions_hideOverlayNoDeductionClearsTracker() {
        val noUsage = BlockingDecisionEngine.evaluate(baseInputs(hasUsageAccess = false))
        assertFalse(noUsage.shouldShowOverlay)
        assertFalse(noUsage.shouldDeductTime)
        assertTrue(noUsage.shouldClearTrackerState)

        val noOverlay = BlockingDecisionEngine.evaluate(baseInputs(hasOverlayPermission = false))
        assertFalse(noOverlay.shouldShowOverlay)
        assertFalse(noOverlay.shouldDeductTime)
        assertTrue(noOverlay.shouldClearTrackerState)
    }

    @Test
    fun screenOffOrLocked_hidesOverlayNoDeductionClearsTracker() {
        val screenOff = BlockingDecisionEngine.evaluate(baseInputs(isScreenInteractive = false))
        assertFalse(screenOff.shouldShowOverlay)
        assertFalse(screenOff.shouldDeductTime)
        assertTrue(screenOff.shouldClearTrackerState)

        val locked = BlockingDecisionEngine.evaluate(baseInputs(isDeviceLocked = true))
        assertFalse(locked.shouldShowOverlay)
        assertFalse(locked.shouldDeductTime)
        assertTrue(locked.shouldClearTrackerState)
    }

    @Test
    fun ambiguousOrNoneForeground_hidesOverlayNoDeduction() {
        val ambiguous = BlockingDecisionEngine.evaluate(
            baseInputs(foregroundState = ForegroundAppState.Ambiguous, remainingUnlockTimeMs = 10_000L)
        )
        assertFalse(ambiguous.shouldShowOverlay)
        assertFalse(ambiguous.shouldDeductTime)
        assertNull(ambiguous.activeBlockedPackage)

        val none = BlockingDecisionEngine.evaluate(
            baseInputs(foregroundState = ForegroundAppState.None, remainingUnlockTimeMs = 0L)
        )
        assertFalse(none.shouldShowOverlay)
        assertFalse(none.shouldDeductTime)
    }

    @Test
    fun alwaysAllowedTakesPrecedenceOverPreviouslySavedBlockedApps() {
        val gpay = "com.google.android.apps.nbu.paisa.user"
        val decision = BlockingDecisionEngine.evaluate(
            baseInputs(
                foregroundState = ForegroundAppState.Confident(gpay),
                blockedApps = setOf(gpay, "com.example.social"),
                alwaysAllowedApps = setOf(gpay),
                remainingUnlockTimeMs = 0L
            )
        )
        assertFalse(decision.shouldShowOverlay)
        assertFalse(decision.shouldDeductTime)
    }

    @Test
    fun systemExcludedTakesPrecedenceOverBlockedApps() {
        val decision = BlockingDecisionEngine.evaluate(
            baseInputs(
                foregroundState = ForegroundAppState.Confident("com.android.systemui"),
                blockedApps = setOf("com.android.systemui"),
                remainingUnlockTimeMs = 0L
            )
        )
        assertFalse(decision.shouldShowOverlay)
        assertFalse(decision.shouldDeductTime)
    }
}
