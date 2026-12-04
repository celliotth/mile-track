package com.miletrack.app.domain.entitlements

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntitlementManagerTest {
    @Test
    fun lockedWithoutPurchase() {
        val e = EntitlementManager(unlockAll = false, isPro = { false })
        PremiumFeature.entries.forEach { assertFalse(e.has(it)) }
        assertFalse(e.isPremium())
    }

    @Test
    fun purchaseUnlocksEverything() {
        val e = EntitlementManager(unlockAll = false, isPro = { true })
        PremiumFeature.entries.forEach { assertTrue(e.has(it)) }
    }

    @Test
    fun testBuildsUnlockEverything() {
        val e = EntitlementManager(unlockAll = true, isPro = { false })
        PremiumFeature.entries.forEach { assertTrue(e.has(it)) }
    }

    @Test
    fun followsPurchaseChanges() {
        var owned = false
        val e = EntitlementManager(unlockAll = false, isPro = { owned })
        assertFalse(e.has(PremiumFeature.CLASSIFICATION_RULES))
        owned = true
        assertTrue(e.has(PremiumFeature.CLASSIFICATION_RULES))
    }
}
