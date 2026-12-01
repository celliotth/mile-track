package com.miletrack.app.domain.entitlements

enum class PremiumFeature {
    CLASSIFICATION_RULES,
    WORK_HOURS_RULE,
    ADVANCED_REPORTS,
    RULE_SUGGESTIONS,
}

/**
 * MVP ships with premium enabled for sideload testing; flip [forcePremium] later for Play billing.
 */
class EntitlementManager(
    private val forcePremium: Boolean = true,
) {
    fun has(feature: PremiumFeature): Boolean = when (feature) {
        PremiumFeature.CLASSIFICATION_RULES -> forcePremium
        PremiumFeature.WORK_HOURS_RULE -> forcePremium
        PremiumFeature.ADVANCED_REPORTS -> forcePremium
        PremiumFeature.RULE_SUGGESTIONS -> forcePremium
    }

    fun isPremium(): Boolean = forcePremium
}