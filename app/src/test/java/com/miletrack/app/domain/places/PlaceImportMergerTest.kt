package com.miletrack.app.domain.places

import com.miletrack.app.data.local.PlaceEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceImportMergerTest {
    private val office = PlaceEntity(id = 5, name = "Office", formattedAddress = "1 Main", latitude = 36.15, longitude = -95.99)

    @Test
    fun skipsPlacesAlreadySavedAndDuplicatesInTheFile() {
        val incoming = listOf(
            office.copy(id = 0, name = "HQ"), // same spot, different name
            PlaceEntity(name = "Warehouse", latitude = 36.10, longitude = -95.85),
            PlaceEntity(name = "Warehouse", latitude = 36.10, longitude = -95.85),
        )
        val r = PlaceImportMerger.merge(listOf(office), incoming)
        assertEquals(listOf("Warehouse"), r.toAdd.map { it.name })
        assertEquals(2, r.skipped)
        assertEquals(0L, r.toAdd.single().id)
    }
}
