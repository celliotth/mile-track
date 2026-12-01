package com.miletrack.app.data.geocode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NominatimResponseParserTest {
    @Test
    fun parsesDogwoodAvenueNominatimPayload() {
        val json = """
            [{"place_id":406279698,"lat":"36.0242560","lon":"-95.8211970",
            "display_name":"2800, South Dogwood Avenue, Broken Arrow, Tulsa, Oklahoma, 74012, United States"}]
        """.trimIndent()
        val results = NominatimResponseParser.parseSearchJson(json)
        assertEquals(1, results.size)
        val hit = results.first()
        assertTrue(hit.label.contains("Dogwood"))
        assertEquals(36.024256, hit.latitude, 0.0001)
        assertEquals(-95.821197, hit.longitude, 0.0001)
    }
}