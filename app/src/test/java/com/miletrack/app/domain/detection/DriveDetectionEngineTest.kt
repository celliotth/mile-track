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

    // ~111 m per 0.001 degree of latitude.
    private fun fix(t: Long, latStep: Int, speed: Float, accuracy: Float = 8f) =
        GpsSample(t, 36.0 + latStep * 0.001, -95.9, speed, accuracy, inVehicle = null)

    @Test
    fun backfillsStartToLastStationaryFixBeforeDetection() {
        val engine = DriveDetectionEngine(stopTimeoutMillis = 60_000L)
        engine.onSample(fix(0, 0, 0f)) // parked
        engine.onSample(fix(20_000, 1, 3f)) // pulling out, slow
        engine.onSample(fix(40_000, 3, 5f)) // neighborhood street
        engine.onSample(fix(60_000, 6, 7f)) // first fast fix
        engine.onSample(fix(65_000, 7, 7.5f)) // second fast fix → detection
        assertEquals(DetectionPhase.DRIVING, engine.phase)
        assertEquals(0L, engine.activeStartTimeMillis())
        val path = engine.activePath()
        assertEquals(5, path.size)
        assertEquals(36.0, path.first().latitude, 1e-9)
        // Distance covers the backfilled stretch (~7 × 111 m ≈ 0.48 mi), not just the last fix.
        assert(engine.activeDistanceMiles() > 0.45) { "distance ${engine.activeDistanceMiles()}" }
    }

    @Test
    fun usesStaleParkedFixAsStartLocationWithEstimatedDepartureTime() {
        val engine = DriveDetectionEngine(stopTimeoutMillis = 60_000L)
        engine.onSample(fix(0, 0, 0f)) // parked an hour ago; no fixes since (phone was still)
        val oneHour = 3_600_000L
        engine.onSample(fix(oneHour, 5, 7f))
        engine.onSample(fix(oneHour + 5_000, 6, 7f))
        assertEquals(DetectionPhase.DRIVING, engine.phase)
        val start = engine.activeStartTimeMillis()!!
        // ~555 m at the assumed 8 m/s ≈ 69 s before the first moving fix — not an hour earlier.
        assert(start in (oneHour - 90_000)..(oneHour - 50_000)) { "start $start" }
        assertEquals(36.0, engine.activePath().first().latitude, 1e-9)
    }

    @Test
    fun ignoresFarAwayStaleAnchor() {
        val engine = DriveDetectionEngine(stopTimeoutMillis = 60_000L)
        engine.onSample(fix(0, 0, 0f))
        val later = 3_600_000L
        engine.onSample(fix(later, 50, 7f)) // ~5.5 km away: phone moved without fixes, don't trust it
        engine.onSample(fix(later + 5_000, 51, 7f))
        assertEquals(later, engine.activeStartTimeMillis())
    }

    @Test
    fun completedDriveCarriesPathAndNextDriveStartsWhereLastEnded() {
        val engine = DriveDetectionEngine(stopTimeoutMillis = 30_000L)
        var t = 0L
        engine.onSample(fix(t, 0, 7f)); t += 5_000
        for (i in 1..10) { engine.onSample(fix(t, i, 7f)); t += 5_000 }
        engine.onSample(fix(t, 10, 0f)); t += 35_000
        val completed = engine.onSample(fix(t, 10, 0f))
        assertNotNull(completed)
        assert(completed!!.path.size >= 10) { "path ${completed.path.size}" }
        assertEquals(completed.path.sortedBy { it.timestampMillis }, completed.path)

        // Next drive: no stationary fix seen since (phone was still), so the start comes from the
        // previous drive's end point.
        val next = t + 600_000
        engine.onSample(fix(next, 12, 7f))
        engine.onSample(fix(next + 5_000, 13, 7f))
        assertEquals(36.010, engine.activePath().first().latitude, 1e-9)
    }

    @Test
    fun inaccurateIdleFixesAreNotUsedForBackfill() {
        val engine = DriveDetectionEngine(stopTimeoutMillis = 60_000L)
        engine.onSample(fix(0, 0, 0f, accuracy = 400f)) // cell-tower quality fix
        engine.onSample(fix(20_000, 2, 7f))
        engine.onSample(fix(25_000, 3, 7f))
        assertEquals(20_000L, engine.activeStartTimeMillis())
    }

    @Test
    fun endTimeIsWhenTheCarStoppedNotWhenTimeoutFired() {
        val engine = DriveDetectionEngine(stopTimeoutMillis = 300_000L)
        var t = 0L
        for (i in 0..10) { engine.onSample(fix(t, i, 8f)); t += 5_000 }
        val stoppedAt = t
        engine.onSample(fix(t, 10, 0f)); t += 310_000
        val completed = engine.onSample(fix(t, 10, 0f))
        assertNotNull(completed)
        assertEquals(stoppedAt, completed!!.endTimeMillis)
    }

    @Test
    fun checkTimeoutEndsDriveWhenNoFixesArriveWhileParked() {
        val engine = DriveDetectionEngine(stopTimeoutMillis = 300_000L)
        var t = 0L
        for (i in 0..10) { engine.onSample(fix(t, i, 8f)); t += 5_000 }
        val lastFix = t - 5_000
        assertNull(engine.checkTimeout(lastFix + 60_000))
        val completed = engine.checkTimeout(lastFix + 301_000)
        assertNotNull(completed)
        assertEquals(lastFix, completed!!.endTimeMillis)
        assertEquals(DetectionPhase.IDLE, engine.phase)
    }

    @Test
    fun snapshotRestoreResumesDriveWithSameDistanceAndPath() {
        val engine = DriveDetectionEngine(stopTimeoutMillis = 300_000L)
        var t = 0L
        for (i in 0..6) { engine.onSample(fix(t, i, 8f)); t += 5_000 }
        val snap = engine.snapshot()!!

        val revived = DriveDetectionEngine(stopTimeoutMillis = 300_000L)
        revived.restore(snap)
        assertEquals(DetectionPhase.DRIVING, revived.phase)
        assertEquals(engine.activeDistanceMiles(), revived.activeDistanceMiles(), 1e-9)
        assertEquals(engine.activePath(), revived.activePath())

        for (i in 7..12) { revived.onSample(fix(t, i, 8f)); t += 5_000 }
        revived.onSample(fix(t, 12, 0f)); t += 301_000
        val completed = revived.onSample(fix(t, 12, 0f))
        assertNotNull(completed)
        assertEquals(0L, completed!!.startTimeMillis)
        assert(completed.distanceMiles > 0.8) { "distance ${completed.distanceMiles}" } // ~12 × 111 m
    }

    @Test
    fun forceCompleteAtLastFixEndsImmediately() {
        val engine = DriveDetectionEngine(stopTimeoutMillis = 300_000L)
        var t = 0L
        for (i in 0..10) { engine.onSample(fix(t, i, 8f)); t += 5_000 }
        val completed = engine.forceCompleteAtLastFix(t + 2_000)
        assertNotNull(completed)
        assertEquals(t + 2_000, completed!!.endTimeMillis)
        assertNull(engine.snapshot())
    }

    @Test
    fun endsAfterStopTimeoutEvenWhileStillMarkedInVehicle() {
        // Parked with the phone in hand: GPS keeps reporting, Android still says "in vehicle".
        val engine = DriveDetectionEngine(stopTimeoutMillis = 60_000L)
        var t = 0L
        var lat = 40.0
        repeat(12) {
            engine.onSample(GpsSample(t, lat, -75.0, 12f, 8f, inVehicle = true))
            t += 5_000
            lat += 0.0005
        }
        assertEquals(DetectionPhase.DRIVING, engine.phase)
        var completed: CompletedDrive? = null
        repeat(20) {
            completed = completed ?: engine.onSample(GpsSample(t, lat, -75.0, 0.3f, 8f, inVehicle = true))
            t += 5_000
        }
        assertNotNull(completed)
        assertEquals(DetectionPhase.IDLE, engine.phase)
        // The leftover "in vehicle" hint must not open a new trip while still parked.
        engine.onSample(GpsSample(t, lat, -75.0, 0.2f, 8f, inVehicle = true))
        assertEquals(DetectionPhase.IDLE, engine.phase)
    }

    /** Drives north at [mps] for [seconds], a fix every [step] s, with GPS reporting [reportedSpeed]. */
    private class Ride(val engine: DriveDetectionEngine, val inVehicle: Boolean?, val step: Int = 5) {
        var t = 0L
        var lat = 40.0
        val completed = mutableListOf<CompletedDrive>()

        fun go(seconds: Int, mps: Double, reportedSpeed: Float = mps.toFloat(), accuracy: Float = 8f) {
            repeat(seconds / step) {
                t += step * 1_000L
                lat += mps * step / 111_195.0
                engine.onSample(GpsSample(t, lat, -75.0, reportedSpeed, accuracy, inVehicle, hasSpeed = reportedSpeed > 0f || mps == 0.0))?.let(completed::add)
            }
        }

        /** No fixes at all; the service still checks the timeout once a minute. */
        fun silence(minutes: Int) {
            repeat(minutes) {
                t += 60_000
                engine.checkTimeout(t)?.let(completed::add)
            }
        }
    }

    @Test
    fun slowCrawlInVehicleDoesNotSplitTheDrive() {
        val ride = Ride(DriveDetectionEngine(stopTimeoutMillis = 60_000L), inVehicle = true)
        ride.go(120, 15.0)
        ride.go(300, 1.3) // bumper to bumper, about 3 mph
        ride.go(120, 15.0)
        assertEquals(0, ride.completed.size)
        assertEquals(DetectionPhase.DRIVING, ride.engine.phase)
    }

    @Test
    fun movingFixesWithoutASpeedDoNotSplitTheDrive() {
        // Wi-Fi and cell fixes carry no speed, which Android reports as 0.
        for (hint in listOf(true, null)) {
            val ride = Ride(DriveDetectionEngine(stopTimeoutMillis = 60_000L), inVehicle = hint)
            ride.go(120, 15.0)
            ride.go(300, 15.0, reportedSpeed = 0f, accuracy = 20f)
            assertEquals("hint $hint", 0, ride.completed.size)
            ride.go(120, 15.0)
            assertEquals("hint $hint", DetectionPhase.DRIVING, ride.engine.phase)
        }
    }

    @Test
    fun gpsDropoutAtSpeedDoesNotSplitTheDriveButStillEndsIt() {
        val ride = Ride(DriveDetectionEngine(stopTimeoutMillis = 60_000L), inVehicle = true)
        ride.go(120, 25.0)
        ride.silence(3)
        assertEquals(0, ride.completed.size)
        ride.go(60, 25.0)
        assertEquals(DetectionPhase.DRIVING, ride.engine.phase)
        ride.silence(6)
        assertEquals(1, ride.completed.size)
    }

    @Test
    fun parkingWithNoMoreFixesStillEndsOnTheStopTimeout() {
        val ride = Ride(DriveDetectionEngine(stopTimeoutMillis = 60_000L), inVehicle = true)
        ride.go(120, 15.0)
        ride.go(10, 2.0) // rolling into the parking spot
        ride.silence(1)
        assertEquals(1, ride.completed.size)
    }

    @Test
    fun walkingAwayFromTheCarStillEndsTheDrive() {
        val ride = Ride(DriveDetectionEngine(stopTimeoutMillis = 60_000L), inVehicle = false)
        ride.go(120, 15.0)
        ride.go(180, 1.4)
        assertEquals(1, ride.completed.size)
    }

    @Test
    fun parkedGpsWanderStillEndsTheDrive() {
        val ride = Ride(DriveDetectionEngine(stopTimeoutMillis = 60_000L), inVehicle = true)
        ride.go(120, 15.0)
        val parkedLat = ride.lat
        repeat(24) { i ->
            ride.lat = parkedLat + (if (i % 2 == 0) 0.0007 else 0.0) // jumps about 80 m on 40 m fixes
            ride.go(5, 0.0, accuracy = 40f)
        }
        assertEquals(1, ride.completed.size)
    }

    @Test
    fun highwayFixesWithoutASpeedStartADrive() {
        for ((accuracy, every) in listOf(20f to 1, 150f to 1, 20f to 4)) {
            val ride = Ride(DriveDetectionEngine(stopTimeoutMillis = 300_000L), inVehicle = null)
            repeat(24 / every) {
                ride.t += 5_000L * (every - 1)
                ride.lat += 25.0 * 5 * (every - 1) / 111_195.0
                ride.go(5, 25.0, reportedSpeed = 0f, accuracy = accuracy)
            }
            assertNotNull("±$accuracy m, every ${every * 5} s", ride.engine.snapshot())
        }
    }

    @Test
    fun driveStartedFromFixesWithoutASpeedKeepsTheFirstStretch() {
        val ride = Ride(DriveDetectionEngine(stopTimeoutMillis = 300_000L), inVehicle = null)
        ride.go(60, 0.0)
        ride.go(120, 25.0, reportedSpeed = 0f, accuracy = 20f)
        assert(ride.engine.activeDistanceMiles() > 1.7) { "distance ${ride.engine.activeDistanceMiles()}" }
    }

    @Test
    fun wifiJumpsAtHomeAndWalkingDoNotStartADrive() {
        val home = DriveDetectionEngine()
        repeat(60) { i ->
            val lat = 40.0 + (i % 2) * 0.005 // two Wi-Fi spots about 550 m apart
            home.onSample(GpsSample(i * 20_000L, lat, -75.0, 0f, 30f, null))
        }
        assertEquals(DetectionPhase.IDLE, home.phase)
        val walk = Ride(DriveDetectionEngine(), inVehicle = null)
        walk.go(900, 1.5, reportedSpeed = 0f)
        assertEquals(DetectionPhase.IDLE, walk.engine.phase)
    }

    @Test
    fun weakFixesMidDriveAreNotAStop() {
        // Dec 25, 4:09-4:20 PM: 22 mph at 26 m, then only fixes off by 500 to 1400 m.
        val ride = Ride(DriveDetectionEngine(stopTimeoutMillis = 300_000L), inVehicle = null)
        ride.go(120, 10.0, accuracy = 26f)
        ride.go(10, 10.0, reportedSpeed = 0f, accuracy = 87f)
        ride.go(600, 10.0, reportedSpeed = 0f, accuracy = 1100f)
        assertEquals(0, ride.completed.size)
        ride.go(60, 10.0, accuracy = 26f)
        assertEquals(0, ride.completed.size)
        assertEquals(DetectionPhase.DRIVING, ride.engine.phase)
        // The stretch without usable GPS still counts, as a straight line.
        assertEquals(790 * 10 / 1609.34, ride.engine.activeDistanceMiles(), 0.1)
    }

    @Test
    fun onlyWeakFixesEventuallyEndTheDriveWhereTheRouteStopped() {
        val ride = Ride(DriveDetectionEngine(stopTimeoutMillis = 300_000L), inVehicle = null)
        ride.go(120, 10.0)
        val lastGoodLat = ride.lat
        val weakFrom = ride.t + ride.step * 1_000L
        ride.go(1_000, 0.5, reportedSpeed = 0f, accuracy = 1100f)
        val done = ride.completed.single()
        assertEquals(weakFrom, done.endTimeMillis)
        assertEquals(lastGoodLat, done.endLatitude, 1e-9)
    }

    @Test
    fun realStopFollowedByWeakFixesStillEndsOnTime() {
        val ride = Ride(DriveDetectionEngine(stopTimeoutMillis = 300_000L), inVehicle = null)
        ride.go(120, 10.0)
        ride.go(10, 0.0) // 0 mph on a good fix, then indoors
        repeat(62) {
            ride.t += 5_000
            ride.engine.onSample(GpsSample(ride.t, ride.lat, -75.0, 0f, 400f, null, hasSpeed = false))
                ?.let(ride.completed::add)
        }
        assertEquals(1, ride.completed.size)
    }

    @Test
    fun parkedOnWifiFixesWithoutASpeedStillEndsOnTime() {
        val ride = Ride(DriveDetectionEngine(stopTimeoutMillis = 300_000L), inVehicle = null)
        ride.go(120, 10.0)
        repeat(62) {
            ride.t += 5_000
            ride.engine.onSample(GpsSample(ride.t, ride.lat, -75.0, 0f, 60f, null, hasSpeed = false))
                ?.let(ride.completed::add)
        }
        assertEquals(1, ride.completed.size)
    }

    @Test
    fun fixesEveryTwoSecondsKeepOneRideWholeAndStillEndWhenParked() {
        val ride = Ride(DriveDetectionEngine(stopTimeoutMillis = 300_000L), inVehicle = null, step = 2)
        ride.go(120, 15.0)
        ride.go(120, 15.0, reportedSpeed = 0f, accuracy = 20f)
        ride.go(200, 1.3) // bumper to bumper
        ride.go(60, 15.0) // without this, a crawl then no usable GPS looks like parking indoors
        ride.go(600, 10.0, reportedSpeed = 0f, accuracy = 1100f)
        ride.go(120, 15.0)
        assertEquals(0, ride.completed.size)
        assertEquals(DetectionPhase.DRIVING, ride.engine.phase)
        ride.go(320, 0.0)
        assertEquals(1, ride.completed.size)
    }
}
