package com.miletrack.app.domain.detection

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripJoinPolicyTest {
    private val tenMinutes = 10 * 60_000L

    @Test
    fun joinsShortNearbyStop() {
        assertTrue(TripJoinPolicy.shouldJoin(0, 36.0, -95.9, 6 * 60_000L, 36.0005, -95.9, tenMinutes))
    }

    @Test
    fun doesNotJoinLongStop() {
        assertFalse(TripJoinPolicy.shouldJoin(0, 36.0, -95.9, 25 * 60_000L, 36.0, -95.9, tenMinutes))
    }

    @Test
    fun doesNotJoinWhenNextTripStartsFarAway() {
        assertFalse(TripJoinPolicy.shouldJoin(0, 36.0, -95.9, 60_000L, 36.02, -95.9, tenMinutes))
    }

    @Test
    fun offWhenWindowIsZero() {
        assertFalse(TripJoinPolicy.shouldJoin(0, 36.0, -95.9, 60_000L, 36.0, -95.9, 0))
    }

    @Test
    fun toleratesBackfilledStartSlightlyBeforePreviousEnd() {
        assertTrue(TripJoinPolicy.shouldJoin(120_000L, 36.0, -95.9, 60_000L, 36.0, -95.9, tenMinutes))
    }

    private fun unseen(minutes: Int, miles: Double, window: Long = tenMinutes) =
        TripJoinPolicy.unseenDrivingMiles(0, 30.9, -86.3, minutes * 60_000L, 30.9 - miles / 69.09, -86.3, window)

    @Test
    fun countsMilesDrivenWhileGpsWasLost() {
        org.junit.Assert.assertEquals(14.0, unseen(18, 14.0), 0.1)
    }

    @Test
    fun doesNotInventMilesWhenTheCarCouldHaveParked() {
        assertTrue(unseen(40, 14.0) == 0.0) // time for a long stop
        assertTrue(unseen(18, 1.0) == 0.0) // hardly moved
        assertTrue(unseen(18, 60.0) == 0.0) // faster than a car
        assertTrue(unseen(18, 14.0, window = 0) == 0.0) // joining is off
    }
}
