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
}
