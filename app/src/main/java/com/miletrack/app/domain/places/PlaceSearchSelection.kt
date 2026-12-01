package com.miletrack.app.domain.places

import com.miletrack.app.domain.geocode.GeocodeResult

enum class PlaceLocationSource {
    NONE,
    CURRENT_LOCATION,
    SEARCH_RESULT,
    MAP_PIN,
}

data class PlaceSearchSelectionState(
    val query: String = "",
    val formattedAddress: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationSource: PlaceLocationSource = PlaceLocationSource.NONE,
    /** When true, debounced search must not run after the user picked a suggestion. */
    val searchLocked: Boolean = false,
) {
    val hasCommittedPoint: Boolean
        get() = locationSource != PlaceLocationSource.NONE &&
            latitude != null &&
            longitude != null &&
            !(latitude == 0.0 && longitude == 0.0)

    val saveBlockedReason: String?
        get() = when {
            hasCommittedPoint -> null
            else -> "Choose an address from suggestions, long-press the map, or tap Use current location."
        }
}

object PlaceSearchSelectionReducer {
    fun applySearchResult(
        state: PlaceSearchSelectionState,
        hit: GeocodeResult,
    ): PlaceSearchSelectionState {
        require(hit.latitude in -90.0..90.0 && hit.longitude in -180.0..180.0) {
            "Search result missing coordinates"
        }
        return state.copy(
            query = hit.label,
            formattedAddress = hit.label,
            latitude = hit.latitude,
            longitude = hit.longitude,
            locationSource = PlaceLocationSource.SEARCH_RESULT,
            searchLocked = true,
        )
    }

    fun applyMapPin(
        state: PlaceSearchSelectionState,
        lat: Double,
        lng: Double,
        reverseGeocodedAddress: String,
    ): PlaceSearchSelectionState {
        return state.copy(
            query = reverseGeocodedAddress,
            formattedAddress = reverseGeocodedAddress,
            latitude = lat,
            longitude = lng,
            locationSource = PlaceLocationSource.MAP_PIN,
            searchLocked = true,
        )
    }

    fun applyCurrentLocation(
        state: PlaceSearchSelectionState,
        lat: Double,
        lng: Double,
        reverseGeocodedAddress: String,
    ): PlaceSearchSelectionState {
        return state.copy(
            query = reverseGeocodedAddress,
            formattedAddress = reverseGeocodedAddress,
            latitude = lat,
            longitude = lng,
            locationSource = PlaceLocationSource.CURRENT_LOCATION,
            searchLocked = true,
        )
    }

    fun onQueryEdited(state: PlaceSearchSelectionState, newQuery: String): PlaceSearchSelectionState {
        val unlock = state.searchLocked && newQuery != state.formattedAddress
        return state.copy(
            query = newQuery,
            searchLocked = if (unlock) false else state.searchLocked,
            locationSource = if (unlock) PlaceLocationSource.NONE else state.locationSource,
            latitude = if (unlock) null else state.latitude,
            longitude = if (unlock) null else state.longitude,
            formattedAddress = if (unlock) "" else state.formattedAddress,
        )
    }

    fun shouldRunDebouncedSearch(state: PlaceSearchSelectionState, queryLength: Int): Boolean =
        !state.searchLocked && queryLength >= 3

    fun shouldShowNoResults(
        state: PlaceSearchSelectionState,
        searchAttempted: Boolean,
        suggestionsEmpty: Boolean,
        queryLength: Int,
    ): Boolean =
        searchAttempted &&
            suggestionsEmpty &&
            queryLength >= 3 &&
            !state.searchLocked &&
            !state.hasCommittedPoint
}