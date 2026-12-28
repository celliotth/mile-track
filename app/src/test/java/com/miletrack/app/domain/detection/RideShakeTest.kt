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
        for (perSecond in listOf(20, 21, 23, 25, 26, 50)) for (step in (16..28) + (57..240)) {
            val hertz = step / 20.0
            for (noise in listOf(0.0, 0.3)) {
                val hum = { t: Double -> 1.5 * 1.42 * sin(2 * PI * hertz * t + 0.7) + random.nextGaussian() * noise }
                assertNull("$hertz Hz, $perSecond readings/s, noise $noise", RideShake().feed(0, 60, RideShake.Motion.WALKING, perSecond, hum))
                assertNotNull("$hertz Hz, $perSecond readings/s, noise $noise", RideShake().feed(0, 60, perSecond = perSecond, shake = hum))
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

    /** Every pace from 1.5 to 2.5 steps a second, and nothing just outside it, at any sensor speed. */
    @Test
    fun theLimitsOfWalkingPaceAreSharp() {
        for (perSecond in listOf(20, 21, 25, 26, 50, 100)) for (hundredths in 130..310 step 5) {
            if (hundredths in 141..149 || hundredths in 251..279) continue // either answer is fine
            val hertz = hundredths / 100.0
            val walks = hundredths in 150..250
            for (noise in listOf(0.0, 0.3, 0.6)) for (start in 0 until 4) {
                val sway = { t: Double -> 2.5 * sin(2 * PI * hertz * t + start * PI / 2) + random.nextGaussian() * noise }
                val case = "$hertz Hz, $perSecond readings/s, noise $noise, start $start"
                val walking = RideShake().feed(0, 60, RideShake.Motion.WALKING, perSecond, sway)
                val riding = RideShake().feed(0, 60, RideShake.Motion.RIDING, perSecond, sway)
                assertEquals("walking at $case", walks, walking != null)
                assertEquals("riding at $case", !walks, riding != null)
            }
        }
    }

    /** With too few readings a fast hum can't be told from steps, so neither is claimed. */
    @Test
    fun aSlowSensorTakesWalkingForNothing() {
        for (perSecond in 10..19) {
            for (hertz in listOf(1.5, 1.9, 2.5, 8.0, 12.0)) for (wanted in listOf(RideShake.Motion.WALKING, RideShake.Motion.RIDING)) {
                assertNull("$hertz Hz, $perSecond readings/s, $wanted", RideShake().feed(0, 60, wanted, perSecond) { 2.5 * sin(2 * PI * hertz * it + 1) })
            }
            assertNotNull("smooth road, $perSecond readings/s", RideShake().feed(0, 60, perSecond = perSecond) { random.nextGaussian() * 0.35 })
        }
    }
}
