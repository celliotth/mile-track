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

    /** Ten readings a second; returns the last time it looked like [wanted]. */
    private fun RideShake.feed(
        from: Int,
        seconds: Int,
        wanted: RideShake.Motion = RideShake.Motion.RIDING,
        shake: (Double) -> Double,
    ): Long? {
        var last: Long? = null
        for (i in 0 until seconds * 10) {
            val t = from + i / 10.0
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
        for (pace in listOf(1.5, 1.8, 2.1, 2.5)) {
            assertNotNull("$pace steps/s", RideShake().feed(0, 60, walking) { 2.5 * sin(2 * PI * pace * it) + random.nextGaussian() * 0.6 })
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
}
