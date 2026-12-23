package com.miletrack.app.billing

import org.junit.Assert.assertFalse
import org.junit.Test

/** The real reviewer code is never in this repository, so only rejections are tested here. */
class AccessCodeTest {
    @Test
    fun blankAndWrongCodesAreRejected() {
        assertFalse(ProStore.accessCodeMatches(""))
        assertFalse(ProStore.accessCodeMatches("   -  "))
        assertFalse(ProStore.accessCodeMatches("LMPRO-AAAA-BBBB-CCCC"))
        assertFalse(ProStore.accessCodeMatches("09196664b58437cbf45533cde044529dc3fcb5d34a0b09613a435a13b6d80d3b"))
    }
}
