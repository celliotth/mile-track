package com.miletrack.app.domain.geocode

data class GeocodeResult(
    val label: String,
    val latitude: Double,
    val longitude: Double,
    val source: GeocodeSource,
)

enum class GeocodeSource {
    DEVICE_GEOCODER,
    NOMINATIM,
}