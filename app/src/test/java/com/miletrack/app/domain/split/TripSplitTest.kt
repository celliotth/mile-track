package com.miletrack.app.domain.split

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripSplitTest {
    // Four points one step apart going north; a 20-minute stop before point 2.
    private val points = listOf(
        RoutePoint(36.00, -96.0, 0),
        RoutePoint(36.01, -96.0, 60_000),
        RoutePoint(36.02, -96.0, 60_000 + 20 * 60_000),
        RoutePoint(36.03, -96.0, 60_000 + 21 * 60_000),
    )

    @Test
    fun needsAPointBetweenStartAndEnd() {
        assertFalse(TripSplit.canSplit(points.take(2)))
        assertTrue(TripSplit.canSplit(points))
    }

    @Test
    fun suggestsThePointAfterTheLongestStop() {
        assertEquals(2, TripSplit.suggestedIndex(points))
    }

    @Test
    fun partsAddUpToTheRecordedMiles() {
        val p = TripSplit.preview(points, 1, 9.0)
        assertEquals(3.0, p.firstMiles, 0.01)
        assertEquals(6.0, p.secondMiles, 0.01)
        assertEquals(60_000L, p.splitTimeMillis)
    }
}
