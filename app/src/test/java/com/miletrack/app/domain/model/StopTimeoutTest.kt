package com.miletrack.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class StopTimeoutTest {
    @Test
    fun valuesOutsideTheRangeMoveToItsEnds() {
        assertEquals(3.0, StopTimeout.clean(0.0), 0.0)
        assertEquals(3.0, StopTimeout.clean(1.0), 0.0)
        assertEquals(15.0, StopTimeout.clean(4685.0), 0.0)
        assertEquals(5.0, StopTimeout.clean(Double.NaN), 0.0)
    }

    @Test
    fun keepsHalfMinutes() {
        assertEquals(3.5, StopTimeout.clean(3.5), 0.0)
        assertEquals(5.5, StopTimeout.clean(5.4), 0.0)
        assertEquals(210_000L, StopTimeout.toMillis(3.5))
    }

    @Test
    fun labels() {
        assertEquals("5 min", StopTimeout.label(5.0))
        assertEquals("5.5 min", StopTimeout.label(5.5))
    }

    @Test
    fun sliderStepsAreHalfMinutes() {
        val step = (StopTimeout.MAX_MINUTES - StopTimeout.MIN_MINUTES) / (StopTimeout.SLIDER_STEPS + 1)
        assertEquals(0.5, step, 0.0)
    }
}
