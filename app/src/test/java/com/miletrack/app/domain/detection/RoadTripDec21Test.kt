package com.miletrack.app.domain.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * A real road trip that stayed split: Oklahoma to Andalusia, AL with a gas stop, lunch, a mall stop
 * and a short hop around Hoover before the last long leg. Coordinates are approximate.
 */
class RoadTripDec21Test {
    private fun at(h: Int, m: Int) = LocalDateTime.of(2026, 12, 21, h, m).toEpochSecond(ZoneOffset.UTC) * 1000

    private val home = 36.05 to -95.79
    private val vanBuren = 35.47 to -94.40
    private val hazen = 34.78 to -91.58
    private val galleria = 33.378 to -86.811
    private val lornaRd = 33.395 to -86.800
    private val andalusia = 31.310 to -86.470
    private val academyDr = 31.300 to -86.500

    private fun leg(id: Long, start: Long, end: Long, from: Pair<Double, Double>, to: Pair<Double, Double>, miles: Double) =
        TripLeg(id, start, end, from.first, from.second, to.first, to.second, miles)

    private val l1 = leg(1, at(8, 1), at(9, 41), home, vanBuren, 119.8)
    private val l2 = leg(2, at(9, 53), at(12, 16), vanBuren, hazen, 190.7)
    private val l3 = leg(3, at(12, 44), at(17, 30), hazen, galleria, 347.0)
    private val l4 = leg(4, at(18, 9), at(18, 23), galleria, lornaRd, 2.7)
    private val l5 = leg(5, at(18, 37), at(21, 3), lornaRd, andalusia, 172.9)
    private val l6 = leg(6, at(21, 15), at(21, 20), andalusia, academyDr, 2.6)

    private fun joined(a: TripLeg, b: TripLeg) =
        a.copy(endMillis = b.endMillis, endLatitude = b.endLatitude, endLongitude = b.endLongitude, distanceMiles = a.distanceMiles + b.distanceMiles)

    @Test
    fun autoJoinsTheWholeDriveAsItIsRecorded() {
        assertTrue(RoadTripPolicy.shouldAutoJoin(l1, l2, emptyList()))
        val upToHazen = joined(l1, l2)
        assertTrue(RoadTripPolicy.shouldAutoJoin(upToHazen, l3, emptyList()))
        val upToHoover = joined(upToHazen, l3)
        // The short hop around Hoover is saved on its own at first...
        assertFalse(RoadTripPolicy.shouldAutoJoin(upToHoover, l4, emptyList()))
        // ...then folded in when the next long leg keeps the trip going.
        assertTrue(RoadTripPolicy.shouldAutoBridge(upToHoover, l4, l5, emptyList()))
        val upToAndalusia = joined(joined(upToHoover, l4), l5)
        // The short drive after arriving stays its own trip.
        assertFalse(RoadTripPolicy.shouldAutoJoin(upToAndalusia, l6, emptyList()))
    }

    @Test
    fun suggestsMergingTheTripsAlreadyRecorded() {
        val groups = RoadTripPolicy.suggestionGroups(listOf(l6, l5, l4, l3, l2, l1), emptyList(), emptySet())
        assertEquals(listOf(listOf(1L, 2L, 3L, 4L, 5L)), groups)
    }
}
