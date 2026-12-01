package com.miletrack.app.domain.map

import com.miletrack.app.domain.detection.DistanceCalculator

object MapRecenterPolicy {
    const val DEFAULT_THRESHOLD_METERS = 200.0

    fun shouldRecenter(
        currentLat: Double,
        currentLon: Double,
        freshLat: Double,
        freshLon: Double,
        thresholdMeters: Double = DEFAULT_THRESHOLD_METERS,
    ): Boolean =
        DistanceCalculator.haversineMeters(currentLat, currentLon, freshLat, freshLon) > thresholdMeters
}