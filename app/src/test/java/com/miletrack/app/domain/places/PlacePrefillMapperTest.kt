package com.miletrack.app.domain.places

import com.miletrack.app.domain.geocode.GeocodeKind
import com.miletrack.app.domain.geocode.GeocodeResult
import com.miletrack.app.domain.geocode.GeocodeSource
import org.junit.Assert.assertEquals
import org.junit.Test

class PlacePrefillMapperTest {
    @Test
    fun businessSearchResultPrefillsNameAndAddress() {
        val hit = GeocodeResult(
            label = "Donald W. Reynolds Scout Resource Center, 123 Main St, City, ST",
            latitude = 36.12,
            longitude = -95.45,
            source = GeocodeSource.PHOTON,
            kind = GeocodeKind.BUSINESS,
            title = "Donald W. Reynolds Scout Resource Center",
            addressLine = "123 Main St, City, ST",
        )
        val prefill = PlacePrefillMapper.fromSearchResult(hit)
        assertEquals("Donald W. Reynolds Scout Resource Center", prefill.name)
        assertEquals("123 Main St, City, ST", prefill.formattedAddress)
        assertEquals(36.12, prefill.latitude, 0.0001)
        assertEquals(-95.45, prefill.longitude, 0.0001)
    }

    @Test
    fun streetAddressUsesLabelWhenNoTitle() {
        val hit = GeocodeResult(
            label = "2800 South Dogwood Avenue, Broken Arrow, OK",
            latitude = 36.02,
            longitude = -95.82,
            source = GeocodeSource.NOMINATIM,
            kind = GeocodeKind.ADDRESS,
        )
        val prefill = PlacePrefillMapper.fromSearchResult(hit)
        assertEquals("", prefill.name)
        assertEquals(hit.label, prefill.formattedAddress)
    }

    @Test
    fun reverseGeocodeMapPointUsesAddress() {
        val prefill = PlacePrefillMapper.fromReverseGeocodedPoint(
            35.5,
            -97.5,
            "100 Sample Rd, Norman, OK",
        )
        assertEquals("", prefill.name)
        assertEquals("100 Sample Rd, Norman, OK", prefill.formattedAddress)
        assertEquals(35.5, prefill.latitude, 0.0001)
    }
}