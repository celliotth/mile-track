package com.miletrack.app.domain.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The motion check right before a drive ends, for phones that are slow to answer. */
class MotionCheckTest {
    private val stopTimeout = 5 * 60_000L

    /** Driving on GPS until 60 s, then nothing at all. */
    private fun drivingThenSilent(motionSensor: Boolean) = DriveDetectionEngine(stopTimeoutMillis = stopTimeout).apply {
        hasMotionSensor = motionSensor
        for (second in 0..60) {
            onSample(
                GpsSample(
                    latitude = 36.0 + second * 0.0002, longitude = -95.0, speedMetersPerSecond = 22f,
                    accuracyMeters = 5f, timestampMillis = second * 1_000L, satellite = true,
                ),
            )
        }
        assertEquals(DetectionPhase.DRIVING, phase)
    }

    private val due = 60_000L + stopTimeout + 1_000L

    @Test
    fun aDriveWaitsForTheFirstMotionAnswer() {
        val engine = drivingThenSilent(motionSensor = true)
        // The phone slept: the sensor is switched on only now, when the drive is already due to end.
        engine.onMotionStarted(due)
        assertNull(engine.checkTimeout(due))
        for (t in 5..60 step 5) {
            engine.onMotion(if (t < 30) RideShake.Motion.NEITHER else RideShake.Motion.RIDING, due + t * 1_000L)
            assertNull("$t s", engine.checkTimeout(due + t * 1_000L))
        }
    }

    @Test
    fun aParkedPhoneEndsTheDriveOnceTheSensorHasAnswered() {
        val engine = drivingThenSilent(motionSensor = true)
        engine.onMotionStarted(due)
        assertNull(engine.checkTimeout(due))
        for (t in 5..60 step 5) engine.onMotion(RideShake.Motion.NEITHER, due + t * 1_000L)
        assertEquals(60_000L, engine.checkTimeout(due + 60_000L)?.endTimeMillis)
    }

    @Test
    fun aSensorThatNeverAnswersOnlyDelaysTheEndALittle() {
        val engine = drivingThenSilent(motionSensor = true)
        assertNull(engine.checkTimeout(due))
        assertNotNull(engine.checkTimeout(due + 3 * 60_000L))
    }

    @Test
    fun aPhoneWithoutTheSensorEndsOnTime() {
        assertNotNull(drivingThenSilent(motionSensor = false).checkTimeout(due))
    }
}
