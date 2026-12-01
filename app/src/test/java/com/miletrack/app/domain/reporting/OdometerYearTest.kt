package com.miletrack.app.domain.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OdometerYearTest {
    private val y0 = 1_000L
    private val y1 = 2_000L

    @Test
    fun usesReadingBeforeYearStartAndLastReadingInYear() {
        val o = OdometerYear.from(listOf(900L to 40_000.0, 1_500L to 45_000.0, 1_900L to 52_000.0), y0, y1)
        assertEquals(40_000.0, o.start!!, 0.0)
        assertEquals(52_000.0, o.end!!, 0.0)
        assertEquals(12_000.0, o.milesDriven!!, 0.0)
    }

    @Test
    fun fallsBackToFirstReadingInYear() {
        val o = OdometerYear.from(listOf(1_100L to 41_000.0, 1_800L to 50_000.0), y0, y1)
        assertEquals(41_000.0, o.start!!, 0.0)
    }

    @Test
    fun noReadingsMeansNoMiles() {
        val o = OdometerYear.from(emptyList(), y0, y1)
        assertNull(o.start)
        assertNull(o.milesDriven)
    }
}
