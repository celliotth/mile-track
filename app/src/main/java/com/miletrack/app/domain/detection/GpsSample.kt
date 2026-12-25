package com.miletrack.app.domain.detection

data class GpsSample(
    val timestampMillis: Long,
    val latitude: Double,
    val longitude: Double,
    val speedMetersPerSecond: Float,
    val accuracyMeters: Float,
    val inVehicle: Boolean? = null,
    /** False when the fix carried no speed at all; [speedMetersPerSecond] is then 0 but means unknown. */
    val hasSpeed: Boolean = true,
    /** True when the fix came straight from satellite GPS, not from a Wi-Fi/cell estimate. */
    val satellite: Boolean = false,
)