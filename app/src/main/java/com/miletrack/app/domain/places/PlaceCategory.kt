package com.miletrack.app.domain.places

import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.geocode.GeoDistance
import com.miletrack.app.domain.model.DriveCategory

/**
 * The category a trip most likely needs, because it starts or ends at a place the user marked.
 * Only a head start: the trip stays unclassified until the user confirms it, so this is worked
 * out when shown and never saved on the trip.
 */
data class CategorySuggestion(
    val category: DriveCategory,
    val placeName: String,
    /** The trip's other end when it is marked differently, so the user can be told. */
    val otherPlaceName: String? = null,
    val otherCategory: DriveCategory? = null,
) {
    /** One line saying why, for the trip card. */
    val reason: String
        get() = if (otherPlaceName != null && otherCategory != null) {
            "$placeName is marked ${category.label}, $otherPlaceName is ${otherCategory.label}"
        } else {
            "$placeName is marked ${category.label}"
        }
}

object PlaceCategory {
    /**
     * Two differently marked ends: Personal gives way, so the drive home from a Volunteer or
     * Business place matches the drive there. Otherwise the destination decides.
     */
    fun suggest(
        startLatitude: Double,
        startLongitude: Double,
        endLatitude: Double,
        endLongitude: Double,
        places: List<PlaceEntity>,
    ): CategorySuggestion? {
        val start = markedAt(startLatitude, startLongitude, places)
        val end = markedAt(endLatitude, endLongitude, places)
        val pick = when {
            start == null || end == null -> end ?: start ?: return null
            end.category == DriveCategory.PERSONAL -> if (start.category == DriveCategory.PERSONAL) end else start
            else -> end
        }
        val other = (if (pick === end) start else end)?.takeIf { it.category != pick.category }
        return CategorySuggestion(pick.category, pick.name, other?.name, other?.category)
    }

    /** The closest marked place this point falls inside. 0,0 means no recorded location. */
    private fun markedAt(latitude: Double, longitude: Double, places: List<PlaceEntity>): PlaceEntity? {
        if (latitude == 0.0 && longitude == 0.0) return null
        return places
            .filter { it.category != DriveCategory.UNCLASSIFIED }
            .map { it to GeoDistance.metersBetween(latitude, longitude, it.latitude, it.longitude) }
            .filter { (place, meters) -> meters <= place.radiusMeters }
            .minByOrNull { it.second }
            ?.first
    }
}
