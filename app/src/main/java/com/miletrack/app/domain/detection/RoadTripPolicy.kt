package com.miletrack.app.domain.detection

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** One recorded trip, reduced to what road trip detection needs. */
data class TripLeg(
    val id: Long,
    val startMillis: Long,
    val endMillis: Long,
    val startLatitude: Double,
    val startLongitude: Double,
    val endLatitude: Double,
    val endLongitude: Double,
    val distanceMiles: Double,
)

/** A saved place (home, work, a client) as a circle on the map. */
data class PlaceCircle(val latitude: Double, val longitude: Double, val radiusMeters: Double)

/**
 * Spots road trips that got split by a longer stop (gas with everyone getting out, snacks, a rest
 * area) so they can be joined back together.
 *
 * A stop counts as a road trip stop when:
 * - the leg before it was long (highway distance, not an errand),
 * - the next leg starts where the car parked and is also a real drive,
 * - the next leg keeps heading the same general way instead of turning back,
 * - and the car didn't park at one of the user's saved places (home, work, a client), which
 *   would be a real destination.
 *
 * Everything here is offline math on the trip's own start and end points: no map or places service.
 */
object RoadTripPolicy {
    /** Stops up to this long join automatically when the trip looks like a road trip. */
    const val AUTO_JOIN_MAX_STOP_MILLIS = 40 * 60_000L

    /** Longer stops (a sit-down meal) are only suggested, never joined on their own. */
    const val SUGGEST_MAX_STOP_MILLIS = 3 * 60 * 60_000L

    const val MIN_PREVIOUS_LEG_MILES = 20.0
    const val MIN_NEXT_LEG_MILES_AUTO = 10.0
    const val MIN_NEXT_LEG_MILES_SUGGEST = 3.0

    /** Pump to parking spot to the restaurant next door. */
    const val MAX_RESTART_GAP_METERS = 800.0

    /** How far the next leg may bend away from the direction the trip was heading. */
    const val MAX_HEADING_CHANGE_DEGREES = 70.0

    /** Backfilled starts can land a little before the previous end. */
    private const val CLOCK_SLOP_MILLIS = 2 * 60_000L

    fun shouldAutoJoin(previous: TripLeg, next: TripLeg, places: List<PlaceCircle>): Boolean =
        continuesRoadTrip(previous, next, places, AUTO_JOIN_MAX_STOP_MILLIS, MIN_NEXT_LEG_MILES_AUTO)

    fun shouldSuggest(previous: TripLeg, next: TripLeg, places: List<PlaceCircle>): Boolean =
        continuesRoadTrip(previous, next, places, SUGGEST_MAX_STOP_MILLIS, MIN_NEXT_LEG_MILES_SUGGEST)

    fun continuesRoadTrip(
        previous: TripLeg,
        next: TripLeg,
        places: List<PlaceCircle>,
        maxStopMillis: Long,
        minNextLegMiles: Double,
    ): Boolean {
        val stop = next.startMillis - previous.endMillis
        if (stop < -CLOCK_SLOP_MILLIS || stop > maxStopMillis) return false
        if (previous.distanceMiles < MIN_PREVIOUS_LEG_MILES) return false
        if (next.distanceMiles < minNextLegMiles) return false

        val restartGap = DistanceCalculator.haversineMeters(
            previous.endLatitude, previous.endLongitude, next.startLatitude, next.startLongitude,
        )
        if (restartGap > MAX_RESTART_GAP_METERS) return false

        if (places.any { isInside(it, previous.endLatitude, previous.endLongitude) }) return false

        val headingBefore = bearingDegrees(
            previous.startLatitude, previous.startLongitude, previous.endLatitude, previous.endLongitude,
        )
        val headingAfter = bearingDegrees(
            next.startLatitude, next.startLongitude, next.endLatitude, next.endLongitude,
        )
        if (angleBetween(headingBefore, headingAfter) > MAX_HEADING_CHANGE_DEGREES) return false

        // Still getting farther from where the trip started, not looping back toward it.
        val reachedBefore = DistanceCalculator.haversineMeters(
            previous.startLatitude, previous.startLongitude, previous.endLatitude, previous.endLongitude,
        )
        val reachedAfter = DistanceCalculator.haversineMeters(
            previous.startLatitude, previous.startLongitude, next.endLatitude, next.endLongitude,
        )
        return reachedAfter > reachedBefore
    }

    /**
     * Groups of trips (oldest first, by id) that look like one road trip and haven't been joined.
     * [legs] can be in any order. Pairs the user already dismissed, keyed by [pairKey], are skipped.
     */
    fun suggestionGroups(
        legs: List<TripLeg>,
        places: List<PlaceCircle>,
        dismissedPairs: Set<String>,
    ): List<List<Long>> {
        val sorted = legs.sortedBy { it.startMillis }
        val groups = mutableListOf<List<Long>>()
        var current = mutableListOf<TripLeg>()
        for (leg in sorted) {
            val last = current.lastOrNull()
            // Measure the heading from the whole road trip so far, so gentle curves add up right.
            val soFar = current.firstOrNull()?.let { first ->
                last!!.copy(startLatitude = first.startLatitude, startLongitude = first.startLongitude,
                    distanceMiles = current.sumOf { it.distanceMiles })
            }
            if (soFar != null &&
                pairKey(last!!.id, leg.id) !in dismissedPairs &&
                shouldSuggest(soFar, leg, places)
            ) {
                current.add(leg)
            } else {
                if (current.size >= 2) groups.add(current.map { it.id })
                current = mutableListOf(leg)
            }
        }
        if (current.size >= 2) groups.add(current.map { it.id })
        return groups
    }

    fun pairKey(previousId: Long, nextId: Long): String = "$previousId-$nextId"

    private fun isInside(place: PlaceCircle, lat: Double, lon: Double): Boolean =
        DistanceCalculator.haversineMeters(place.latitude, place.longitude, lat, lon) <= place.radiusMeters

    internal fun bearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = sin(dLon) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    internal fun angleBetween(a: Double, b: Double): Double {
        val diff = abs(a - b) % 360.0
        return if (diff > 180.0) 360.0 - diff else diff
    }
}
