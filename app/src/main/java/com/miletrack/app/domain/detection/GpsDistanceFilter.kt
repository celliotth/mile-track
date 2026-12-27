package com.miletrack.app.domain.detection

import kotlin.math.max

/**
 * Filters GPS jitter and impossible jumps before accumulating trip distance.
 *
 * Satellite fixes are the measure of distance. While they are missing, rougher fixes fill in, but
 * only provisionally: once satellites return, a filled-in stretch that is implausible next to the
 * straight line across the gap (a Wi-Fi spot that moved with the car, say) is replaced by it.
 */
class GpsDistanceFilter(
    private val maxAccuracyMeters: Float = 50f,
    private val minSegmentMeters: Double = 5.0,
    private val maxSpeedMetersPerSecond: Double = 70.0,
) {
    enum class Result { REJECTED, ACCEPTED, REPLACED_FILL_IN }

    private var lastAccepted: GpsSample? = null
    private var totalMeters: Double = 0.0

    /** Last satellite fix used, and the distance filled in from rougher fixes since. */
    private var lastSatellite: GpsSample? = null
    private var fillInMeters = 0.0

    fun reset() {
        lastAccepted = null
        totalMeters = 0.0
        lastSatellite = null
        fillInMeters = 0.0
    }

    fun totalMeters(): Double = totalMeters

    fun lastAccepted(): GpsSample? = lastAccepted

    /** Restores state saved from [totalMeters] / [lastAccepted], e.g. after the app was killed. */
    fun restore(totalMeters: Double, lastAccepted: GpsSample?) {
        reset()
        this.totalMeters = totalMeters
        this.lastAccepted = lastAccepted
        lastSatellite = lastAccepted?.takeIf { it.satellite }
    }

    fun accept(sample: GpsSample): Boolean = add(sample) != Result.REJECTED

    fun add(sample: GpsSample): Result {
        if (sample.accuracyMeters > maxAccuracyMeters) return Result.REJECTED
        val previous = lastAccepted ?: run {
            use(sample)
            return Result.ACCEPTED
        }
        val satellite = lastSatellite
        if (sample.satellite && !previous.satellite && satellite != null) {
            val straight = meters(satellite, sample)
            if (straight / seconds(satellite, sample) > maxSpeedMetersPerSecond) return Result.REJECTED
            val filledIn = fillInMeters + meters(previous, sample)
            val plausible = filledIn <= max(straight * MAX_ROAD_DETOUR, straight + MAX_FILL_IN_SLACK_METERS)
            totalMeters += (if (plausible) filledIn else straight) - fillInMeters
            use(sample)
            return if (plausible) Result.ACCEPTED else Result.REPLACED_FILL_IN
        }

        val segment = meters(previous, sample)
        if (segment / seconds(previous, sample) > maxSpeedMetersPerSecond) return Result.REJECTED
        // A move smaller than the fix's own error is mostly noise; many small ones would add up.
        // Wi-Fi/cell positions hop about at random, and a parked phone's GPS drifts, so both must
        // move further before it counts.
        val movingOnGps = sample.satellite && (!sample.hasSpeed || sample.speedMetersPerSecond >= MOVING_MPS)
        val perAccuracy = if (movingOnGps) SATELLITE_SEGMENT_PER_ACCURACY else ROUGH_SEGMENT_PER_ACCURACY
        if (segment < max(minSegmentMeters, sample.accuracyMeters * perAccuracy)) return Result.REJECTED

        totalMeters += segment
        if (!sample.satellite) fillInMeters += segment
        use(sample)
        return Result.ACCEPTED
    }

    private fun use(sample: GpsSample) {
        lastAccepted = sample
        if (sample.satellite) {
            lastSatellite = sample
            fillInMeters = 0.0
        }
    }

    private fun meters(a: GpsSample, b: GpsSample): Double =
        DistanceCalculator.haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude)

    private fun seconds(a: GpsSample, b: GpsSample): Double =
        (b.timestampMillis - a.timestampMillis).coerceAtLeast(1L) / 1000.0

    private companion object {
        const val SATELLITE_SEGMENT_PER_ACCURACY = 0.75
        const val MOVING_MPS = 1.0f
        const val ROUGH_SEGMENT_PER_ACCURACY = 2.0
        /** Roads are rarely more than this much longer than the straight line. */
        const val MAX_ROAD_DETOUR = 1.6
        const val MAX_FILL_IN_SLACK_METERS = 100.0
    }
}
