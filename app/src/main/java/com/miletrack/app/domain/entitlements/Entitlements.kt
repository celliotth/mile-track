package com.miletrack.app.domain.entitlements

enum class PremiumFeature {
    CLASSIFICATION_RULES,
    WORK_HOURS_RULE,
    ADVANCED_REPORTS,
    RULE_SUGGESTIONS,

    /** Marking a place Business, Personal or Volunteer, so its trips come pre-marked. */
    PLACE_CATEGORIES,
}

/**
 * Which features are on. [isPro] answers "has this phone unlocked LocalMiles Pro" (Google Play
 * purchase today, an unlock code later). [unlockAll] keeps everything on in test builds.
 */
class EntitlementManager(
    private val unlockAll: Boolean = true,
    private val isPro: () -> Boolean = { false },
) {
    fun has(feature: PremiumFeature): Boolean = when (feature) {
        PremiumFeature.CLASSIFICATION_RULES,
        PremiumFeature.WORK_HOURS_RULE,
        PremiumFeature.ADVANCED_REPORTS,
        PremiumFeature.RULE_SUGGESTIONS,
        PremiumFeature.PLACE_CATEGORIES,
        -> isPremium()
    }

    fun isPremium(): Boolean = unlockAll || isPro()
}
