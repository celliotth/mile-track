package com.miletrack.app.domain.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DriveDetectionEngineTest {
    private val engine = DriveDetectionEngine(stopTimeoutMillis = 60_000L)

    @Test
    fun startsOnSpeedAndEndsAfterStopTimeout() {
        var t = 0L
        fun moving(offsetMeters: Double = 200.0): GpsSample {
            val sample = GpsSample(t, 37.0, -122.0 + offsetMeters / 100_000, 8f, 10f, false)
            t += 30_000
            return sample
        }
        fun stopped(): GpsSample {
            val sample = GpsSample(t, 37.0, -122.0, 0.5f, 10f, false)
            t += 30_000
            return sample
        }

        assertNull(engine.onSample(moving()))
        assertNull(engine.onSample(moving())) // need two high-speed fixes to start
        assertEquals(DetectionPhase.DRIVING, engine.phase)
        assertNull(engine.onSample(stopped()))
        assertNull(engine.onSample(stopped()))
        val completed = engine.onSample(stopped())
        assertNotNull(completed)
        assertEquals(DetectionPhase.IDLE, engine.phase)
        assert(completed!!.distanceMiles > 0.1)
    }

    @Test
    fun startsOnInVehicleHint() {
        val engine = DriveDetectionEngine(stopTimeoutMillis = 1_000L)
        var t = 0L
        assertNull(engine.onSample(GpsSample(t, 40.0, -75.0, 0f, 8f, inVehicle = true)))
        t += 5_000
        assertNull(engine.onSample(GpsSample(t, 40.001, -75.0, 6f, 8f, inVehicle = true)))
        t += 5_000
        assertNull(engine.onSample(GpsSample(t, 40.002, -75.0, 6f, 8f, inVehicle = true)))
        t += 5_000
        val done = engine.onSample(GpsSample(t, 40.002, -75.0, 0.5f, 8f, inVehicle = false))
        t += 2_000
        val completed = engine.onSample(GpsSample(t, 40.002, -75.0, 0.5f, 8f, inVehicle = false))
        assertNotNull(completed ?: done)
    }

    @Test
    fun startsAfterTwoConsecutiveHighSpeedFixesWithoutActivityRecognition() {
        val engine = DriveDetectionEngine(stopTimeoutMillis = 60_000L)
        assertNull(engine.onSample(GpsSample(0, 37.0, -122.0, 7f, 10f, inVehicle = null)))
        assertEquals(DetectionPhase.IDLE, engine.phase)
        assertNull(engine.onSample(GpsSample(5_000, 37.0002, -122.0, 7.2f, 10f, inVehicle = null)))
        assertEquals(DetectionPhase.DRIVING, engine.phase)
    }
}