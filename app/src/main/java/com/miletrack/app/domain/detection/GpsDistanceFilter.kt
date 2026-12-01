package com.miletrack.app.domain.detection

/**
 * Filters GPS jitter and impossible jumps before accumulating trip distance.
 */
class GpsDistanceFilter(
    private val maxAccuracyMeters: Float = 50f,
    private val minSegmentMeters: Double = 5.0,
    private val maxSpeedMetersPerSecond: Double = 70.0,
) {
    private var lastAccepted: GpsSample? = null
    private var totalMeters: Double = 0.0

    fun reset() {
        lastAccepted = null
        totalMeters = 0.0
    }

    fun totalMeters(): Double = totalMeters

    fun lastAccepted(): GpsSample? = lastAccepted

    /** Restores state saved from [totalMeters] / [lastAccepted], e.g. after the app was killed. */
    fun restore(totalMeters: Double, lastAccepted: GpsSample?) {
        this.totalMeters = totalMeters
        this.lastAccepted = lastAccepted
    }

    fun accept(sample: GpsSample): Boolean {
        if (sample.accuracyMeters > maxAccuracyMeters) return false
        val previous = lastAccepted ?: run {
            lastAccepted = sample
            return true
        }

        val segment = DistanceCalculator.haversineMeters(
            previous.latitude,
            previous.longitude,
            sample.latitude,
            sample.longitude,
        )
        val dtSeconds = (sample.timestampMillis - previous.timestampMillis).coerceAtLeast(1L) / 1000.0
        val impliedSpeed = segment / dtSeconds
        if (impliedSpeed > maxSpeedMetersPerSecond) return false
        if (segment < minSegmentMeters) return false

        totalMeters += segment
        lastAccepted = sample
        return true
    }
}