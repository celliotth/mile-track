package com.miletrack.app.domain.miles

import com.miletrack.app.domain.split.RoutePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MilesSuggesterTest {
    // Straight north from 35.0 to 35.1: 6.91 miles in a straight line; the phone recorded 8.
    private val route = (0..10).map { RoutePoint(35.0 + it * 0.01, -95.0, it * 60_000L) }
    private val start = TripPoint(35.0, -95.0)
    private val end = TripPoint(35.1, -95.0)

    private fun suggest(
        from: TripPoint = start,
        to: TripPoint = end,
        trail: List<RoutePoint> = route,
        past: List<PastTrip> = emptyList(),
    ) = MilesSuggester.suggest(trail, 8.0, from, to, past)

    @Test
    fun unchangedEndsKeepTheRecordedMiles() {
        assertEquals(8.0, suggest()!!.miles, 0.001)
    }

    @Test
    fun gpsStartedLateAddsTheMissingPart() {
        // Really left 0.05 degrees (3.45 miles straight, about 4.5 by road) further south.
        val s = suggest(from = TripPoint(34.95, -95.0))!!
        assertEquals(MilesSource.ROUTE_AND_GAP, s.source)
        assertEquals(8.0 + 3.455 * 1.3, s.miles, 0.02)
    }

    @Test
    fun startOnTheRouteCutsOffWhatCameBefore() {
        val s = suggest(from = TripPoint(35.025, -95.001))!! // between two points, 90 m off the road
        assertEquals(MilesSource.ROUTE, s.source)
        assertEquals(6.0, s.miles, 0.01)
    }

    @Test
    fun endOnTheRouteCutsOffWhatCameAfter() {
        assertEquals(4.0, suggest(to = TripPoint(35.05, -95.0))!!.miles, 0.01)
    }

    @Test
    fun bothEndsCorrected() {
        val s = suggest(from = TripPoint(34.95, -95.0), to = TripPoint(35.05, -95.0))!!
        assertEquals(4.0 + 3.455 * 1.3, s.miles, 0.02)
    }

    @Test
    fun roundTripKeepsItsMiddle() {
        val back = route + route.dropLast(1).asReversed().map { it.copy(timeMillis = 1_200_000 - it.timeMillis) }
        assertEquals(8.0, suggest(to = start, trail = back)!!.miles, 0.001)
        // Starting one tenth of the way out only drops that tenth of the outbound half.
        assertEquals(7.6, suggest(from = TripPoint(35.01, -95.0), to = start, trail = back)!!.miles, 0.01)
    }

    @Test
    fun pastTripsBeatTheEstimateInEitherDirection() {
        val home = TripPoint(34.95, -95.0)
        val past = listOf(
            PastTrip(home, end, 12.1),
            PastTrip(end, home, 12.3),
            PastTrip(home, end, 40.0), // one long way round doesn't skew it
            PastTrip(start, end, 8.0), // a different start
        )
        val s = suggest(from = home, past = past)!!
        assertEquals(MilesSource.PAST_TRIPS, s.source)
        assertEquals(12.3, s.miles, 0.001)
    }

    @Test
    fun pastTripsShorterThanWhatWasRecordedAreIgnored() {
        val home = TripPoint(34.95, -95.0)
        assertEquals(MilesSource.ROUTE_AND_GAP, suggest(from = home, past = listOf(PastTrip(home, end, 7.0)))!!.source)
    }

    @Test
    fun badGpsSpotGoesByTheAddresses() {
        // Recorded as starting 7 miles south of the end; it really started 2 miles east of the end.
        val realStart = TripPoint(35.1, -94.965)
        val s = suggest(from = realStart)!!
        assertEquals(MilesSource.ESTIMATE, s.source)
        assertEquals(1.98 * 1.3, s.miles, 0.03)
        val usual = suggest(from = realStart, past = listOf(PastTrip(realStart, end, 2.4)))!!
        assertEquals(2.4, usual.miles, 0.001)
    }

    @Test
    fun tripWithoutARouteIsEstimated() {
        val s = suggest(trail = emptyList())!!
        assertEquals(MilesSource.ESTIMATE, s.source)
        assertEquals(6.909 * 1.3, s.miles, 0.02)
    }

    @Test
    fun nothingSensibleToSuggest() {
        assertNull(suggest(to = start, trail = emptyList())) // same spot, no route
        assertNull(suggest(from = end, to = start)) // ends swapped
    }
}
