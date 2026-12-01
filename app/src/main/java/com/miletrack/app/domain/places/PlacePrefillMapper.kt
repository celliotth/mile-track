package com.miletrack.app.domain.places

import com.miletrack.app.domain.geocode.GeocodeKind
import com.miletrack.app.domain.geocode.GeocodeResult

data class PlacePrefillFields(
    val name: String,
    val formattedAddress: String,
    val latitude: Double,
    val longitude: Double,
)

object PlacePrefillMapper {
    const val SEARCH_RESULT_ZOOM = 17.0

    fun fromSearchResult(hit: GeocodeResult): PlacePrefillFields {
        val displayName = when (hit.kind) {
            GeocodeKind.BUSINESS -> hit.title.ifBlank { hit.primaryTitle }.trim()
            GeocodeKind.ADDRESS -> ""
        }
        val address = when {
            hit.addressLine.isNotBlank() -> hit.addressLine
            hit.label.isNotBlank() -> hit.label
            else -> "%.5f, %.5f".format(hit.latitude, hit.longitude)
        }
        return PlacePrefillFields(
            name = displayName,
            formattedAddress = address,
            latitude = hit.latitude,
            longitude = hit.longitude,
        )
    }

    fun fromReverseGeocodedPoint(
        latitude: Double,
        longitude: Double,
        reverseGeocodedAddress: String,
    ): PlacePrefillFields {
        val address = reverseGeocodedAddress.ifBlank {
            "%.5f, %.5f".format(latitude, longitude)
        }
        return PlacePrefillFields(
            name = "",
            formattedAddress = address,
            latitude = latitude,
            longitude = longitude,
        )
    }
}