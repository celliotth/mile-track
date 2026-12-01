package com.miletrack.app.domain.geocode

enum class GeocodeSource {
    DEVICE_GEOCODER,
    PHOTON,
    NOMINATIM,
}

enum class GeocodeKind {
    ADDRESS,
    BUSINESS,
}

data class GeocodeResult(
    val label: String,
    val latitude: Double,
    val longitude: Double,
    val source: GeocodeSource,
    val kind: GeocodeKind = GeocodeKind.ADDRESS,
    val title: String = "",
    val addressLine: String = "",
    val distanceMeters: Double? = null,
) {
    val primaryTitle: String
        get() = title.ifBlank { label }

    fun withDistanceMeters(meters: Double?): GeocodeResult =
        copy(distanceMeters = meters)
}