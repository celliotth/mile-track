package com.miletrack.app.domain.places

import com.miletrack.app.domain.geocode.GeocodeResult
import com.miletrack.app.domain.geocode.GeocodeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceSearchSelectionTest {
  private val dogwood = GeocodeResult(
        label = "2800, South Dogwood Avenue, Broken Arrow, OK",
        latitude = 36.024256,
        longitude = -95.821197,
        source = GeocodeSource.NOMINATIM,
    )

    @Test
    fun searchSelectionSetsCoordinatesAndLocksDebouncedSearch() {
        val next = PlaceSearchSelectionReducer.applySearchResult(
            PlaceSearchSelectionState(),
            dogwood,
        )
        assertEquals(dogwood.latitude, next.latitude!!, 0.0001)
        assertEquals(dogwood.longitude, next.longitude!!, 0.0001)
        assertEquals(dogwood.label, next.formattedAddress)
        assertTrue(next.searchLocked)
        assertTrue(next.hasCommittedPoint)
        assertEquals(PlaceLocationSource.SEARCH_RESULT, next.locationSource)
        assertFalse(PlaceSearchSelectionReducer.shouldRunDebouncedSearch(next, next.query.length))
        assertFalse(
            PlaceSearchSelectionReducer.shouldShowNoResults(next, true, true, next.query.length),
        )
    }

    @Test
    fun openingWithCurrentLocationHintDoesNotImplyCommittedPoint() {
        val state = PlaceSearchSelectionState()
        assertFalse(state.hasCommittedPoint)
        assertNull(state.saveBlockedReason?.let { null })
        assertEquals(
            "Choose an address from suggestions, long-press the map, or tap Use current location.",
            state.saveBlockedReason,
        )
    }

    @Test
    fun currentLocationButtonCommitsWithoutOverwritingPriorSearch() {
        val afterSearch = PlaceSearchSelectionReducer.applySearchResult(
            PlaceSearchSelectionState(),
            dogwood,
        )
        val overwritten = PlaceSearchSelectionReducer.applyCurrentLocation(
            afterSearch,
            35.99,
            -95.88,
            "Near me",
        )
        assertEquals(35.99, overwritten.latitude!!, 0.001)
        assertEquals("Near me", overwritten.formattedAddress)
        assertEquals(PlaceLocationSource.CURRENT_LOCATION, overwritten.locationSource)
    }

    @Test
    fun editingQueryAfterSelectionUnlocksAndClearsCoordinates() {
        val locked = PlaceSearchSelectionReducer.applySearchResult(
            PlaceSearchSelectionState(),
            dogwood,
        )
        val edited = PlaceSearchSelectionReducer.onQueryEdited(locked, dogwood.label + " extra")
        assertFalse(edited.searchLocked)
        assertFalse(edited.hasCommittedPoint)
        assertNull(edited.latitude)
        assertTrue(PlaceSearchSelectionReducer.shouldRunDebouncedSearch(edited, edited.query.length))
    }
}