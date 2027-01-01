package com.miletrack.app.domain.detection

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whole rides through the same path as on the phone (source choice, then detection, then distance),
 * with satellite fixes every 5 s and combined Wi-Fi/cell fixes every 10 s, both with realistic error.
 */
class PhoneReplayTest {
    private enum class Wifi { NORMAL, TRAVELS_WITH_CAR, ROUGH, SILENT }

    private class Phone(seed: Long, stopMinutes: Double = 5.0) {
        val engine = DriveDetectionEngine(stopTimeoutMillis = (stopMinutes * 60_000).toLong())
        val selector = FixSelector()
        val random = Random(seed)
        val drives = mutableListOf<CompletedDrive>()
        var second = 0
        var north = 0.0
        var east = 0.0
        var heading = 0.0
        var driven = 0.0
        var driftNorth = 0.0
        var driftEast = 0.0
        val t get() = second * 1_000L

        /** Travels at [mps] with slight bends; [gps] false is a tunnel, garage or blocked phone. */
        fun go(seconds: Int, mps: Double, gps: Boolean = true, wifi: Wifi = Wifi.NORMAL, gpsError: Double = 6.0, shaking: Boolean = false, walking: Boolean = false) {
            val wifiSpot = north to east
            repeat(seconds) {
                second++
                if (mps > 0) heading += random.nextGaussian() * 0.01
                north += mps * cos(heading)
                east += mps * sin(heading)
                driven += mps
                // GPS error wanders slowly rather than jumping around.
                driftNorth = driftNorth * 0.98 + random.nextGaussian() * gpsError * 0.14
                driftEast = driftEast * 0.98 + random.nextGaussian() * gpsError * 0.14
                if (gps && second % 5 == 0) {
                    val speed = abs(mps + random.nextGaussian() * 0.25)
                    deliver(north + driftNorth, east + driftEast, speed.toFloat(), (gpsError * 1.5).toFloat(), true, true)
                }
                if (second % 10 == 0) {
                    when (wifi) {
                        Wifi.NORMAL -> deliver(north + noise(12.0), east + noise(12.0), 0f, 25f, false, false)
                        // The car's own Wi-Fi: always "here", confidently.
                        Wifi.TRAVELS_WITH_CAR -> deliver(wifiSpot.first + noise(5.0), wifiSpot.second + noise(5.0), 0f, 20f, false, false)
                        Wifi.ROUGH -> deliver(north + noise(400.0), east + noise(400.0), 0f, 900f, false, false)
                        Wifi.SILENT -> Unit
                    }
                }
                if (second % 5 == 0) {
                    engine.onMotion(
                        when {
                            walking -> RideShake.Motion.WALKING
                            shaking -> RideShake.Motion.RIDING
                            else -> RideShake.Motion.NEITHER
                        },
                        t,
                    )
                }
                if (second % 60 == 0) engine.checkTimeout(t)?.let(drives::add)
            }
        }

        private fun noise(size: Double) = random.nextGaussian() * size

        private fun deliver(n: Double, e: Double, speed: Float, accuracy: Float, hasSpeed: Boolean, satellite: Boolean) {
            val sample = GpsSample(
                t + (if (satellite) 1 else 0), 36.0 + n / 111_195.0, -95.0 + e / (111_195.0 * cos(36.0 * PI / 180)),
                speed, accuracy, null, hasSpeed, satellite,
            )
            if (selector.use(sample)) engine.onSample(sample)?.let(drives::add)
        }

        fun assertOneDrive(name: String, tolerance: Double = 0.03) {
            assertEquals("$name: drives", 1, drives.size)
            val miles = driven / 1609.344
            val got = drives.single().distanceMiles
            assertTrue("$name: recorded $got of $miles mi", abs(got - miles) <= miles * tolerance)
        }
    }

    private fun eachSeed(block: (Long) -> Unit) = (1L..10L).forEach(block)

