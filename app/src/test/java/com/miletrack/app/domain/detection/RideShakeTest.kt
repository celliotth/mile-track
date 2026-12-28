package com.miletrack.app.domain.detection

import java.util.Random
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RideShakeTest {
    private val random = Random(1)

    /** [perSecond] readings; returns the last time it looked like [wanted]. */
    private fun RideShake.feed(
        from: Int,
        seconds: Int,
        wanted: RideShake.Motion = RideShake.Motion.RIDING,
        perSecond: Int = 25,
        shake: (Double) -> Double,
    ): Long? {
        var last: Long? = null
        for (i in 0 until seconds * perSecond) {
            val t = from + i / perSecond.toDouble()
            add((t * 1000).toLong(), 0f, 0f, (9.81 + shake(t)).toFloat())?.let { if (it == wanted) last = (t * 1000).toLong() }
        }
        return last
    }

    @Test
    fun aMovingCarLooksLikeARide() {
        assertNotNull(RideShake().feed(0, 120) { random.nextGaussian() * 0.35 })
    }

    @Test
    fun lyingStillIdlingAndWalkingDoNot() {
        assertNull(RideShake().feed(0, 600) { random.nextGaussian() * 0.03 })
        assertNull(RideShake().feed(0, 600) { random.nextGaussian() * 0.08 })
        assertNull(RideShake().feed(0, 600) { 3.5 * sin(2 * PI * 1.9 * it) })
    }

    @Test
    fun pickingUpThePhoneOnceDoesNot() {
        assertNull(RideShake().feed(0, 300) { random.nextGaussian() * if (it in 100.0..112.0) 0.8 else 0.03 })
    }

    @Test
    fun stopsLookingLikeARideSoonAfterParking() {
        val shake = RideShake()
        shake.feed(0, 120) { random.nextGaussian() * 0.35 }
        val last = shake.feed(120, 300) { random.nextGaussian() * 0.03 }
        assertEquals(150.0, (last ?: 0) / 1000.0, 10.0)
    }

    @Test
    fun walkingIsRecognisedAndRoadsAreNot() {
        val walking = RideShake.Motion.WALKING
        for (perSecond in listOf(25, 50, 100)) for (pace in listOf(1.6, 1.8, 2.0, 2.2, 2.5)) {
            assertNotNull("$pace steps/s", RideShake().feed(0, 60, walking, perSecond) { 2.5 * sin(2 * PI * pace * it) + random.nextGaussian() * 0.6 })
        }
        for (rough in listOf(0.2, 0.5, 1.2, 2.5)) {
            assertNull("road $rough", RideShake().feed(0, 3_600, walking) { random.nextGaussian() * rough })
            assertNotNull("road $rough", RideShake().feed(0, 120) { random.nextGaussian() * rough })
        }
    }

    @Test
    fun aFasterSensorGivesTheSameAnswer() {
        val shake = RideShake()
        val seen = (0 until 60 * 50).mapNotNull {
            val t = it / 50.0
            shake.add((t * 1000).toLong(), 0f, 0f, (9.81 + 2.5 * sin(2 * PI * 1.9 * t)).toFloat())
        }
        assertEquals(RideShake.Motion.WALKING, seen.last())
    }

    /** Tyre hum, engine shake, evenly spaced bumps: regular, but not at the pace of footsteps. */
    @Test
    fun steadyVibrationIsNotFootsteps() {
        for (tenths in (8..14) + (29..120)) {
            val hertz = tenths / 10.0
            for (noise in listOf(0.0, 0.3)) {
                val hum = { t: Double -> 1.5 * 1.42 * sin(2 * PI * hertz * t) + random.nextGaussian() * noise }
                assertNull("$hertz Hz, noise $noise", RideShake().feed(0, 60, RideShake.Motion.WALKING, shake = hum))
                assertNotNull("$hertz Hz, noise $noise", RideShake().feed(0, 60, shake = hum))
            }
        }
    }

    /** Heel strikes make real steps spiky, so they carry a strong double-speed part. */
    @Test
    fun spikyStepsAreStillFootsteps() {
        for (pace in listOf(1.6, 1.9, 2.3)) {
            val steps = { t: Double -> 2.5 * sin(2 * PI * pace * t) + 1.2 * sin(4 * PI * pace * t + 1) + random.nextGaussian() * 0.6 }
            assertNotNull("$pace steps/s", RideShake().feed(0, 60, RideShake.Motion.WALKING, shake = steps))
        }
    }

    /** With too few readings a hum can't be told from steps, so the drive gets the benefit of the doubt. */
    @Test
    fun aSlowSensorNeverReportsFootsteps() {
        for (hertz in listOf(1.9, 8.0, 12.0)) {
            assertNull("$hertz Hz", RideShake().feed(0, 60, RideShake.Motion.WALKING, perSecond = 10) { 2.0 * sin(2 * PI * hertz * it) })
        }
    }
}
