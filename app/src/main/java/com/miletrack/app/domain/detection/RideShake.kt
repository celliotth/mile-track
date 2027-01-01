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

    private class Window(val endMillis: Long, val level: Double, val steps: Boolean, val ride: Boolean)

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
        val perSecond = forces.size * 1000.0 / lengthMillis
        // Too few readings turn a fast hum into a slow one, so steps can't be told apart from it.
        val canTellSteps = perSecond >= MIN_READINGS_PER_SECOND
        val steps = canTellSteps && level >= MIN_WALK && feelsLikeSteps(mean, perSecond)
        // Then only shaking too weak for walking counts as a ride.
        val ride = !steps && level >= MIN_RIDE && level <= if (canTellSteps) MAX_RIDE else MIN_WALK
        windows.addLast(Window(now, level, steps, ride))
        while (now - windows.first().endMillis >= SPAN_MILLIS || now < windows.first().endMillis) windows.removeFirst()
        return when {
            windows.toList().takeLast(WALK_WINDOWS).count { it.steps } == WALK_WINDOWS -> Motion.WALKING
            windows.count { it.ride } >= MIN_RIDE_WINDOWS -> Motion.RIDING
            else -> Motion.NEITHER
        }
    }

    /**
     * True if the force repeats strongly, and the shortest time after which it does is that of a
     * footstep. A faster hum (tyres, engine) also repeats after two or three of its own beats, which
     * can be as long as a step, and a car bouncing on its springs is slower than walking.
     */
    private fun feelsLikeSteps(mean: Double, perSecond: Double): Boolean {
        val repeat = (0..(perSecond * LONGEST_BEAT_SECONDS).toInt()).map { lag -> repeatsAfter(lag, mean) }
        val falls = repeat.indexOfFirst { it <= 0 }
        if (falls < 0) return false
        val strongest = repeat.drop(falls).max()
        if (strongest < MIN_STEP_RHYTHM) return false
        var beat = (falls until repeat.size).first { repeat[it] >= strongest * SAME_BEAT }
        while (beat + 1 < repeat.size && repeat[beat + 1] > repeat[beat]) beat++
        // Steps rarely last a whole number of readings: the top of the curve lies in between.
        val before = repeat[beat - 1]
        val after = repeat.getOrElse(beat + 1) { return false }
        val curve = before - 2 * repeat[beat] + after
        val between = if (curve < 0) ((before - after) / (2 * curve)).coerceIn(-0.5, 0.5) else 0.0
        return (beat + between) / perSecond in FASTEST_STEP_SECONDS..SLOWEST_STEP_SECONDS
    }

    /** 1 when the force is the same again [lag] readings later, around 0 when it's unrelated. */
    private fun repeatsAfter(lag: Int, mean: Double): Double {
        val total = forces.sumOf { (it - mean) * (it - mean) }
        if (total <= 0 || lag >= forces.size) return 0.0
        var sum = 0.0
        for (i in lag until forces.size) sum += (forces[i] - mean) * (forces[i - lag] - mean)
        return sum / total * forces.size / (forces.size - lag)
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

        /** Halfway between 2.5 steps a second and a 2.9 Hz hum, and between 1.5 steps and a 1.4 Hz bounce. */
        const val FASTEST_STEP_SECONDS = 0.372
        const val SLOWEST_STEP_SECONDS = 0.69
        const val LONGEST_BEAT_SECONDS = 1.1

        /** A hum's first repeat can fall between two readings and look this much weaker than a later one. */
        const val SAME_BEAT = 0.6
        const val MIN_READINGS_PER_SECOND = 20.0
    }
}
