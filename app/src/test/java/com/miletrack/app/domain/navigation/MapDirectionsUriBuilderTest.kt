package com.miletrack.app.domain.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapDirectionsUriBuilderTest {
    @Test
    fun navigationUriUsesCoordinates() {
        assertEquals(
            "google.navigation:q=36.120000,-95.450000",
            MapDirectionsUriBuilder.navigationUri(36.12, -95.45),
        )
    }

    @Test
    fun webDirectionsUriUsesDestinationCoordinates() {
        val uri = MapDirectionsUriBuilder.webDirectionsUri(36.12, -95.45)
        assertTrue(uri.startsWith("https://www.google.com/maps/dir/"))
        assertTrue(uri.contains("api=1"))
        assertTrue(uri.contains("destination=36.120000%2C-95.450000"))
    }

    @Test
    fun webDirectionsUriEncodesLabelQuery() {
        val uri = MapDirectionsUriBuilder.webDirectionsUri(
            36.12,
            -95.45,
            label = "Donald W. Reynolds Scout Resource Center",
            address = "123 Main St",
        )
        assertTrue(uri.contains("destination=36.120000"))
        assertTrue(uri.contains("query=Donald"))
        assertTrue(uri.contains("Scout") || uri.contains("Resource"))
    }

    @Test
    fun webDirectionsUriFallsBackToAddressWhenNoLabel() {
        val uri = MapDirectionsUriBuilder.webDirectionsUri(
            1.0,
            2.0,
            label = null,
            address = "100 Sample Rd",
        )
        assertTrue(uri.contains("query=100+Sample") || uri.contains("query=100%20Sample"))
    }

    @Test
    fun drivingRouteHasBothEnds() {
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&origin=35.000000%2C-95.000000&destination=35.100000%2C-95.500000&travelmode=driving",
            MapDirectionsUriBuilder.drivingRouteUri(35.0, -95.0, 35.1, -95.5),
        )
    }
}
