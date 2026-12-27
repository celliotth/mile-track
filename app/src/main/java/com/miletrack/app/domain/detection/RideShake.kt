package com.miletrack.app.domain.detection

import kotlin.math.sqrt

/**
 * Tells from the accelerometer whether the phone is shaking the way it does in a moving car. Only
 * a hint for when satellite GPS is missing: it can't give speed or distance, and a phone held in a
 * parked car can look the same.
 *
 * It compares how much the total force varies within short windows, so how the phone lies doesn't
 * matter. The limits are estimates; the detection log records the measured level to check them.
 */
class RideShake {
    private var windowStart = Long.MIN_VALUE
    private var count = 0
    private var sum = 0.0
    private var sumOfSquares = 0.0

    /** Recent windows: when each ended and how much it shook (m/s²), oldest first. */
    private val windows = ArrayDeque<Pair<Long, Double>>()

    /** Middle level of the last minute, for the log; null before the first window. */
    val level: Double? get() = windows.map { it.second }.sorted().let { it.getOrNull(it.size / 2) }

    /** Adds one reading. Returns the time when the last minute looks like a ride, otherwise null. */
    fun add(timeMillis: Long, x: Float, y: Float, z: Float): Long? {
        var riding: Long? = null
        val elapsed = if (windowStart == Long.MIN_VALUE) 0 else timeMillis - windowStart
        if (windowStart == Long.MIN_VALUE || elapsed < 0 || elapsed >= WINDOW_MILLIS) {
            // Readings with a long hole between them (phone asleep) don't make a window.
            if (elapsed in WINDOW_MILLIS until 2 * WINDOW_MILLIS && count >= MIN_READINGS) riding = closeWindow(timeMillis)
            windowStart = timeMillis
            count = 0
            sum = 0.0
            sumOfSquares = 0.0
        }
        val force = sqrt((x * x + y * y + z * z).toDouble())
        count++
        sum += force
        sumOfSquares += force * force
        return riding
    }

    private fun closeWindow(now: Long): Long? {
        val mean = sum / count
        windows.addLast(now to sqrt((sumOfSquares / count - mean * mean).coerceAtLeast(0.0)))
        while (now - windows.first().first >= SPAN_MILLIS || now < windows.first().first) windows.removeFirst()
        return now.takeIf { windows.count { it.second in MIN_RIDE..MAX_RIDE } >= MIN_RIDE_WINDOWS }
    }

    fun reset() {
        windowStart = Long.MIN_VALUE
        windows.clear()
    }

    private companion object {
        const val WINDOW_MILLIS = 5_000L
        const val SPAN_MILLIS = 60_000L
        const val MIN_READINGS = 20

        /** Half a minute of it, so a door slam or picking the phone up once doesn't count. */
        const val MIN_RIDE_WINDOWS = 6

        /** Lying still is about 0.03 and an idling engine below 0.1; walking is well above 1.5. */
        const val MIN_RIDE = 0.15
        const val MAX_RIDE = 1.5
    }
}
