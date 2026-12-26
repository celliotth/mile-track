package com.miletrack.app.domain.detection

/**
 * Decides whether a just-finished trip is really the continuation of the previous one after a
 * short stop (gas, drive-thru, dropping someone off) and should be joined onto it.
 */
object TripJoinPolicy {
    /** Allows for the new trip's backfilled start being a little before the old trip's end. */
    private const val CLOCK_SLOP_MILLIS = 2 * 60_000L

    fun shouldJoin(
        previousEndMillis: Long,
        previousEndLatitude: Double,
        previousEndLongitude: Double,
        nextStartMillis: Long,
        nextStartLatitude: Double,
        nextStartLongitude: Double,
        maxStopMillis: Long,
        maxGapMeters: Double = 500.0,
    ): Boolean {
        if (maxStopMillis <= 0) return false
        val stop = nextStartMillis - previousEndMillis
        if (stop < -CLOCK_SLOP_MILLIS || stop > maxStopMillis) return false
        val gap = DistanceCalculator.haversineMeters(
            previousEndLatitude,
            previousEndLongitude,
            nextStartLatitude,
            nextStartLongitude,
        )
        return gap <= maxGapMeters
    }

    /**
     * Miles driven between two trips while the app couldn't see the car, or 0 if they aren't one
     * ride. When GPS drops out for a while, the next trip starts miles down the road. If covering
     * that distance leaves less than [maxStopMillis] for a stop, the car was driving nearly the whole
     * time, so it is one ride. The straight line is the least it can have driven.
     */
    fun unseenDrivingMiles(
        previousEndMillis: Long,
        previousEndLatitude: Double,
        previousEndLongitude: Double,
        nextStartMillis: Long,
        nextStartLatitude: Double,
        nextStartLongitude: Double,
        maxStopMillis: Long,
    ): Double {
        val elapsed = nextStartMillis - previousEndMillis
        if (maxStopMillis <= 0 || elapsed <= 0 || elapsed > MAX_UNSEEN_MILLIS) return 0.0
        val meters = DistanceCalculator.haversineMeters(
            previousEndLatitude,
            previousEndLongitude,
            nextStartLatitude,
            nextStartLongitude,
        )
        val averageMps = meters / (elapsed / 1000.0)
        if (meters < MIN_UNSEEN_METERS || averageMps < MIN_UNSEEN_MPS || averageMps > MAX_UNSEEN_MPS) return 0.0
        val possibleStopMillis = elapsed - (meters / TYPICAL_HIGHWAY_MPS * 1000).toLong()
        return if (possibleStopMillis <= maxStopMillis) DistanceCalculator.metersToMiles(meters) else 0.0
    }

    private const val MAX_UNSEEN_MILLIS = 60 * 60_000L
    private const val MIN_UNSEEN_METERS = 500.0
    private const val MIN_UNSEEN_MPS = 6.7 // ~15 mph
    private const val MAX_UNSEEN_MPS = 45.0 // ~100 mph; faster is a flight or a bad fix
    private const val TYPICAL_HIGHWAY_MPS = 27.0 // ~60 mph
}
