package com.example.pushuplock.monitor

data class MonitoringInputs(
    val blockingEnabled: Boolean,
    val hasUsageAccess: Boolean,
    val hasOverlayPermission: Boolean,
    val isScreenInteractive: Boolean,
    val isDeviceLocked: Boolean,
    val foregroundState: ForegroundAppState,
    val blockedApps: Set<String>,
    val alwaysAllowedApps: Set<String>,
    val systemExcludedApps: Set<String>,
    val remainingUnlockTimeMs: Long
)

data class MonitoringDecision(
    val shouldShowOverlay: Boolean,
    val shouldDeductTime: Boolean,
    val activeBlockedPackage: String?,
    val shouldClearTrackerState: Boolean
)

object BlockingDecisionEngine {

    fun evaluate(inputs: MonitoringInputs): MonitoringDecision {
        val prerequisitesMet = inputs.blockingEnabled &&
            inputs.hasUsageAccess &&
            inputs.hasOverlayPermission &&
            inputs.isScreenInteractive &&
            !inputs.isDeviceLocked

        if (!prerequisitesMet) {
            return MonitoringDecision(
                shouldShowOverlay = false,
                shouldDeductTime = false,
                activeBlockedPackage = null,
                shouldClearTrackerState = true
            )
        }

        val confidentPackage = (inputs.foregroundState as? ForegroundAppState.Confident)?.packageName
            ?: return MonitoringDecision(
                shouldShowOverlay = false,
                shouldDeductTime = false,
                activeBlockedPackage = null,
                shouldClearTrackerState = false
            )

        // Always allowed and system exclusions take precedence over blocked
        if (inputs.systemExcludedApps.contains(confidentPackage) ||
            inputs.alwaysAllowedApps.contains(confidentPackage)
        ) {
            return MonitoringDecision(
                shouldShowOverlay = false,
                shouldDeductTime = false,
                activeBlockedPackage = null,
                shouldClearTrackerState = false
            )
        }

        if (!inputs.blockedApps.contains(confidentPackage)) {
            return MonitoringDecision(
                shouldShowOverlay = false,
                shouldDeductTime = false,
                activeBlockedPackage = null,
                shouldClearTrackerState = false
            )
        }

        val isBalanceZero = inputs.remainingUnlockTimeMs <= 0L
        return if (isBalanceZero) {
            MonitoringDecision(
                shouldShowOverlay = true,
                shouldDeductTime = false,
                activeBlockedPackage = confidentPackage,
                shouldClearTrackerState = false
            )
        } else {
            MonitoringDecision(
                shouldShowOverlay = false,
                shouldDeductTime = true,
                activeBlockedPackage = confidentPackage,
                shouldClearTrackerState = false
            )
        }
    }
}
