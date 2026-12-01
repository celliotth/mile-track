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
}