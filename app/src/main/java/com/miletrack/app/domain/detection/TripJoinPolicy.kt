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
}
