package com.miletrack.app.domain.model

/**
 * How long the car must be stopped before a trip ends: 3 to 15 minutes in half-minute steps.
 * Shorter times split drives at long lights, so they can't be picked, and a value saved by an
 * older version or an old backup is moved into the range by [clean].
 */
object StopTimeout {
    const val MIN_MINUTES = 3.0
    const val MAX_MINUTES = 15.0
    const val DEFAULT_MINUTES = 5.0

    /** Half-minute stops between the two ends. */
    const val SLIDER_STEPS = 23

    fun clean(minutes: Double): Double =
        if (minutes.isNaN()) DEFAULT_MINUTES else (Math.round(minutes * 2) / 2.0).coerceIn(MIN_MINUTES, MAX_MINUTES)

    fun toMillis(minutes: Double): Long = (clean(minutes) * 60_000).toLong()

    /** "5 min", "5.5 min" */
    fun label(minutes: Double): String {
        val m = clean(minutes)
        return if (m % 1.0 == 0.0) "${m.toInt()} min" else "${m.toInt()}.5 min"
    }
}
