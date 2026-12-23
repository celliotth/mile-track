package com.miletrack.app.domain.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoadTripPolicyTest {
    private val min = 60_000L

    // Heading south down a highway: about 69 miles per degree of latitude.
    private fun leg(
        id: Long,
        startMin: Long,
        endMin: Long,
        fromLat: Double,
        toLat: Double,
        lon: Double = -96.0,
        miles: Double = (fromLat - toLat) * 69.0 * 1.1,
        toLon: Double = lon,
    ) = TripLeg(id, startMin * min, endMin * min, fromLat, lon, toLat, toLon, miles)

    private val firstLeg = leg(1, 0, 90, 37.0, 36.0)

    @Test
    fun joinsGasAndSnackStopThatKeepsGoing() {
        val next = leg(2, 115, 200, 36.0, 35.0)
        assertTrue(RoadTripPolicy.shouldAutoJoin(firstLeg, next, emptyList()))
    }

    @Test
    fun doesNotAutoJoinMealLengthStopButSuggestsIt() {
        val next = leg(2, 160, 240, 36.0, 35.0)
        assertFalse(RoadTripPolicy.shouldAutoJoin(firstLeg, next, emptyList()))
        assertTrue(RoadTripPolicy.shouldSuggest(firstLeg, next, emptyList()))
    }

    @Test
    fun doesNotJoinWhenHeadingBackTheWayItCame() {
        val back = leg(2, 110, 200, 36.0, 37.0)
        assertFalse(RoadTripPolicy.shouldAutoJoin(firstLeg, back, emptyList()))
        assertFalse(RoadTripPolicy.shouldSuggest(firstLeg, back, emptyList()))
    }

    @Test
    fun doesNotJoinSharpTurnOff() {
        // Second leg heads due east instead of south.
        val east = leg(2, 110, 200, 36.0, 36.0, lon = -96.0, miles = 60.0, toLon = -95.0)
        assertFalse(RoadTripPolicy.shouldAutoJoin(firstLeg, east, emptyList()))
    }

    @Test
    fun doesNotJoinShortErrands() {
        val errand = leg(1, 0, 15, 36.10, 36.05)
        val next = leg(2, 30, 45, 36.05, 36.0)
        assertFalse(RoadTripPolicy.shouldAutoJoin(errand, next, emptyList()))
        assertFalse(RoadTripPolicy.shouldSuggest(errand, next, emptyList()))
    }

    @Test
    fun doesNotAutoJoinShortFinalHopButSuggestsIt() {
        val hop = leg(2, 110, 120, 36.0, 35.93)
        assertFalse(RoadTripPolicy.shouldAutoJoin(firstLeg, hop, emptyList()))
        assertTrue(RoadTripPolicy.shouldSuggest(firstLeg, hop, emptyList()))
    }

    @Test
    fun doesNotJoinStopAtSavedPlace() {
        val next = leg(2, 115, 200, 36.0, 35.0)
        val client = PlaceCircle(36.0, -96.0, 200.0)
        assertFalse(RoadTripPolicy.shouldAutoJoin(firstLeg, next, listOf(client)))
    }

    @Test
    fun doesNotJoinWhenRestartIsFarFromWhereCarParked() {
        val next = leg(2, 115, 200, 35.98, 35.0)
        assertFalse(RoadTripPolicy.shouldAutoJoin(firstLeg, next, emptyList()))
    }

    @Test
    fun groupsAWholeRoadTripAndSkipsDismissedPairs() {
        val legs = listOf(
            leg(3, 270, 330, 35.0, 34.3),
            firstLeg,
            leg(2, 160, 240, 36.0, 35.0),
            leg(9, 2000, 2010, 30.0, 29.95),
        )
        assertEquals(listOf(listOf(1L, 2L, 3L)), RoadTripPolicy.suggestionGroups(legs, emptyList(), emptySet()))
        assertEquals(
            listOf(listOf(2L, 3L)),
            RoadTripPolicy.suggestionGroups(legs, emptyList(), setOf(RoadTripPolicy.pairKey(1, 2))),
        )
    }

    @Test
    fun headingMath() {
        assertEquals(180.0, RoadTripPolicy.bearingDegrees(37.0, -96.0, 36.0, -96.0), 0.5)
        assertEquals(20.0, RoadTripPolicy.angleBetween(350.0, 10.0), 0.001)
    }
}
