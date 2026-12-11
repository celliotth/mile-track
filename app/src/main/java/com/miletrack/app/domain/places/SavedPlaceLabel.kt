package com.miletrack.app.domain.places

import com.miletrack.app.domain.geocode.GeoDistance

/** A saved place reduced to what's needed to label a trip's start or end. */
data class PlaceLabelCandidate(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Double,
)

object SavedPlaceLabel {
    /**
     * The name of the saved place that [latitude],[longitude] falls inside (the closest one when
     * places overlap), or null when it isn't at a saved place. 0,0 means no recorded location.
     */
    fun nameAt(latitude: Double, longitude: Double, places: List<PlaceLabelCandidate>): String? {
        if (latitude == 0.0 && longitude == 0.0) return null
        return places
            .filter { it.name.isNotBlank() }
            .map { it to GeoDistance.metersBetween(latitude, longitude, it.latitude, it.longitude) }
            .filter { (place, meters) -> meters <= place.radiusMeters }
            .minByOrNull { it.second }
            ?.first
            ?.name
    }
}
