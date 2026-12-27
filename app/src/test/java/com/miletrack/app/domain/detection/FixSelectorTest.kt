package com.miletrack.app.domain.detection

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FixSelectorTest {
    private fun fix(t: Long, satellite: Boolean) =
        GpsSample(t, 36.0, -95.0, 10f, 10f, satellite = satellite)

    @Test
    fun wifiOnlyCountsWhileSatellitesAreSilent() {
        val selector = FixSelector()
        assertTrue(selector.use(fix(0, satellite = false)))
        assertTrue(selector.use(fix(2_000, satellite = true)))
        assertFalse(selector.use(fix(10_000, satellite = false)))
        assertTrue(selector.use(fix(17_000, satellite = false)))
        assertTrue(selector.use(fix(18_000, satellite = true)))
        assertFalse(selector.use(fix(19_000, satellite = false)))
    }

    @Test
    fun olderFixesAreIgnoredUntilTheClockChanges() {
        val selector = FixSelector()
        assertTrue(selector.use(fix(100_000, satellite = true)))
        assertFalse(selector.use(fix(99_000, satellite = true)))
        selector.reset()
        assertTrue(selector.use(fix(50_000, satellite = true)))
    }
}
