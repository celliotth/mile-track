package com.miletrack.app.domain.detection

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A phone with no accelerometer and no significant-motion sensor: no shaking, no motion checks and
 * no "in vehicle" signal. As in the tracking service, GPS runs only during a drive or for two
 * minutes after [MoveWatch] notices movement in the idle Wi-Fi/cell fixes, one every 20 s.
 */
class PhoneWithoutMotionSensorsTest {
    private class Phone(seed: Long) {
        val engine = DriveDetectionEngine()
        val selector = FixSelector()
        val watch = MoveWatch().apply { hasMotionSensor = false }
        val random = Random(seed)
        val drives = mutableListOf<CompletedDrive>()
        var second = 0
        var north = 0.0
        var driven = 0.0
        var checkUntil = 0
        var checks = 0

        fun go(seconds: Int, mps: Double, gps: Boolean = true) = repeat(seconds) {
            second++
            north += mps
            driven += mps
            val driving = engine.phase != DetectionPhase.IDLE
            val gpsOn = driving || second < checkUntil
            if (gps && gpsOn && second % 5 == 0) {
                deliver(4.0, abs(mps + random.nextGaussian() * 0.25).toFloat(), 9f, satellite = true)
            }
            if (second % (if (gpsOn) 10 else 20) == 0) deliver(12.0, 0f, 25f, satellite = false)
            if (second % 60 == 0) engine.checkTimeout(second * 1_000L)?.let(::ended)
        }

        private fun deliver(error: Double, speed: Float, accuracy: Float, satellite: Boolean) {
            val n = north + random.nextGaussian() * error
            val e = random.nextGaussian() * error
            val sample = GpsSample(
                second * 1_000L + (if (satellite) 1 else 0), 36.0 + n / 111_195.0,
                -95.0 + e / (111_195.0 * cos(36.0 * PI / 180)), speed, accuracy, null, satellite, satellite,
            )
            if (!selector.use(sample)) return
            engine.onSample(sample)?.let(::ended)
            if (engine.phase == DetectionPhase.IDLE && watch.check(sample, second < checkUntil) != null) {
                checkUntil = second + 120
                checks++
            }
        }

        private fun ended(drive: CompletedDrive) {
            drives.add(drive)
            watch.onDriveEnded()
            checkUntil = 0
        }
    }

    private fun eachSeed(block: (Long) -> Unit) = (1L..10L).forEach(block)

    @Test
    fun drivesStartStayWholeAndEnd() = eachSeed { seed ->
        for (mps in listOf(8.0, 13.0, 29.0)) {
            val phone = Phone(seed)
            phone.go(1_800, 0.0)
            repeat(6) {
                phone.go(200, mps)
                phone.go(60, 0.0)
            }
            phone.go(400, 0.0)
            assertEquals("$mps m/s, seed $seed", 1, phone.drives.size)
            val miles = phone.driven / 1609.344
            assertEquals("$mps m/s, seed $seed", miles, phone.drives.single().distanceMiles, 0.5)
            assertEquals(DetectionPhase.IDLE, phone.engine.phase)
        }
    }

    @Test
    fun aGpsGapDoesNotSplitTheDrive() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(600, 0.0)
        phone.go(600, 25.0)
        phone.go(600, 25.0, gps = false)
        phone.go(600, 25.0)
        phone.go(400, 0.0)
        assertEquals("seed $seed", 1, phone.drives.size)
    }

    @Test
    fun lyingAtHomeAllDayStartsNothing() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(8 * 3_600, 0.0)
        assertTrue("seed $seed", phone.drives.isEmpty())
        assertEquals("seed $seed: GPS checks", 0, phone.checks)
    }
}
