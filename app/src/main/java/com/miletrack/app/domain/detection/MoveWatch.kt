package com.miletrack.app.domain.detection

/**
 * Notices from the occasional idle fixes that the phone has gone somewhere, for phones that have
 * no motion sensor or whose sensor misses a smooth car ride. The answer is only "worth checking
 * with GPS": Wi-Fi positions can hop while the phone lies still, so the next check then waits.
 */
class MoveWatch {
    /** Whether the phone's motion sensor also starts checks, so these can be rarer. */
    var hasMotionSensor = true

    private val fixes = ArrayDeque<GpsSample>()
    private var nextCheckAt = Long.MIN_VALUE

    /** Meters moved when GPS should have a look, otherwise null. */
    fun check(sample: GpsSample, alreadyChecking: Boolean): Double? {
        val now = sample.timestampMillis
        // Slow city driving covers little ground between two fixes, so look a bit further back,
        // but always at least at the fix before this one.
        while (fixes.size > 1 && now - fixes.first().timestampMillis > WINDOW_MILLIS) fixes.removeFirst()
        val moved = fixes.maxOfOrNull {
            DistanceCalculator.haversineMeters(it.latitude, it.longitude, sample.latitude, sample.longitude) -
                it.accuracyMeters - sample.accuracyMeters
        }
        fixes.addLast(sample)
        if (moved == null || moved < MIN_MOVE_METERS || alreadyChecking || now < nextCheckAt) return null
        nextCheckAt = now + if (hasMotionSensor) PAUSE_MILLIS else PAUSE_WITHOUT_SENSOR_MILLIS
        return moved
    }

    /** A drive just ended: what came before says nothing about moving from here. */
    fun onDriveEnded() = fixes.clear()

    /** The phone's clock was changed, so earlier times mean nothing. */
    fun reset() {
        fixes.clear()
        nextCheckAt = Long.MIN_VALUE
    }

    private companion object {
        const val WINDOW_MILLIS = 2 * 60_000L
        const val MIN_MOVE_METERS = 150.0
        const val PAUSE_MILLIS = 10 * 60_000L
        const val PAUSE_WITHOUT_SENSOR_MILLIS = 4 * 60_000L
    }
}
