package com.miletrack.app.domain.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsDistanceFilterTest {
    @Test
    fun rejectsPoorAccuracyAndGpsJitter() {
        val filter = GpsDistanceFilter()
        val base = GpsSample(0, 37.7749, -122.4194, 5f, 8f)
        assertTrue(filter.accept(base))
        assertFalse(filter.accept(base.copy(timestampMillis = 1_000, accuracyMeters = 80f)))
        // tiny jitter under 5 m between points
        assertFalse(
            filter.accept(
                GpsSample(2_000, 37.77491, -122.41941, 5f, 8f),
            ),
        )
    }

    @Test
    fun accumulatesReasonableSegments() {
        val filter = GpsDistanceFilter()
        filter.accept(GpsSample(0, 37.0, -122.0, 10f, 8f))
        filter.accept(GpsSample(120_000, 37.01, -122.0, 10f, 8f))
        assertTrue(filter.totalMeters() > 1000)
    }
}