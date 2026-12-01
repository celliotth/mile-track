package com.miletrack.app.data.geocode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AddressQueryVariantsTest {
    @Test
    fun stripsCountryAndZipFromFullAddress() {
        val variants = AddressQueryVariants.build(
            "2800 S Dogwood Ave, Broken Arrow, OK 74012, USA",
        )
        assertTrue(variants.any { it.contains("Dogwood") && !it.contains("USA") })
        assertTrue(variants.any { !it.contains("74012") })
    }

    @Test
    fun structuredParseExtractsStreetCityState() {
        val s = AddressQueryVariants.parseStructured(
            "2800 S Dogwood Ave, Broken Arrow, OK 74012",
        )
        requireNotNull(s)
        assertTrue(s.street!!.contains("Dogwood"))
        assertEquals("Broken Arrow", s.city)
        assertEquals("OK", s.state)
        assertEquals("74012", s.postalCode)
    }
}