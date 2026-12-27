package com.miletrack.app.domain.miles

import com.miletrack.app.domain.geocode.GeoDistance
import com.miletrack.app.domain.split.RoutePoint
import kotlin.math.cos

/** Where a suggested distance came from, with the words shown under it. */
enum class MilesSource(val explanation: String) {
    ROUTE("Measured along the route this trip recorded."),
    PAST_TRIPS("What your other trips between these two places recorded."),
    ROUTE_AND_GAP("The recorded miles plus an estimate for the part that wasn't recorded."),
    ESTIMATE("A rough estimate from the straight-line distance."),
}

data class MilesSuggestion(val miles: Double, val source: MilesSource)

data class TripPoint(val latitude: Double, val longitude: Double)

/** Another recorded trip, to learn the usual distance between two places from. */
data class PastTrip(val start: TripPoint, val end: TripPoint, val miles: Double)

/**
 * Works out how long a trip should be after its start or end was corrected. Everything is worked
 * out on the phone from recorded trips: no routing service is asked, so no trip leaves the phone.
 */
object MilesSuggester {
    /** Roads are longer than a straight line; 1.3 is a common average. */
    const val ROAD_FACTOR = 1.3

    /** A corrected point this close to the recorded route counts as being on it. */
    private const val ON_ROUTE_METERS = 250.0

    /** Another trip's start or end this close counts as the same place. */
    private const val SAME_PLACE_METERS = 250.0
    private const val METERS_PER_MILE = 1609.344
    private const val SMALLEST_MILES = 0.1

    /**
     * [route] is the recorded trail and [recordedMiles] the miles the phone measured for it; pass
     * an empty route for a trip that has none. [start] and [end] are the corrected ends. Returns
     * null when nothing sensible can be suggested.
     */
    fun suggest(
        route: List<RoutePoint>,
        recordedMiles: Double,
        start: TripPoint,
        end: TripPoint,
        pastTrips: List<PastTrip>,
    ): MilesSuggestion? {
        val usual = usualMiles(start, end, pastTrips)
        if (route.size < 2) {
            val miles = usual ?: roadMiles(start, end)
            val source = if (usual != null) MilesSource.PAST_TRIPS else MilesSource.ESTIMATE
            return MilesSuggestion(miles, source).takeIf { miles >= SMALLEST_MILES }
        }

        val along = distancesAlong(route)
        val total = along.last()
        if (total <= 0.0) return null
        // The first time the route passes the start and the last time it passes the end, so a round
        // trip that goes by the same spot twice keeps its middle.
        val from = firstPass(route, along, start)
        val to = firstPass(route.asReversed(), along.asReversed().map { total - it }, end)?.let { total - it }
        val fromMeters = from ?: 0.0
        val toMeters = to ?: total
        if (toMeters <= fromMeters) return null

        val onRoute = recordedMiles * (toMeters - fromMeters) / total
        val gap = (if (from == null) roadMiles(start, route.first().toTripPoint()) else 0.0) +
            (if (to == null) roadMiles(route.last().toTripPoint(), end) else 0.0)
        val suggestion = when {
            gap == 0.0 -> MilesSuggestion(onRoute, MilesSource.ROUTE)
            // The corrected ends are much closer together than what was recorded, and far from it: the
            // recorded end was a bad GPS spot rather than a place on the way, so go by the addresses.
            !isRoundTrip(start, end) && gap > onRoute / 2 && onRoute + gap > roadMiles(start, end) * 1.5 ->
                if (usual != null) MilesSuggestion(usual, MilesSource.PAST_TRIPS)
                else MilesSuggestion(roadMiles(start, end), MilesSource.ESTIMATE)
            // Past trips beat the estimate, unless this trip already recorded more than they did
            // (it took a longer way round or made a stop).
            usual != null && usual >= onRoute -> MilesSuggestion(usual, MilesSource.PAST_TRIPS)
            else -> MilesSuggestion(onRoute + gap, MilesSource.ROUTE_AND_GAP)
        }
        return suggestion.takeIf { it.miles >= SMALLEST_MILES }
    }

    /** The middle distance of past trips between the two places, in either direction. */
    private fun usualMiles(start: TripPoint, end: TripPoint, pastTrips: List<PastTrip>): Double? {
        // Out and back to one spot: other such trips could have gone anywhere in between.
        if (isRoundTrip(start, end)) return null
        val miles = pastTrips.filter {
            (near(it.start, start) && near(it.end, end)) || (near(it.start, end) && near(it.end, start))
        }.map { it.miles }.filter { it >= SMALLEST_MILES }.sorted()
        if (miles.isEmpty()) return null
        val mid = miles.size / 2
        return if (miles.size % 2 == 1) miles[mid] else (miles[mid - 1] + miles[mid]) / 2
    }

    private fun isRoundTrip(start: TripPoint, end: TripPoint) = meters(start, end) <= SAME_PLACE_METERS * 2

    private fun near(a: TripPoint, b: TripPoint) = meters(a, b) <= SAME_PLACE_METERS

    private fun roadMiles(a: TripPoint, b: TripPoint) = meters(a, b) * ROAD_FACTOR / METERS_PER_MILE

    private fun meters(a: TripPoint, b: TripPoint) =
        GeoDistance.metersBetween(a.latitude, a.longitude, b.latitude, b.longitude)

    private fun RoutePoint.toTripPoint() = TripPoint(latitude, longitude)

    private fun distancesAlong(route: List<RoutePoint>): List<Double> =
        route.zipWithNext().runningFold(0.0) { sum, (a, b) -> sum + meters(a.toTripPoint(), b.toTripPoint()) }

    /**
     * How far along the route (in meters) it first comes closest to [point], or null if it never
     * comes within [ON_ROUTE_METERS].
     */
    private fun firstPass(route: List<RoutePoint>, along: List<Double>, point: TripPoint): Double? {
        var best: Double? = null
        var bestOffset = ON_ROUTE_METERS
        for (i in 1 until route.size) {
            val (fraction, offset) = nearestOnSegment(route[i - 1].toTripPoint(), route[i].toTripPoint(), point)
            if (offset > ON_ROUTE_METERS) {
                if (best != null) return best
            } else if (best == null || offset < bestOffset) {
                bestOffset = offset
                best = along[i - 1] + (along[i] - along[i - 1]) * fraction
            }
        }
        return best
    }

    /** How far along the line from [a] to [b] (0 to 1) is closest to [p], and how many meters off it is. */
    private fun nearestOnSegment(a: TripPoint, b: TripPoint, p: TripPoint): Pair<Double, Double> {
        val shrink = cos(Math.toRadians(p.latitude))
        val bx = (b.longitude - a.longitude) * shrink
        val by = b.latitude - a.latitude
        val px = (p.longitude - a.longitude) * shrink
        val py = p.latitude - a.latitude
        val length = bx * bx + by * by
        val f = if (length == 0.0) 0.0 else ((px * bx + py * by) / length).coerceIn(0.0, 1.0)
        val nearest = TripPoint(a.latitude + by * f, a.longitude + (b.longitude - a.longitude) * f)
        return f to meters(nearest, p)
    }
}
