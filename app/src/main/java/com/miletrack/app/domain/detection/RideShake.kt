package com.miletrack.app.domain.detection

import kotlin.math.sqrt

/**
 * Tells from the accelerometer whether the phone is riding in a moving car or being carried by
 * someone walking. It is asked only while satellite GPS is missing. It can't give speed or
 * distance (steady driving at any speed feels the same to it), and a phone held in a parked car can
 * look like a ride.
 *
 * It looks at how the total force varies within short windows, so how the phone lies doesn't
 * matter. The limits are estimates; the detection log records the measured level to check them.
 */
class RideShake {
    enum class Motion { RIDING, WALKING, NEITHER }

    private class Window(val endMillis: Long, val level: Double, val steps: Boolean)

    private var windowStart = Long.MIN_VALUE
    private val forces = ArrayList<Double>()

    /** Windows of the last minute, oldest first. */
    private val windows = ArrayDeque<Window>()

    /** Middle level (m/s²) of the last minute, for the log; null before the first window. */
    val level: Double? get() = windows.map { it.level }.sorted().let { it.getOrNull(it.size / 2) }

    /** Adds one reading. Every few seconds it returns what the last minute looks like. */
    fun add(timeMillis: Long, x: Float, y: Float, z: Float): Motion? {
        var motion: Motion? = null
        val elapsed = if (windowStart == Long.MIN_VALUE) 0 else timeMillis - windowStart
        if (windowStart == Long.MIN_VALUE || elapsed < 0 || elapsed >= WINDOW_MILLIS) {
            // Readings with a long hole between them (phone asleep) don't make a window.
            if (elapsed in WINDOW_MILLIS until 2 * WINDOW_MILLIS && forces.size >= MIN_READINGS) {
                motion = closeWindow(timeMillis, elapsed)
            }
            windowStart = timeMillis
            forces.clear()
        }
        forces.add(sqrt((x * x + y * y + z * z).toDouble()))
        return motion
    }

    private fun closeWindow(now: Long, lengthMillis: Long): Motion {
        val mean = forces.average()
        val level = sqrt(forces.sumOf { (it - mean) * (it - mean) } / forces.size)
        val steps = level >= MIN_WALK && rhythm(mean, forces.size * 1000.0 / lengthMillis) >= MIN_STEP_RHYTHM
        windows.addLast(Window(now, level, steps))
        while (now - windows.first().endMillis >= SPAN_MILLIS || now < windows.first().endMillis) windows.removeFirst()
        return when {
            windows.toList().takeLast(WALK_WINDOWS).count { it.steps } == WALK_WINDOWS -> Motion.WALKING
            windows.count { !it.steps && it.level in MIN_RIDE..MAX_RIDE } >= MIN_RIDE_WINDOWS -> Motion.RIDING
            else -> Motion.NEITHER
        }
    }

    /** How strongly the force repeats at the pace of footsteps: near 1 for walking, near 0 for a road. */
    private fun rhythm(mean: Double, perSecond: Double): Double {
        val total = forces.sumOf { (it - mean) * (it - mean) }
        if (total <= 0) return 0.0
        val lags = (perSecond * FASTEST_STEP_SECONDS).toInt().coerceAtLeast(1)..(perSecond * SLOWEST_STEP_SECONDS).toInt()
        return lags.maxOfOrNull { lag ->
            var sum = 0.0
            for (i in lag until forces.size) sum += (forces[i] - mean) * (forces[i - lag] - mean)
            sum / total * forces.size / (forces.size - lag)
        } ?: 0.0
    }

    fun reset() {
        windowStart = Long.MIN_VALUE
        forces.clear()
        windows.clear()
    }

    private companion object {
        const val WINDOW_MILLIS = 5_000L
        const val SPAN_MILLIS = 60_000L
        const val MIN_READINGS = 20

        /** Half a minute of it, so a door slam or picking the phone up once doesn't count. */
        const val MIN_RIDE_WINDOWS = 6

        /** Lying still is about 0.03 and an idling engine below 0.1; rough roads reach 2 or more. */
        const val MIN_RIDE = 0.15
        const val MAX_RIDE = 3.0

        /** Fifteen seconds of steps in a row: someone got out of the car. */
        const val WALK_WINDOWS = 3
        const val MIN_WALK = 0.8
        const val MIN_STEP_RHYTHM = 0.6
        const val FASTEST_STEP_SECONDS = 0.35
        const val SLOWEST_STEP_SECONDS = 0.75
    }
}
