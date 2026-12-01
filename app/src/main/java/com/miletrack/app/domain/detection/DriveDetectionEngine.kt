package com.miletrack.app.domain.detection

data class CompletedDrive(
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val startLatitude: Double,
    val startLongitude: Double,
    val endLatitude: Double,
    val endLongitude: Double,
    val distanceMiles: Double,
)

enum class DetectionPhase {
    IDLE,
    DRIVING,
    STOPPING,
}

/**
 * Pure state machine for automatic drive start/end from GPS + optional activity hints.
 */
class DriveDetectionEngine(
  var stopTimeoutMillis: Long = 5 * 60_000L,
  private val startSpeedMps: Float = 4.0f,
  private val stopSpeedMps: Float = 1.5f,
) {
    var phase: DetectionPhase = DetectionPhase.IDLE
        private set

    private val filter = GpsDistanceFilter()
    private var driveStartSample: GpsSample? = null
    private var lastMovingSample: GpsSample? = null
    private var stopStartedAtMillis: Long? = null

    fun reset() {
        phase = DetectionPhase.IDLE
        filter.reset()
        driveStartSample = null
        lastMovingSample = null
        stopStartedAtMillis = null
    }

    fun onSample(sample: GpsSample): CompletedDrive? {
        val moving = sample.speedMetersPerSecond >= startSpeedMps ||
            sample.inVehicle == true

        return when (phase) {
            DetectionPhase.IDLE -> {
                if (moving) beginDrive(sample)
                null
            }
            DetectionPhase.DRIVING -> {
                filter.accept(sample)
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
                filter.accept(sample)
                if (sample.speedMetersPerSecond >= startSpeedMps || sample.inVehicle == true) {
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

    private fun beginDrive(sample: GpsSample) {
        phase = DetectionPhase.DRIVING
        filter.reset()
        filter.accept(sample)
        driveStartSample = sample
        lastMovingSample = sample
        stopStartedAtMillis = null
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
        )
        reset()
        return drive
    }
}