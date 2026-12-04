package com.miletrack.app.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleMapLayersTest {
    @Test
    fun hidesBusyLayers() {
        listOf(
            "poi_r1", "building", "building-top", "housenumber", "boundary_state", "boundary_country_z5-",
            "railway", "highway_rail", "aeroway-runway", "landuse_residential", "landcover_wood", "ferry",
        ).forEach { assertTrue(it, isHiddenLayer(it)) }
    }

    @Test
    fun keepsRoadsWaterParksAndNames() {
        listOf(
            "background", "water", "waterway", "park", "highway_major_inner", "highway_name_other",
            "highway_motorway_casing", "place_city", "place_suburb", "water_name", "road_label",
        ).forEach { assertFalse(it, isHiddenLayer(it)) }
    }

    @Test
    fun zoomMatchesTheOldMapScale() {
        assertEquals(13.5, toMapZoom(14.5), 0.0)
    }
}
