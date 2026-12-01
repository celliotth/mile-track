package com.miletrack.app.domain.detection

/** One point of a recorded drive path. */
data class RoutePoint(
    val timestampMillis: Long,
    val latitude: Double,
    val longitude: Double,
)

data class CompletedDrive(
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val startLatitude: Double,
    val startLongitude: Double,
    val endLatitude: Double,
    val endLongitude: Double,
    val distanceMiles: Double,
    /** GPS breadcrumb trail in time order (start → end). Empty for drives without a recorded path. */
    val path: List<RoutePoint> = emptyList(),
)

enum class DetectionPhase {
    IDLE,
    DRIVING,
    STOPPING,
}

/**
 * Pure state machine for automatic drive start/end from GPS + optional activity hints.
 *
 * While idle it keeps a short "pre-roll" of recent fixes. Drive detection always fires some
 * time after the car actually started moving (activity recognition lag, needing two fast fixes),
 * so when a drive begins the engine walks back through that pre-roll to the last point where
 * the phone was stationary and starts the trip there, recovering the missed first part.
 */
class DriveDetectionEngine(
    var stopTimeoutMillis: Long = 5 * 60_000L,
    private val startSpeedMps: Float = 4.0f,
    private val stopSpeedMps: Float = 1.5f,
    private val highSpeedFallbackMps: Float = 6.705f, // ~15 mph
    private val highSpeedStreakRequired: Int = 2,
    private val preRollWindowMillis: Long = 5 * 60_000L,
    private val maxPreRollGapMillis: Long = 2 * 60_000L,
    private val maxStaleAnchorMeters: Double = 1_500.0,
    private val maxGoodAccuracyMeters: Float = 50f,
) {
    var phase: DetectionPhase = DetectionPhase.IDLE
        private set

    private val filter = GpsDistanceFilter(maxAccuracyMeters = maxGoodAccuracyMeters)
    private var driveStartSample: GpsSample? = null
    private var lastMovingSample: GpsSample? = null
    private var stopStartedAtMillis: Long? = null
    private var highSpeedStreak = 0
    private val path = ArrayList<RoutePoint>()

    /** Recent good-accuracy idle fixes, oldest first. */
    private val preRoll = ArrayDeque<GpsSample>()

    /** Most recent idle fix where the phone was not moving (any age) — e.g. where the car was parked. */
    private var lastStationarySample: GpsSample? = null

    fun reset() {
        phase = DetectionPhase.IDLE
        filter.reset()
        driveStartSample = null
        lastMovingSample = null
        stopStartedAtMillis = null
        highSpeedStreak = 0
        path.clear()
        preRoll.clear()
    }

    fun activeDistanceMiles(): Double = DistanceCalculator.metersToMiles(filter.totalMeters())

    fun activeStartTimeMillis(): Long? = driveStartSample?.timestampMillis

    /** Snapshot of the path recorded so far for the active drive. */
    fun activePath(): List<RoutePoint> = path.toList()

    fun onSample(sample: GpsSample): CompletedDrive? {
        updateHighSpeedStreak(sample)
        return when (phase) {
            DetectionPhase.IDLE -> {
                if (shouldStartTrip(sample)) {
                    beginDrive(sample)
                } else {
                    rememberIdleSample(sample)
                }
                null
            }
            DetectionPhase.DRIVING -> {
                record(sample)
                if (sample.speedMetersPerSecond >= stopSpeedMps || sample.inVehicle == true) {
                    lastMovingSample = sample
                    stopStartedAtMillis = null
                    null
                } else {
                    phase = DetectionPhase.STOPPING
                    stopStartedAtMillis = sample.timestampMillis
                    tryComplete(sample)
                }
            }
            DetectionPhase.STOPPING -> {
                record(sample)
                if (shouldResumeTrip(sample)) {
                    phase = DetectionPhase.DRIVING
                    stopStartedAtMillis = null
                    lastMovingSample = sample
                    null
                } else {
                    tryComplete(sample)
                }
            }
        }
    }

    fun forceCompleteNow(sample: GpsSample): CompletedDrive? {
        if (phase == DetectionPhase.IDLE) return null
        record(sample)
        return endDrive(sample)
    }

    fun discardActiveTrip() {
        reset()
    }

    private fun updateHighSpeedStreak(sample: GpsSample) {
        if (sample.speedMetersPerSecond >= highSpeedFallbackMps) {
            highSpeedStreak++
        } else {
            highSpeedStreak = 0
        }
    }

    private fun shouldStartTrip(sample: GpsSample): Boolean =
        sample.inVehicle == true || highSpeedStreak >= highSpeedStreakRequired

    private fun shouldResumeTrip(sample: GpsSample): Boolean =
        sample.inVehicle == true ||
            sample.speedMetersPerSecond >= startSpeedMps ||
            highSpeedStreak >= highSpeedStreakRequired

    private fun rememberIdleSample(sample: GpsSample) {
        if (sample.accuracyMeters > maxGoodAccuracyMeters) return
        if (sample.speedMetersPerSecond < stopSpeedMps) {
            lastStationarySample = sample
        }
        preRoll.addLast(sample)
        while (preRoll.isNotEmpty() &&
            sample.timestampMillis - preRoll.first().timestampMillis > preRollWindowMillis
        ) {
            preRoll.removeFirst()
        }
    }

    private fun beginDrive(sample: GpsSample) {
        val backfill = backfillFor(sample)
        phase = DetectionPhase.DRIVING
        filter.reset()
        path.clear()
        val start = backfill.firstOrNull() ?: sample
        for (s in backfill) record(s)
        record(sample)
        driveStartSample = start
        lastMovingSample = sample
        stopStartedAtMillis = null
        preRoll.clear()
    }

    /**
     * Earlier fixes that belong to this drive, oldest first (not including [trigger]).
     *
     * Walks back from the trigger through consecutive pre-roll fixes until it reaches one where
     * the phone was stationary (the departure point), or the chain breaks. If the chain breaks
     * on a time gap, the last known parked position is still used as the start location as long
     * as it is plausibly close, since Android often sends no fixes while the phone sits still.
     */
    internal fun backfillFor(trigger: GpsSample): List<GpsSample> {
        val chain = ArrayDeque<GpsSample>()
        var head = trigger
        var reachedStationary = false
        for (prev in preRoll.reversed()) {
            if (prev.timestampMillis >= head.timestampMillis) continue
            if (head.timestampMillis - prev.timestampMillis > maxPreRollGapMillis) break
            chain.addFirst(prev)
            head = prev
            if (prev.speedMetersPerSecond < stopSpeedMps) {
                reachedStationary = true
                break
            }
        }
        if (!reachedStationary) {
            val anchor = lastStationarySample
            if (anchor != null && anchor.timestampMillis < head.timestampMillis) {
                val gapMeters = DistanceCalculator.haversineMeters(
                    anchor.latitude,
                    anchor.longitude,
                    head.latitude,
                    head.longitude,
                )
                if (gapMeters <= maxStaleAnchorMeters) {
                    val fresh = head.timestampMillis - anchor.timestampMillis <= maxPreRollGapMillis
                    // A stale anchor gives the right place but not the right time (it may be hours
                    // old), so estimate the departure time from the distance covered at a typical
                    // neighborhood speed, never earlier than the fix itself.
                    val departure = if (fresh) {
                        anchor.timestampMillis
                    } else {
                        val travelMillis = (gapMeters / ASSUMED_DEPARTURE_SPEED_MPS * 1000).toLong()
                            .coerceAtLeast(1_000L)
                        maxOf(anchor.timestampMillis, head.timestampMillis - travelMillis)
                    }
                    chain.addFirst(anchor.copy(timestampMillis = departure))
                }
            }
        }
        return chain.toList()
    }

    private fun record(sample: GpsSample) {
        if (filter.accept(sample)) {
            path.add(RoutePoint(sample.timestampMillis, sample.latitude, sample.longitude))
        }
    }

    private fun tryComplete(sample: GpsSample): CompletedDrive? {
        val stopAt = stopStartedAtMillis ?: return null
        if (sample.timestampMillis - stopAt < stopTimeoutMillis) return null
        return endDrive(sample)
    }

    private fun endDrive(endSample: GpsSample): CompletedDrive? {
        val start = driveStartSample ?: return null
        val miles = DistanceCalculator.metersToMiles(filter.totalMeters())
        if (miles < 0.1) {
            reset()
            return null
        }
        val drive = CompletedDrive(
            startTimeMillis = start.timestampMillis,
            endTimeMillis = endSample.timestampMillis,
            startLatitude = start.latitude,
            startLongitude = start.longitude,
            endLatitude = endSample.latitude,
            endLongitude = endSample.longitude,
            distanceMiles = miles,
            path = path.toList(),
        )
        reset()
        // Where this drive ended is where the next one will most likely start.
        if (endSample.accuracyMeters <= maxGoodAccuracyMeters) {
            lastStationarySample = endSample.copy(speedMetersPerSecond = 0f)
        }
        return drive
    }

    private companion object {
        /** ~18 mph: used only to estimate when the car left a parked spot we last saw long ago. */
        const val ASSUMED_DEPARTURE_SPEED_MPS = 8.0
    }
}