    @Test
    fun highwayRideWithTravellingWifiIsOneAccurateDrive() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(120, 0.0)
        phone.go(3_600, 29.0, wifi = Wifi.TRAVELS_WITH_CAR)
        phone.go(400, 0.0, wifi = Wifi.TRAVELS_WITH_CAR)
        phone.assertOneDrive("travelling Wi-Fi, seed $seed")
        assertEquals(DetectionPhase.IDLE, phone.engine.phase)
    }

    @Test
    fun roughWifiAndCellPositionsDoNotDisturbTheDrive() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(1_800, 25.0, wifi = Wifi.ROUGH)
        phone.go(400, 0.0, wifi = Wifi.ROUGH)
        phone.assertOneDrive("rough Wi-Fi, seed $seed")
    }

    @Test
    fun cityDriveWithRedLightsAndCrawlingTrafficIsOneDrive() = eachSeed { seed ->
        val phone = Phone(seed)
        repeat(12) {
            phone.go(60, 13.0)
            phone.go(60, 0.0)
        }
        repeat(10) { // stop-and-go, never above 7 mph
            phone.go(15, 3.0)
            phone.go(45, 0.0)
        }
        phone.go(120, 13.0)
        phone.go(400, 0.0)
        phone.assertOneDrive("city, seed $seed", tolerance = 0.05)
    }

    @Test
    fun tunnelAndBlockedGpsKeepOneDriveWithTheRightMiles() = eachSeed { seed ->
        for (wifi in Wifi.entries) {
            val phone = Phone(seed)
            phone.go(600, 25.0, wifi = wifi)
            phone.go(180, 25.0, gps = false, wifi = wifi)
            phone.go(600, 25.0, wifi = wifi)
            phone.go(400, 0.0, wifi = wifi)
            phone.assertOneDrive("tunnel with $wifi, seed $seed", tolerance = 0.05)
        }
    }

    @Test
    fun parkingInAGarageEndsTheDrive() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(900, 13.0)
        phone.go(60, 3.0, gps = false)
        phone.go(1_200, 0.0, gps = false)
        phone.assertOneDrive("garage, seed $seed", tolerance = 0.05)
    }

    @Test
    fun parkedAndWalkingPhonesRecordNothing() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(1_800, 0.0)
        phone.go(1_800, 1.4)
        phone.go(1_800, 0.0, gpsError = 20.0)
        assertEquals("seed $seed", 0, phone.drives.size)
        assertEquals("seed $seed", DetectionPhase.IDLE, phone.engine.phase)
    }

    @Test
    fun walkingAwayAfterParkingEndsTheDriveWithoutAddingMiles() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(900, 13.0)
        val driven = phone.driven
        phone.go(30, 0.0)
        phone.go(900, 1.4)
        phone.driven = driven
        phone.assertOneDrive("walking away, seed $seed", tolerance = 0.06)
    }

    @Test
    fun parkedWithTheEngineOnDoesNotAddMiles() = eachSeed { seed ->
        val phone = Phone(seed, stopMinutes = 15.0)
        phone.go(600, 13.0)
        phone.go(840, 0.0, gpsError = 12.0)
        phone.go(600, 13.0)
        phone.go(920, 0.0)
        phone.assertOneDrive("long wait, seed $seed", tolerance = 0.04)
    }

    @Test
    fun anHourOfParkedGpsDriftAddsAlmostNothing() = eachSeed { seed ->
        val filter = GpsDistanceFilter()
        val random = Random(seed)
        var drift = 0.0
        for (i in 0 until 1_800) {
            drift = drift * 0.96 + random.nextGaussian() * 1.2
            val speed = abs(random.nextGaussian() * 0.25).toFloat()
            filter.accept(GpsSample(i * 2_000L, 36.0 + drift / 111_195.0, -95.0, speed, 9f, satellite = true))
        }
        assertTrue("seed $seed: ${filter.totalMeters()} m", filter.totalMeters() < 100)
    }

    /** GPS gone and the car's own Wi-Fi says "standing still": only the shaking shows the ride. */
    @Test
    fun shakingKeepsARideWithoutGpsTogether() = eachSeed { seed ->
        for ((shaking, drives) in listOf(true to 1, false to 2)) {
            val phone = Phone(seed)
            phone.go(600, 25.0)
            phone.go(1_200, 25.0, gps = false, wifi = Wifi.TRAVELS_WITH_CAR, shaking = shaking)
            phone.go(600, 25.0)
            phone.go(400, 0.0)
            assertEquals("shaking $shaking, seed $seed", drives, phone.drives.size)
        }
    }

    @Test
    fun parkedWithoutGpsStillEndsOnTimeOnceTheShakingStops() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(900, 13.0)
        phone.go(120, 0.0, gps = false, shaking = true)
        phone.go(420, 0.0, gps = false)
        assertEquals("seed $seed", 1, phone.drives.size)
        assertEquals("seed $seed", 900_000.0, phone.drives.single().endTimeMillis.toDouble(), 45_000.0)
    }

    /** Chase, Dec 28 2026: keep going on the motion sensor until GPS kicks back in. */
    @Test
    fun anHourAndAHalfWithoutGpsIsOneDriveWithTheRightMiles() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(600, 25.0)
        phone.go(5_400, 25.0, gps = false, wifi = Wifi.TRAVELS_WITH_CAR, shaking = true)
        phone.go(600, 25.0)
        phone.go(400, 0.0)
        assertEquals("seed $seed", 1, phone.drives.size)
        val miles = phone.driven / 1609.344
        // The gap is counted as a straight line, so bends in it are lost.
        val got = phone.drives.single().distanceMiles
        assertTrue("seed $seed: $got of $miles", got <= miles * 1.02 && got >= miles * 0.6)
    }

    @Test
    fun gpsLostAtARedLightDoesNotEndTheDrive() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(600, 25.0)
        phone.go(40, 0.0)
        phone.go(1_200, 25.0, gps = false, wifi = Wifi.TRAVELS_WITH_CAR, shaking = true)
        phone.go(600, 25.0)
        phone.go(400, 0.0)
        assertEquals("seed $seed", 1, phone.drives.size)
    }

    @Test
    fun aDriveThatEndsWithoutGpsEndsWhenTheRidingDid() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(600, 25.0)
        phone.go(1_800, 25.0, gps = false, wifi = Wifi.TRAVELS_WITH_CAR, shaking = true)
        phone.go(700, 0.0, gps = false, wifi = Wifi.TRAVELS_WITH_CAR)
        assertEquals("seed $seed", 1, phone.drives.size)
        assertEquals("seed $seed", 2_400_000.0, phone.drives.single().endTimeMillis.toDouble(), 45_000.0)
    }

    /** Parked in a garage, walked in, and using the phone all evening. */
    @Test
    fun walkingAwayEndsTheDriveEvenIfThePhoneIsUsedAfterwards() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(900, 13.0)
        phone.go(60, 0.0, gps = false)
        phone.go(60, 0.0, gps = false, walking = true)
        phone.go(400, 0.0, gps = false, shaking = true)
        assertEquals("seed $seed", 1, phone.drives.size)
        assertEquals("seed $seed", 900_000.0, phone.drives.single().endTimeMillis.toDouble(), 45_000.0)
    }

    @Test
    fun theMotionSensorCannotHoldADriveOpenAllDay() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(900, 13.0)
        phone.go(3 * 3_600, 0.0, gps = false, shaking = true)
        assertEquals("seed $seed", 1, phone.drives.size)
    }

    @Test
    fun workingGpsDecidesWhateverTheMotionSensorSays() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(900, 13.0)
        phone.go(400, 0.0, shaking = true)
        assertEquals("seed $seed", 1, phone.drives.size)
        assertEquals("seed $seed", 900_000.0, phone.drives.single().endTimeMillis.toDouble(), 15_000.0)
    }

    /** GPS is back, but the car happens to be waiting: that isn't the end of the trip. */
    @Test
    fun gpsComingBackAtARedLightDoesNotEndTheDrive() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(600, 25.0)
        phone.go(40, 0.0) // GPS and Wi-Fi both go quiet while waiting at a light
        phone.go(1_200, 25.0, gps = false, wifi = Wifi.SILENT, shaking = true)
        phone.go(60, 0.0)
        phone.go(600, 25.0)
        phone.go(400, 0.0)
        assertEquals("seed $seed", 1, phone.drives.size)
    }

    @Test
    fun aFlightIsNotRecordedAndTheDriveToTheAirportStays() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(1_200, 25.0)
        phone.go(3_600, 0.0)
        phone.assertOneDrive("to the airport, seed $seed")
        phone.go(600, 7.0) // taxi
        phone.go(10, 30.0) // take-off run and climb
        phone.go(10, 55.0)
        phone.go(120, 80.0)
        phone.go(3_600, 230.0)
        phone.go(300, 75.0)
        phone.go(20, 40.0)
        phone.go(600, 7.0) // taxi
        phone.go(1_800, 0.0)
        assertTrue("seed $seed: ${phone.drives}", phone.drives.drop(1).all { it.distanceMiles < 3.0 })
        assertTrue("seed $seed", phone.drives.size <= 2)
        val before = phone.drives.size
        phone.go(900, 25.0)
        phone.go(400, 0.0)
        assertEquals("seed $seed", before + 1, phone.drives.size)
        assertEquals("seed $seed", 900 * 25.0 / 1609.344, phone.drives.last().distanceMiles, 0.5)
    }

    @Test
    fun aVeryFastCarIsStillOneDrive() = eachSeed { seed ->
        val phone = Phone(seed)
        phone.go(600, 25.0)
        phone.go(120, 50.0)
        phone.go(600, 25.0)
        phone.go(400, 0.0)
        phone.assertOneDrive("fast car, seed $seed")
    }
}
