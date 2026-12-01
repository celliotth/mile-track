package com.miletrack.app.data.geocode

import com.miletrack.app.domain.geocode.GeocodeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhotonResponseParserTest {
    @Test
    fun parsesBusinessFeatureWithCoordinates() {
        val json = """
        {
          "features": [
            {
              "type": "Feature",
              "properties": {
                "name": "Scout Shop",
                "street": "South Denver Avenue",
                "city": "Tulsa",
                "state": "Oklahoma",
                "postcode": "74119",
                "country": "United States",
                "osm_key": "shop",
                "osm_value": "yes"
              },
              "geometry": {
                "type": "Point",
                "coordinates": [-95.9869, 36.1240]
              }
            }
          ]
        }
        """.trimIndent()
        val results = PhotonResponseParser.parseSearchJson(json)
        assertEquals(1, results.size)
        val hit = results.first()
        assertEquals("Scout Shop", hit.title)
        assertTrue(hit.label.contains("Scout Shop"))
        assertEquals(36.1240, hit.latitude, 0.0001)
        assertEquals(-95.9869, hit.longitude, 0.0001)
        assertEquals(GeocodeKind.BUSINESS, hit.kind)
        assertTrue(hit.addressLine.contains("Tulsa"))
    }
}