package com.miletrack.app.domain.detection

data class GpsSample(
    val timestampMillis: Long,
    val latitude: Double,
    val longitude: Double,
    val speedMetersPerSecond: Float,
    val accuracyMeters: Float,
    val inVehicle: Boolean? = null,
)