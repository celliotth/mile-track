package com.miletrack.app.map

data class MapPinPreview(
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Double? = null,
)