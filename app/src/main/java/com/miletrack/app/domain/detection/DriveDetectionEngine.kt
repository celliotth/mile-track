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

/**
 * Everything needed to resume an in-progress drive after Android kills and restarts the app.
 * Pure data so it can be saved to disk by the tracking service.
 */
data class EngineSnapshot(
    val phase: DetectionPhase,
    val driveStart: GpsSample,
    val lastMoving: GpsSample?,
    val lastSample: GpsSample?,
    val stopStartedAtMillis: Long?,
    val totalMeters: Double,
    val lastAccepted: GpsSample?,
    val path: List<RoutePoint>,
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
    private var highSpeedSinceMillis = 0L

    /** The last fix of a stop was faster than walking: traffic creeping forward. */
    private var creeping = false

    /** How much of [path] was in place at the last satellite fix; the rest is provisional. */
    private var satellitePathSize = 0

    /** First good fix of the current stop: moving well away from it means the car isn't parked. */
    private var stopAnchor: GpsSample? = null

    /** When only weak fixes started arriving mid-drive; they can't tell driving from parked. */
    private var weakSinceMillis: Long? = null

    /** True once decent fixes, not just a weak one, show the car really stopped. */
    private var stopConfirmed = false

    private var lastSatelliteAtMillis: Long? = null

    /** The phone has an accelerometer, so a drive without GPS waits for its answer before ending. */
    var hasMotionSensor = false

    /** The motion sensor is what keeps the current drive open. */
    var heldByMotion = false
        private set

    /** Motion sensor (see [RideShake]): on since, last reading, last time riding, last time walking. */
    private var motionOnSinceMillis: Long? = null
    private var motionReadAtMillis: Long? = null
    private var ridingAtMillis: Long? = null
    private var walkingAtMillis: Long? = null

    /** When the drive was first due to end without a usable answer from the motion sensor. */
    private var askedMotionAtMillis: Long? = null

    /** Last fix, miles and route size before going faster than cars do, in case it's a take-off. */
    private class RoadEnd(val sample: GpsSample, val meters: Double, val pathSize: Int)

    private var roadEnd: RoadEnd? = null

    /** When the current stretch at airplane speed began, and the last fix of a confirmed flight. */
    private var flightSinceMillis: Long? = null
    private var lastFlightMillis: Long? = null

    /** Good fixes from the last [PACE_WINDOW_MILLIS] of the current stop, oldest first. */
    private val recentStopFixes = ArrayDeque<GpsSample>()
    private var lastSample: GpsSample? = null
    private val path = ArrayList<RoutePoint>()

    /** Recent good-accuracy idle fixes, oldest first. */
    private val preRoll = ArrayDeque<GpsSample>()

    /** Idle fixes from the last [ROLLING_WINDOW_MILLIS], rougher ones included, oldest first. */
    private val rollingFixes = ArrayDeque<GpsSample>()

    /** Most recent idle fix where the phone was not moving (any age) — e.g. where the car was parked. */
    private var lastStationarySample: GpsSample? = null

    fun reset() {
        phase = DetectionPhase.IDLE
        filter.reset()
        driveStartSample = null
        lastMovingSample = null
        stopStartedAtMillis = null
        clearStopFixes()
        lastSatelliteAtMillis = null
        motionOnSinceMillis = null
        motionReadAtMillis = null
        ridingAtMillis = null
        walkingAtMillis = null
        askedMotionAtMillis = null
        heldByMotion = false
        roadEnd = null
        highSpeedStreak = 0
        lastSample = null
        path.clear()
        satellitePathSize = 0
        preRoll.clear()
        rollingFixes.clear()
    }

    fun activeDistanceMiles(): Double = DistanceCalculator.metersToMiles(filter.totalMeters())

    fun activeStartTimeMillis(): Long? = driveStartSample?.timestampMillis

    /** Snapshot of the path recorded so far for the active drive. */
    fun activePath(): List<RoutePoint> = path.toList()

    /** What the motion sensor felt. It only ever keeps a drive open; it never starts or ends one. */
    fun onMotion(motion: RideShake.Motion, timeMillis: Long) {
        if (phase == DetectionPhase.IDLE) return
        motionReadAtMillis = timeMillis
        when (motion) {
            RideShake.Motion.WALKING -> walkingAtMillis = timeMillis
            RideShake.Motion.RIDING -> {
                // Someone who got out and walked has left the car; a phone in the hand isn't a ride.
                val stoppedSince = stopStartedAtMillis ?: weakSinceMillis ?: lastSample?.timestampMillis
                val walked = walkingAtMillis
                if (walked == null || stoppedSince == null || walked < stoppedSince) ridingAtMillis = timeMillis
            }
            RideShake.Motion.NEITHER -> Unit
        }
    }

    /** The motion sensor was switched off, so nothing more is expected from it. */
    fun onMotionStopped() {
        motionOnSinceMillis = null
        motionReadAtMillis = null
    }

    /** Switched on at [timeMillis]: its first answer is on the way. */
    fun onMotionStarted(timeMillis: Long) {
        motionOnSinceMillis = timeMillis
        motionReadAtMillis = null
    }

    fun onSample(sample: GpsSample): CompletedDrive? {
        updateHighSpeedStreak(sample)
        if (updateFlight(sample) && phase != DetectionPhase.IDLE) return endBeforeTakeOff()
        if (phase != DetectionPhase.IDLE) {
            lastSample = sample
            if (sample.satellite) {
                if (rodeOnWithoutGps(sample)) {
                    // GPS is back after a ride without it, so it judges afresh whether this is a
                    // stop: the car may just be waiting at a light.
                    stopStartedAtMillis = sample.timestampMillis
                    clearStopFixes()
                }
                lastSatelliteAtMillis = sample.timestampMillis
                askedMotionAtMillis = null
                heldByMotion = false
            }
        }
        return when (phase) {
            DetectionPhase.IDLE -> {
                if (!flying(sample) && (shouldStartTrip(sample) || rollingAway(sample))) {
                    beginDrive(sample)
                } else {
                    rememberIdleSample(sample)
                }
                null
            }
            DetectionPhase.DRIVING -> {
                record(sample)
                // Only GPS speed keeps a drive going. Android's "in vehicle" signal can stay on
                // long after parking (its EXIT often arrives late or never while you sit in the
                // car), which used to hold drives open past the stop time.
                if (sample.speedMetersPerSecond >= stopSpeedMps) {
                    lastMovingSample = sample
                    stopStartedAtMillis = null
                    weakSinceMillis = null
                    null
                } else if (isWeak(sample)) {
                    // Off by hundreds of meters: says nothing about whether the car stopped.
                    if (weakSinceMillis == null) weakSinceMillis = sample.timestampMillis
                    checkTimeout(sample.timestampMillis)
                } else {
                    phase = DetectionPhase.STOPPING
                    stopStartedAtMillis = sample.timestampMillis
                    clearStopFixes()
                    stopConfirmed = sample.hasSpeed && sample.accuracyMeters <= maxGoodAccuracyMeters
                    rememberStopFix(sample)
                    tryComplete(sample)
                }
            }
            DetectionPhase.STOPPING -> {
                record(sample)
                if (shouldResumeTrip(sample) || movedWhileStopped(sample)) {
                    phase = DetectionPhase.DRIVING
                    stopStartedAtMillis = null
                    clearStopFixes()
                    lastMovingSample = sample
                    null
                } else {
                    rememberStopFix(sample)
                    val stopAt = stopStartedAtMillis
                    if (!isWeak(sample) && stopAt != null &&
                        sample.timestampMillis - stopAt >= STOP_CONFIRM_MILLIS
                    ) {
                        stopConfirmed = true
                    }
                    tryComplete(sample)
                }
            }
        }
    }

    /**
     * True once the phone has been too fast for any car for a while: it's on a plane. The speed has
     * to come from GPS. An accelerometer only feels changes in speed, so cruising feels like rest.
     */
    private fun updateFlight(sample: GpsSample): Boolean {
        if (!sample.hasSpeed || sample.accuracyMeters > WEAK_ACCURACY_METERS) return false
        if (sample.speedMetersPerSecond < FASTEST_ROAD_MPS) {
            roadEnd = null
        } else if (roadEnd == null && phase != DetectionPhase.IDLE) {
            roadEnd = lastSample?.let { RoadEnd(it, filter.totalMeters(), path.size) }
        }
        if (sample.speedMetersPerSecond < FLIGHT_MPS) {
            flightSinceMillis = null
            return false
        }
        val since = flightSinceMillis ?: sample.timestampMillis.also { flightSinceMillis = it }
        if (sample.timestampMillis - since < MIN_FLIGHT_MILLIS) return false
        lastFlightMillis = sample.timestampMillis
        return true
    }

    /** In the air, or taxiing after landing. */
    private fun flying(sample: GpsSample): Boolean =
        sample.speedMetersPerSecond >= FLIGHT_MPS ||
            lastFlightMillis?.let { sample.timestampMillis - it in 0..AFTER_FLIGHT_MILLIS } == true

    /** Keeps the part of the drive before the take-off run, so no real driving is thrown away. */
    private fun endBeforeTakeOff(): CompletedDrive? {
        val end = roadEnd
        if (end == null) {
            reset()
            return null
        }
        filter.restore(end.meters, end.sample)
        while (path.size > end.pathSize) path.removeAt(path.size - 1)
        stopStartedAtMillis = null
        return endDrive(end.sample)
    }

    /** Too rough to tell driving from parked, and no speed that shows movement. */
    private fun isWeak(sample: GpsSample): Boolean =
        sample.accuracyMeters > WEAK_ACCURACY_METERS && sample.speedMetersPerSecond < stopSpeedMps

    /** How long the drive waits before ending, given how much the last fix can be trusted. */
    private fun endAfterMillis(last: GpsSample): Long = when {
        isWeak(last) && !stopConfirmed -> maxOf(stopTimeoutMillis, MAX_WEAK_GPS_MILLIS)
        stopStartedAtMillis == null && last.speedMetersPerSecond >= startSpeedMps ->
            maxOf(stopTimeoutMillis, MIN_GPS_LOSS_MILLIS)
        else -> stopTimeoutMillis
    }

    /**
     * The last check before a drive ends. GPS decides while it works. Without it, a ride can look
     * like a stop (Wi-Fi fixes that stand still or carry no speed), so if the motion sensor says
     * the phone is still riding, the drive stays open until GPS is back. It ends the usual stop
     * time after the riding stops.
     */
    private fun motionHoldsDrive(stoppedSince: Long, nowMillis: Long, inVehicle: Boolean?): Boolean {
        heldByMotion = false
        if (satelliteIsFresh(nowMillis)) return false
        if (inVehicle == false || nowMillis - stoppedSince >= MAX_MOTION_HOLD_MILLIS) return false
        if (rodeSince(stoppedSince, nowMillis)) {
            askedMotionAtMillis = null
            heldByMotion = true
            return true
        }
        if (!hasMotionSensor) return false
        // It needs half a minute to answer, and may have slept along with the phone.
        val onSince = motionOnSinceMillis
        val readAt = motionReadAtMillis
        val answered = onSince != null && readAt != null &&
            nowMillis - readAt <= MOTION_FRESH_MILLIS && readAt - onSince >= MOTION_ANSWER_MILLIS
        if (answered) return false
        val askedAt = askedMotionAtMillis ?: nowMillis.also { askedMotionAtMillis = it }
        return nowMillis - askedAt < MOTION_WAIT_MILLIS
    }

    private fun satelliteIsFresh(nowMillis: Long): Boolean =
        lastSatelliteAtMillis?.let { nowMillis - it < SATELLITE_FRESH_MILLIS } == true

    private fun rodeSince(stoppedSince: Long, nowMillis: Long): Boolean =
        ridingAtMillis?.let { it > stoppedSince && nowMillis - it < stopTimeoutMillis } == true

    /** The motion sensor said "riding" during this stop, and GPS now shows the phone did get away. */
    private fun rodeOnWithoutGps(sample: GpsSample): Boolean {
        val stoppedSince = stopStartedAtMillis ?: return false
        val from = stopAnchor ?: lastMovingSample ?: return false
        return !satelliteIsFresh(sample.timestampMillis) && rodeSince(stoppedSince, sample.timestampMillis) &&
            sample.accuracyMeters <= MAX_EVIDENCE_ACCURACY_METERS && clearMoveMeters(from, sample) >= MIN_RODE_ON_METERS
    }

    fun forceCompleteNow(sample: GpsSample): CompletedDrive? {
        if (phase == DetectionPhase.IDLE) return null
        record(sample)
        // An explicit end (button, car Bluetooth disconnect) means the drive ended now, not when
        // the car last slowed down.
        stopStartedAtMillis = null
        return endDrive(sample)
    }

    /** Ends the active drive at its last known fix, e.g. when the car Bluetooth disconnects. */
    fun forceCompleteAtLastFix(nowMillis: Long): CompletedDrive? {
        if (phase == DetectionPhase.IDLE) return null
        val last = lastSample ?: driveStartSample ?: return null
        stopStartedAtMillis = null
        return endDrive(last.copy(timestampMillis = maxOf(nowMillis, last.timestampMillis)))
    }

    /**
     * Called periodically by the service. Android often delivers no GPS fixes at all while the
     * phone sits still, so without this a parked car could keep a drive open until it moves again.
     *
     * If the last fix was at driving speed, the silence is more likely lost GPS (tunnel, garage,
     * phone buried in a bag) than a stop, so a short stop timeout waits longer before giving up.
     */
    fun checkTimeout(nowMillis: Long): CompletedDrive? {
        if (phase == DetectionPhase.IDLE) return null
        val last = lastSample ?: driveStartSample ?: return null
        val stoppedSince = stopStartedAtMillis ?: weakSinceMillis ?: last.timestampMillis
        if (nowMillis - stoppedSince < endAfterMillis(last)) return null
        if (motionHoldsDrive(stoppedSince, nowMillis, last.inVehicle)) return null
        if (stopStartedAtMillis == null) stopStartedAtMillis = stoppedSince
        return endDrive(last.copy(timestampMillis = nowMillis))
    }

    fun snapshot(): EngineSnapshot? {
        if (phase == DetectionPhase.IDLE) return null
        val start = driveStartSample ?: return null
        return EngineSnapshot(
            phase = phase,
            driveStart = start,
            lastMoving = lastMovingSample,
            lastSample = lastSample,
            stopStartedAtMillis = stopStartedAtMillis,
            totalMeters = filter.totalMeters(),
            lastAccepted = filter.lastAccepted(),
            path = path.toList(),
        )
    }

    fun restore(snapshot: EngineSnapshot) {
        reset()
        phase = snapshot.phase
        driveStartSample = snapshot.driveStart
        lastMovingSample = snapshot.lastMoving
        lastSample = snapshot.lastSample
        stopStartedAtMillis = snapshot.stopStartedAtMillis
        if (snapshot.phase == DetectionPhase.STOPPING) snapshot.lastSample?.let(::rememberStopFix)
        lastSatelliteAtMillis = snapshot.lastSample?.takeIf { it.satellite }?.timestampMillis
        filter.restore(snapshot.totalMeters, snapshot.lastAccepted)
        path.addAll(snapshot.path)
        satellitePathSize = path.size
    }

    fun discardActiveTrip() {
        reset()
    }

    private fun updateHighSpeedStreak(sample: GpsSample) {
        // A rough fix can carry a made-up speed, so it proves nothing about driving.
        if (sample.speedMetersPerSecond >= highSpeedFallbackMps && sample.accuracyMeters <= WEAK_ACCURACY_METERS) {
            if (highSpeedStreak == 0) highSpeedSinceMillis = sample.timestampMillis
            highSpeedStreak++
        } else {
            highSpeedStreak = 0
        }
    }

    /** Fast for a few seconds, not just for two fixes: satellite GPS reports every second. */
    private fun fastForAWhile(sample: GpsSample): Boolean =
        highSpeedStreak >= highSpeedStreakRequired &&
            sample.timestampMillis - highSpeedSinceMillis >= MIN_FAST_MILLIS

    /**
     * The "in vehicle" hint starts a trip only at more than walking speed, so a hint left over from
     * the last drive can't open a trip while the car is parked or its driver walks away.
     */
    private fun shouldStartTrip(sample: GpsSample): Boolean =
        (
            sample.inVehicle == true && sample.speedMetersPerSecond >= startSpeedMps &&
                sample.accuracyMeters <= WEAK_ACCURACY_METERS
            ) || fastForAWhile(sample)

    /** Driving speed, or two good satellite fixes in a row that are too fast for walking. */
    private fun shouldResumeTrip(sample: GpsSample): Boolean {
        val faster = sample.satellite && sample.accuracyMeters <= maxGoodAccuracyMeters &&
            sample.speedMetersPerSecond >= CREEP_SPEED_MPS
        val twice = faster && creeping
        creeping = faster
        return sample.speedMetersPerSecond >= startSpeedMps || twice
    }

    /**
     * True when the fixes themselves show the car still moving although the reported speed is low:
     * crawling traffic, or Wi-Fi/cell fixes, which carry no speed at all (read as 0).
     *
     * While Android says "in vehicle", any clear move away from where the stop began counts, so a
     * parked car still ends on time even if that hint is left over. Without the hint the move must
     * also be faster than walking, so walking away from the car doesn't keep the drive open.
     */
    private fun movedWhileStopped(sample: GpsSample): Boolean {
        if (sample.accuracyMeters > MAX_EVIDENCE_ACCURACY_METERS) return false
        val anchor = stopAnchor
        if (sample.inVehicle == true && anchor != null && clearMoveMeters(anchor, sample) >= MIN_VEHICLE_MOVE_METERS) {
            return true
        }
        return recentStopFixes.any {
            sample.timestampMillis - it.timestampMillis <= PACE_WINDOW_MILLIS &&
                clearMoveMeters(it, sample) >= MIN_PACE_MOVE_METERS
        }
    }

    /** Distance between two fixes that can't be explained by their combined GPS error. */
    private fun clearMoveMeters(a: GpsSample, b: GpsSample): Double =
        DistanceCalculator.haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude) -
            a.accuracyMeters - b.accuracyMeters

    /**
     * True when three idle fixes in a row of places keep getting farther away at driving pace, even
     * though none of them reports a speed. One jump, or jumping back and forth between two Wi-Fi
     * spots, isn't enough, so a phone lying at home doesn't start drives.
     */
    private fun rollingAway(sample: GpsSample): Boolean {
        if (sample.accuracyMeters > MAX_EVIDENCE_ACCURACY_METERS) return false
        return rollingFixes.any { first ->
            val seconds = (sample.timestampMillis - first.timestampMillis) / 1000.0
            val away = clearMoveMeters(first, sample)
            seconds > 0 && seconds <= ROLLING_WINDOW_MILLIS / 1000 && away / seconds < FLIGHT_MPS &&
                away >= MIN_ROLLING_METERS && away / seconds >= startSpeedMps &&
                rollingFixes.any { middle ->
                    middle.timestampMillis > first.timestampMillis &&
                        clearMoveMeters(first, middle) >= MIN_PACE_MOVE_METERS &&
                        clearMoveMeters(middle, sample) >= MIN_PACE_MOVE_METERS
                }
        }
    }

    private fun rememberStopFix(sample: GpsSample) {
        if (sample.accuracyMeters > MAX_EVIDENCE_ACCURACY_METERS) return
        if (stopAnchor == null) stopAnchor = sample
        recentStopFixes.addLast(sample)
        while (sample.timestampMillis - recentStopFixes.first().timestampMillis > PACE_WINDOW_MILLIS) {
            recentStopFixes.removeFirst()
        }
    }

    private fun clearStopFixes() {
        stopAnchor = null
        recentStopFixes.clear()
        stopConfirmed = false
        weakSinceMillis = null
        creeping = false
    }

    private fun rememberIdleSample(sample: GpsSample) {
        if (sample.accuracyMeters <= MAX_EVIDENCE_ACCURACY_METERS) {
            rollingFixes.addLast(sample)
            while (sample.timestampMillis - rollingFixes.first().timestampMillis > ROLLING_WINDOW_MILLIS) {
                rollingFixes.removeFirst()
            }
        }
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
        satellitePathSize = 0
        val start = backfill.firstOrNull() ?: sample
        for (s in backfill) record(s)
        record(sample)
        driveStartSample = start
        lastSample = sample
        lastMovingSample = sample
        stopStartedAtMillis = null
        preRoll.clear()
        rollingFixes.clear()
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
            // A fix without a speed reads as 0, but it isn't a parked spot if the next one is far off.
            val moving = clearMoveMeters(prev, head) * 1000 >=
                startSpeedMps * (head.timestampMillis - prev.timestampMillis)
            chain.addFirst(prev)
            head = prev
            if (prev.speedMetersPerSecond < stopSpeedMps && !moving) {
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
        val result = filter.add(sample)
        if (result == GpsDistanceFilter.Result.REJECTED) return
        if (result == GpsDistanceFilter.Result.REPLACED_FILL_IN) {
            while (path.size > satellitePathSize) path.removeAt(path.size - 1)
        }
        // One fix a second would make a long trip's line needlessly heavy to save and draw.
        val last = path.lastOrNull()
        if (last == null || !sample.satellite || result == GpsDistanceFilter.Result.REPLACED_FILL_IN ||
            sample.timestampMillis - last.timestampMillis >= MIN_PATH_MILLIS
        ) {
            path.add(RoutePoint(sample.timestampMillis, sample.latitude, sample.longitude))
        }
        if (sample.satellite) satellitePathSize = path.size
    }

    private fun tryComplete(sample: GpsSample): CompletedDrive? {
        val stopAt = stopStartedAtMillis ?: return null
        if (sample.timestampMillis - stopAt < endAfterMillis(sample)) return null
        if (motionHoldsDrive(stopAt, sample.timestampMillis, sample.inVehicle)) return null
        return endDrive(sample)
    }

    private fun endDrive(endSample: GpsSample): CompletedDrive? {
        val start = driveStartSample ?: return null
        val miles = DistanceCalculator.metersToMiles(filter.totalMeters())
        if (miles < 0.1) {
            reset()
            return null
        }
        // The drive ended when the car stopped, not when the stop timeout noticed it.
        // If only the motion sensor kept it open, it ended when the riding did.
        val stopAt = stopStartedAtMillis
        val rodeUntil = ridingAtMillis?.takeIf { stopAt != null && it - stopAt >= stopTimeoutMillis }
        val endTime = (rodeUntil ?: stopAt ?: endSample.timestampMillis)
            .coerceAtLeast(start.timestampMillis)
        // A weak last fix can be a mile off, so end at the last place the route really reached.
        val endPlace = if (endSample.accuracyMeters > maxGoodAccuracyMeters) {
            filter.lastAccepted() ?: endSample
        } else {
            endSample
        }
        val drive = CompletedDrive(
            startTimeMillis = start.timestampMillis,
            endTimeMillis = endTime,
            startLatitude = start.latitude,
            startLongitude = start.longitude,
            endLatitude = endPlace.latitude,
            endLongitude = endPlace.longitude,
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

        /** Driving speed must hold this long to start a drive without an "in vehicle" signal. */
        const val MIN_FAST_MILLIS = 4_000L

        /** Satellite route points closer together than this are left off the drawn line. */
        const val MIN_PATH_MILLIS = 3_000L

        /** Shortest GPS silence that ends a drive when the last fix was at driving speed. */
        const val MIN_GPS_LOSS_MILLIS = 5 * 60_000L

        /** Fixes rougher than this don't show whether the car stopped. */
        const val WEAK_ACCURACY_METERS = 100f

        /** Nothing but weak fixes for this long ends the drive, back when they started. */
        const val MAX_WEAK_GPS_MILLIS = 15 * 60_000L

        /** Longest the motion sensor alone keeps a drive open, in case it's fooled all day. */
        const val MAX_MOTION_HOLD_MILLIS = 2 * 60 * 60_000L

        /** GPS that gave a fix this recently is working, so it decides. */
        const val SATELLITE_FRESH_MILLIS = 60_000L
        const val MOTION_FRESH_MILLIS = 60_000L
        const val MOTION_WAIT_MILLIS = 2 * 60_000L

        /** [RideShake] needs six windows of 5 s before it can say "riding". */
        const val MOTION_ANSWER_MILLIS = 35_000L
        const val MIN_RODE_ON_METERS = 200.0

        /** ~100 mph: faster may be the start of a take-off run. */
        const val FASTEST_ROAD_MPS = 45f

        /** ~150 mph, held for a while: only a plane (or a very fast train) does this. */
        const val FLIGHT_MPS = 67f
        const val MIN_FLIGHT_MILLIS = 20_000L

        /** Taxiing after landing isn't a drive. */
        const val AFTER_FLIGHT_MILLIS = 15 * 60_000L

        /** Decent fixes that stay put this long confirm a stop even without a reported speed. */
        const val STOP_CONFIRM_MILLIS = 45_000L

        /** ~5.6 mph: stop-and-go traffic gets here, someone walking away from the car does not. */
        const val CREEP_SPEED_MPS = 2.5f

        /** Clear move (beyond GPS error) from the stop that shows an "in vehicle" phone is still driving. */
        const val MIN_VEHICLE_MOVE_METERS = 50.0

        /** Clear move within [PACE_WINDOW_MILLIS] that is too fast for walking. */
        const val MIN_PACE_MOVE_METERS = 100.0
        const val PACE_WINDOW_MILLIS = 45_000L

        /** Rougher fixes still prove movement, since their error is subtracted from the distance. */
        const val MAX_EVIDENCE_ACCURACY_METERS = 200f
        const val MIN_ROLLING_METERS = 300.0
        const val ROLLING_WINDOW_MILLIS = 3 * 60_000L
    }
}
